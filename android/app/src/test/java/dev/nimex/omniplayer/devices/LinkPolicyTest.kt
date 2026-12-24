package dev.nimex.omniplayer.devices

import org.junit.Assert.assertEquals
import org.junit.Test

class LinkPolicyTest {
    @Test fun soloEnPrimerPlanoOSonandoConRedYSesion() {
        for (fg in listOf(false, true)) for (play in listOf(false, true)) for (net in listOf(false, true)) for (logged in listOf(false, true)) {
            val expected = (fg || play) && net && logged
            assertEquals("fg=$fg play=$play net=$net logged=$logged", expected, shouldConnect(fg, play, net, logged))
        }
        assertEquals(false, shouldConnect(foreground = false, playing = false, online = true, loggedIn = true))
        assertEquals(false, shouldConnect(foreground = true, playing = true, online = false, loggedIn = true))
        assertEquals(false, shouldConnect(foreground = true, playing = true, online = true, loggedIn = false))
        assertEquals(true, shouldConnect(foreground = false, playing = true, online = true, loggedIn = true))
    }

    @Test fun esperasAlReconectar() {
        assertEquals(listOf(1000L, 2000L, 5000L, 10_000L, 30_000L, 30_000L), (0..5).map(::backoffMs))
        assertEquals(40_000L, DEAD_AFTER_MS)
        assertEquals(5_000L, PROGRESS_EVERY_MS)
    }

    @Test fun trasPararSigueConectadoCincoMinutosMientrasVivaElServicio() {
        val min = 60_000L
        assertEquals(5 * min, STOPPED_LINGER_MS)
        // En pausa (desde otro dispositivo, por ejemplo) sigue en la lista para poder volver a sonar desde allí.
        assertEquals(true, shouldConnect(foreground = false, playing = false, online = true, loggedIn = true, stoppedForMs = 4 * min))
        assertEquals(false, shouldConnect(foreground = false, playing = false, online = true, loggedIn = true, stoppedForMs = 6 * min))
        // Sin servicio (o sin haber sonado), la regla de siempre.
        assertEquals(false, shouldConnect(foreground = false, playing = false, online = true, loggedIn = true, stoppedForMs = null))
        // En primer plano, siempre.
        assertEquals(true, shouldConnect(foreground = true, playing = false, online = true, loggedIn = true, stoppedForMs = 6 * min))
        assertEquals(true, shouldConnect(foreground = true, playing = false, online = true, loggedIn = true, stoppedForMs = null))
        // Sin red o sin sesión, nunca.
        assertEquals(false, shouldConnect(foreground = false, playing = false, online = false, loggedIn = true, stoppedForMs = 1 * min))
        assertEquals(false, shouldConnect(foreground = false, playing = false, online = true, loggedIn = false, stoppedForMs = 1 * min))
    }
}
