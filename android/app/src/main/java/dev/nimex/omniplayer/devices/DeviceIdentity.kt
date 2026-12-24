package dev.nimex.omniplayer.devices

import android.content.Context
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import java.util.Locale
import java.util.UUID

private const val MAX_NAME = 60

/** Nombre recortado si tiene entre 1 y 60 caracteres; si no, `null`. */
fun validDeviceName(raw: String): String? = raw.trim().takeIf { it.length in 1..MAX_NAME }

/** El nombre de Ajustes («Xiaomi 14T») o, si no hay, «Fabricante Modelo» (sin repetir el fabricante). */
fun deviceName(settingsName: String?, manufacturer: String, model: String): String {
    settingsName?.trim()?.takeIf { it.isNotEmpty() }?.let { return it.take(MAX_NAME).trim() }
    val maker = manufacturer.trim().replaceFirstChar { it.titlecase(Locale.ROOT) }
    val name = if (model.startsWith(manufacturer.trim(), ignoreCase = true)) model.trim() else "$maker ${model.trim()}".trim()
    return name.take(MAX_NAME).trim()
}

/** Nombre del móvil según Android. */
fun systemDeviceName(context: Context): String = deviceName(
    Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME),
    android.os.Build.MANUFACTURER ?: "",
    android.os.Build.MODEL ?: "",
)

/**
 * Identidad de esta instalación en el canal de dispositivos: un UUID que no cambia nunca y el nombre que le ha puesto
 * el usuario (o, si no, [defaultName]). Va en su propio DataStore (`device`), que no se copia a otro móvil.
 */
class DeviceIdentity(private val store: DataStore<Preferences>, private val defaultName: () -> String) {
    suspend fun info(): DeviceInfo {
        var prefs = store.data.first()
        if (prefs[ID] == null) prefs = store.edit { if (it[ID] == null) it[ID] = UUID.randomUUID().toString() }
        val name = prefs[NAME]?.let(::validDeviceName) ?: validDeviceName(defaultName()) ?: FALLBACK_NAME
        return DeviceInfo(id = prefs[ID]!!, name = name, kind = "phone")
    }

    /** Guarda el nombre si vale (1–60 caracteres tras recortar); si no, no toca nada y devuelve `null`. */
    suspend fun rename(raw: String): DeviceInfo? {
        val name = validDeviceName(raw) ?: return null
        store.edit { it[NAME] = name }
        return info()
    }

    companion object {
        private val ID = stringPreferencesKey("deviceId")
        private val NAME = stringPreferencesKey("deviceName")
        private const val FALLBACK_NAME = "Android"

        /** Si el archivo está dañado se vacía (este móvil sale con otro id) en vez de fallar al arrancar. */
        fun corruptionHandler() = ReplaceFileCorruptionHandler { emptyPreferences() }
    }
}
