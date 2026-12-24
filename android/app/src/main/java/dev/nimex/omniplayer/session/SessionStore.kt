package dev.nimex.omniplayer.session

import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.nimex.omniplayer.api.User
import kotlinx.coroutines.flow.first

/** Lo que queda guardado de una sesión iniciada. Nunca incluye la contraseña. */
data class StoredSession(val serverUrl: String, val token: String?, val user: User?, val email: String?, val userId: String? = null)

class SessionStore(private val dataStore: DataStore<Preferences>, private val cipher: TokenCipher) {
    private companion object {
        val SERVER = stringPreferencesKey("serverUrl")
        val EMAIL = stringPreferencesKey("userEmail")
        val NAME = stringPreferencesKey("userName")
        val ID = stringPreferencesKey("userId")
        val ROLE = stringPreferencesKey("role")
        val TOKEN = stringPreferencesKey("token") // cifrado, en Base64
    }

    suspend fun load(): StoredSession? {
        val p = dataStore.data.first()
        val server = p[SERVER] ?: return null
        val token = p[TOKEN]?.let {
            try {
                cipher.decrypt(Base64.decode(it, Base64.NO_WRAP))
            } catch (_: Exception) {
                null // clave perdida o dato corrupto: se trata como sin sesión
            }
        }
        val user = if (token != null && p[EMAIL] != null && p[ID] != null) {
            User(p[ID]!!, p[EMAIL]!!, p[NAME] ?: "", p[ROLE] ?: "user")
        } else null
        return StoredSession(server, token, user, p[EMAIL], p[ID])
    }

    suspend fun save(serverUrl: String, token: String, user: User) {
        val enc = Base64.encodeToString(cipher.encrypt(token), Base64.NO_WRAP)
        dataStore.edit {
            it[SERVER] = serverUrl
            it[EMAIL] = user.email
            it[NAME] = user.name
            it[ID] = user.id
            it[ROLE] = user.role
            it[TOKEN] = enc
        }
    }

    /** Quita solo el token (sesión caducada); conserva servidor y correo para volver a entrar. */
    suspend fun clearToken() {
        dataStore.edit { it.remove(TOKEN) }
    }

    /** Cierre de sesión: queda solo la URL del servidor. */
    suspend fun clear() {
        dataStore.edit { p ->
            val server = p[SERVER]
            p.clear()
            if (server != null) p[SERVER] = server
        }
    }
}
