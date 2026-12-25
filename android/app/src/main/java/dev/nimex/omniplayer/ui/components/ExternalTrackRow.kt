package dev.nimex.omniplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.nimex.omniplayer.api.ExternalTrack
import dev.nimex.omniplayer.discover.describe
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.theme.OmniColors

/** Imagen de fuera (con el Bearer) sobre un fondo ciruela con una nota; sin URL, solo el fondo. */
@Composable
fun ExternalImage(url: String?, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(8)) {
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

/**
 * Canción de fuera de tu biblioteca. El ▶ hace lo de `externalPlay`: la tuya si ya la tienes, descargarla
 * (administradores) o su fragmento de 30 s. [line] es la línea de debajo del título (álbum, o «artista • álbum»).
 */
@Composable
fun ExternalTrackRow(t: ExternalTrack, line: String, modifier: Modifier = Modifier) {
    val deps = LocalDeps.current
    val preview by deps.preview.state.collectAsStateWithLifecycle()
    val jobs by deps.externalDownloads.jobs.collectAsStateWithLifecycle()
    val account by deps.account.collectAsStateWithLifecycle()
    val job = jobs[t.deezerId]
    val busy = job != null && job.status != "done" && job.status != "failed"
    val previewing = preview.deezerId == t.deezerId && preview.playing
    val label = when {
        busy -> "Descargando ${t.title}"
        t.trackId == null && account?.isAdmin != true -> "${if (previewing) "Pausar" else "Escuchar"} fragmento de ${t.title}"
        else -> "Reproducir ${t.title}"
    }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconButton(
            onClick = { deps.externalPlay.play(t) },
            enabled = !busy,
            modifier = Modifier.size(40.dp).clip(CircleShape).semantics { contentDescription = label },
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = if (previewing) OmniColors.Fog else OmniColors.Plum2,
                contentColor = if (previewing) OmniColors.Plum3 else OmniColors.Fog,
                disabledContainerColor = OmniColors.Plum2,
                disabledContentColor = OmniColors.Lilac,
            ),
        ) {
            if (busy) {
                CircularProgressIndicator(color = OmniColors.Lilac, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            } else {
                Icon(if (previewing) OmniIcons.Pause else OmniIcons.Play, contentDescription = null, modifier = Modifier.size(20.dp))
            }
        }
        ExternalImage(deps.externalCoverUrl(t.deezerId), Modifier.size(44.dp))
        Column(Modifier.weight(1f)) {
            Text(
                t.title,
                color = if (previewing) OmniColors.Lilac else OmniColors.Fog,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (busy && job != null) {
                Text(
                    describe(job), color = OmniColors.Lilac, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            } else {
                Text(
                    line, color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (t.trackId != null) {
            Text(
                "En tu biblioteca", color = OmniColors.Lilac, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.clip(CircleShape).background(OmniColors.Plum2).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        t.durationMs?.let {
            Text(formatClock(it), color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall)
        }
    }
}
