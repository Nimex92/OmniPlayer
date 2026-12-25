package dev.nimex.omniplayer.ui.home

import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.data.DownloadedCollection
import dev.nimex.omniplayer.playback.FakeConnectivity
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.FakeOffline
import dev.nimex.omniplayer.ui.MainDispatcherRule
import dev.nimex.omniplayer.ui.sampleAlbum
import dev.nimex.omniplayer.ui.trackOf
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val api = FakeLibraryApi()
    private val changed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val offline = FakeOffline().apply {
        collectionsFlow.value = listOf(DownloadedCollection("album:al1", "Disco", "t1"))
    }

    @Test
    fun sinRedSoloExponeLoDescargado() {
        val vm = HomeViewModel(api, FakeConnectivity(false), offline, changed)
        val s = vm.state.value
        assertTrue(s.offline)
        assertTrue(s.mix.isEmpty() && s.quick.isEmpty() && s.because.isEmpty() && s.rediscover.isEmpty())
        assertEquals(listOf("album:al1"), s.downloaded.map { it.key })
        assertTrue("sin red no se pide nada al servidor", api.calls.isEmpty())
    }

    @Test
    fun conRedCargaLasSeccionesYAlPerderlaLasQuita() {
        val net = FakeConnectivity(true)
        api.topTrackList = listOf(trackOf("t1"))
        val vm = HomeViewModel(api, net, offline, changed)
        val s = vm.state.value
        assertFalse(s.offline)
        assertEquals(listOf("t1", "t2"), s.mix.map { it.id })
        assertEquals(listOf("al1"), s.quick.map { it.id })
        assertEquals("Artista", s.because.single().artist.name)
        assertEquals(listOf("al2"), s.rediscover.map { it.id })
        assertEquals(1, s.downloaded.size)
        assertEquals(listOf("t1"), s.top.map { it.id })
        assertEquals(listOf("al1"), s.added.map { it.id })

        net.online.value = false
        val off = vm.state.value
        assertTrue(off.offline)
        assertTrue(off.mix.isEmpty() && off.quick.isEmpty())
        assertEquals(1, off.downloaded.size)
    }

    @Test
    fun siElServidorFallaAvisa() {
        api.failing = true
        val vm = HomeViewModel(api, FakeConnectivity(true), offline, changed)
        assertEquals("No se ha podido cargar el inicio.", vm.state.value.error)
    }

    @Test
    fun quickAccessJuntaQuitaRepetidosYCortaEnOcho() {
        val recent = (1..5).map { sampleAlbum("a$it") }
        val added = (4..12).map { sampleAlbum("a$it") }
        val out = quickAccess(recent, added)
        assertEquals((1..8).map { "a$it" }, out.map { it.id })
    }

    @Test
    fun rotateEmpiezaPorElDiaPorSiete() {
        val list = (0 until 10).toList()
        val out = rotate(list, 12, 3)
        assertEquals(10, out.size)
        assertEquals(1, out.first())
        assertEquals(emptyList<Int>(), rotate(emptyList<Int>(), 12, 3))
    }

    @Test
    fun sinDiscoverElRestoCargaYNoHayError() {
        api.failingOn += "discover"
        val vm = HomeViewModel(api, FakeConnectivity(true), offline, changed)
        val s = vm.state.value
        assertEquals(null, s.error)
        assertTrue(s.discover.isEmpty())
        assertEquals(listOf("t1", "t2"), s.mix.map { it.id })
    }

    @Test
    fun conDiscoverLoEnseña() {
        val vm = HomeViewModel(api, FakeConnectivity(true), offline, changed)
        assertEquals(listOf(42L), vm.state.value.discover.map { it.deezerId })
    }

    @Test
    fun sinCancionesNoHayMixNiMasEscuchadas() {
        api.mixTracks = emptyList()
        api.topTrackList = emptyList()
        val vm = HomeViewModel(api, FakeConnectivity(true), offline, changed)
        assertTrue(vm.state.value.mix.isEmpty())
        assertTrue(vm.state.value.top.isEmpty())
    }

    @Test
    fun recargaAlCambiarLaBiblioteca() {
        val vm = HomeViewModel(api, FakeConnectivity(true), offline, changed)
        val before = api.calls.count { it == "mix" }
        changed.tryEmit(Unit)
        assertEquals(before + 1, api.calls.count { it == "mix" })
    }

    @Test
    fun elSubtituloDelMixQuitaColaboracionesYRepetidos() {
        val tracks: List<Track> = listOf(
            trackOf("a").copy(artist = "Piter-G"),
            trackOf("b").copy(artist = "Piter G"),
            trackOf("c").copy(artist = "David Guetta Feat. Estelle"),
            trackOf("d").copy(artist = "Ana (ft. Beto)"),
            trackOf("e").copy(artist = "Otro"),
        )
        assertEquals("Piter-G, David Guetta, Ana", mainArtists(tracks))
    }
}
