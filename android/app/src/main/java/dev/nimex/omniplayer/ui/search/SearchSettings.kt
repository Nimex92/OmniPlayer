package dev.nimex.omniplayer.ui.search

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Dónde se busca: en todo, solo en tu biblioteca o solo fuera de ella. */
enum class SearchScope { ALL, LIBRARY, OUTSIDE }

/** Ajustes del buscador, en su propio archivo de preferencias (se conservan al cerrar sesión). */
class SearchSettings(private val dataStore: DataStore<Preferences>) {
    /** El ámbito elegido; por defecto, todo. */
    val scope: Flow<SearchScope> = dataStore.data
        .map { p -> SearchScope.entries.firstOrNull { it.name == p[SCOPE] } ?: SearchScope.ALL }
        .distinctUntilChanged()

    suspend fun setScope(s: SearchScope) {
        dataStore.edit { it[SCOPE] = s.name }
    }

    private companion object {
        val SCOPE = stringPreferencesKey("scope")
    }
}
