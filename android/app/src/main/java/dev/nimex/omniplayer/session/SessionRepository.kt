package dev.nimex.omniplayer.session

import dev.nimex.omniplayer.BuildConfig
import dev.nimex.omniplayer.api.ApiException
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.api.User
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException

sealed interface SessionState {
    data object LoggedOut : SessionState
    data class Expired(val email: String) : SessionState
    data class LoggedIn(val user: User) : SessionState
}

/** Error de inicio de sesión con el mensaje ya listo para mostrar. */
class LoginException(message: String) : Exception(message)

class SessionRepository(
    private val store: SessionStore,
    private val apiFactory: (HttpUrl) -> OmniApi,
    /** Limpieza local al cerrar sesión (descargas, cola, escuchas pendientes…). */
    private val onLogout: suspend () -> Unit,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val allowInsecureLocal: Boolean = BuildConfig.DEBUG,
) {
    private val _state = MutableStateFlow<SessionState>(SessionState.LoggedOut)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _ready = MutableStateFlow(false)
    /** Pasa a true cuando se ha leído la sesión guardada. */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    @Volatile private var token: String? = null
    @Volatile private var serverUrl: String? = null

    /** Último servidor y correo conocidos, para rellenar el formulario. */
    @Volatile var lastServer: String? = null; private set
    @Volatile var lastEmail: String? = null; private set

    fun token(): String? = token

    /** Se está borrando lo de una cuenta (cerrar sesión o cambiar de cuenta): nadie debe escribir datos locales. */
    @Volatile private var wiping = false

    /**
     * ¿Se pueden escribir datos locales de la cuenta actual (cola, escuchas)? No tras cerrar sesión ni mientras se
     * borra lo de una cuenta. Con la sesión caducada, sí: los datos siguen siendo suyos.
     */
    fun canWriteLocal(): Boolean = !wiping && _state.value !is SessionState.LoggedOut

    /** Servidor de la sesión (se conserva aunque caduque). */
    fun server(): HttpUrl? = serverUrl?.toHttpUrlOrNull()

    /** Carga la sesión guardada al arrancar la app. */
    suspend fun restore() {
        if (_ready.value) return
        val s = store.load()
        if (s != null && s.wipePending) {
            // Un cierre de sesión dejó el borrado a medias: se reintenta y la sesión no se restaura.
            try {
                wipeLocal()
            } finally {
                wiping = false
            }
            lastServer = s.serverUrl
        } else if (s != null) {
            serverUrl = s.serverUrl
            lastServer = s.serverUrl
            lastEmail = s.email
            if (s.token != null && s.user != null) {
                token = s.token
                _state.value = SessionState.LoggedIn(s.user)
            } else if (s.email != null) {
                _state.value = SessionState.Expired(s.email)
            }
        }
        _ready.value = true
    }

    suspend fun login(server: String, email: String, password: String): Result<User> {
        val base = parseServer(server)
            ?: return Result.failure(LoginException("El servidor tiene que empezar por https://."))
        val cleanEmail = email.trim()
        val session = try {
            apiFactory(base).login(cleanEmail, password)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            return Result.failure(
                LoginException(
                    when (e.status) {
                        401 -> "Correo o contraseña incorrectos."
                        429 -> "Demasiados intentos. Espera un poco."
                        else -> "El servidor no ha podido iniciar la sesión."
                    },
                ),
            )
        } catch (e: IOException) {
            return Result.failure(LoginException("No se puede conectar con el servidor."))
        }
        val url = base.toString()
        return try {
            // Otra cuenta (o servidor) distinta de la que dejó datos locales: se borra lo de la anterior.
            val previous = store.load()
            val switched = previous?.userId != null &&
                (previous.userId != session.user.id || previous.serverUrl != url)
            if ((previous?.wipePending == true || switched) && !wipeLocal()) {
                // No se puede dejar limpio lo de la cuenta anterior: no se guarda la nueva encima.
                return Result.failure(LoginException(STORAGE_ERROR))
            }
            store.save(url, session.token, session.user)
            token = session.token
            serverUrl = url
            lastServer = url
            lastEmail = session.user.email
            _state.value = SessionState.LoggedIn(session.user)
            Result.success(session.user)
        } catch (e: CancellationException) {
            throw e
        } catch (e: GeneralSecurityException) {
            Result.failure(LoginException(STORAGE_ERROR))
        } catch (e: ProviderException) {
            Result.failure(LoginException(STORAGE_ERROR))
        } catch (e: IOException) {
            Result.failure(LoginException(STORAGE_ERROR))
        } finally {
            // Ya con la nueva cuenta en el estado (o sin cambiar nada si falló).
            wiping = false
        }
    }

    /**
     * Borra los datos locales de la cuenta anterior y devuelve si lo consiguió. Se marca
     * `wipePending` en disco antes de empezar y solo se quita cuando `onLogout` termina bien; si
     * falla (o la app muere a medias) la marca y el id de la cuenta se conservan, y `restore()` y
     * `login()` lo reintentan antes de dejar entrar a otra cuenta. La sesión queda cerrada en
     * cualquier caso; el error se anota en el log y no se propaga a la interfaz.
     */
    private suspend fun wipeLocal(): Boolean {
        // Quien llama lo vuelve a poner a false cuando el estado ya refleja la cuenta nueva (o ninguna).
        wiping = true
        store.markWipePending()
        return try {
            onLogout()
            store.clear()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SessionRepository", "Falló la limpieza al cerrar sesión", e)
            store.clear(keepWipePending = true)
            false
        }
    }

    suspend fun logout() {
        val url = serverUrl?.toHttpUrlOrNull()
        if (token != null && url != null) {
            try {
                apiFactory(url).logout()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Sin red o sesión ya caducada: igualmente se cierra en local.
            }
        }
        token = null
        try {
            wipeLocal()
        } finally {
            lastEmail = null
            _state.value = SessionState.LoggedOut
            wiping = false
        }
    }

    /** El servidor ha dicho 401 con una sesión iniciada: pasa a Expired sin borrar datos locales. */
    fun onUnauthorized() {
        val current = _state.value as? SessionState.LoggedIn ?: return
        token = null
        _state.value = SessionState.Expired(current.user.email)
        scope.launch { store.clearToken() }
    }

    /** 401 de una petición hecha con [sentToken]: solo caduca la sesión si ese token sigue siendo el actual. */
    fun onUnauthorized(sentToken: String?) {
        if (sentToken != token) return
        onUnauthorized()
    }

    private fun parseServer(raw: String): HttpUrl? {
        val url = raw.trim().toHttpUrlOrNull() ?: return null
        return when {
            url.isHttps -> url
            allowInsecureLocal && url.host in LOCAL_HOSTS -> url
            else -> null
        }
    }

    private companion object {
        const val STORAGE_ERROR = "No se ha podido guardar la sesión en el móvil."
        val LOCAL_HOSTS = setOf("127.0.0.1", "localhost", "10.0.2.2")
    }
}
