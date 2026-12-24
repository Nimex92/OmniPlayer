package dev.nimex.omniplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.theme.OmniColors

/** Portada de la canción [trackId] (con el Bearer); sin portada, una nota sobre ciruela. */
@Composable
fun Cover(trackId: String?, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(8)) {
    val url = trackId?.let { LocalDeps.current.coverUrl(it) }
    Box(
        modifier
            .clip(shape)
            .background(Brush.linearGradient(listOf(OmniColors.Plum3, OmniColors.Plum2))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(OmniIcons.Note, contentDescription = null, tint = OmniColors.Haze, modifier = Modifier.fillMaxWidth(0.35f))
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
