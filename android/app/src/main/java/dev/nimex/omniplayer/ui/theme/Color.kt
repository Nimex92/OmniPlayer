package dev.nimex.omniplayer.ui.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

object OmniColors {
    val Ink = Color(0xFF0B0811)
    val Plum = Color(0xFF15101D)
    val Plum2 = Color(0xFF211A2D)
    val Plum3 = Color(0xFF2C2339)
    val Line = Color(0xFF2F2640)
    val Fog = Color(0xFFF3EEFB)
    val Haze = Color(0xFFA99CBD)
    val Lilac = Color(0xFFC4A5FF)
    val Violet = Color(0xFF8B5CF6)
    val Orchid = Color(0xFFD946EF)
}

/** Violeta → orquídea a 135° (de arriba-izquierda a abajo-derecha). */
val OmniGradient: Brush = Brush.linearGradient(
    colors = listOf(OmniColors.Violet, OmniColors.Orchid),
    start = Offset.Zero,
    end = Offset.Infinite,
)
