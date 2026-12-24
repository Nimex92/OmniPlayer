package dev.nimex.omniplayer.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DaosTest {
    private lateinit var db: OmniDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, OmniDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private fun col(key: String) = CollectionEntity(key, key, null, 1L)
    private fun file(id: String, state: String = "done", bytes: Long = 10) =
        FileEntity(id, state, bytes, "/x/$id", null, 1L)
    private fun track(id: String, title: String = "T$id", artist: String = "A", album: String = "B") =
        TrackEntity(id, title, artist, album, "al", "ar", 1, 1, 1000L, "{}")

    @Test
    fun cancionEnDosColeccionesApareceUnaVez() = runBlocking {
        db.collections().upsert(col("likes"))
        db.collections().upsert(col("album:1"))
        db.collections().replaceTracks("likes", listOf("a", "b"))
        db.collections().replaceTracks("album:1", listOf("b", "c"))
        assertEquals(listOf("a", "b", "c"), db.files().neededTrackIds().sorted())
    }

    @Test
    fun huerfanosSoloCuandoNingunaColeccionLaPide() = runBlocking {
        db.collections().upsert(col("likes"))
        db.collections().upsert(col("album:1"))
        db.collections().replaceTracks("likes", listOf("b"))
        db.collections().replaceTracks("album:1", listOf("b"))
        db.files().upsert(file("b"))
        db.collections().delete("likes")
        assertTrue(db.files().orphans().isEmpty())
        db.collections().delete("album:1")
        assertEquals(listOf("b"), db.files().orphans().map { it.trackId })
    }

    @Test
    fun replaceTracksConservaOrdenYBorraAnteriores() = runBlocking {
        db.collections().replaceTracks("likes", listOf("a", "b"))
        db.collections().replaceTracks("likes", listOf("c"))
        assertEquals(listOf("c"), db.files().neededTrackIds())
    }

    @Test
    fun isMarkedYAllReflejanLasColecciones() = runBlocking {
        assertFalse(db.collections().isMarked("likes").first())
        db.collections().upsert(col("likes"))
        assertTrue(db.collections().isMarked("likes").first())
        assertEquals(1, db.collections().all().first().size)
    }

    @Test
    fun doneIdsYTotalBytesSoloCuentanDone() = runBlocking {
        db.files().upsert(file("a", "done", 100))
        db.files().upsert(file("b", "downloading", 50))
        db.files().upsert(file("c", "failed", 20))
        assertEquals(setOf("a"), db.files().doneIds().first())
        assertEquals(100L, db.files().totalBytes().first())
        assertEquals("downloading", db.files().byTrack("b")?.state)
        assertNull(db.files().byTrack("z"))
    }

    @Test
    fun busquedaSinAcentosNiMayusculasEnLoDescargado() = runBlocking {
        db.tracks().upsertAll(
            listOf(track("1", title = "Canción de cuna"), track("2", title = "Canción otra"), track("3", artist = "Beyoncé")),
        )
        db.files().upsert(file("1"))
        db.files().upsert(file("3"))
        assertEquals(listOf("1"), db.tracks().search("cancion").map { it.id })
        assertEquals(listOf("1"), db.tracks().search("CANCIÓN").map { it.id })
        assertEquals(listOf("3"), db.tracks().search("beyonce").map { it.id })
        assertEquals(listOf("1", "3"), db.tracks().downloadedTracks().first().map { it.id }.sorted())
        assertTrue(db.tracks().search("100%").isEmpty())
    }

    @Test
    fun escuchasPendientesYSnapshot() = runBlocking {
        db.pendingPlays().upsert(PendingPlayEntity("p1", "a", 2L, "android", 5L, true, null))
        db.pendingPlays().upsert(PendingPlayEntity("p2", "a", 1L, "android", 5L, true, 7L))
        assertEquals(listOf("p1"), db.pendingPlays().unsent().map { it.clientPlayId })
        db.pendingPlays().delete("p1")
        assertTrue(db.pendingPlays().unsent().isEmpty())
        assertNull(db.playback().load())
        db.playback().save(PlaybackSnapshotEntity(json = "{}", savedAt = 3L, serverUpdatedAt = 9L))
        assertEquals(9L, db.playback().load()?.serverUpdatedAt)
    }

    @Test
    fun wipeLoDejaTodoVacio() = runBlocking {
        db.collections().upsert(col("likes"))
        db.collections().replaceTracks("likes", listOf("a"))
        db.tracks().upsertAll(listOf(track("a")))
        db.files().upsert(file("a"))
        db.pendingPlays().upsert(PendingPlayEntity("p1", "a", 2L, "android", 5L, true, null))
        db.playback().save(PlaybackSnapshotEntity(json = "{}", savedAt = 3L, serverUpdatedAt = null))
        db.wipe()
        assertTrue(db.collections().all().first().isEmpty())
        assertTrue(db.files().neededTrackIds().isEmpty())
        assertTrue(db.files().doneIds().first().isEmpty())
        assertTrue(db.tracks().downloadedTracks().first().isEmpty())
        assertTrue(db.pendingPlays().unsent().isEmpty())
        assertNull(db.playback().load())
    }
}
