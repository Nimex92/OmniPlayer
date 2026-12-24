package dev.nimex.omniplayer.session

import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.nimex.omniplayer.api.User
import kotlinx.coroutines.flow.first

/** Lo que queda guardado de una sesión iniciada. Nunca incluye la contraseña. */
data class StoredSession(val serverUrl: String, val token: String?, val user: User?, val email: String?, val userId: String? = null, val wipePending: Boolean = false)

class SessionStore(private val dataStore: DataStore<Preferences>, private val cipher: TokenCipher) {
    companion object {
        /** Si el archivo de la sesión está dañado se empieza de cero (sin sesión) en vez de dejar la app en blanco. */
        fun corruptionHandler() = ReplaceFileCorruptionHandler { emptyPreferences() }

        private val SERVER = stringPreferencesKey("serverUrl")
        private val EMAIL = stringPreferencesKey("userEmail")
        private val NAME = stringPreferencesKey("userName")
        private val ID = stringPreferencesKey("userId")
        private val ROLE = stringPreferencesKey("role")
        private val AVATAR_VERSION = longPreferencesKey("avatarVersion")
        private val WIPE_PENDING = booleanPreferencesKey("wipePending")
        private val TOKEN = stringPreferencesKey("token") // cifrado, en Base64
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
            User(p[ID]!!, p[EMAIL]!!, p[NAME] ?: "", p[ROLE] ?: "user", p[AVATAR_VERSION])
        } else null
        return StoredSession(server, token, user, p[EMAIL], p[ID], p[WIPE_PENDING] == true)
    }

    suspend fun save(serverUrl: String, token: String, user: User) {
        val enc = Base64.encodeToString(cipher.encrypt(token), Base64.NO_WRAP)
        dataStore.edit {
            it[SERVER] = serverUrl
            it[EMAIL] = user.email
            it[NAME] = user.name
            it[ID] = user.id
            it[ROLE] = user.role
            if (user.avatarVersion != null) it[AVATAR_VERSION] = user.avatarVersion else it.remove(AVATAR_VERSION)
            it[TOKEN] = enc
        }
    }

    /** Actualiza nombre y foto guardados (sin tocar el token ni el servidor). */
    suspend fun updateUser(user: User) {
        dataStore.edit {
            it[NAME] = user.name
            if (user.avatarVersion != null) it[AVATAR_VERSION] = user.avatarVersion else it.remove(AVATAR_VERSION)
        }
    }

    /** Quita solo el token (sesión caducada); conserva servidor y correo para volver a entrar. */
    suspend fun clearToken() {
        dataStore.edit { it.remove(TOKEN) }
    }

    /** Marca que hay que borrar los datos locales de la cuenta guardada; se conserva hasta que el borrado termine bien. */
    suspend fun markWipePending() {
        dataStore.edit { it[WIPE_PENDING] = true }
    }

    /**
     * Cierre de sesión: queda solo la URL del servidor. Con [keepWipePending] se conserva también
     * la marca de borrado pendiente y el id de la cuenta a la que pertenecen los datos.
     */
    suspend fun clear(keepWipePending: Boolean = false) {
        dataStore.edit { p ->
            val server = p[SERVER]
            val pending = keepWipePending && p[WIPE_PENDING] == true
            val id = p[ID]
            p.clear()
            if (server != null) p[SERVER] = server
            if (pending) {
                p[WIPE_PENDING] = true
                if (id != null) p[ID] = id
            }
        }
    }
}
