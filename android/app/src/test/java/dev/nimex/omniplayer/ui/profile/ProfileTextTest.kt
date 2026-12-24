package dev.nimex.omniplayer.ui.profile

import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileTextTest {
    @Test
    fun conEscuchasDelMesEnSingularYPlural() {
        assertEquals("1 lista pública · 1 escucha este mes", profileLine(1, 1))
        assertEquals("2 listas públicas · 0 escuchas este mes", profileLine(2, 0))
    }

    @Test
    fun sinEscuchasSoloLasListas() {
        assertEquals("0 listas públicas", profileLine(0))
    }
}
