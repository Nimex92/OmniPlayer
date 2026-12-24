package dev.nimex.omniplayer

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.data.OmniDatabase
import dev.nimex.omniplayer.data.wipe
import dev.nimex.omniplayer.session.KeystoreTokenCipher
import dev.nimex.omniplayer.session.SessionRepository
import dev.nimex.omniplayer.session.SessionStore
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

private val Context.sessionDataStore by preferencesDataStore(name = "session")

/** Creación manual de dependencias (sin Hilt). */
class AppGraph(context: Context) {
    private val appContext = context.applicationContext

    /** Base de datos local (descargas, escuchas pendientes y cola). */
    val db: OmniDatabase by lazy { OmniDatabase.create(appContext) }

    /**
     * Limpieza local al cerrar sesión, en orden. Las siguientes tareas añaden aquí
     * los archivos descargados (Tarea 7).
     */
    private val logoutCleanups: List<suspend () -> Unit> = listOf({ db.wipe() })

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
}
