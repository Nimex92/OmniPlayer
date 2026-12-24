package dev.nimex.omniplayer.playback

import dev.nimex.omniplayer.api.User
import dev.nimex.omniplayer.session.SessionState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountWatchTest {
    private val a = User("ua", "ana@x.org", "Ana", "user")
    private val b = User("ub", "bea@x.org", "Bea", "user")
    private val srv = "https://musica.example/"

    @Test fun deCaducadaAOtraCuentaVaciaElReproductor() {
        val w = AccountWatch()
        assertFalse(w.onState(SessionState.LoggedIn(a), srv))
        assertFalse(w.onState(SessionState.Expired(a.email), srv))
        assertFalse(w.owns(SessionState.LoggedIn(b), srv))
        assertTrue(w.onState(SessionState.LoggedIn(b), srv))
        assertTrue(w.owns(SessionState.LoggedIn(b), srv))
    }

    @Test fun deCaducadaALaMismaCuentaNoVacia() {
        val w = AccountWatch()
        assertFalse(w.onState(SessionState.LoggedIn(a), srv))
        assertFalse(w.onState(SessionState.Expired(a.email), srv))
        assertFalse(w.onState(SessionState.LoggedIn(a), srv))
        assertTrue(w.owns(SessionState.Expired(a.email), srv))
    }

    @Test fun mismaCuentaEnOtroServidorVacia() {
        val w = AccountWatch()
        w.onState(SessionState.LoggedIn(a), srv)
        assertTrue(w.onState(SessionState.LoggedIn(a), "https://otro.example/"))
    }

    @Test fun sinSesionVaciaYNoEsDeNadie() {
        val w = AccountWatch()
        w.onState(SessionState.LoggedIn(a), srv)
        assertTrue(w.onState(SessionState.LoggedOut, srv))
        assertFalse(w.owns(SessionState.LoggedOut, srv))
        // Volver a entrar después de vaciar no vuelve a vaciar.
        assertFalse(w.onState(SessionState.LoggedIn(b), srv))
    }

    @Test fun antesDeVerElPrimerEstadoNoEsDeNadieHastaPrime() {
        val w = AccountWatch()
        assertFalse(w.owns(SessionState.LoggedIn(a), srv))
        w.prime(SessionState.LoggedIn(a), srv)
        assertTrue(w.owns(SessionState.LoggedIn(a), srv))
        assertFalse(w.onState(SessionState.LoggedIn(a), srv))
    }
}
