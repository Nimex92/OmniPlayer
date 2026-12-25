package dev.nimex.omniplayer.ui.collection

import dev.nimex.omniplayer.api.PlaylistDetail
import dev.nimex.omniplayer.api.PlaylistEntry
import dev.nimex.omniplayer.api.PlaylistOwner
import dev.nimex.omniplayer.likes.Likes
import dev.nimex.omniplayer.playback.FakeConnectivity
import dev.nimex.omniplayer.playlists.Playlists
import dev.nimex.omniplayer.ui.FakeDownloads
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.FakeOffline
import dev.nimex.omniplayer.ui.FakePendingLikeDao
import dev.nimex.omniplayer.ui.MainDispatcherRule
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.track
import kotlinx.coroutines.CompletableDeferred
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

    // --- Edición ---

    private val playlists = Playlists(api, downloads, messages)

    private fun entry(id: Long, trackId: String) = PlaylistEntry(id, track(trackId), 1)

    private fun detail3(owner: PlaylistOwner? = null, trackIds: List<String> = listOf("t1", "t2", "t3")) =
        detail("pl1", owner).copy(entries = trackIds.mapIndexed { i, t -> entry(i + 1L, t) })

    private fun editVm(id: String = "pl1") = CollectionViewModel(
        CollectionKind.PLAYLIST, id, api, net, FakeOffline(), downloads, likes, messages,
        myId = "u1", playlists = playlists,
    )

    private fun ids(vm: CollectionViewModel) = vm.state.value.entries.map { it.id }

    @Test
    fun moverYSoltarMandaElOrdenUnaVez() {
        api.playlistDetail = detail3()
        val vm = editVm()
        vm.move(0, 2)
        vm.move(2, 1)
        assertEquals(listOf(2L, 1L, 3L), ids(vm))
        assertEquals(listOf("t2", "t1", "t3"), vm.state.value.tracks.map { it.id })
        assertTrue(api.calls.none { it.startsWith("reorderPlaylist") })
        vm.commitOrder()
        assertEquals(listOf("reorderPlaylist:pl1:2,1,3"), api.calls.filter { it.startsWith("reorderPlaylist") })
    }

    @Test
    fun soltarSinCambiosNoLlama() {
        api.playlistDetail = detail3()
        val vm = editVm()
        vm.commitOrder()
        vm.move(0, 1)
        vm.move(1, 0)
        vm.commitOrder()
        assertTrue(api.calls.none { it.startsWith("reorderPlaylist") })
    }

    @Test
    fun cancionRepetidaSeMueveSoloLaEntrada() {
        api.playlistDetail = detail3(trackIds = listOf("t1", "t2", "t1"))
        val vm = editVm()
        vm.moveBy(2, -1)
        assertTrue("reorderPlaylist:pl1:1,3,2" in api.calls)
        assertEquals(listOf(1L, 3L, 2L), ids(vm))
    }

    @Test
    fun ordenesSeguidasGanaLaUltima() {
        api.playlistDetail = detail3()
        val vm = editVm()
        val first = CompletableDeferred<Unit>()
        api.reorderGates += first
        vm.moveBy(0, 1)            // 2,1,3: se queda esperando la respuesta
        vm.moveBy(2, -1)           // 2,3,1: responde enseguida
        assertEquals(listOf(2L, 3L, 1L), ids(vm))
        first.complete(Unit)       // la primera responde tarde, con el orden viejo
        assertEquals(listOf(2L, 3L, 1L), ids(vm))
        assertEquals(listOf("t2", "t3", "t1"), vm.state.value.tracks.map { it.id })
    }

    @Test
    fun siElOrdenFallaRecargaYAvisa() = runBlocking {
        api.playlistDetail = detail3()
        val vm = editVm()
        api.failingOn += "reorderPlaylist"
        val loads = api.calls.count { it == "playlist:pl1" }
        vm.moveBy(0, 2)
        assertEquals(loads + 1, api.calls.count { it == "playlist:pl1" })
        assertEquals(listOf(1L, 2L, 3L), ids(vm))
        assertEquals(Playlists.NETWORK_FAILURE, messages.flow.first())
    }

    @Test
    fun quitarEntradaLaQuitaYSiFallaVuelve() = runBlocking {
        api.playlistDetail = detail3(trackIds = listOf("t1", "t2", "t1"))
        val vm = editVm()
        vm.removeEntry(3)
        assertTrue("removeFromPlaylist:pl1:3" in api.calls)
        assertEquals(listOf(1L, 2L), ids(vm))
        assertEquals("Quitada de la lista", messages.flow.first())

        api.failingOn += "removeFromPlaylist"
        vm.removeEntry(1)
        assertEquals(listOf(1L, 2L), ids(vm))
        assertEquals(Playlists.NETWORK_FAILURE, messages.flow.first())
    }

    @Test
    fun renombrarYBorrar() {
        api.playlistDetail = detail3()
        val vm = editVm()
        vm.rename("Nueva")
        assertTrue("renamePlaylist:pl1:Nueva" in api.calls)
        assertEquals("Nueva", vm.state.value.title)
        var deleted = false
        api.failingOn += "deletePlaylist"
        vm.delete { deleted = true }
        assertFalse(deleted)
        api.failingOn -= "deletePlaylist"
        vm.delete { deleted = true }
        assertTrue(deleted)
        assertTrue("deletePlaylist:pl1" in api.calls)
    }

    @Test
    fun listaPropiaConRedEsEditable() {
        api.playlistDetail = detail3(PlaylistOwner("u1", "Lucía"))
        assertTrue(editVm().state.value.editable)
    }

    @Test
    fun listaAjenaNoEsEditable() {
        api.playlistDetail = detail3(PlaylistOwner("u2", "Ana"))
        assertFalse(editVm().state.value.editable)
    }

    @Test
    fun sinRedNoEsEditable() {
        api.playlistDetail = detail3()
        net.online.value = false
        assertFalse(editVm().state.value.editable)
    }

    @Test
    fun unAlbumGuardaSuArtistaYNoEsEditable() {
        val vm = CollectionViewModel(CollectionKind.ALBUM, "al1", api, net, FakeOffline(), downloads, likes, messages)
        assertEquals("ar1", vm.state.value.artistId)
        assertFalse(vm.state.value.editable)
    }

    @Test
    fun unaRespuestaEnVueloNoPisaUnArrastreNuevo() {
        api.playlistDetail = detail3()
        val vm = editVm()
        val gate = CompletableDeferred<Unit>()
        api.reorderGates += gate
        vm.moveBy(0, 1)            // 2,1,3: en vuelo
        vm.move(0, 2)              // arrastre nuevo, sin soltar: 1,3,2
        gate.complete(Unit)
        assertEquals(listOf(1L, 3L, 2L), ids(vm))
        vm.commitOrder()
        assertEquals("reorderPlaylist:pl1:1,3,2", api.calls.last { it.startsWith("reorderPlaylist") })
        assertEquals(ids(vm), api.playlistDetail!!.entries.map { it.id })
    }

    @Test
    fun dosOrdenesSeMandanDeUnaEnUnaYElServidorQuedaComoLaPantalla() {
        api.playlistDetail = detail3()
        val vm = editVm()
        val gate = CompletableDeferred<Unit>()
        api.reorderGates += gate
        vm.moveBy(0, 1)            // 2,1,3: en vuelo
        vm.moveBy(2, -1)           // 2,3,1: espera su turno
        assertEquals(listOf("reorderPlaylist:pl1:2,1,3"), api.calls.filter { it.startsWith("reorderPlaylist") })
        gate.complete(Unit)
        assertEquals(
            listOf("reorderPlaylist:pl1:2,1,3", "reorderPlaylist:pl1:2,3,1"),
            api.calls.filter { it.startsWith("reorderPlaylist") },
        )
        assertEquals(listOf(2L, 3L, 1L), api.playlistDetail!!.entries.map { it.id })
        assertEquals(listOf(2L, 3L, 1L), ids(vm))
    }

    @Test
    fun laRecargaTrasUnFalloNoPisaUnOrdenMasNuevo() {
        api.playlistDetail = detail3()
        val vm = editVm()
        api.failingOn += "reorderPlaylist"
        val gate = CompletableDeferred<Unit>()
        api.playlistGate = gate
        vm.moveBy(0, 2)            // falla; la recarga lee 1,2,3 y espera
        api.failingOn -= "reorderPlaylist"
        vm.moveBy(2, -1)           // 2,1,3 (desde 2,3,1): se manda y llega
        assertEquals(listOf(2L, 1L, 3L), api.playlistDetail!!.entries.map { it.id })
        gate.complete(Unit)        // la lectura vieja llega tarde
        assertEquals(listOf(2L, 1L, 3L), ids(vm))
    }

    @Test
    fun siLaRecargaTambienFallaNoQuedaEditableUnOrdenRechazado() {
        api.playlistDetail = detail3()
        val offline = FakeOffline().also { it.tracksFlow.value = listOf(track("t1"), track("t2"), track("t3")) }
        val vm = CollectionViewModel(
            CollectionKind.PLAYLIST, "pl1", api, net, offline, downloads, likes, messages,
            myId = "u1", playlists = playlists,
        )
        api.failingOn += "reorderPlaylist"
        api.failingOn += "playlist"
        vm.moveBy(0, 2)
        assertTrue(vm.state.value.entries.isEmpty())
        assertFalse(vm.state.value.editable)
    }

    // --- Canciones añadidas desde otra pantalla ---

    @Test
    fun cancionesAnadidasDesdeOtraPantallaAparecenEnLaListaAbierta() = runBlocking {
        api.playlistDetail = detail3()
        val vm = editVm()
        val loads = api.calls.count { it == "playlist:pl1" }
        playlists.addTracks("pl1", "Lista pl1", listOf(track("t4")))
        assertEquals(listOf(1L, 2L, 3L, 4L), ids(vm))
        assertEquals(listOf("t1", "t2", "t3", "t4"), vm.state.value.tracks.map { it.id })
        // Basta la respuesta del servidor: no hace falta volver a leer.
        assertEquals(loads, api.calls.count { it == "playlist:pl1" })
        // Y la siguiente orden lleva todas las entradas.
        vm.moveBy(0, 1)
        assertEquals("reorderPlaylist:pl1:2,1,3,4", api.calls.last { it.startsWith("reorderPlaylist") })
    }

    @Test
    fun cancionesAnadidasConUnaEdicionEnVueloSeLeenAlTerminar() = runBlocking {
        api.playlistDetail = detail3()
        val vm = editVm()
        val gate = CompletableDeferred<Unit>()
        api.reorderGates += gate
        vm.moveBy(0, 1)            // 2,1,3: en vuelo
        playlists.addTracks("pl1", "Lista pl1", listOf(track("t4")))
        val loads = api.calls.count { it == "playlist:pl1" }
        gate.complete(Unit)
        assertEquals(loads + 1, api.calls.count { it == "playlist:pl1" })
        assertEquals(listOf(2L, 1L, 3L, 4L), ids(vm))
    }

    @Test
    fun cancionesAnadidasMientrasSeArrastraSeLeenAlSoltar() = runBlocking {
        api.playlistDetail = detail3()
        val vm = editVm()
        vm.move(0, 1)              // arrastre sin soltar: 2,1,3
        playlists.addTracks("pl1", "Lista pl1", listOf(track("t4")))
        assertEquals(listOf(2L, 1L, 3L), ids(vm))
        vm.move(1, 0)              // vuelve donde estaba: al soltar no hay orden que mandar
        val loads = api.calls.count { it == "playlist:pl1" }
        vm.commitOrder()           // pero la lista del servidor ha cambiado: se relee
        assertEquals(loads + 1, api.calls.count { it == "playlist:pl1" })
        assertTrue(4L in ids(vm))
    }

    @Test
    fun cancionesAnadidasAOtraListaNoTocanLaAbierta() = runBlocking {
        api.playlistDetail = detail3()
        val vm = editVm()
        api.playlistDetail = api.playlistDetail!!.copy(id = "pl9")
        val loads = api.calls.count { it == "playlist:pl1" }
        playlists.addTracks("pl9", "Otra", listOf(track("t4")))
        assertEquals(listOf(1L, 2L, 3L), ids(vm))
        assertEquals(loads, api.calls.count { it == "playlist:pl1" })
    }

    // --- La lectura de reserva no pisa lo que se está editando ---

    @Test
    fun laLecturaDeReservaNoPisaUnArrastre() {
        api.playlistDetail = detail3()
        val vm = editVm()
        vm.move(0, 2)              // arrastre sin soltar: 2,3,1
        api.failingOn += "playlist"
        vm.load()
        assertEquals(listOf(2L, 3L, 1L), ids(vm))
        assertFalse(vm.state.value.cached)
        assertTrue(vm.state.value.editable)
    }

    @Test
    fun laLecturaDeReservaNoPisaUnaEdicionEnVuelo() {
        api.playlistDetail = detail3()
        val offline = FakeOffline().also { it.tracksFlow.value = listOf(track("t1")) }
        val vm = CollectionViewModel(
            CollectionKind.PLAYLIST, "pl1", api, net, offline, downloads, likes, messages,
            myId = "u1", playlists = playlists,
        )
        val gate = CompletableDeferred<Unit>()
        api.reorderGates += gate
        vm.moveBy(0, 1)            // 2,1,3: en vuelo
        api.failingOn += "playlist"
        vm.load()
        assertEquals(listOf(2L, 1L, 3L), ids(vm))
        assertFalse(vm.state.value.cached)
        gate.complete(Unit)
        assertEquals(listOf(2L, 1L, 3L), ids(vm))
    }
}
