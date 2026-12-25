package dev.nimex.omniplayer.discover

import dev.nimex.omniplayer.api.DownloadJob
import dev.nimex.omniplayer.api.ExternalTrack
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.FakePlayerControls
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.NowPlaying
import dev.nimex.omniplayer.ui.trackOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExternalDownloadsTest {
    private val api = FakeLibraryApi()
    private val player = FakePlayerControls()
    private val messages = Messages()
    private val played = mutableListOf<List<Track>>()
    private var changed = 0

    private fun t(id: Long) = ExternalTrack(id, "T", "Artista externo", "Disco externo")
    private fun job(status: String, trackId: String? = null, error: String? = null, progress: Double? = null) =
        DownloadJob("j1", 7, "T", "Artista externo", status, progress, error, trackId)

    private fun TestScope.downloads() =
        ExternalDownloads(api, player, { played += it }, messages, this, { changed++ }, pollMs = 700)

    @Test
    fun laQueAcabaSuena() = runTest {
        api.jobs += job("downloading", progress = 40.0)
        api.jobs += job("done", trackId = "t9")
        val d = downloads()
        d.start(t(7))
        runCurrent()
        assertEquals("queued", d.jobs.value[7]?.status)
        advanceTimeBy(701)
        assertEquals("downloading", d.jobs.value[7]?.status)
        advanceUntilIdle()
        assertEquals(listOf(listOf(trackOf("t9"))), played)
        assertTrue("track:t9" in api.calls)
        assertTrue(d.jobs.value.isEmpty())
        assertEquals(1, changed)
    }

    @Test
    fun siCambiaLaCancionNoSuenaYAvisa() = runTest {
        api.jobs += job("downloading")
        api.jobs += job("done", trackId = "t9")
        val d = downloads()
        d.start(t(7))
        runCurrent()
        player.state.value = NowPlaying(trackOf("t2"), isPlaying = true)
        advanceUntilIdle()
        assertTrue(played.isEmpty())
        assertEquals("“T” ya está en tu biblioteca", messages.flow.first())
        assertEquals(1, changed)
    }

    @Test
    fun dosPedidasSoloSuenaLaUltima() = runTest {
        api.jobs += job("done", trackId = "t9")
        val d = downloads()
        d.start(t(7))
        d.start(ExternalTrack(8, "U", "Artista externo", "Disco externo"))
        advanceUntilIdle()
        assertEquals(1, played.size)
        assertEquals("“T” ya está en tu biblioteca", messages.flow.first())
    }

    @Test
    fun tocarUnaEnCursoNoLaPideOtraVez() = runTest {
        api.jobs += job("downloading")
        api.jobs += job("done", trackId = "t9")
        val d = downloads()
        d.start(t(7))
        runCurrent()
        d.start(t(7))
        advanceUntilIdle()
        assertEquals(1, api.calls.count { it == "startDownload:7" })
        assertEquals(1, played.size)
    }

    @Test
    fun laQueFallaAvisaConElError() = runTest {
        api.jobs += job("failed", error = "Sin resultados")
        val d = downloads()
        d.start(t(7))
        advanceUntilIdle()
        assertTrue(played.isEmpty())
        assertEquals("No se ha podido descargar “T”. Sin resultados", messages.flow.first())
        assertEquals(0, changed)
        assertTrue(d.jobs.value.isEmpty())
    }

    @Test
    fun laQueFallaSinErrorAvisaSinEl() = runTest {
        api.jobs += job("failed")
        downloads().start(t(7))
        advanceUntilIdle()
        assertEquals("No se ha podido descargar “T”.", messages.flow.first())
    }

    @Test
    fun sinRedAvisaConElMensaje() = runTest {
        api.failing = true
        val d = downloads()
        d.start(t(7))
        advanceUntilIdle()
        assertEquals("Sin red", messages.flow.first())
        assertTrue(d.jobs.value.isEmpty())
        // Tras el fallo se puede volver a pedir.
        api.failing = false
        d.start(t(7))
        advanceUntilIdle()
        assertEquals(2, api.calls.count { it == "startDownload:7" })
    }

    @Test
    fun describeCadaEstado() {
        assertEquals("En cola…", describe(job("queued")))
        assertEquals("Buscando en YouTube…", describe(job("searching")))
        assertEquals("Descargando… 43 %", describe(job("downloading", progress = 42.6)))
        assertEquals("Descargando… 0 %", describe(job("downloading")))
        assertEquals("Guardando en tu biblioteca…", describe(job("tagging")))
        assertEquals("", describe(job("done")))
    }
}
