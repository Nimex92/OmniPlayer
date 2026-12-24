package dev.nimex.omniplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import coil3.compose.AsyncImage
import dev.nimex.omniplayer.ui.theme.OmniColors
import dev.nimex.omniplayer.ui.theme.OmniGradient

/** Foto de la persona recortada en círculo; sin foto, su inicial sobre el degradado de la marca. */
@Composable
fun Avatar(name: String, imageUrl: String?, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(CircleShape).background(OmniGradient),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().take(1).uppercase(),
            color = OmniColors.Fog,
            style = MaterialTheme.typography.titleMedium,
            fontSize = TextUnit(size.value * 0.42f, androidx.compose.ui.unit.TextUnitType.Sp),
            fontWeight = FontWeight.Bold,
        )
        if (imageUrl != null) {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
