package dev.nimex.omniplayer.ui.player

import dev.nimex.omniplayer.ui.track
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayGateTest {
    private val tracks = listOf(track("a"), track("b"), track("c"))

    @Test
    fun conRedSuenaTodo() {
        assertEquals(PlayDecision.Play(tracks, 1), decidePlay(tracks, 1, tapped = true, online = true, downloaded = emptySet()))
    }

    @Test
    fun sinRedSoloSuenaLoDescargado() {
        val d = decidePlay(tracks, 2, tapped = true, online = false, downloaded = setOf("a", "c"))
        assertEquals(PlayDecision.Play(listOf(tracks[0], tracks[2]), 1), d)
    }

    @Test
    fun sinRedTocarAlgoNoDescargadoAvisa() {
        val d = decidePlay(tracks, 1, tapped = true, online = false, downloaded = setOf("a"))
        assertEquals(PlayDecision.Blocked("Sin conexión: esta canción no está descargada."), d)
    }

    @Test
    fun sinRedElPlayEmpiezaEnLaPrimeraDescargada() {
        val d = decidePlay(tracks, 0, tapped = false, online = false, downloaded = setOf("b", "c"))
        assertEquals(PlayDecision.Play(listOf(tracks[1], tracks[2]), 0), d)
    }

    @Test
    fun sinRedYNadaDescargadoAvisa() {
        val d = decidePlay(tracks, 0, tapped = false, online = false, downloaded = emptySet())
        assertEquals(PlayDecision.Blocked("Sin conexión: aquí no hay nada descargado."), d)
    }
}
