package dev.nimex.omniplayer.session

import dev.nimex.omniplayer.BuildConfig
import dev.nimex.omniplayer.api.ApiException
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.api.User
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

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

    /** Carga la sesión guardada al arrancar la app. */
    suspend fun restore() {
        val s = store.load()
        if (s != null) {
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
        return try {
            val session = apiFactory(base).login(cleanEmail, password)
            val url = base.toString()
            store.save(url, session.token, session.user)
            token = session.token
            serverUrl = url
            lastServer = url
            lastEmail = session.user.email
            _state.value = SessionState.LoggedIn(session.user)
            Result.success(session.user)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            Result.failure(
                LoginException(
                    when (e.status) {
                        401 -> "Correo o contraseña incorrectos."
                        429 -> "Demasiados intentos. Espera un poco."
                        else -> "El servidor no ha podido iniciar la sesión."
                    },
                ),
            )
        } catch (e: IOException) {
            Result.failure(LoginException("No se puede conectar con el servidor."))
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
        store.clear()
        onLogout()
        _state.value = SessionState.LoggedOut
    }

    /** El servidor ha dicho 401 con una sesión iniciada: pasa a Expired sin borrar datos locales. */
    fun onUnauthorized() {
        val current = _state.value as? SessionState.LoggedIn ?: return
        token = null
        _state.value = SessionState.Expired(current.user.email)
        scope.launch { store.clearToken() }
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
        val LOCAL_HOSTS = setOf("127.0.0.1", "localhost", "10.0.2.2")
    }
}
