package dev.nimex.omniplayer.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class GreetingTest {
    @Test fun saludaPorElNombre() {
        assertEquals("Buenos días, Nimex", greeting(9, "Nimex"))
    }

    @Test fun lasFranjasSonLasDeLaWeb() {
        assertEquals("Buenas noches", greeting(5, null))
        assertEquals("Buenos días", greeting(6, null))
        assertEquals("Buenos días", greeting(13, null))
        assertEquals("Buenas tardes", greeting(14, null))
        assertEquals("Buenas tardes", greeting(20, null))
        assertEquals("Buenas noches", greeting(21, null))
    }

    @Test fun sinNombreNoQuedaUnaComaSuelta() {
        assertEquals("Buenas tardes", greeting(16, ""))
        assertEquals("Buenas tardes", greeting(16, "   "))
        assertEquals("Buenas tardes, Ana", greeting(16, "  Ana "))
    }
}
