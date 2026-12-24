package dev.nimex.omniplayer.ui.search

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.nimex.omniplayer.data.CollectionEntity
import dev.nimex.omniplayer.data.FileEntity
import dev.nimex.omniplayer.data.OmniDatabase
import dev.nimex.omniplayer.data.RoomOfflineLibrary
import dev.nimex.omniplayer.data.TrackEntity
import dev.nimex.omniplayer.playback.FakeConnectivity
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.FakeOffline
import dev.nimex.omniplayer.ui.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SearchViewModelTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())

    private lateinit var db: OmniDatabase
    private val api = FakeLibraryApi()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), OmniDatabase::class.java)
            // Consultas en el mismo hilo: así el reloj virtual de la prueba las espera.
            .setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }
            .allowMainThreadQueries().build()
        runBlocking {
            db.collections().upsert(CollectionEntity("album:al1", "Disco", null, 1))
            db.collections().replaceTracks("album:al1", listOf("d1", "d2"))
            db.tracks().upsertAll(
                listOf(
                    TrackEntity("d1", "Canción del Sol", "Artista", "Disco", "al1", "ar1", 1, 1, 1000, "{}"),
                    TrackEntity("d2", "Lluvia", "Artista", "Disco", "al1", "ar1", 2, 1, 1000, "{}"),
                ),
            )
            db.files().upsert(FileEntity("d1", "done", 10, "music/d1.flac", null, 1))
            db.files().upsert(FileEntity("d2", "done", 10, "music/d2.flac", null, 1))
        }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun sinRedBuscaEnLoDescargadoSinAcentos() = runTest(main.dispatcher) {
        val vm = SearchViewModel(api, FakeConnectivity(false), RoomOfflineLibrary(db))
        vm.setQuery("cancion")
        advanceUntilIdle()
        assertEquals(listOf("d1"), vm.state.value.result.tracks.map { it.id })
        assertTrue(vm.state.value.offline)
        assertTrue("sin red no se llama al servidor", api.calls.isEmpty())
    }

    @Test
    fun conRedBuscaEnElServidor() = runTest(main.dispatcher) {
        val vm = SearchViewModel(api, FakeConnectivity(true), RoomOfflineLibrary(db))
        vm.setQuery("  sol ")
        advanceUntilIdle()
        assertEquals(listOf("search:sol"), api.calls)
        assertEquals(listOf("s1"), vm.state.value.result.tracks.map { it.id })
    }

    @Test
    fun nuncaBuscaConElTextoEnBlanco() = runTest(main.dispatcher) {
        val offline = FakeOffline()
        val net = FakeConnectivity(true)
        val vm = SearchViewModel(api, net, offline)
        vm.setQuery("   ")
        advanceUntilIdle()
        net.online.value = false
        advanceUntilIdle()
        assertTrue(api.calls.isEmpty())
        assertTrue(offline.searches.isEmpty())
        assertTrue(vm.state.value.result.tracks.isEmpty())
    }
}
