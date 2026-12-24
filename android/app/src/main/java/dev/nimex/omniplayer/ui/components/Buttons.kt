package dev.nimex.omniplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.nimex.omniplayer.ui.collection.DownloadUi
import dev.nimex.omniplayer.ui.theme.OmniColors
import dev.nimex.omniplayer.ui.theme.OmniGradient

/** El ▶ principal: círculo con el degradado violeta → orquídea. */
@Composable
fun GradientPlayButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    playing: Boolean = false,
    label: String = "Reproducir",
) {
    Box(
        modifier.size(size).clip(CircleShape).background(OmniGradient),
        contentAlignment = Alignment.Center,
    ) {
        IconButton(onClick = onClick, modifier = Modifier.size(size)) {
            Icon(
                if (playing) OmniIcons.Pause else OmniIcons.Play,
                contentDescription = if (playing) "Pausa" else label,
                tint = OmniColors.Fog,
                modifier = Modifier.size(size * 0.5f),
            )
        }
    }
}

/** «Descargar» / «Descargando 3 de 10» / «Descargado». */
@Composable
fun DownloadButton(state: DownloadUi, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val text = when {
        !state.marked -> "Descargar"
        state.complete -> "Descargado"
        state.total > 0 -> "Descargando ${state.done} de ${state.total}"
        else -> "Descargando…"
    }
    val accent = if (state.marked) OmniColors.Lilac else OmniColors.Fog
    OutlinedButton(
        onClick = onClick,
        enabled = !state.busy,
        modifier = modifier,
        border = BorderStroke(1.dp, if (state.marked) OmniColors.Violet else OmniColors.Line),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = accent),
    ) {
        when {
            state.busy || (state.marked && !state.complete) -> CircularProgressIndicator(
                progress = { if (state.total > 0) state.done / state.total.toFloat() else 0f },
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = OmniColors.Lilac,
                trackColor = OmniColors.Plum3,
            )
            state.complete -> Icon(OmniIcons.Downloaded, contentDescription = null, modifier = Modifier.size(18.dp))
            else -> Icon(OmniIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(text)
    }
}
