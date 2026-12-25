package dev.nimex.omniplayer

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.media3.datasource.DataSource
import androidx.work.WorkManager
import coil3.ImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dev.nimex.omniplayer.data.OfflineLibrary
import dev.nimex.omniplayer.discover.AttachedPlayerHolder
import dev.nimex.omniplayer.discover.ClipAudio
import dev.nimex.omniplayer.discover.ExoClipAudio
import dev.nimex.omniplayer.discover.ExternalDownloads
import dev.nimex.omniplayer.discover.ExternalPlay
import kotlinx.coroutines.flow.MutableSharedFlow
import dev.nimex.omniplayer.data.RoomOfflineLibrary
import dev.nimex.omniplayer.likes.Likes
import dev.nimex.omniplayer.playlists.Playlists
import dev.nimex.omniplayer.playback.bearerClient
import dev.nimex.omniplayer.playback.launchSyncWhenOnline
import dev.nimex.omniplayer.session.SessionState
import dev.nimex.omniplayer.ui.Messages
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import dev.nimex.omniplayer.devices.DeviceIdentity
import dev.nimex.omniplayer.devices.DeviceLink
import dev.nimex.omniplayer.devices.systemDeviceName
import java.util.concurrent.atomic.AtomicBoolean
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.auto.CoverCache
import java.io.File
import dev.nimex.omniplayer.data.OmniDatabase
import dev.nimex.omniplayer.data.wipe
import dev.nimex.omniplayer.downloads.DownloadSettings
import dev.nimex.omniplayer.ui.search.SearchSettings
import dev.nimex.omniplayer.downloads.Downloader
import dev.nimex.omniplayer.downloads.Downloads
import dev.nimex.omniplayer.downloads.OmniWorkerFactory
import dev.nimex.omniplayer.downloads.WorkAccount
import dev.nimex.omniplayer.playback.AndroidConnectivity
import dev.nimex.omniplayer.playback.Connectivity
import dev.nimex.omniplayer.playback.PlayReporter
import dev.nimex.omniplayer.playback.PlaybackSync
import dev.nimex.omniplayer.playback.TrackSource
import dev.nimex.omniplayer.playback.omniDataSourceFactory
import dev.nimex.omniplayer.session.KeystoreTokenCipher
import dev.nimex.omniplayer.session.SessionRepository
import dev.nimex.omniplayer.session.SessionStore
import dev.nimex.omniplayer.session.TokenCipher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Si el archivo está dañado se vacía (queda sin sesión) en vez de fallar al arrancar. */
private val Context.sessionDataStore by preferencesDataStore(
    name = "session",
    corruptionHandler = SessionStore.corruptionHandler(),
)

/** Identidad de este móvil en el canal de dispositivos: archivo propio, por instalación (no se copia a otro móvil). */
private val Context.deviceDataStore by preferencesDataStore(
    name = "device",
    corruptionHandler = DeviceIdentity.corruptionHandler(),
)

/** Ajustes de descarga: archivo propio, no son datos de la cuenta. */
private val Context.downloadSettingsDataStore by preferencesDataStore(name = "download_settings")

/** Ajustes del buscador: archivo propio. */
private val Context.searchSettingsDataStore by preferencesDataStore(name = "search_settings")

/** Creación manual de dependencias (sin Hilt). */
class AppGraph(context: Context, private val tokenCipher: TokenCipher = KeystoreTokenCipher()) {
    private val appContext = context.applicationContext

    /** Trabajo que debe sobrevivir a pantallas y servicios (guardar la cola, mandar escuchas). */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Base de datos local (descargas, escuchas pendientes y cola). */
    val db: OmniDatabase by lazy { OmniDatabase.create(appContext) }

    /**
     * Limpieza local al cerrar sesión, en orden. Primero se olvida lo que el reproductor tiene en memoria, luego se
     * cancelan las descargas y se borra la carpeta de música entera (no depende de las filas de la base de datos) y
     * por último se borra la base de datos.
     */
    private val logoutCleanups: List<suspend () -> Unit> = listOf(
        { devices.reset() },
        { playReporter.reset() },
        { playbackSync.reset() },
        { likes.reset() },
        { playlists.reset() },
        { externalDownloads.reset() },
        { restoredFor = null },
        { downloads.removeAll() },
        { db.wipe() },
        { clearImageCache() },
        { withContext(Dispatchers.IO) { carCovers.clear() } },
    )

    /** Sesión guardada en disco (con el token cifrado). */
    internal val sessionStore: SessionStore by lazy { SessionStore(appContext.sessionDataStore, tokenCipher) }

    val session: SessionRepository by lazy {
        SessionRepository(
            store = sessionStore,
            apiFactory = { url -> OmniApi(url, httpClient, { session.token() }) },
            onLogout = { logoutCleanups.forEach { it() } },
        )
    }

    /** Cualquier 401 del servidor avisa a la sesión (que lo ignora si no había sesión iniciada). */
    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val response = chain.proceed(chain.request())
                if (response.code == 401) {
                    val sent = chain.request().header("Authorization")?.removePrefix("Bearer ")
                    session.onUnauthorized(sent)
                }
                response
            }
            .build()
    }

    /**
     * ¿Hay una cuenta a la que apuntar escuchas y cola? Caducada, sí (sus datos locales siguen siendo suyos); tras
     * cerrar sesión o mientras se borra lo de una cuenta, no: así nada de la anterior se vuelve a escribir.
     */
    fun hasAccount(): Boolean = session.canWriteLocal()

    /** API del servidor de la sesión actual. */
    val api: OmniApi by lazy { OmniApi({ session.server() }, httpClient, { session.token() }) }

    val connectivity: Connectivity by lazy { AndroidConnectivity(appContext) }

    val trackSource: TrackSource by lazy { TrackSource(db.files(), api, appContext.filesDir) }

    /** Audio y portadas para ExoPlayer: archivos locales o el servidor con el Bearer. */
    val dataSourceFactory: DataSource.Factory by lazy {
        omniDataSourceFactory(appContext, httpClient, { session.server() }, { session.token() }, trackSource)
    }

    val playReporter: PlayReporter by lazy {
        PlayReporter(
            api = api,
            pendingDao = db.pendingPlays(),
            connectivity = connectivity,
            clock = System::currentTimeMillis,
            ids = { UUID.randomUUID().toString() },
            scope = appScope,
            active = ::hasAccount,
        )
    }

    val workManager: WorkManager by lazy { WorkManager.getInstance(appContext) }

    val searchSettings: SearchSettings by lazy { SearchSettings(appContext.searchSettingsDataStore) }
    val downloadSettings: DownloadSettings by lazy { DownloadSettings(appContext.downloadSettingsDataStore) }

    /** Colecciones para escuchar sin conexión y sus archivos en `<filesDir>/music/`. */
    val downloads: Downloads by lazy {
        Downloads(db, api, workManager, downloadSettings, appContext.filesDir, canWrite = ::hasAccount)
    }

    val downloader: Downloader by lazy {
        Downloader(db, api, httpClient, { session.token() }, appContext.filesDir, canWrite = ::hasAccount)
    }

    /** WorkManager crea los trabajos de descarga con estas dependencias (ver `OmniApp`). */
    val workerFactory: OmniWorkerFactory = OmniWorkerFactory({ downloader }, { downloads }, ::workAccount)

    /**
     * Para los trabajos en segundo plano: el sistema puede arrancar el proceso solo para ellos (sin la app ni el
     * servicio), así que primero se carga la sesión guardada.
     */
    suspend fun workAccount(): WorkAccount {
        session.restore()
        if (!hasAccount()) return WorkAccount.NONE
        return when (session.state.value) {
            is SessionState.LoggedIn -> WorkAccount.ACTIVE
            is SessionState.Expired -> WorkAccount.EXPIRED
            SessionState.LoggedOut -> WorkAccount.NONE
        }
    }

    val playbackSync: PlaybackSync by lazy {
        PlaybackSync(api, db.playback(), connectivity, System::currentTimeMillis, active = ::hasAccount)
    }

    /** Id y nombre de este móvil en el canal de dispositivos (no cambian al cerrar sesión). */
    val deviceIdentity: DeviceIdentity by lazy {
        DeviceIdentity(appContext.deviceDataStore) { systemDeviceName(appContext) }
    }

    /** Canal de dispositivos: abierto solo en primer plano o sonando, con red y sesión. */
    val devices: DeviceLink by lazy {
        DeviceLink(
            http = httpClient,
            baseUrl = { session.server() },
            token = { session.token() },
            identity = deviceIdentity,
            connectivity = connectivity,
            loggedIn = session.state.map { it is SessionState.LoggedIn }.stateIn(appScope, SharingStarted.Eagerly, false),
            scope = appScope,
        )
    }

    /** Lo descargado, para las pantallas. */
    val offline: OfflineLibrary by lazy { RoomOfflineLibrary(db) }

    /** «Me gusta», con su cola para cuando no hay red (`pending_likes`). */
    val likes: Likes by lazy {
        Likes(
            api = api,
            dao = db.pendingLikes(),
            connectivity = connectivity,
            active = ::hasAccount,
            offlineLiked = { db.collections().trackIds(Downloads.LIKES).toSet() },
            // Un ♥ dado en la app también se descarga si «Tus me gusta» está descargada.
            onSent = { appScope.launch { downloads.refreshIfMarked(Downloads.LIKES) } },
        )
    }

    /** Avisos cortos para el usuario. */
    val messages = Messages()

    /** Avisa cuando la biblioteca cambia (p. ej. al acabar una descarga de fuera): Inicio y el buscador se vuelven a pedir. */
    val libraryChanged: MutableSharedFlow<Unit> = MutableSharedFlow(extraBufferCapacity = 1)

    /** Audio de los fragmentos de 30 s: un ExoPlayer aparte, con el Bearer solo hacia nuestro servidor. Dura lo que la app. */
    val previewAudio: ClipAudio by lazy {
        ExoClipAudio(appContext, bearerClient(httpClient, { session.server() }, { session.token() }))
    }

    /** La actividad abierta (mandos, «poner a sonar» y fragmentos), para las piezas de toda la app. */
    val attachedPlayer = AttachedPlayerHolder()

    /** Descargas de fuera (administradores): siguen aunque se cambie de pantalla o se gire el móvil. */
    val externalDownloads: ExternalDownloads by lazy {
        ExternalDownloads(api, { attachedPlayer.current }, messages, appScope, { libraryChanged.tryEmit(Unit) })
    }

    /** El ▶ de una canción de fuera. */
    val externalPlay: ExternalPlay by lazy {
        ExternalPlay(
            downloads = externalDownloads,
            api = api,
            attached = { attachedPlayer.current },
            isAdmin = { (session.state.value as? SessionState.LoggedIn)?.user?.role == "admin" },
            messages = messages,
            scope = appScope,
        )
    }

    /** Mis listas y sus acciones (crear, añadir, quitar, ordenar, renombrar, borrar). */
    val playlists: Playlists by lazy { Playlists(api, downloads, messages) }

    /** Portadas con Coil: el mismo cliente HTTP, con el Bearer solo hacia nuestro servidor. */
    val imageLoader: ImageLoader by lazy {
        val client = bearerClient(httpClient, { session.server() }, { session.token() })
        ImageLoader.Builder(appContext)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { client })) }
            .crossfade(true)
            .build()
    }

    /** Portadas para las listas de Android Auto (`CoverProvider`), con el Bearer solo hacia nuestro servidor. */
    val carCovers: CoverCache by lazy {
        CoverCache(
            dir = File(appContext.cacheDir, "car-covers"),
            client = bearerClient(httpClient, { session.server() }, { session.token() }),
            coverUrl = { api.coverUrl(it) },
            canRead = ::hasAccount,
        )
    }

    /** Al cerrar sesión no quedan en el móvil las portadas de la cuenta. */
    private suspend fun clearImageCache() = withContext(Dispatchers.IO) {
        imageLoader.memoryCache?.clear()
        imageLoader.diskCache?.clear()
    }

    /** Cuenta (id) para la que ya se cargó la cola al abrir la app en este proceso. */
    @Volatile var restoredFor: String? = null

    private val appSyncStarted = AtomicBoolean(false)

    /** Una vez por proceso: al tener red y sesión, manda los «me gusta» pendientes y vuelve a leerlos. */
    fun startAppSync() {
        if (!appSyncStarted.compareAndSet(false, true)) return
        devices.start()
        appScope.launchSyncWhenOnline(
            ready = session.ready,
            online = connectivity.online,
            loggedIn = session.state.map { it is SessionState.LoggedIn },
        ) {
            likes.flush()
            likes.refresh()
        }
    }
}
