package dev.nimex.omniplayer.ui.top

import dev.nimex.omniplayer.api.TopArtist
import dev.nimex.omniplayer.playback.FakeConnectivity
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.MainDispatcherRule
import dev.nimex.omniplayer.ui.trackOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TopViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val api = FakeLibraryApi().apply {
        topArtistList = listOf(TopArtist("ar1", "Marea Alta", "t1", 3))
        topTrackList = listOf(trackOf("t1"), trackOf("t2"))
    }

    private fun vm(net: FakeConnectivity = FakeConnectivity(true)) = TopViewModel(api, net)

    @Test
    fun cargaLos30DiasSinLimite() {
        val s = vm().state.value
        assertEquals("30d", s.range)
        assertEquals(listOf("30d:null"), api.topArtistCalls)
        assertEquals(listOf("30d:null"), api.topTrackCalls)
        assertEquals(1, s.artists.size)
        assertEquals(2, s.tracks.size)
        assertFalse(s.loading)
        assertNull(s.error)
    }

    @Test
    fun cambiarDePastillaVuelvePedirConEseRango() {
        val vm = vm()
        vm.setRange("all")
        assertEquals("all", vm.state.value.range)
        assertEquals("all:null", api.topArtistCalls.last())
        assertEquals("all:null", api.topTrackCalls.last())
    }

    @Test
    fun elTextoVacioDependeDelRango() {
        api.topArtistList = emptyList()
        api.topTrackList = emptyList()
        val vm = vm()
        assertEquals("Este mes todavía no has escuchado nada entero.", emptyTitle(vm.state.value.range))
        vm.setRange("all")
        assertEquals("Todavía no has escuchado nada entero.", emptyTitle(vm.state.value.range))
        assertTrue(vm.state.value.artists.isEmpty() && vm.state.value.tracks.isEmpty())
    }

    @Test
    fun sinConexionNoPideNadaYAvisa() {
        val vm = vm(FakeConnectivity(false))
        assertTrue(vm.state.value.offline)
        assertTrue(api.topTrackCalls.isEmpty())
        vm.setRange("all")
        assertTrue(api.topTrackCalls.isEmpty())
    }

    @Test
    fun siFallaEnseñaElError() {
        api.failing = true
        assertEquals("No se han podido cargar tus más escuchados.", vm().state.value.error)
    }
}
