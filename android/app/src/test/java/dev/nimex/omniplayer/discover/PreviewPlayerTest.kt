package dev.nimex.omniplayer.discover

import dev.nimex.omniplayer.ui.FakeClipAudio
import dev.nimex.omniplayer.ui.FakePlayerControls
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.NowPlaying
import dev.nimex.omniplayer.ui.trackOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PreviewPlayerTest {
    private val audio = FakeClipAudio()
    private val player = FakePlayerControls()
    private val messages = Messages()

    private fun TestScope.preview(scope: CoroutineScope = backgroundScope, url: (Long) -> String? = { "https://s/p/$it" }) =
        PreviewPlayer(audio, player, url, messages, scope).also { runCurrent() }

    @Test
    fun ponerUnoPausaElPrincipal() = runTest {
        player.state.value = NowPlaying(trackOf("t1"), isPlaying = true)
        val p = preview()
        p.toggle(7)
        runCurrent()
        assertEquals(listOf("togglePlay"), player.calls)
        assertEquals(listOf("play:https://s/p/7"), audio.calls)
        assertEquals(PreviewState(7, true), p.state.value)
    }

    @Test
    fun siElPrincipalEstaParadoNoSeToca() = runTest {
        val p = preview()
        p.toggle(7)
        runCurrent()
        assertTrue(player.calls.isEmpty())
    }

    @Test
    fun tocarElMismoLoPausaYOtraVezLoSigue() = runTest {
        val p = preview()
        p.toggle(7)
        runCurrent()
        p.toggle(7)
        runCurrent()
        assertEquals(listOf("play:https://s/p/7", "pause"), audio.calls)
        assertEquals(PreviewState(7, false), p.state.value)
        p.toggle(7)
        runCurrent()
        assertEquals("resume", audio.calls.last())
        assertEquals(PreviewState(7, true), p.state.value)
    }

    @Test
    fun siElPrincipalEmpiezaASonarSePara() = runTest {
        val p = preview()
        p.toggle(7)
        runCurrent()
        player.state.value = NowPlaying(trackOf("t1"), isPlaying = true)
        runCurrent()
        assertNull(p.state.value.deezerId)
        assertEquals("stop", audio.calls.last())
    }

    @Test
    fun unFalloAvisa() = runTest {
        val p = preview()
        p.toggle(7)
        runCurrent()
        audio.emit(playing = false, failed = true)
        runCurrent()
        assertNull(p.state.value.deezerId)
        assertEquals("No se ha podido poner el fragmento.", messages.flow.first())
    }

    @Test
    fun sinServidorAvisa() = runTest {
        val p = preview(url = { null })
        p.toggle(7)
        runCurrent()
        assertNull(p.state.value.deezerId)
        assertEquals("No se ha podido poner el fragmento.", messages.flow.first())
    }

    @Test
    fun alAcabarQuedaEnPausa() = runTest {
        val p = preview()
        p.toggle(7)
        runCurrent()
        audio.emit(playing = false)
        runCurrent()
        assertEquals(PreviewState(7, false), p.state.value)
    }
}
