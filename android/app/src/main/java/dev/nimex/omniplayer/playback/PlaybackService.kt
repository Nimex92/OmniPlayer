package dev.nimex.omniplayer.playback

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import android.os.Bundle
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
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
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import dev.nimex.omniplayer.AppGraph
import dev.nimex.omniplayer.OmniApp
import dev.nimex.omniplayer.api.PlaybackState
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.auto.AutoSearch
import dev.nimex.omniplayer.auto.BrowseException
import dev.nimex.omniplayer.auto.BrowseTree
import dev.nimex.omniplayer.auto.CoverProvider
import dev.nimex.omniplayer.auto.canBrowseLibrary
import dev.nimex.omniplayer.auto.isCarPackage
import dev.nimex.omniplayer.auto.playClient
import dev.nimex.omniplayer.devices.LinkStatus
import dev.nimex.omniplayer.devices.PROGRESS_EVERY_MS
import dev.nimex.omniplayer.devices.RemoteExecutor
import dev.nimex.omniplayer.devices.RemotePlayer
import dev.nimex.omniplayer.devices.toDeviceState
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
 * aquí solo se conectan con ExoPlayer. El árbol que se navega desde Android Auto está en [BrowseTree] y su búsqueda
 * en [AutoSearch].
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    /** ¿La cola la ha puesto el coche (Android Auto)? Sus escuchas se registran como "android-auto". */
    private var queueFromCar = false

    /** Cliente con el que se registran las escuchas. */
    private fun clientName(): String = playClient(queueFromCar)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var graph: AppGraph
    private lateinit var player: ExoPlayer
    private var session: MediaLibrarySession? = null
    private var ticker: Job? = null
    private var progressTicker: Job? = null
    private var publishJob: Job? = null

    /** La cola ha cambiado (no solo su duración): se publica al momento. */
    private var queueEdited = false

    /** Último valor de [sounding] visto en `onEvents`. */
    private var wasSounding = false
    private val accountWatch = AccountWatch()
    private val bitmapExecutor = Executors.newSingleThreadExecutor()

    /** Con el servidor solo con la sesión iniciada; caducada, el coche ve lo descargado (como sin red). */
    private val canUseServer = { graph.session.state.value is SessionState.LoggedIn }
    private val browseTree by lazy { BrowseTree(graph.api, graph.db, graph.connectivity, canUseServer) }
    private val autoSearch by lazy { AutoSearch(graph.api, graph.db, graph.connectivity, canUseServer) }

    /** Últimos resultados de búsqueda del coche (`onSearch` y luego `onGetSearchResult`). */
    private var lastSearch: Pair<String, List<MediaItem>>? = null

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

    /** Órdenes, traspasos y fin del que sonaba, que llegan de otros dispositivos por el canal. */
    private val remote by lazy { RemoteExecutor(RemoteTarget(), scope) }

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

        // Las órdenes de otros dispositivos van al ExoPlayer: así las ven la notificación, la pantalla de bloqueo y
        // Android Auto. Sin red el canal está cerrado y nada de esto se usa.
        graph.devices.executor = remote
        graph.devices.start()

        // El servicio puede arrancar sin la app (play desde los auriculares): se carga la sesión guardada.
        scope.launch { graph.session.restore() }
        scope.launch {
            graph.session.ready.first { it }
            graph.session.state.collect { state ->
                // Sin sesión u otra cuenta: fuera la cola de la anterior.
                val changed = accountWatch.onState(state, serverKey())
                if (changed) {
                    // Ni lo enseñado en el coche ni su búsqueda son ya de esta cuenta.
                    browseTree.forget()
                    lastSearch = null
                }
                if (changed && player.mediaItemCount > 0) {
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
        progressTicker?.cancel()
        publishJob?.cancel()
        if (graph.devices.executor === remote) graph.devices.executor = null
        graph.devices.setPlaying(false)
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
                // Lo que se trajo de otro dispositivo ya suena aquí: vuelve a guardarse como siempre.
                remote.onPlaying()
                if (playOpen) playingSince = now() else openPlay()
                startTicker()
                startProgress()
            } else {
                accumulate()
                if (playOpen) graph.playReporter.progressed(listenedMs)
                ticker?.cancel()
                ticker = null
                progressTicker?.cancel()
                progressTicker = null
                save()
            }
        }

        /**
         * Publicar en el canal: cola, canción, sonar/pausa, aleatorio y repetición al momento (un traspaso justo
         * después tiene que partir de ello); un salto o el volumen, poco después.
         */
        override fun onEvents(player: Player, events: Player.Events) {
            val nowSounding = sounding()
            val soundingChanged = nowSounding != wasSounding
            wasSounding = nowSounding
            if (soundingChanged) graph.devices.setPlaying(nowSounding)
            val edited = queueEdited
            queueEdited = false
            when {
                edited || soundingChanged || events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                ) -> publishNow()
                events.containsAny(Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_VOLUME_CHANGED) -> publishSoon()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED && playOpen) closePlay(completed = true)
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason != Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) return
            restoreGuard.queueChanged()
            queueEdited = true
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
        // Una cola traída por otro dispositivo (`takeover`/`ended`) no pisa lo guardado hasta que suene aquí.
        if (!hasAccount() || !remote.maySave()) return
        val state = player.snapshot(device) ?: return
        graph.appScope.launch { graph.playbackSync.save(state) }
    }

    // --- otros dispositivos ---

    /**
     * Suena o va a sonar (también mientras carga la canción siguiente): el canal sigue abierto en segundo plano y lo
     * que se publica dice `playing: true`, para que un salto no cierre la conexión ni enseñe «Reproducir» un momento.
     */
    private fun sounding() = player.playWhenReady &&
        player.playbackState != Player.STATE_IDLE &&
        player.playbackState != Player.STATE_ENDED

    /**
     * Lo que suena, al canal. Con la conexión abierta o sonando (sin conexión se guarda para mandarlo al conectar:
     * así un play desde el coche o los auriculares hace activo a este móvil y el servidor calla al otro).
     */
    private fun publishNow() {
        publishJob?.cancel()
        publishJob = null
        if (!hasAccount()) return
        val playing = sounding()
        if (!playing && graph.devices.state.value.status != LinkStatus.OPEN) return
        val state = player.snapshot(device)?.toDeviceState(playing, player.volume) ?: return
        graph.devices.publish(state)
    }

    private fun publishSoon() {
        publishJob?.cancel()
        publishJob = scope.launch {
            delay(PUBLISH_DELAY_MS)
            publishNow()
        }
    }

    /** `progress` cada [PROGRESS_EVERY_MS] mientras suena (el canal solo lo manda si este es el activo). */
    private fun startProgress() {
        if (progressTicker?.isActive == true) return
        progressTicker = scope.launch {
            while (isActive) {
                delay(PROGRESS_EVERY_MS)
                if (!player.isPlaying) break
                if (hasAccount()) graph.devices.progress(player.currentPosition.coerceAtLeast(0), true)
            }
        }
    }

    /** El `ExoPlayer` para las órdenes de otros dispositivos. */
    private inner class RemoteTarget : RemotePlayer<List<MediaItem>> {
        override val playWhenReady get() = player.playWhenReady

        override fun play() {
            Util.handlePlayButtonAction(player)
        }

        override fun pause() {
            player.pause()
        }

        override fun next() {
            player.seekToNextMediaItem()
        }

        override fun previous() {
            player.seekToPrevious()
        }

        override fun seekTo(ms: Long) {
            player.seekTo(ms)
        }

        /** Igual que una cola puesta desde la app (`onSetMediaItems`): las canciones se resuelven aquí. */
        override suspend fun fetchTracks(tracks: List<Track>, index: Int): Pair<List<MediaItem>, Int>? {
            restoreGuard.queueChanged()
            pendingShuffleOrder = null
            if (!hasAccount()) return null
            val startId = tracks.getOrNull(index)?.id
            val items = resolve(tracks.map { it.toRequestItem() })
            if (items.isEmpty() || !hasAccount()) return null
            return items to items.indexOfFirst { it.mediaId == startId }.coerceAtLeast(0)
        }

        override fun playQueue(queue: List<MediaItem>, index: Int, shuffle: Boolean) {
            pendingShuffleOrder = null
            queueFromCar = false
            player.shuffleModeEnabled = shuffle
            player.setMediaItems(queue, index, 0)
            player.prepare()
            player.play()
        }

        override fun setShuffle(on: Boolean) {
            player.shuffleModeEnabled = on
        }

        override fun setRepeat(mode: String) {
            player.repeatMode = repeatToPlayer(mode)
        }

        override fun setVolume(value: Float) {
            player.volume = value
        }

        override suspend fun fetch(playback: PlaybackState): List<MediaItem>? {
            if (!hasAccount()) return null
            val items = try {
                itemsFor(playback)
            } catch (e: IOException) {
                Log.w(TAG, "No se puede cargar la cola de otro dispositivo", e)
                return null
            }
            return items.takeIf { it.isNotEmpty() && hasAccount() }
        }

        override fun restore(playback: PlaybackState, queue: List<MediaItem>) {
            pendingShuffleOrder = null
            queueFromCar = false
            player.restore(playback, queue)
        }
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

    // --- Android Auto ---

    private fun isCar(session: MediaSession, controller: MediaSession.ControllerInfo) =
        isCarPackage(controller.packageName) ||
            session.isAutomotiveController(controller) ||
            session.isAutoCompanionController(controller)

    /** ¿Hay cuenta? Sin ella el coche no ve nada (nunca lo de otra cuenta). */
    private suspend fun carHasAccount(): Boolean {
        graph.session.restore()
        return graph.hasAccount()
    }

    private fun <V : Any> carError(e: BrowseException): LibraryResult<V> =
        LibraryResult.ofError<V>(SessionError(e.code, e.message ?: "No se ha podido cargar."))

    private fun <V : Any> noAccount(): LibraryResult<V> = LibraryResult.ofError<V>(
        SessionError(SessionError.ERROR_SESSION_AUTHENTICATION_EXPIRED, NO_ACCOUNT_MESSAGE),
    )

    /**
     * Cola de un elemento del coche: una canción de una carpeta (la carpeta entera desde ella), una carpeta o un
     * álbum de la búsqueda (entero) o una búsqueda por voz. Null si es un elemento de la propia app (con la
     * canción dentro o solo con su id), que se resuelve como siempre.
     */
    private suspend fun carQueue(item: MediaItem): Pair<List<MediaItem>, Int>? {
        val query = item.requestMetadata.searchQuery
        val queue = when {
            query != null && item.mediaId.isEmpty() ->
                autoSearch.queueForVoice(query)
                    ?: throw BrowseException("No he encontrado nada para «$query».", SessionError.ERROR_BAD_VALUE)
            // Primero los ids del árbol (aunque un MediaBrowser mande el elemento entero): la carpeta desde la canción.
            item.localConfiguration != null -> return null
            else -> browseTree.queueFor(item.mediaId) ?: return null
        }
        val tracks = queue.tracks.map { it.toRequestItem() }
        return resolve(tracks) to queue.startIndex
    }

    /** Lo que pide un controlador, con los elementos del coche ya convertidos en canciones. */
    private suspend fun expand(items: List<MediaItem>): MutableList<MediaItem> {
        val out = mutableListOf<MediaItem>()
        for (item in items) {
            val car = carQueue(item)
            when {
                car == null -> out += resolve(listOf(item))
                // Añadir una canción de una carpeta a la cola: solo esa canción.
                item.mediaId.contains('#') -> car.first.getOrNull(car.second)?.let { out += it }
                else -> out += car.first
            }
        }
        return out
    }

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

        /** La raíz siempre se da (sin cuenta, el coche ve el aviso al abrirla). */
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            LibraryResult.ofItem(browseTree.root(), params)
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            if (!carHasAccount()) return@future noAccount()
            // Sin acceso a la biblioteca: la raíz existe (para conectarse) pero está vacía.
            if (!canBrowse(session, browser)) return@future LibraryResult.ofItemList(emptyList(), params)
            try {
                val items = browseTree.children(parentId, page, pageSize)
                grantCovers(session, browser)
                LibraryResult.ofItemList(items, params)
            } catch (e: BrowseException) {
                carError(e)
            }
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = scope.future {
            if (!carHasAccount()) return@future noAccount()
            if (!canBrowse(session, browser)) {
                return@future LibraryResult.ofError(SessionError(SessionError.ERROR_PERMISSION_DENIED, NO_LIBRARY))
            }
            try {
                val results = autoSearch.search(query)
                lastSearch = query to results
                session.notifySearchResultChanged(browser, query, results.size, params)
                LibraryResult.ofVoid()
            } catch (e: BrowseException) {
                carError(e)
            }
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            if (!carHasAccount()) return@future noAccount()
            if (!canBrowse(session, browser)) return@future LibraryResult.ofItemList(emptyList(), params)
            try {
                val results = lastSearch?.takeIf { it.first == query }?.second ?: autoSearch.search(query)
                val size = pageSize.coerceIn(1, BrowseTree.MAX_ITEMS)
                val start = page.toLong().coerceAtLeast(0) * size
                val slice = if (start >= results.size) emptyList() else results.drop(start.toInt()).take(size)
                grantCovers(session, browser)
                LibraryResult.ofItemList(slice, params)
            } catch (e: BrowseException) {
                carError(e)
            }
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = scope.future {
            // Cola nueva desde un controlador: lo pendiente de reanudar o restaurar ya no vale.
            restoreGuard.queueChanged()
            remote.queueChanged()
            pendingShuffleOrder = null
            try {
                queueItems(mediaSession, controller, mediaItems)
            } catch (e: BrowseException) {
                mediaSession.sendError(controller, SessionError(e.code, e.message ?: "No se ha podido cargar."))
                throw e
            }
        }

        /**
         * Poner una cola nueva. Del coche llega un solo elemento (una canción de una carpeta, una carpeta, un álbum de
         * la búsqueda o una búsqueda por voz): se pone la colección entera empezando por lo elegido. De la app, las
         * canciones tal cual con su índice.
         */
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            restoreGuard.queueChanged()
            remote.queueChanged()
            pendingShuffleOrder = null
            queueFromCar = isCar(mediaSession, controller)
            val account = carHasAccount()
            val library = canBrowse(mediaSession, controller)
            try {
                val car = if (account && library && mediaItems.size == 1) carQueue(mediaItems[0]) else null
                if (car != null) {
                    if (car.first.isEmpty()) throw BrowseException("No se puede reproducir.", SessionError.ERROR_IO)
                    return@future MediaSession.MediaItemsWithStartPosition(
                        car.first,
                        car.second.coerceIn(0, car.first.lastIndex),
                        C.TIME_UNSET,
                    )
                }
                val items = queueItems(mediaSession, controller, mediaItems)
                val index = if (startIndex == C.INDEX_UNSET) 0 else startIndex.coerceIn(0, maxOf(items.lastIndex, 0))
                val position = if (startIndex == C.INDEX_UNSET) C.TIME_UNSET else startPositionMs
                MediaSession.MediaItemsWithStartPosition(items, index, position)
            } catch (e: BrowseException) {
                mediaSession.sendError(controller, SessionError(e.code, e.message ?: "No se ha podido cargar."))
                throw e
            }
        }

        /** Play desde los auriculares o el coche sin abrir la app: lo más reciente entre lo local y el servidor. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            queueFromCar = isCar(mediaSession, controller)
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

    /**
     * Sin cuenta solo valen las canciones que manda la propia app (con la canción dentro). Lo del coche (ids del árbol,
     * búsqueda por voz) es un error con el aviso de iniciar sesión, nunca datos de otra cuenta.
     */
    private fun withoutAccount(items: List<MediaItem>): List<MediaItem> {
        val ok = items.filter {
            it.requestMetadata.searchQuery == null && (it.localConfiguration != null || it.track() != null)
        }
        if (ok.size != items.size) {
            throw BrowseException(NO_ACCOUNT_MESSAGE, SessionError.ERROR_SESSION_AUTHENTICATION_EXPIRED)
        }
        return ok
    }

    /**
     * Lo que pide un controlador para la cola. Sin cuenta, solo canciones de la app. Un controlador sin acceso a la
     * biblioteca ([canBrowse]) no puede usar ids del árbol ni la búsqueda por voz: sus elementos se resuelven como
     * siempre (id de canción).
     */
    private suspend fun queueItems(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        items: List<MediaItem>,
    ): MutableList<MediaItem> = when {
        !carHasAccount() -> resolve(withoutAccount(items))
        !canBrowse(session, controller) -> resolve(items.filter { it.requestMetadata.searchQuery == null })
        else -> expand(items)
    }

    /**
     * ¿Puede [controller] ver la biblioteca (navegar y buscar)? Solo la propia app, el coche y el sistema; el resto
     * (otras apps, mandos Bluetooth) solo tiene los controles de reproducción.
     */
    private fun canBrowse(session: MediaSession, controller: MediaSession.ControllerInfo): Boolean =
        canBrowseLibrary(
            packageName = controller.packageName,
            ownPackage = packageName,
            carController = isCar(session, controller),
            systemController = session.isMediaNotificationController(controller) ||
                controller.uid == Process.SYSTEM_UID,
            mediaContentControl = packageManager.checkPermission(
                Manifest.permission.MEDIA_CONTENT_CONTROL,
                controller.packageName,
            ) == PackageManager.PERMISSION_GRANTED,
        )

    /** Android Auto carga las portadas de las listas en su proceso: se le deja leer las de `CoverProvider`. */
    private fun grantCovers(session: MediaSession, controller: MediaSession.ControllerInfo) {
        if (!isCar(session, controller) || controller.packageName == packageName) return
        try {
            grantUriPermission(
                controller.packageName,
                CoverProvider.ROOT_URI,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "No se puede dar acceso a las portadas a ${controller.packageName}", e)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "No se puede dar acceso a las portadas a ${controller.packageName}", e)
        }
    }

    companion object {
        const val ROOT_ID = BrowseTree.ROOT
        const val NO_ACCOUNT_MESSAGE = "Abre OmniPlayer en el móvil para iniciar sesión"
        private const val NO_LIBRARY = "Esta app no tiene acceso a la biblioteca de OmniPlayer."

        /** Orden de la interfaz al abrir la app: cargar lo que sonaba si no suena nada. */
        const val CMD_RESTORE_ON_OPEN = "dev.nimex.omniplayer.RESTORE_ON_OPEN"
        private const val SAVE_EVERY_MS = 15_000L

        /** Salto o volumen: se publican cuando se calman (cola, canción y sonar/pausa, al momento). */
        private const val PUBLISH_DELAY_MS = 300L
        private const val TAG = "PlaybackService"
    }
}
