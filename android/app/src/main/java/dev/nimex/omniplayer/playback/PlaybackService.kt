package dev.nimex.omniplayer.playback

import android.content.Intent
import android.os.Bundle
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import dev.nimex.omniplayer.AppGraph
import dev.nimex.omniplayer.OmniApp
import dev.nimex.omniplayer.api.PlaybackState
import dev.nimex.omniplayer.session.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Reproductor en segundo plano (notificación, pantalla de bloqueo, auriculares, Android Auto). La lógica vive en
 * [PlayReporter] (escuchas), [PlaybackSync] («seguir por donde iba») y [TrackSource] (de dónde suena cada canción);
 * aquí solo se conectan con ExoPlayer. El árbol de navegación para el coche lo añade la Tarea 9.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    /** Cliente con el que se registran las escuchas. La Tarea 9 lo cambia a "android-auto" con el coche conectado. */
    var clientName: () -> String = { "android" }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var graph: AppGraph
    private lateinit var player: ExoPlayer
    private var session: MediaLibrarySession? = null
    private var ticker: Job? = null
    private val accountWatch = AccountWatch()
    private val bitmapExecutor = Executors.newSingleThreadExecutor()

    /**
     * Orden aleatorio guardado de una cola que se está reanudando desde los auriculares o el coche: la sesión pone
     * la cola después de `onPlaybackResumption` y ExoPlayer haría un orden nuevo, así que se aplica al llegar.
     */
    private var pendingShuffleOrder: List<Int>? = null

    /** Cambios de cola, para no pisar con la cola guardada lo que el usuario acaba de poner. */
    private val restoreGuard = RestoreGuard()

    // Escucha en curso: si está abierta y cuánto se ha oído de verdad (sin contar pausas ni saltos).
    private var playOpen = false
    private var listenedMs = 0L
    private var playingSince = -1L

    private val device = "OmniPlayer en ${Build.MODEL}"

    override fun onCreate() {
        super.onCreate()
        graph = (application as OmniApp).graph
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(graph.dataSourceFactory))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(listener)
        val bitmaps = DataSourceBitmapLoader(
            MoreExecutors.listeningDecorator(bitmapExecutor),
            graph.dataSourceFactory,
        )
        session = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setBitmapLoader(CacheBitmapLoader(bitmaps))
            .build()

        // El servicio puede arrancar sin la app (play desde los auriculares): se carga la sesión guardada.
        scope.launch { graph.session.restore() }
        scope.launch {
            graph.session.ready.first { it }
            graph.session.state.collect { state ->
                // Sin sesión u otra cuenta: fuera la cola de la anterior.
                if (accountWatch.onState(state, serverKey()) && player.mediaItemCount > 0) {
                    playOpen = false
                    ticker?.cancel()
                    ticker = null
                    graph.playReporter.reset()
                    graph.playbackSync.reset()
                    // Primero se vacía la cola: así nada de la cuenta anterior se vuelve a guardar al parar.
                    player.clearMediaItems()
                    player.stop()
                }
            }
        }
        scope.launchSyncWhenOnline(
            ready = graph.session.ready,
            online = graph.connectivity.online,
            loggedIn = graph.session.state.map { it is SessionState.LoggedIn },
        ) {
            graph.playReporter.flush()
            graph.playbackSync.syncPending()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Si no suena nada, al quitar la app de recientes se para el servicio; si suena, sigue.
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        if (playOpen) closePlay(completed = false)
        save()
        ticker?.cancel()
        session?.release()
        session = null
        player.removeListener(listener)
        player.release()
        bitmapExecutor.shutdown()
        scope.cancel()
        super.onDestroy()
    }

    // --- escuchas ---

    /**
     * ¿Hay cuenta y la cola es suya? Con la sesión caducada (Expired) sí: los datos locales siguen siendo suyos (un
     * inicio de sesión con otra cuenta los borra) y lo escuchado se manda al volver a entrar. Tras cerrar sesión,
     * mientras se borra lo de una cuenta o si la cola es de otra cuenta (aún sin vaciar), no.
     */
    private fun hasAccount() =
        graph.hasAccount() && accountWatch.owns(graph.session.state.value, serverKey())

    private fun serverKey() = graph.session.server()?.toString()

    private fun now() = SystemClock.elapsedRealtime()

    private fun accumulate() {
        if (playingSince >= 0) listenedMs += now() - playingSince
        playingSince = if (player.isPlaying) now() else -1
    }

    private fun openPlay() {
        if (!hasAccount()) return
        val id = player.currentMediaItem?.mediaId ?: return
        listenedMs = 0
        playingSince = if (player.isPlaying) now() else -1
        playOpen = true
        graph.playReporter.started(id, clientName())
    }

    private fun closePlay(completed: Boolean) {
        accumulate()
        graph.playReporter.finished(listenedMs, completed)
        playOpen = false
        listenedMs = 0
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (playOpen) {
                val done = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                closePlay(completed = done)
            }
            if (player.isPlaying) openPlay()
            save()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                if (playOpen) playingSince = now() else openPlay()
                startTicker()
            } else {
                accumulate()
                if (playOpen) graph.playReporter.progressed(listenedMs)
                ticker?.cancel()
                ticker = null
                save()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED && playOpen) closePlay(completed = true)
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason != Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) return
            restoreGuard.queueChanged()
            val order = pendingShuffleOrder ?: return
            pendingShuffleOrder = null
            if (order.size == player.mediaItemCount && player.shuffleModeEnabled) {
                player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order.toIntArray(), System.nanoTime()))
            }
        }
    }

    /**
     * Al abrir la app (lo pide la interfaz por el `MediaController`): si no suena nada, carga la cola de
     * `PlaybackSync.restoreOnOpen` en pausa, con su orden aleatorio.
     */
    private suspend fun restoreOnOpen() {
        graph.session.restore()
        accountWatch.prime(graph.session.state.value, serverKey())
        if (!hasAccount() || player.playWhenReady) return
        val token = restoreGuard.begin()
        val state = graph.playbackSync.restoreOnOpen(isPlaying = false) ?: return
        val items = try {
            itemsFor(state)
        } catch (e: IOException) {
            Log.w(TAG, "No se puede cargar la cola guardada", e)
            return
        }
        // Mientras se pedía al servidor el usuario puede haber puesto otra cola (o haberse cerrado la sesión).
        if (!restoreGuard.canRestore(token, player.playWhenReady) || !hasAccount()) return
        player.restore(state, items)
    }

    /** Cada 15 s sonando: guarda la cola y apunta lo escuchado. Solo mientras suena. */
    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                delay(SAVE_EVERY_MS)
                if (!player.isPlaying) break
                save()
                if (playOpen) {
                    accumulate()
                    graph.playReporter.progressed(listenedMs)
                }
            }
        }
    }

    /** La foto se hace aquí (hilo del reproductor); el guardado sigue aunque el servicio muera. */
    private fun save() {
        if (!hasAccount()) return
        val state = player.snapshot(device) ?: return
        graph.appScope.launch { graph.playbackSync.save(state) }
    }

    // --- sesión ---

    private fun coverUri(trackId: String): Uri =
        try {
            Uri.parse(graph.api.coverUrl(trackId).toString())
        } catch (e: IOException) {
            Uri.EMPTY
        }

    private suspend fun itemsFor(state: PlaybackState): List<MediaItem> =
        state.toMediaItems(graph.trackSource, ::coverUri)

    /** Completa los `MediaItem` que llegan de un controlador sin URI (p. ej. solo con `mediaId`). */
    private suspend fun resolve(items: List<MediaItem>): MutableList<MediaItem> = items.mapNotNull { item ->
        if (item.localConfiguration != null) return@mapNotNull item
        try {
            val track = item.track()
            if (track != null) {
                track.toMediaItem(graph.trackSource.uriFor(track.id), coverUri(track.id))
            } else {
                item.buildUpon().setUri(graph.trackSource.uriFor(item.mediaId)).build()
            }
        } catch (e: IOException) {
            Log.w(TAG, "No se puede reproducir ${item.mediaId}", e)
            null
        }
    }.toMutableList()

    /** Callback mínimo: solo la raíz. La Tarea 9 añade el árbol (`onGetChildren`, búsqueda…). */
    private inner class LibraryCallback : MediaLibrarySession.Callback {
        /** La propia app puede pedir además «cargar lo que sonaba al abrir». */
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val builder = MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            if (controller.packageName == packageName) {
                builder.setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                        .add(SessionCommand(CMD_RESTORE_ON_OPEN, Bundle.EMPTY))
                        .build(),
                )
            }
            return builder.build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != CMD_RESTORE_ON_OPEN) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            return scope.future {
                restoreOnOpen()
                SessionResult(SessionResult.RESULT_SUCCESS)
            }
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = MediaItem.Builder()
                .setMediaId(ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("OmniPlayer")
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                        .build(),
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = scope.future {
            // Cola nueva desde un controlador: lo pendiente de reanudar o restaurar ya no vale.
            restoreGuard.queueChanged()
            pendingShuffleOrder = null
            resolve(mediaItems)
        }

        /** Play desde los auriculares o el coche sin abrir la app: lo más reciente entre lo local y el servidor. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            graph.session.restore()
            // Por si el vigilante de la cuenta aún no ha visto la sesión recién cargada.
            accountWatch.prime(graph.session.state.value, serverKey())
            val state = graph.playbackSync.resumeState() ?: throw IllegalStateException("No hay nada que reanudar")
            val items = itemsFor(state)
            if (items.isEmpty()) throw IllegalStateException("La cola guardada está vacía")
            player.repeatMode = repeatToPlayer(state.repeat)
            player.shuffleModeEnabled = state.shuffle
            // El orden aleatorio guardado no se puede pasar aquí: se aplica cuando la sesión ponga la cola.
            pendingShuffleOrder = state.order.takeIf { state.shuffle && it.size == items.size }
            MediaSession.MediaItemsWithStartPosition(
                items,
                state.startIndex().coerceIn(0, items.lastIndex),
                state.positionMs,
            )
        }
    }

    companion object {
        const val ROOT_ID = "root"

        /** Orden de la interfaz al abrir la app: cargar lo que sonaba si no suena nada. */
        const val CMD_RESTORE_ON_OPEN = "dev.nimex.omniplayer.RESTORE_ON_OPEN"
        private const val SAVE_EVERY_MS = 15_000L
        private const val TAG = "PlaybackService"
    }
}
