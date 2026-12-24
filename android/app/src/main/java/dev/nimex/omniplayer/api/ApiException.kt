package dev.nimex.omniplayer.api

/** Error devuelto por el servidor (`{ "error": "mensaje" }`) con su código HTTP. */
open class ApiException(val status: Int, message: String) : Exception(message)

/** El servidor no reconoce la sesión (401). */
class UnauthorizedException(message: String = "Sesión no válida") : ApiException(401, message)
