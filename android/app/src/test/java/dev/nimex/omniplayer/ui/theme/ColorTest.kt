package dev.nimex.omniplayer.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class ColorTest {
    private fun argb(c: androidx.compose.ui.graphics.Color): Int = c.value.shr(32).toInt()

    @Test
    fun paletaExacta() {
        assertEquals(0xFF0B0811.toInt(), argb(OmniColors.Ink))
        assertEquals(0xFF15101D.toInt(), argb(OmniColors.Plum))
        assertEquals(0xFF211A2D.toInt(), argb(OmniColors.Plum2))
        assertEquals(0xFF2C2339.toInt(), argb(OmniColors.Plum3))
        assertEquals(0xFF2F2640.toInt(), argb(OmniColors.Line))
        assertEquals(0xFFF3EEFB.toInt(), argb(OmniColors.Fog))
        assertEquals(0xFFA99CBD.toInt(), argb(OmniColors.Haze))
        assertEquals(0xFFC4A5FF.toInt(), argb(OmniColors.Lilac))
        assertEquals(0xFF8B5CF6.toInt(), argb(OmniColors.Violet))
        assertEquals(0xFFD946EF.toInt(), argb(OmniColors.Orchid))
    }
}
