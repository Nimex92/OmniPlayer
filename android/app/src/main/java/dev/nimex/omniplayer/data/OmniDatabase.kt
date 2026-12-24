package dev.nimex.omniplayer.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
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
    ],
    version = 1,
    exportSchema = true,
)
abstract class OmniDatabase : RoomDatabase() {
    abstract fun collections(): CollectionDao
    abstract fun files(): FileDao
    abstract fun pendingPlays(): PendingPlayDao
    abstract fun playback(): PlaybackDao
    abstract fun tracks(): TrackDao

    companion object {
        fun create(context: Context): OmniDatabase =
            Room.databaseBuilder(context.applicationContext, OmniDatabase::class.java, "omniplayer.db").build()
    }
}

/** Borra todas las tablas (cierre de sesión). */
suspend fun OmniDatabase.wipe() {
    withContext(Dispatchers.IO) { clearAllTables() }
}
