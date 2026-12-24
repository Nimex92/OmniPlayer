package dev.nimex.omniplayer.ui.home

import dev.nimex.omniplayer.data.DownloadedCollection
import dev.nimex.omniplayer.playback.FakeConnectivity
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.FakeOffline
import dev.nimex.omniplayer.ui.MainDispatcherRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val api = FakeLibraryApi()
    private val offline = FakeOffline().apply {
        collectionsFlow.value = listOf(DownloadedCollection("album:al1", "Disco", "t1"))
    }

    @Test
    fun sinRedSoloExponeLoDescargado() {
        val vm = HomeViewModel(api, FakeConnectivity(false), offline)
        val s = vm.state.value
        assertTrue(s.offline)
        assertTrue(s.mix.isEmpty() && s.recent.isEmpty() && s.because.isEmpty() && s.rediscover.isEmpty())
        assertEquals(listOf("album:al1"), s.downloaded.map { it.key })
        assertTrue("sin red no se pide nada al servidor", api.calls.isEmpty())
    }

    @Test
    fun conRedCargaLasSeccionesYAlPerderlaLasQuita() {
        val net = FakeConnectivity(true)
        val vm = HomeViewModel(api, net, offline)
        val s = vm.state.value
        assertFalse(s.offline)
        assertEquals(listOf("t1", "t2"), s.mix.map { it.id })
        assertEquals(listOf("al1"), s.recent.map { it.id })
        assertEquals("Artista", s.because.single().artist.name)
        assertEquals(listOf("al2"), s.rediscover.map { it.id })
        assertEquals(1, s.downloaded.size)

        net.online.value = false
        val off = vm.state.value
        assertTrue(off.offline)
        assertTrue(off.mix.isEmpty() && off.recent.isEmpty())
        assertEquals(1, off.downloaded.size)
    }

    @Test
    fun siElServidorFallaAvisa() {
        api.failing = true
        val vm = HomeViewModel(api, FakeConnectivity(true), offline)
        assertEquals("No se ha podido cargar el inicio.", vm.state.value.error)
    }
}
