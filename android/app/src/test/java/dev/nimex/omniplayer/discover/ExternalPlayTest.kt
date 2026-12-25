package dev.nimex.omniplayer.discover

import dev.nimex.omniplayer.api.ExternalTrack
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.ui.FakeClipAudio
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.FakePlayerControls
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.trackOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExternalPlayTest {
    private val api = FakeLibraryApi()
    private val audio = FakeClipAudio()
    private val player = FakePlayerControls()
    private val messages = Messages()
    private val played = mutableListOf<List<Track>>()

    private fun TestScope.externalPlay(admin: Boolean): Pair<ExternalPlay, PreviewPlayer> {
        val preview = PreviewPlayer(audio, player, { "https://s/p/$it" }, messages, backgroundScope)
        val attached = AttachedPlayer(player, { played += it }, preview)
        val downloads = ExternalDownloads(api, { attached }, messages, this, {}, pollMs = 700)
        runCurrent()
        return ExternalPlay(downloads, api, { attached }, { admin }, messages, this) to preview
    }

    @Test
    fun laTuyaSuenaYParaElFragmento() = runTest {
        val (ep, preview) = externalPlay(admin = true)
        preview.toggle(5)
        runCurrent()
        ep.play(ExternalTrack(7, "T", "A", "D", trackId = "t3"))
        advanceUntilIdle()
        assertEquals(listOf(listOf(trackOf("t3"))), played)
        assertEquals("stop", audio.calls.last())
        assertFalse(api.calls.any { it.startsWith("startDownload") })
    }

    @Test
    fun adminDescarga() = runTest {
        val (ep, preview) = externalPlay(admin = true)
        preview.toggle(5)
        runCurrent()
        ep.play(ExternalTrack(7, "T", "A", "D"))
        advanceUntilIdle()
        assertTrue("startDownload:7" in api.calls)
        assertEquals(listOf("play:https://s/p/5", "stop"), audio.calls)
        assertEquals(PreviewState(), preview.state.value)
        assertEquals(listOf(listOf(trackOf("t1"))), played)
    }

    @Test
    fun losDemasOyenElFragmento() = runTest {
        val (ep, preview) = externalPlay(admin = false)
        ep.play(ExternalTrack(7, "T", "A", "D"))
        runCurrent()
        assertEquals(listOf("play:https://s/p/7"), audio.calls)
        assertEquals(PreviewState(7, true), preview.state.value)
        assertFalse(api.calls.any { it.startsWith("startDownload") })
    }
}
