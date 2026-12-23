package ai.havencore.companion.ui.components

import ai.havencore.companion.R
import androidx.compose.foundation.Image
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource

/** The illustration follows appearance, independently of the clock and weather. */
@Composable
internal fun LakeBackdrop(modifier: Modifier) {
    val night = MaterialTheme.colorScheme.background.luminance() < .5f
    Image(
        painter = painterResource(if (night) R.drawable.lake_night else R.drawable.lake_dawn),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}
