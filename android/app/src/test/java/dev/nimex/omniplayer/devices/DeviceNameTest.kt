package dev.nimex.omniplayer.devices

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DeviceNameTest {
    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After fun tearDown() = scope.cancel()

    @Test fun nombreDelMovil() {
        assertEquals("Xiaomi 14T", deviceName("Xiaomi 14T", "Xiaomi", "24072PX77G"))
        assertEquals("Xiaomi 24072PX77G", deviceName(null, "Xiaomi", "24072PX77G"))
        assertEquals("Samsung SM-S918B", deviceName(null, "samsung", "SM-S918B"))
        assertEquals("Google Pixel 8", deviceName(null, "Google", "Google Pixel 8"))
        assertEquals("Xiaomi 24072PX77G", deviceName("  ", "Xiaomi", "24072PX77G"))
        assertEquals("a".repeat(60), deviceName("a".repeat(80), "Xiaomi", "24072PX77G"))
        assertEquals(60, deviceName(null, "Fabricante", "m".repeat(70)).length)
    }

    @Test fun nombreValido() {
        assertEquals("Coche", validDeviceName("  Coche "))
        assertNull(validDeviceName(""))
        assertNull(validDeviceName("   "))
        assertNull(validDeviceName("a".repeat(61)))
        assertEquals("a".repeat(60), validDeviceName("a".repeat(60)))
    }

    @Test fun identidadEstableYCambioDeNombre() = runBlocking {
        val store = PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "device.preferences_pb") }
        val identity = DeviceIdentity(store) { "Xiaomi 14T" }
        val first = identity.info()
        assertEquals(first, identity.info())
        assertEquals("Xiaomi 14T", first.name)
        assertEquals("phone", first.kind)
        assertEquals(true, Regex("^[A-Za-z0-9-]{8,64}$").matches(first.id))

        val renamed = identity.rename("Móvil de Nimex")
        assertEquals("Móvil de Nimex", renamed?.name)
        assertEquals("Móvil de Nimex", identity.info().name)
        assertEquals(first.id, identity.info().id)

        assertNull(identity.rename(""))
        assertEquals("Móvil de Nimex", identity.info().name)
    }

    @Test fun unArchivoDanadoSeVaciaYDaOtraIdentidad() = runBlocking {
        val broken = File(tmp.root, "device.preferences_pb").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7)) }
        val store = PreferenceDataStoreFactory.create(corruptionHandler = DeviceIdentity.corruptionHandler(), scope = scope) { broken }
        val info = DeviceIdentity(store) { "Xiaomi 14T" }.info()
        assertEquals("Xiaomi 14T", info.name)
        assertEquals(info.id, DeviceIdentity(store) { "Xiaomi 14T" }.info().id)
    }
}
