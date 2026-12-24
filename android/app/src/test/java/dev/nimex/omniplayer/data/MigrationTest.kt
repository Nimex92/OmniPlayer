package dev.nimex.omniplayer.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val name = "migracion.db"

    private val context = ApplicationProvider.getApplicationContext<Context>()

    /**
     * Crea la base de datos tal y como la dejaba la versión 1, con el esquema exportado (`schemas/.../1.json`): sus
     * tablas y la tabla de Room con el hash de la versión 1.
     */
    private fun createVersion1(): SQLiteDatabase = createVersion(1)

    private fun createVersion(version: Int): SQLiteDatabase {
        val schema = Json.parseToJsonElement(
            java.io.File("schemas/dev.nimex.omniplayer.data.OmniDatabase/$version.json").readText(),
        ).jsonObject.getValue("database").jsonObject
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs(); delete() }
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        for (e in schema.getValue("entities").jsonArray) {
            val obj = e.jsonObject
            val table = obj.getValue("tableName").jsonPrimitive.content
            db.execSQL(obj.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
        }
        for (q in schema.getValue("setupQueries").jsonArray) db.execSQL(q.jsonPrimitive.content)
        db.version = version
        return db
    }

    @Test
    fun de1a2ConservaLosDatosYAnadeLosMeGustaPendientes() {
        createVersion1().apply {
            insert("collections", null, ContentValues().apply {
                put("key", "album:al1"); put("title", "Disco"); put("addedAt", 5L)
            })
            insert("files", null, ContentValues().apply {
                put("trackId", "t1"); put("state", "done"); put("bytes", 42L); put("path", "music/t1.flac")
                put("updatedAt", 7L)
            })
            close()
        }
        // Al abrirla, Room migra y comprueba que el resultado coincide con las entidades de la versión 2.
        val db = Room.databaseBuilder(context, OmniDatabase::class.java, name)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3).allowMainThreadQueries().build()
        runBlocking {
            assertEquals(listOf("album:al1"), db.collections().list().map { it.key })
            assertEquals(42L, db.files().byTrack("t1")?.bytes)
            db.pendingLikes().upsert(PendingLikeEntity("t1", liked = true))
            assertEquals(listOf(PendingLikeEntity("t1", true)), db.pendingLikes().all())
        }
        db.close()
    }

    @Test
    fun de2a3ConservaLasColeccionesYAnadeElDueno() {
        createVersion(2).apply {
            insert("collections", null, ContentValues().apply {
                put("key", "playlist:pl1"); put("title", "Lista"); put("addedAt", 5L)
            })
            close()
        }
        val db = Room.databaseBuilder(context, OmniDatabase::class.java, name)
            .addMigrations(MIGRATION_2_3).allowMainThreadQueries().build()
        runBlocking {
            val rows = db.collections().list()
            assertEquals(listOf("playlist:pl1"), rows.map { it.key })
            assertEquals(null, rows.single().ownerName)
            db.collections().upsert(CollectionEntity("playlist:pl2", "Otra", null, 6L, "Ana"))
            assertEquals("Ana", db.collections().list().last().ownerName)
        }
        db.close()
    }

    @Test
    fun meGustaPendientesSeBorranConLaBaseDeDatos() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), OmniDatabase::class.java)
            .allowMainThreadQueries().build()
        db.pendingLikes().upsert(PendingLikeEntity("t1", liked = false))
        db.wipe()
        assertEquals(emptyList<PendingLikeEntity>(), db.pendingLikes().all())
        db.close()
    }

    @Test
    fun soloSeBorraElPendienteSiNoHaCambiado() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), OmniDatabase::class.java)
            .allowMainThreadQueries().build()
        db.pendingLikes().upsert(PendingLikeEntity("t1", liked = false))
        db.pendingLikes().deleteIfUnchanged("t1", liked = true)
        assertEquals(1, db.pendingLikes().all().size)
        db.pendingLikes().deleteIfUnchanged("t1", liked = false)
        assertEquals(0, db.pendingLikes().all().size)
        db.close()
    }
}
