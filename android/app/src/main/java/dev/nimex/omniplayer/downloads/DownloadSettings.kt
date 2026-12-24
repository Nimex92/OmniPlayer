package dev.nimex.omniplayer.downloads

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Ajustes de las descargas, en su propio archivo de preferencias (no son datos de la cuenta: se conservan al cerrar
 * sesión).
 */
class DownloadSettings(private val dataStore: DataStore<Preferences>) {
    /** ¿Se puede descargar con datos móviles? Por defecto no: solo con wifi (red no medida). */
    val useMobileData: Flow<Boolean> = dataStore.data.map { it[USE_MOBILE_DATA] ?: false }.distinctUntilChanged()

    suspend fun setUseMobileData(value: Boolean) {
        dataStore.edit { it[USE_MOBILE_DATA] = value }
    }

    private companion object {
        val USE_MOBILE_DATA = booleanPreferencesKey("use_mobile_data")
    }
}
