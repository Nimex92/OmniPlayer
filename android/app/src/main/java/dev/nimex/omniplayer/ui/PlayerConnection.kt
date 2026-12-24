package dev.nimex.omniplayer.ui

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.playback.PlaybackService
import dev.nimex.omniplayer.playback.toRequestItem
import dev.nimex.omniplayer.playback.track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ExecutionException

/** Lo que suena, para el minirreproductor y el reproductor en grande. */
data class NowPlaying(
    val track: Track? = null,
    val isPlaying: Boolean = false,
    val buffering: Boolean = false,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
)

/** Mandos del reproductor que usan las pantallas. */
interface PlayerControls {
    val nowPlaying: StateFlow<NowPlaying>
    fun positionMs(): Long
    fun playQueue(tracks: List<Track>, start: Int, shuffle: Boolean)
    fun togglePlay()
    fun next()
    fun previous()
    fun seekTo(ms: Long)
    fun toggleShuffle()
    fun cycleRepeat()
}

/**
 * Envuelve el `MediaController` conectado a [PlaybackService]. Lo que se pide antes de conectar se hace al
 * conectar. Una por actividad: hay que llamar a [release] en `onDestroy`.
 */
class PlayerConnection(context: Context) : PlayerControls {
    private val future = MediaController.Builder(
        context,
        SessionToken(context, ComponentName(context, PlaybackService::class.java)),
    ).buildAsync()
    private var controller: MediaController? = null
    private val pending = ArrayList<(MediaController) -> Unit>()
    private var released = false

    private val _nowPlaying = MutableStateFlow(NowPlaying())
    override val nowPlaying: StateFlow<NowPlaying> = _nowPlaying.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish(player)
    }

    init {
        future.addListener({
            if (released) return@addListener
            val c = try {
                future.get()
            } catch (e: ExecutionException) {
                return@addListener
            }
            controller = c
            c.addListener(listener)
            publish(c)
            pending.forEach { it(c) }
            pending.clear()
        }, ContextCompat.getMainExecutor(context))
    }

    private fun withController(action: (MediaController) -> Unit) {
        if (released) return
        controller?.let(action) ?: pending.add(action)
    }

    private fun publish(p: Player) {
        val item: MediaItem? = p.currentMediaItem
        val track = item?.let { it.track() ?: fallbackTrack(it) }
        _nowPlaying.value = NowPlaying(
            track = track,
            isPlaying = p.isPlaying,
            buffering = p.playbackState == Player.STATE_BUFFERING,
            durationMs = p.duration.takeIf { it != C.TIME_UNSET && it > 0 }
                ?: track?.durationMs ?: 0,
            shuffle = p.shuffleModeEnabled,
            repeatMode = p.repeatMode,
            hasNext = p.hasNextMediaItem(),
            hasPrevious = p.hasPreviousMediaItem(),
        )
    }

    private fun fallbackTrack(item: MediaItem) = Track(
        id = item.mediaId,
        title = item.mediaMetadata.title?.toString().orEmpty(),
        artist = item.mediaMetadata.artist?.toString().orEmpty(),
        album = item.mediaMetadata.albumTitle?.toString().orEmpty(),
        albumId = "",
        artistId = "",
        hasCover = item.mediaMetadata.artworkUri != null,
    )

    /** Al abrir la app: que el servicio cargue lo que sonaba (solo si no suena nada). */
    fun restoreOnOpen() = withController {
        it.sendCustomCommand(SessionCommand(PlaybackService.CMD_RESTORE_ON_OPEN, Bundle.EMPTY), Bundle.EMPTY)
    }

    override fun positionMs(): Long = controller?.currentPosition?.coerceAtLeast(0) ?: 0

    override fun playQueue(tracks: List<Track>, start: Int, shuffle: Boolean) = withController { c ->
        if (tracks.isEmpty()) return@withController
        c.shuffleModeEnabled = shuffle
        c.setMediaItems(tracks.map { it.toRequestItem() }, start.coerceIn(0, tracks.lastIndex), 0)
        c.prepare()
        c.play()
    }

    override fun togglePlay() = withController { c ->
        if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
            c.play()
        }
    }

    override fun next() = withController { it.seekToNext() }

    /** Como en la web: pasados unos segundos vuelve al principio de la canción. */
    override fun previous() = withController { it.seekToPrevious() }

    override fun seekTo(ms: Long) = withController { it.seekTo(ms) }

    override fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    override fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun release() {
        released = true
        pending.clear()
        controller?.removeListener(listener)
        controller = null
        MediaController.releaseFuture(future)
    }
}
