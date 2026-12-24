package dev.nimex.omniplayer

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.media3.datasource.DataSource
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.data.OmniDatabase
import dev.nimex.omniplayer.data.wipe
import dev.nimex.omniplayer.playback.AndroidConnectivity
import dev.nimex.omniplayer.playback.Connectivity
import dev.nimex.omniplayer.playback.PlayReporter
import dev.nimex.omniplayer.playback.PlaybackSync
import dev.nimex.omniplayer.playback.TrackSource
import dev.nimex.omniplayer.playback.omniDataSourceFactory
import dev.nimex.omniplayer.session.KeystoreTokenCipher
import dev.nimex.omniplayer.session.SessionRepository
import dev.nimex.omniplayer.session.SessionState
import dev.nimex.omniplayer.session.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.UUID
import java.util.concurrent.TimeUnit

private val Context.sessionDataStore by preferencesDataStore(name = "session")

/** Creación manual de dependencias (sin Hilt). */
class AppGraph(context: Context) {
    private val appContext = context.applicationContext

    /** Trabajo que debe sobrevivir a pantallas y servicios (guardar la cola, mandar escuchas). */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Base de datos local (descargas, escuchas pendientes y cola). */
    val db: OmniDatabase by lazy { OmniDatabase.create(appContext) }

    /**
     * Limpieza local al cerrar sesión, en orden. Primero se olvida lo que el reproductor tiene en memoria y luego
     * se borra la base de datos. Las siguientes tareas añaden aquí los archivos descargados (Tarea 7).
     */
    private val logoutCleanups: List<suspend () -> Unit> = listOf(
        { playReporter.reset() },
        { playbackSync.reset() },
        { db.wipe() },
    )

    val session: SessionRepository by lazy {
        SessionRepository(
            store = SessionStore(appContext.sessionDataStore, KeystoreTokenCipher()),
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
     * cerrar sesión, no: así nada de la cuenta anterior se vuelve a escribir después del borrado.
     */
    private fun hasAccount(): Boolean = session.state.value !is SessionState.LoggedOut

    /** API del servidor de la sesión actual. */
    val api: OmniApi by lazy { OmniApi({ session.server() }, httpClient, { session.token() }) }

    val connectivity: Connectivity by lazy { AndroidConnectivity(appContext) }

    val trackSource: TrackSource by lazy { TrackSource(db.files(), api, appContext.filesDir) }

    /** Audio y portadas para ExoPlayer: archivos locales o el servidor con el Bearer. */
    val dataSourceFactory: DataSource.Factory by lazy {
        omniDataSourceFactory(appContext, httpClient, { session.server() }, { session.token() })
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

    val playbackSync: PlaybackSync by lazy {
        PlaybackSync(api, db.playback(), connectivity, System::currentTimeMillis, active = ::hasAccount)
    }
}
