package ai.havencore.companion.pairing

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Synchronized
internal fun deviceKey(alias: String): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (store.getKey(alias, null) as? SecretKey)?.let { return it }
    val generator = KeyGenerator.getInstance("AES", "AndroidKeyStore")
    generator.init(
        KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build(),
    )
    return generator.generateKey()
}

internal class PairingStore(directory: File, private val key: () -> SecretKey = { deviceKey("havencore.pairing.v1") }) {
    private val file = ProtectedFile(File(directory, "pairing.v1"), key)

    fun read(): Pairing? = file.read()?.let { Json.decodeFromString(it) }

    @Synchronized
    fun save(pairing: Pairing) {
        file.write(Json.encodeToString(pairing))
        check(read()?.credential == pairing.credential)
    }

    fun forget() = file.forget()
}

internal class ProtectedFile(path: File, private val key: () -> SecretKey) {
    private val file = AtomicFile(path)

    @Synchronized
    fun read(): String? {
        if (!file.baseFile.exists()) return null
        val bytes = file.readFully()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        return cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
    }

    @Synchronized
    fun write(value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        check(cipher.iv.size == 12)
        val data = cipher.iv + cipher.doFinal(value.encodeToByteArray())
        val stream = file.startWrite()
        try {
            stream.write(data)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }

    @Synchronized
    fun forget() {
        file.delete()
        check(!file.baseFile.exists())
    }
}
