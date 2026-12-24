package dev.nimex.omniplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.nimex.omniplayer.ui.theme.OmniColors

/** Cabecera de álbum, lista, artista o «Tus me gusta»: portada, títulos, ▶, aleatorio y lo que se añada. */
@Composable
fun CollectionHeader(
    label: String,
    title: String,
    subtitle: String,
    coverTrackId: String?,
    onPlay: (() -> Unit)?,
    onShuffle: (() -> Unit)?,
    modifier: Modifier = Modifier,
    coverShape: Shape = RoundedCornerShape(12.dp),
    /** «de Ana», pulsable si hay [onByline] (la lista es de otra persona). */
    byline: String? = null,
    onByline: (() -> Unit)? = null,
    extra: @Composable () -> Unit = {},
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(OmniColors.Plum3, OmniColors.Ink)))
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Cover(coverTrackId, Modifier.size(220.dp), coverShape)
        Spacer(Modifier.height(16.dp))
        Text(label.uppercase(), color = OmniColors.Lilac, style = MaterialTheme.typography.labelMedium)
        Text(
            title,
            color = OmniColors.Fog,
            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp),
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle.isNotEmpty()) {
            Text(subtitle, color = OmniColors.Haze, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
        if (byline != null) {
            Text(
                byline,
                color = OmniColors.Lilac,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .then(if (onByline != null) Modifier.clickable(role = Role.Button, onClick = onByline) else Modifier)
                    .wrapContentHeight(Alignment.CenterVertically),
            )
        } else {
            Spacer(Modifier.height(14.dp))
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            extra()
            Spacer(Modifier.weight(1f))
            if (onShuffle != null) {
                IconButton(onClick = onShuffle, modifier = Modifier.size(48.dp)) {
                    Icon(OmniIcons.Shuffle, contentDescription = "Aleatorio", tint = OmniColors.Fog)
                }
            }
            if (onPlay != null) GradientPlayButton(onClick = onPlay, label = "Reproducir $title")
        }
    }
}

/** Cabecera simple de pantalla con flecha atrás. */
@Composable
fun BackBar(onBack: () -> Unit, title: String = "", modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().background(OmniColors.Plum3).padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(OmniIcons.Back, contentDescription = "Atrás", tint = OmniColors.Fog, modifier = Modifier.size(24.dp))
        }
        if (title.isNotEmpty()) {
            Text(title, color = OmniColors.Fog, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        }
    }
}

