package ai.havencore.companion.ui.share

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import okio.buffer
import okio.source
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer

internal data class SharedPhoto(val bitmap: Bitmap, val jpeg: ByteArray)

private const val MAX_SOURCE_BYTES = 16L * 1024 * 1024
private const val MAX_EDGE = 1600

/** Read a bounded snapshot once. The upload never reopens the sender's URI. */
internal fun readSharedPhoto(resolver: ContentResolver, uri: Uri, ownPackage: String): SharedPhoto {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    val authority = requireNotNull(uri.authority).substringAfterLast('@')
    require(authority.isNotBlank() && authority != "$ownPackage.fileprovider")
    return readSharedPhoto(requireNotNull(resolver.openInputStream(uri)))
}

internal fun readSharedPhoto(input: InputStream): SharedPhoto {
    val bytes = input.source().buffer().use { source ->
        require(!source.request(MAX_SOURCE_BYTES + 1))
        source.readByteArray()
    }
    val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
    val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val (w, h) = info.size.let { it.width to it.height }
        require(!info.isAnimated && w.toLong() * h <= 64_000_000L)
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val longest = maxOf(w, h)
        if (longest > MAX_EDGE) {
            decoder.setTargetSize(
                (w.toLong() * MAX_EDGE / longest).toInt().coerceAtLeast(1),
                (h.toLong() * MAX_EDGE / longest).toInt().coerceAtLeast(1),
            )
        }
    }
    // Re-encode pixels only. Original file name, GPS and other EXIF data stay local.
    val output = ByteArrayOutputStream()
    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output))
    val jpeg = output.toByteArray()
    // Transparent images can look different once flattened. Preview the exact upload.
    val preview = requireNotNull(BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size))
    return SharedPhoto(preview, jpeg)
}
