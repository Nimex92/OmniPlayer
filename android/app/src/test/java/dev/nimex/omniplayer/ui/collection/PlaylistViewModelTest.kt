package dev.nimex.omniplayer.ui.collection

import dev.nimex.omniplayer.api.PlaylistDetail
import dev.nimex.omniplayer.api.PlaylistEntry
import dev.nimex.omniplayer.api.PlaylistOwner
import dev.nimex.omniplayer.likes.Likes
import dev.nimex.omniplayer.playback.FakeConnectivity
import dev.nimex.omniplayer.ui.FakeDownloads
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.FakeOffline
import dev.nimex.omniplayer.ui.FakePendingLikeDao
import dev.nimex.omniplayer.ui.MainDispatcherRule
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.track
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PlaylistViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val api = FakeLibraryApi()
    private val net = FakeConnectivity(true)
    private val downloads = FakeDownloads()
    private val messages = Messages()
    private val likes = Likes(api, FakePendingLikeDao(), net, active = { true })

    private fun detail(id: String, owner: PlaylistOwner?, isPublic: Boolean = false, saved: Boolean = false) =
        PlaylistDetail(
            id, "Lista $id", 1, 180_000, listOf("t1"), 1, 1,
            entries = listOf(PlaylistEntry(1, track("t1"), 1)), owner = owner, isPublic = isPublic, saved = saved,
        )

    private fun vm(id: String) = CollectionViewModel(
        CollectionKind.PLAYLIST, id, api, net, FakeOffline(), downloads, likes, messages, myId = "u1",
    )

    @Test
    fun unaListaConMiIdEsMia() {
        api.playlistDetail = detail("pl1", PlaylistOwner("u1", "Lucía"))
        val s = vm("pl1").state.value
        assertTrue(s.mine)
        assertEquals("Lucía", s.owner?.name)
    }

    @Test
    fun hacerlaPublicaLlamaAlServidor() {
        api.playlistDetail = detail("pl1", null)
        val vm = vm("pl1")
        vm.setPublic(true)
        assertTrue("setPlaylistPublic:pl1:true" in api.calls)
        assertTrue(vm.state.value.isPublic)
    }

    @Test
    fun siFallaVuelveAtrasYAvisa() = runBlocking {
        api.playlistDetail = detail("pl1", null)
        val vm = vm("pl1")
        api.failingOn += "setPlaylistPublic"
        vm.setPublic(true)
        assertFalse(vm.state.value.isPublic)
        assertEquals("No se ha podido cambiar. Comprueba la conexión.", messages.flow.first())
    }

    @Test
    fun hacerlaPublicaYPrivadaAvisaDeCadaCambio() = runBlocking {
        api.playlistDetail = detail("pl1", null)
        val vm = vm("pl1")
        vm.setPublic(true)
        assertEquals("Ahora la lista es pública", messages.flow.first())
        vm.setPublic(false)
        assertEquals("Ahora la lista es privada", messages.flow.first())
    }

    @Test
    fun unaListaAjenaNoEsMiaYSeGuarda() = runBlocking {
        api.playlistDetail = detail("pl2", PlaylistOwner("u2", "Ana"), isPublic = true)
        val vm = vm("pl2")
        assertFalse(vm.state.value.mine)
        assertFalse(vm.state.value.saved)
        vm.toggleSaved()
        assertTrue("savePlaylist:pl2" in api.calls)
        assertTrue(vm.state.value.saved)
        assertEquals("Guardada en tu biblioteca", messages.flow.first())
    }

    @Test
    fun quitarUnaGuardadaDescargadaQuitaTambienLaDescarga() = runBlocking {
        api.playlistDetail = detail("pl2", PlaylistOwner("u2", "Ana"), isPublic = true, saved = true)
        downloads.marked.value = setOf("playlist:pl2")
        val vm = vm("pl2")
        assertTrue(vm.state.value.saved)
        vm.toggleSaved()
        assertTrue("unsavePlaylist:pl2" in api.calls)
        assertEquals(listOf("playlist:pl2"), downloads.unmarks)
        assertFalse(vm.state.value.saved)
        assertEquals("Quitada de tu biblioteca", messages.flow.first())
    }

    @Test
    fun quitarUnaGuardadaNoDescargadaNoTocaLasDescargas() {
        api.playlistDetail = detail("pl2", PlaylistOwner("u2", "Ana"), isPublic = true, saved = true)
        val vm = vm("pl2")
        vm.toggleSaved()
        assertTrue(downloads.unmarks.isEmpty())
    }

    @Test
    fun descargarUnaListaAjenaApuntaElNombreDelDueno() {
        api.playlistDetail = detail("pl2", PlaylistOwner("u2", "Ana"), isPublic = true)
        val vm = vm("pl2")
        vm.toggleDownload()
        assertEquals("Ana", downloads.owners["playlist:pl2"])
    }

    @Test
    fun descargarUnaListaPropiaNoApuntaDueno() {
        api.playlistDetail = detail("pl1", PlaylistOwner("u1", "Lucía"))
        val vm = vm("pl1")
        vm.toggleDownload()
        assertEquals(null, downloads.owners["playlist:pl1"])
    }
}
