package dev.nimex.omniplayer.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreGuardTest {
    @Test
    fun sinCambiosYEnPausaSeCarga() {
        val g = RestoreGuard()
        val token = g.begin()
        assertTrue(g.canRestore(token, playWhenReady = false))
    }

    @Test
    fun siSePusoOtraColaMientrasSePedíaNoSeCarga() {
        val g = RestoreGuard()
        val token = g.begin()
        g.queueChanged() // el usuario pulsa ▶ mientras responde el servidor
        assertFalse(g.canRestore(token, playWhenReady = false))
    }

    @Test
    fun siVaASonarNoSeCarga() {
        val g = RestoreGuard()
        val token = g.begin()
        assertFalse(g.canRestore(token, playWhenReady = true))
    }
}
