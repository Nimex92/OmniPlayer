package dev.nimex.omniplayer.discover

import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.PlayerControls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** El audio de los fragmentos: un reproductor aparte del principal. Solo se usa desde el hilo principal. */
interface ClipAudio {
    fun play(url: String)
    fun pause()
    fun resume()
    fun stop()

    /** Avisa si suena (o va a sonar en cuanto cargue) y si ha fallado. */
    var onState: (playing: Boolean, failed: Boolean) -> Unit
}

/**
 * [ClipAudio] con un `ExoPlayer` propio: sin `MediaSession` (no sale en la notificación ni en el coche), con el
 * Bearer solo hacia nuestro servidor ([client] es un `bearerClient`). Se crea al poner el primer fragmento, en el
 * hilo principal, y dura lo que la app.
 */
@OptIn(UnstableApi::class)
class ExoClipAudio(private val context: Context, private val client: OkHttpClient) : ClipAudio {
    override var onState: (playing: Boolean, failed: Boolean) -> Unit = { _, _ -> }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.contains(Player.EVENT_PLAYER_ERROR)) return
            onState(player.playWhenReady && player.playbackState.let { it != Player.STATE_ENDED && it != Player.STATE_IDLE }, false)
        }

        override fun onPlayerError(error: PlaybackException) = onState(false, true)
    }

    private val lazyPlayer = lazy {
        ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(client)))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setLooper(Looper.getMainLooper())
            .build()
            .also { it.addListener(listener) }
    }
    private val player: ExoPlayer by lazyPlayer

    override fun play(url: String) {
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.play()
    }

    override fun pause() = player.pause()

    override fun resume() {
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        player.play()
    }

    override fun stop() {
        if (!lazyPlayer.isInitialized()) return
        player.stop()
        player.clearMediaItems()
    }
}

/** Qué fragmento está puesto (null si ninguno) y si suena. */
data class PreviewState(val deezerId: Long? = null, val playing: Boolean = false)

/**
 * Fragmentos de 30 s de la música de fuera, aparte del reproductor principal ([player]): no tocan la cola, no cuentan
 * como escucha ni se guardan en «seguir por donde iba». Al poner uno se pausa lo que suena; si lo principal vuelve a
 * sonar, el fragmento se para. [scope] debe ir en el hilo principal (`Dispatchers.Main.immediate`): ahí se maneja
 * [audio].
 */
class PreviewPlayer(
    private val audio: ClipAudio,
    private val player: PlayerControls,
    private val previewUrl: (Long) -> String?,
    private val messages: Messages,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(PreviewState())
    val state: StateFlow<PreviewState> = _state.asStateFlow()

    init {
        audio.onState = { playing, failed -> scope.launch { onAudio(playing, failed) } }
        scope.launch {
            var was = player.nowPlaying.value.isPlaying
            player.nowPlaying.collect { now ->
                if (now.isPlaying && !was) stopNow()
                was = now.isPlaying
            }
        }
    }

    /** Pone el fragmento de [deezerId]; si ya suena, lo pausa; si estaba en pausa, lo sigue. */
    fun toggle(deezerId: Long) {
        scope.launch {
            val current = _state.value
            if (current.deezerId == deezerId && current.playing) {
                audio.pause()
                _state.value = current.copy(playing = false)
                return@launch
            }
            val url = previewUrl(deezerId)
            if (url == null) {
                fail()
                return@launch
            }
            if (player.nowPlaying.value.isPlaying) player.togglePlay()
            if (current.deezerId == deezerId) audio.resume() else audio.play(url)
            _state.value = PreviewState(deezerId, true)
        }
    }

    /** Para el fragmento (al salir de la pantalla, al poner algo de la biblioteca…). */
    fun stop() {
        scope.launch { stopNow() }
    }

    private fun stopNow() {
        if (_state.value == PreviewState()) return
        audio.stop()
        _state.value = PreviewState()
    }

    private fun onAudio(playing: Boolean, failed: Boolean) {
        val current = _state.value
        if (current.deezerId == null) return
        if (failed) fail() else _state.value = current.copy(playing = playing)
    }

    private fun fail() {
        stopNow()
        messages.show("No se ha podido poner el fragmento.")
    }
}
