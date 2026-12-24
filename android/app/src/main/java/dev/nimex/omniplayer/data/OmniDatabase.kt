package dev.nimex.omniplayer.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Database(
    entities = [
        CollectionEntity::class,
        CollectionTrackEntity::class,
        TrackEntity::class,
        FileEntity::class,
        PendingPlayEntity::class,
        PlaybackSnapshotEntity::class,
        PendingLikeEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class OmniDatabase : RoomDatabase() {
    abstract fun collections(): CollectionDao
    abstract fun files(): FileDao
    abstract fun pendingPlays(): PendingPlayDao
    abstract fun playback(): PlaybackDao
    abstract fun tracks(): TrackDao
    abstract fun pendingLikes(): PendingLikeDao

    companion object {
        fun create(context: Context): OmniDatabase =
            Room.databaseBuilder(context.applicationContext, OmniDatabase::class.java, "omniplayer.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}

/** 1 → 2: cola de «me gusta» hechos sin red. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_likes` (`trackId` TEXT NOT NULL, `liked` INTEGER NOT NULL, " +
                "PRIMARY KEY(`trackId`))",
        )
    }
}

/** 2 → 3: dueño de las listas guardadas de otras personas. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE collections ADD COLUMN ownerName TEXT")
    }
}

/** Borra todas las tablas (cierre de sesión). */
suspend fun OmniDatabase.wipe() {
    withContext(Dispatchers.IO) { clearAllTables() }
}
