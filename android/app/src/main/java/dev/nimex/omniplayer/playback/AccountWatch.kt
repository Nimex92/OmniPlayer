package dev.nimex.omniplayer.playback

import dev.nimex.omniplayer.session.SessionState

/**
 * A qué cuenta pertenece lo que hay en el reproductor. Decide cuándo vaciarlo: al cerrar sesión y al entrar con otra
 * cuenta (o en otro servidor), también cuando se pasa de caducada a otra cuenta sin pasar por «sin sesión».
 * La cuenta se identifica por correo y servidor (la sesión caducada solo conserva el correo).
 */
class AccountWatch {
    private var owner: String? = null

    /** Apunta el nuevo estado y dice si hay que vaciar el reproductor. */
    fun onState(state: SessionState, server: String?): Boolean {
        val key = keyOf(state, server)
        val clear = key == null || (owner != null && owner != key)
        owner = key
        return clear
    }

    /** Si aún no se ha visto ningún estado, la cola que se va a cargar es de la cuenta de [state]. */
    fun prime(state: SessionState, server: String?) {
        if (owner == null) owner = keyOf(state, server)
    }

    /** ¿Lo que hay en el reproductor es de la cuenta de [state]? (Falso hasta ver el primer estado.) */
    fun owns(state: SessionState, server: String?): Boolean {
        val key = keyOf(state, server) ?: return false
        return key == owner
    }

    private fun keyOf(state: SessionState, server: String?): String? = when (state) {
        is SessionState.LoggedIn -> "${state.user.email.lowercase()}|$server"
        is SessionState.Expired -> "${state.email.lowercase()}|$server"
        SessionState.LoggedOut -> null
    }
}
