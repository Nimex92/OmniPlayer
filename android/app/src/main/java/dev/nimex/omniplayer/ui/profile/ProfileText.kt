package dev.nimex.omniplayer.ui.profile

internal fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

/** «2 listas públicas · 0 escuchas este mes»; sin las escuchas (perfil de otra persona) solo la primera parte. */
fun profileLine(publicCount: Int, playsThisMonth: Int? = null): String {
    val lists = plural(publicCount, "lista pública", "listas públicas")
    return if (playsThisMonth == null) lists else "$lists · ${plural(playsThisMonth, "escucha", "escuchas")} este mes"
}
