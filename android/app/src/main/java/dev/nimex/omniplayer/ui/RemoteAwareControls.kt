package dev.nimex.omniplayer.ui

import androidx.media3.common.Player
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.devices.Command
import dev.nimex.omniplayer.devices.RemoteLink
import dev.nimex.omniplayer.devices.RemoteState
import dev.nimex.omniplayer.devices.RemoteView
import dev.nimex.omniplayer.devices.playQueueCommand
import dev.nimex.omniplayer.ui.player.PlayDecision
import dev.nimex.omniplayer.ui.player.decidePlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * Los mandos de las pantallas. Si suena otro dispositivo (hay `remote` en [link]), enseñan lo que suena allí y cada
 * botón le manda la orden; si no, todo va al reproductor de este móvil ([local]), como siempre.
 */
class RemoteAwareControls(
    private val local: PlayerControls,
    private val link: RemoteLink,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) : PlayerControls {
    override val nowPlaying: StateFlow<NowPlaying> = combine(local.nowPlaying, link.state) { l, s ->
        s.remote?.let { nowPlayingOf(it.state) } ?: l
    }.stateIn(scope, SharingStarted.Eagerly, link.state.value.remote?.let { nowPlayingOf(it.state) } ?: local.nowPlaying.value)

    /** Suena en otro dispositivo: este móvil hace de mando. */
    val isRemote: Boolean get() = link.state.value.remote != null

    private val remote: RemoteView? get() = link.state.value.remote

    /** Como `positionNow` de la web: sonando, avanza desde que llegó el estado; nunca pasa del final de la canción. */
    override fun positionMs(): Long {
        val r = remote ?: return local.positionMs()
        val s = r.state ?: return 0
        val at = if (s.playing) s.positionMs + maxOf(0, clock() - r.receivedAt) else s.positionMs
        val duration = s.track?.durationMs
        return if (duration == null) at else minOf(at, duration)
    }

    override fun playQueue(tracks: List<Track>, start: Int, shuffle: Boolean) {
        if (remote == null) return local.playQueue(tracks, start, shuffle)
        if (tracks.isEmpty()) return
        link.send(playQueueCommand(tracks, start.coerceIn(0, tracks.lastIndex), shuffle))
    }

    override fun togglePlay() {
        val r = remote ?: return local.togglePlay()
        link.send(if (r.state?.playing == true) Command.Pause else Command.Play)
    }

    override fun next() {
        if (remote == null) local.next() else link.send(Command.Next)
    }

    override fun previous() {
        if (remote == null) local.previous() else link.send(Command.Prev)
    }

    override fun seekTo(ms: Long) {
        if (remote == null) local.seekTo(ms) else link.send(Command.Seek(ms.coerceAtLeast(0)))
    }

    override fun toggleShuffle() {
        val r = remote ?: return local.toggleShuffle()
        link.send(Command.Shuffle(r.state?.shuffle != true))
    }

    override fun cycleRepeat() {
        val r = remote ?: return local.cycleRepeat()
        val next = when (r.state?.repeat) {
            "all" -> "one"
            "one" -> "off"
            else -> "all"
        }
        link.send(Command.Repeat(next))
    }

    /** Volumen del que suena (0–1); solo cuando suena en otro dispositivo. */
    fun setVolume(value: Float) {
        if (remote == null || value.isNaN()) return
        link.send(Command.Volume(value.coerceIn(0f, 1f)))
    }
}

private fun nowPlayingOf(s: RemoteState?): NowPlaying {
    if (s == null) return NowPlaying()
    return NowPlaying(
        track = s.track,
        isPlaying = s.playing,
        durationMs = s.track?.durationMs ?: 0,
        shuffle = s.shuffle,
        repeatMode = when (s.repeat) {
            "all" -> Player.REPEAT_MODE_ALL
            "one" -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        },
        hasNext = s.index + 1 < s.length,
        hasPrevious = s.index > 0,
    )
}

/**
 * Lo que hace `UiDeps.play`: decide qué cola poner (sin red, solo lo descargado) y la pone con [controls], así que
 * siendo mando va al que suena. [beforeLocalPlay] solo se llama si va a sonar en este móvil.
 */
internal fun playAction(
    controls: RemoteAwareControls,
    messages: Messages,
    online: () -> Boolean,
    done: () -> Set<String>,
    beforeLocalPlay: () -> Unit,
): (List<Track>, Int, Boolean, Boolean) -> Unit = { tracks, start, shuffle, tapped ->
    when (val d = decidePlay(tracks, start, tapped, online(), done())) {
        is PlayDecision.Blocked -> messages.show(d.message)
        is PlayDecision.Play -> {
            if (!controls.isRemote) beforeLocalPlay()
            controls.playQueue(d.tracks, d.start, shuffle)
        }
    }
}
