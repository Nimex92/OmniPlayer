package dev.nimex.omniplayer.ui.album

import dev.nimex.omniplayer.data.DownloadSummary
import dev.nimex.omniplayer.likes.Likes
import dev.nimex.omniplayer.playback.FakeConnectivity
import dev.nimex.omniplayer.ui.FakeDownloads
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.FakeOffline
import dev.nimex.omniplayer.ui.FakePendingLikeDao
import dev.nimex.omniplayer.ui.MainDispatcherRule
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.collection.CollectionKind
import dev.nimex.omniplayer.ui.collection.CollectionViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AlbumViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val api = FakeLibraryApi()
    private val net = FakeConnectivity(true)
    private val downloads = FakeDownloads()
    private val messages = Messages()
    private val likes = Likes(api, FakePendingLikeDao(), net, active = { true })

    private fun vm() = CollectionViewModel(
        CollectionKind.ALBUM, "al1", api, net, FakeOffline(), downloads, likes, messages,
    )

    @Test
    fun cargaElAlbum() {
        val s = vm().state.value
        assertEquals("Álbum al1", s.title)
        assertEquals(listOf("t1", "t2", "t3"), s.tracks.map { it.id })
        assertFalse(s.download.marked)
    }

    @Test
    fun descargarMarcaElAlbumYLuegoMuestraElProgreso() {
        val vm = vm()
        vm.toggleDownload()
        assertEquals(listOf(Triple("album:al1", "Álbum al1", "t1")), downloads.marks)
        assertTrue(vm.state.value.download.marked)

        downloads.progressFlow("album:al1").value = DownloadSummary(done = 1, total = 3, bytes = 10, failed = 0)
        val d = vm.state.value.download
        assertEquals(1, d.done)
        assertEquals(3, d.total)
        assertFalse(d.complete)

        downloads.progressFlow("album:al1").value = DownloadSummary(done = 3, total = 3, bytes = 30, failed = 0)
        assertTrue(vm.state.value.download.complete)
    }

    @Test
    fun descargarSinRedAvisa() = runBlocking {
        downloads.failing = true
        val vm = vm()
        vm.toggleDownload()
        assertFalse(vm.state.value.download.marked)
        assertEquals("No se ha podido descargar. Comprueba la conexión.", messages.flow.first())
    }

    @Test
    fun descargarUnaCancionMarcaSoloEsa() {
        val vm = vm()
        vm.downloadTrack(vm.state.value.tracks[1])
        assertEquals("track:t2", downloads.marks.single().first)
    }
}
