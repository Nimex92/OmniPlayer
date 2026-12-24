package dev.nimex.omniplayer.ui

/** «Buenos días, Nimex»: las mismas franjas que la web (noche hasta las 6, días hasta las 14, tardes hasta las 21). */
fun greeting(hour: Int, name: String?): String {
    val base = when {
        hour < 6 -> "Buenas noches"
        hour < 14 -> "Buenos días"
        hour < 21 -> "Buenas tardes"
        else -> "Buenas noches"
    }
    val n = name?.trim().orEmpty()
    return if (n.isEmpty()) base else "$base, $n"
}
