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
}
