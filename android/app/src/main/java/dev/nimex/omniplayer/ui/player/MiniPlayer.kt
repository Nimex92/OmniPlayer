package dev.nimex.omniplayer.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.components.Cover
import dev.nimex.omniplayer.ui.components.OmniIcons
import dev.nimex.omniplayer.ui.theme.OmniColors
import kotlinx.coroutines.delay

/** Minirreproductor encima de la barra de abajo: toca para abrir el reproductor en grande. */
@Composable
fun MiniPlayer(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val deps = LocalDeps.current
    val now by deps.player.nowPlaying.collectAsStateWithLifecycle()
    val track = now.track ?: return
    val liked by deps.likes.liked.collectAsStateWithLifecycle()
    var position by remember { mutableLongStateOf(0L) }
    LaunchedEffect(now.isPlaying, track.id) {
        while (true) {
            position = deps.player.positionMs()
            if (!now.isPlaying) break
            delay(500)
        }
    }
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(OmniColors.Plum3)
            .clickable(onClick = onOpen)
            .testTag("minirreproductor"),
    ) {
        CurrentRemoteBanner()
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(track.id.takeIf { track.hasCover }, Modifier.size(44.dp), RoundedCornerShape(6.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    track.title, color = OmniColors.Fog, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    track.artist, color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = { deps.likeToggle(track.id, track.id !in liked) }) {
                Icon(
                    if (track.id in liked) OmniIcons.Heart else OmniIcons.HeartOutline,
                    contentDescription = if (track.id in liked) "Quitar de Tus me gusta" else "Añadir a Tus me gusta",
                    tint = if (track.id in liked) OmniColors.Orchid else OmniColors.Haze,
                )
            }
            DevicesButton()
            IconButton(onClick = deps.player::togglePlay) {
                Icon(
                    if (now.isPlaying) OmniIcons.Pause else OmniIcons.Play,
                    contentDescription = if (now.isPlaying) "Pausa" else "Reproducir",
                    tint = OmniColors.Fog,
                )
            }
        }
        LinearProgressIndicator(
            progress = { if (now.durationMs > 0) (position.toFloat() / now.durationMs).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth().height(2.dp),
            color = OmniColors.Lilac,
            trackColor = OmniColors.Plum2,
            drawStopIndicator = {},
        )
    }
}
