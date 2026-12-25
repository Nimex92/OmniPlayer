package dev.nimex.omniplayer.ui.search

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.nimex.omniplayer.api.ExternalTrack
import dev.nimex.omniplayer.api.LibraryApi
import kotlinx.coroutines.CompletableDeferred
import dev.nimex.omniplayer.api.Person
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import org.junit.rules.TemporaryFolder
import dev.nimex.omniplayer.api.Playlist
import dev.nimex.omniplayer.api.PlaylistOwner
import dev.nimex.omniplayer.api.SearchResult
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

    @get:Rule val tmp = TemporaryFolder()
    private val changed = MutableSharedFlow<Unit>()

    private fun settings(scope: CoroutineScope, name: String = "busqueda.preferences_pb") =
        SearchSettings(PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, name) })

    private fun TestScope.vm(
        net: FakeConnectivity,
        off: dev.nimex.omniplayer.data.OfflineLibrary = RoomOfflineLibrary(db),
        settings: SearchSettings = settings(backgroundScope),
    ) = SearchViewModel(api, net, off, settings, changed)

    private fun ext(n: Int) = (1..n).map { ExternalTrack(it.toLong(), "Fuera $it", "Art", "Alb", 1000) }

    @Test
    fun elAmbitoSeGuardaYSeLee() = runTest(main.dispatcher) {
        val st = settings(backgroundScope)
        assertEquals(SearchScope.ALL, st.scope.first())
        st.setScope(SearchScope.OUTSIDE)
        assertEquals(SearchScope.OUTSIDE, st.scope.first())
        val v = vm(FakeConnectivity(true), settings = settings(backgroundScope, "otra.preferences_pb"))
        v.setScope(SearchScope.LIBRARY)
        advanceUntilIdle()
        assertEquals(SearchScope.LIBRARY, v.state.value.scope)
    }

    @Test
    fun fueraNoLlamaASearch() = runTest(main.dispatcher) {
        val v = vm(FakeConnectivity(true))
        v.setScope(SearchScope.OUTSIDE)
        v.setQuery("sol")
        advanceUntilIdle()
        assertEquals(listOf("externalSearch:sol"), api.calls)
        assertEquals(1, v.state.value.external.size)
    }

    @Test
    fun tuBibliotecaNoLlamaAExternalSearch() = runTest(main.dispatcher) {
        val v = vm(FakeConnectivity(true))
        v.setScope(SearchScope.LIBRARY)
        v.setQuery("sol")
        advanceUntilIdle()
        assertEquals(listOf("search:sol"), api.calls)
        assertTrue(v.state.value.external.isEmpty())
    }

    @Test
    fun conUnaLetraNoSeBuscaFuera() = runTest(main.dispatcher) {
        val v = vm(FakeConnectivity(true))
        v.setQuery("s")
        advanceUntilIdle()
        assertEquals(listOf("search:s"), api.calls)
    }

    @Test
    fun enTodoSeEnsenanComoMuchoDiezDeFuera() = runTest(main.dispatcher) {
        api.externalSearchResult = ext(30)
        val v = vm(FakeConnectivity(true))
        v.setQuery("sol")
        advanceUntilIdle()
        assertEquals(10, v.state.value.visibleExternal.size)
        v.setScope(SearchScope.OUTSIDE)
        advanceUntilIdle()
        assertEquals(25, v.state.value.visibleExternal.size)
        v.showMore()
        assertEquals(30, v.state.value.visibleExternal.size)
        assertEquals(50, v.state.value.shown)
    }

    @Test
    fun falloDeFueraEnTodoNoSeVe() = runTest(main.dispatcher) {
        api.failingOn += "externalSearch"
        val v = vm(FakeConnectivity(true))
        v.setQuery("sol")
        advanceUntilIdle()
        assertTrue(v.state.value.externalFailed)
        assertEquals(null, v.state.value.error)
        assertEquals(listOf("s1"), v.state.value.result.tracks.map { it.id })
        assertTrue(v.state.value.visibleExternal.isEmpty())
    }

    @Test
    fun falloDeFueraEnFueraSeDice() = runTest(main.dispatcher) {
        api.failingOn += "externalSearch"
        val v = vm(FakeConnectivity(true))
        v.setScope(SearchScope.OUTSIDE)
        v.setQuery("sol")
        advanceUntilIdle()
        assertTrue(v.state.value.externalFailed)
        assertEquals(null, v.state.value.error)
    }

    @Test
    fun sinRedNoSeBuscaFuera() = runTest(main.dispatcher) {
        val v = vm(FakeConnectivity(false))
        v.setScope(SearchScope.OUTSIDE)
        v.setQuery("cancion")
        advanceUntilIdle()
        assertTrue(api.calls.isEmpty())
        assertEquals(listOf("d1"), v.state.value.result.tracks.map { it.id })
    }

    @Test
    fun cuandoCambiaLaBibliotecaSeRepiteLaBusqueda() = runTest(main.dispatcher) {
        val v = vm(FakeConnectivity(true))
        v.setQuery("sol")
        advanceUntilIdle()
        changed.emit(Unit)
        advanceUntilIdle()
        assertEquals(2, api.calls.count { it == "search:sol" })
        assertEquals(2, api.calls.count { it == "externalSearch:sol" })
    }

    @Test
    fun alCambiarLaBibliotecaFueraSeConservaLoQueSeVe() = runTest(main.dispatcher) {
        api.externalSearchResult = ext(30)
        var gate: CompletableDeferred<Unit>? = null
        val lenta = object : LibraryApi by api {
            override suspend fun externalSearch(q: String): List<ExternalTrack> {
                gate?.await()
                return api.externalSearch(q)
            }
        }
        val v = SearchViewModel(lenta, FakeConnectivity(true), RoomOfflineLibrary(db), settings(backgroundScope), changed)
        v.setScope(SearchScope.OUTSIDE)
        v.setQuery("sol")
        advanceUntilIdle()
        v.showMore()
        assertEquals(50, v.state.value.shown)
        gate = CompletableDeferred()
        api.externalSearchResult = ext(31)
        changed.emit(Unit)
        advanceUntilIdle()
        // Mientras llega lo nuevo, sigue la lista de antes (no «Buscando…») y lo ya desplegado.
        assertEquals(false, v.state.value.externalSearching)
        assertEquals(30, v.state.value.external.size)
        assertEquals(50, v.state.value.shown)
        gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(31, v.state.value.external.size)
        assertEquals(50, v.state.value.shown)
        // Otra búsqueda sí vuelve a empezar.
        v.setQuery("luna")
        advanceUntilIdle()
        assertEquals(PAGE, v.state.value.shown)
    }

    @Test
    fun loDeFueraSinRepetidos() = runTest(main.dispatcher) {
        api.externalSearchResult = ext(3) + ext(2)
        val v = vm(FakeConnectivity(true))
        v.setQuery("sol")
        advanceUntilIdle()
        assertEquals(listOf(1L, 2L, 3L), v.state.value.external.map { it.deezerId })
    }

    @Test
    fun avisoDeBibliotecaVacia() {
        val vacio = SearchState(query = " sol ", result = SearchResult())
        // En «Todo» con red puede haber cosas de fuera: el aviso habla solo de la biblioteca.
        assertEquals("No hay nada con «sol» en la biblioteca.", vacio.libraryEmptyText)
        assertEquals("No hay nada con «sol» en la biblioteca.", vacio.copy(externalSearching = true).libraryEmptyText)
        // Donde solo se ve la biblioteca, el de siempre.
        assertEquals("No hay resultados para «sol».", vacio.copy(scope = SearchScope.LIBRARY).libraryEmptyText)
        assertEquals("No hay resultados para «sol».", vacio.copy(offline = true).libraryEmptyText)
        assertEquals("No hay resultados para «s».", vacio.copy(query = "s").libraryEmptyText)
        // Sin aviso: en «Fuera», buscando, con error, en blanco o con resultados.
        assertEquals(null, vacio.copy(scope = SearchScope.OUTSIDE).libraryEmptyText)
        assertEquals(null, vacio.copy(searching = true).libraryEmptyText)
        assertEquals(null, vacio.copy(error = "No se ha podido buscar.").libraryEmptyText)
        assertEquals(null, vacio.copy(query = "  ").libraryEmptyText)
        assertEquals(null, vacio.copy(result = SearchResult(people = listOf(Person("u2", "Ana")))).libraryEmptyText)
        // En «Fuera» sin red se busca en lo descargado: vuelve el aviso.
        assertEquals("No hay resultados para «sol».", vacio.copy(scope = SearchScope.OUTSIDE, offline = true).libraryEmptyText)
    }

    @Test
    fun sinRedBuscaEnLoDescargadoSinAcentos() = runTest(main.dispatcher) {
        val vm = vm(FakeConnectivity(false))
        vm.setQuery("cancion")
        advanceUntilIdle()
        assertEquals(listOf("d1"), vm.state.value.result.tracks.map { it.id })
        assertTrue(vm.state.value.offline)
        assertTrue("sin red no se llama al servidor", api.calls.isEmpty())
    }

    @Test
    fun conRedBuscaEnElServidor() = runTest(main.dispatcher) {
        val vm = vm(FakeConnectivity(true))
        vm.setQuery("  sol ")
        advanceUntilIdle()
        assertEquals(listOf("search:sol"), api.calls.filter { it.startsWith("search:") })
        assertEquals(listOf("s1"), vm.state.value.result.tracks.map { it.id })
    }

    @Test
    fun conRedConservaPersonasYListas() = runTest(main.dispatcher) {
        api.searchResult = SearchResult(
            tracks = listOf(api.searchResult.tracks.first()),
            people = listOf(Person("u2", "Ana")),
            playlists = listOf(Playlist("p9", "Ruta", 1, 1, emptyList(), 1, 1, owner = PlaylistOwner("u2", "Ana"), isPublic = true)),
        )
        val vm = vm(FakeConnectivity(true))
        vm.setQuery("ana")
        advanceUntilIdle()
        assertEquals(listOf("u2"), vm.state.value.result.people.map { it.id })
        assertEquals(listOf("p9"), vm.state.value.result.playlists.map { it.id })
    }

    @Test
    fun sinRedNoHayPersonasNiListas() = runTest(main.dispatcher) {
        api.searchResult = SearchResult(people = listOf(Person("u2", "Ana")))
        val vm = vm(FakeConnectivity(false))
        vm.setQuery("cancion")
        advanceUntilIdle()
        assertTrue(vm.state.value.result.people.isEmpty())
        assertTrue(vm.state.value.result.playlists.isEmpty())
        assertTrue(api.calls.isEmpty())
    }

    @Test
    fun nuncaBuscaConElTextoEnBlanco() = runTest(main.dispatcher) {
        val offline = FakeOffline()
        val net = FakeConnectivity(true)
        val vm = vm(net, offline)
        vm.setQuery("   ")
        advanceUntilIdle()
        net.online.value = false
        advanceUntilIdle()
        assertTrue(api.calls.isEmpty())
        assertTrue(offline.searches.isEmpty())
        assertTrue(vm.state.value.result.tracks.isEmpty())
    }
}
