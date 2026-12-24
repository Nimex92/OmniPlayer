package dev.nimex.omniplayer.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import dev.nimex.omniplayer.devices.Command
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.components.Cover
import dev.nimex.omniplayer.ui.components.GradientPlayButton
import dev.nimex.omniplayer.ui.components.OmniIcons
import dev.nimex.omniplayer.ui.components.formatClock
import dev.nimex.omniplayer.ui.theme.OmniColors
import kotlinx.coroutines.delay

/** Reproductor en grande: portada, título, artista, barra, ⏮ ⏯ ⏭, aleatorio, repetir y ♥. */
@Composable
fun PlayerScreen(onClose: () -> Unit) {
    val deps = LocalDeps.current
    val now by deps.player.nowPlaying.collectAsStateWithLifecycle()
    val liked by deps.likes.liked.collectAsStateWithLifecycle()
    val track = now.track
    var position by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(now.isPlaying, track?.id) {
        while (true) {
            if (!dragging) position = deps.player.positionMs()
            if (!now.isPlaying) break
            delay(500)
        }
    }
    val duration = now.durationMs.coerceAtLeast(1)

    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(OmniColors.Plum3, OmniColors.Ink)))
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(OmniIcons.Down, contentDescription = "Cerrar el reproductor", tint = OmniColors.Fog)
            }
            Text(
                "Reproduciendo", color = OmniColors.Haze, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            // En el hueco de 48 dp que equilibra la cabecera (vacío sin conexión).
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { DevicesButton() }
        }
        CurrentRemoteBanner(Modifier.padding(top = 4.dp).clip(RoundedCornerShape(8.dp)))
        Spacer(Modifier.height(24.dp))
        Cover(
            track?.id?.takeIf { track.hasCover },
            Modifier.fillMaxWidth().aspectRatio(1f),
            RoundedCornerShape(16.dp),
        )
        Spacer(Modifier.height(28.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    track?.title ?: "Nada sonando",
                    color = OmniColors.Fog, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    track?.artist.orEmpty(), color = OmniColors.Haze, style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (track != null) {
                val isLiked = track.id in liked
                IconButton(onClick = { deps.likeToggle(track.id, !isLiked) }) {
                    Icon(
                        if (isLiked) OmniIcons.Heart else OmniIcons.HeartOutline,
                        contentDescription = if (isLiked) "Quitar de Tus me gusta" else "Añadir a Tus me gusta",
                        tint = if (isLiked) OmniColors.Orchid else OmniColors.Fog,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Slider(
            value = if (dragging) dragValue else (position.toFloat() / duration).coerceIn(0f, 1f),
            onValueChange = {
                dragging = true
                dragValue = it
            },
            onValueChangeFinished = {
                val target = (dragValue * duration).toLong()
                deps.player.seekTo(target)
                position = target
                dragging = false
            },
            colors = SliderDefaults.colors(
                thumbColor = OmniColors.Fog,
                activeTrackColor = OmniColors.Lilac,
                inactiveTrackColor = OmniColors.Plum3,
            ),
        )
        Row(Modifier.fillMaxWidth()) {
            Text(formatClock(if (dragging) (dragValue * duration).toLong() else position), color = OmniColors.Haze, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(formatClock(now.durationMs), color = OmniColors.Haze, fontSize = 12.sp)
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = deps.player::toggleShuffle) {
                Icon(
                    OmniIcons.Shuffle,
                    contentDescription = if (now.shuffle) "Quitar aleatorio" else "Aleatorio",
                    tint = if (now.shuffle) OmniColors.Lilac else OmniColors.Haze,
                )
            }
            IconButton(onClick = deps.player::previous, modifier = Modifier.size(56.dp)) {
                Icon(OmniIcons.Previous, contentDescription = "Anterior", tint = OmniColors.Fog, modifier = Modifier.size(36.dp))
            }
            GradientPlayButton(onClick = deps.player::togglePlay, playing = now.isPlaying, size = 72.dp)
            IconButton(onClick = deps.player::next, modifier = Modifier.size(56.dp)) {
                Icon(OmniIcons.Next, contentDescription = "Siguiente", tint = OmniColors.Fog, modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = deps.player::cycleRepeat) {
                Icon(
                    if (now.repeatMode == Player.REPEAT_MODE_ONE) OmniIcons.RepeatOne else OmniIcons.Repeat,
                    contentDescription = when (now.repeatMode) {
                        Player.REPEAT_MODE_ALL -> "Repetir todo"
                        Player.REPEAT_MODE_ONE -> "Repetir esta canción"
                        else -> "Repetir"
                    },
                    tint = if (now.repeatMode == Player.REPEAT_MODE_OFF) OmniColors.Haze else OmniColors.Lilac,
                )
            }
        }
        RemoteVolume()
    }
}

/** Volumen del que suena, solo mientras suena en otro dispositivo (el de este móvil va con sus botones). */
@Composable
private fun RemoteVolume() {
    val link = LocalDeps.current.devices
    val devices by link.state.collectAsStateWithLifecycle()
    val remote = devices.remote?.state ?: return
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(OmniIcons.Speaker, contentDescription = null, tint = OmniColors.Haze, modifier = Modifier.size(20.dp))
        Slider(
            value = if (dragging) dragValue else remote.volume.coerceIn(0f, 1f),
            onValueChange = {
                dragging = true
                dragValue = it
            },
            // Se manda al soltar: arrastrando saldrían decenas de órdenes por segundo.
            onValueChangeFinished = {
                link.send(Command.Volume(dragValue.coerceIn(0f, 1f)))
                dragging = false
            },
            modifier = Modifier.weight(1f).padding(start = 8.dp).semantics { contentDescription = "Volumen" },
            colors = SliderDefaults.colors(
                thumbColor = OmniColors.Fog,
                activeTrackColor = OmniColors.Lilac,
                inactiveTrackColor = OmniColors.Plum3,
            ),
        )
    }
}
