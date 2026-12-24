package dev.nimex.omniplayer.ui.likes

import dev.nimex.omniplayer.data.PendingLikeEntity
import dev.nimex.omniplayer.likes.Likes
import dev.nimex.omniplayer.playback.FakeConnectivity
import dev.nimex.omniplayer.playback.launchSyncWhenOnline
import dev.nimex.omniplayer.ui.FakeDownloads
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.FakeOffline
import dev.nimex.omniplayer.ui.FakePendingLikeDao
import dev.nimex.omniplayer.ui.MainDispatcherRule
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.collection.CollectionKind
import dev.nimex.omniplayer.ui.collection.CollectionViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LikesViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val api = FakeLibraryApi()
    private val dao = FakePendingLikeDao()

    @Test
    fun meGustaSinRedSeGuardaYSeMandaAlVolverLaRed() = runTest(main.dispatcher) {
        val net = FakeConnectivity(true)
        val likes = Likes(api, dao, net, active = { true })
        val vm = CollectionViewModel(
            CollectionKind.ALBUM, "al1", api, net, FakeOffline(), FakeDownloads(), likes, Messages(),
        )
        net.online.value = false
        api.calls.clear()

        val t2 = vm.state.value.tracks[1]
        vm.toggleLike(t2)
        assertTrue("se ve marcado al momento", "t2" in vm.liked.value)
        assertEquals(listOf(PendingLikeEntity("t2", true)), dao.all())
        assertTrue("sin red no se manda", api.calls.isEmpty())

        // Lo mismo que hace la app: al volver la red con sesión iniciada, se manda lo pendiente.
        val sync = backgroundScope.launchSyncWhenOnline(MutableStateFlow(true), net.online, MutableStateFlow(true)) {
            likes.flush()
        }
        net.online.value = true
        assertEquals(listOf("like:t2"), api.calls)
        assertTrue(dao.all().isEmpty())
        assertTrue("t2" in vm.liked.value)
        sync.cancel()
    }

    @Test
    fun quitarSinRedTambienSeGuarda() = runTest(main.dispatcher) {
        val net = FakeConnectivity(false)
        val likes = Likes(api, dao, net, active = { true })
        likes.set("t1", true)
        likes.set("t1", false)
        assertEquals(listOf(PendingLikeEntity("t1", false)), dao.all())
        net.online.value = true
        likes.flush()
        assertEquals(listOf("unlike:t1"), api.calls)
    }

    @Test
    fun sinCuentaNoSeEscribeNada() = runTest(main.dispatcher) {
        val likes = Likes(api, dao, FakeConnectivity(false), active = { false })
        likes.set("t1", true)
        assertTrue(dao.all().isEmpty())
        assertTrue(likes.liked.value.isEmpty())
    }

    @Test
    fun conRedSeMandaYaYNoQuedaPendiente() = runTest(main.dispatcher) {
        val likes = Likes(api, dao, FakeConnectivity(true), active = { true })
        likes.set("t3", true)
        assertEquals(listOf("like:t3"), api.calls)
        assertTrue(dao.all().isEmpty())
    }

    @Test
    fun siElServidorFallaQuedaPendiente() = runTest(main.dispatcher) {
        api.failing = true
        val likes = Likes(api, dao, FakeConnectivity(true), active = { true })
        likes.set("t3", true)
        assertEquals(listOf(PendingLikeEntity("t3", true)), dao.all())
        assertTrue("t3" in likes.liked.value)
    }

    @Test
    fun siElCierreDeSesionEmpiezaMientrasSeMandaNoSeApuntaElSiguiente() = runTest(main.dispatcher) {
        var active = true
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        api.likeGate = gate
        val likes = Likes(api, dao, FakeConnectivity(true), active = { active })
        launch { likes.set("t1", true) } // se queda mandando t1
        launch { likes.set("t2", true) } // espera su turno
        active = false // empieza el cierre de sesión
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(dao.all().none { it.trackId == "t2" })
        assertTrue("t2" !in likes.liked.value)
    }

    @Test
    fun alMandarUnCambioAvisaParaPonerAlDiaLaDescarga() = runTest(main.dispatcher) {
        val net = FakeConnectivity(false)
        var sent = 0
        val likes = Likes(api, dao, net, active = { true }, onSent = { sent++ })
        likes.set("t2", true)
        assertEquals("sin red no se ha mandado nada", 0, sent)
        net.online.value = true
        likes.flush()
        assertEquals(1, sent)
        likes.flush()
        assertEquals("sin nada pendiente no avisa", 1, sent)
        api.failing = true
        likes.set("t3", true)
        assertEquals("si falla no avisa", 1, sent)
    }
}
