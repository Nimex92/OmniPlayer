package dev.nimex.omniplayer.api

/** Error devuelto por el servidor (`{ "error": "mensaje" }`) con su código HTTP. */
open class ApiException(val status: Int, message: String) : Exception(message)

/** El servidor no reconoce la sesión (401). */
class UnauthorizedException(message: String = "Sesión no válida") : ApiException(401, message)

/** Aún no hay servidor configurado (no se ha iniciado sesión nunca). Cuenta como «sin red». */
class NoServerException : java.io.IOException("No hay ningún servidor configurado")
