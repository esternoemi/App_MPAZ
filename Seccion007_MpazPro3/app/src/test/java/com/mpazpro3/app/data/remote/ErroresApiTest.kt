package com.mpazpro3.app.data.remote

import com.google.gson.JsonSyntaxException
import com.mpazpro3.app.data.errorHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Pruebas puras (sin red) de ErroresApi y llamarApi.
 *
 * Casos que debe cubrir:
 *  1. mensajePorCodigo: 400, 401, 403, 404, 409, 422, 500 y un código raro (302) -> su constante MSG_*.
 *  2. errorDeCuerpo con {"error":"x","campo":"y"} -> Error(codigo, "x", "y").
 *  3. errorDeCuerpo con cuerpo vacío / null / HTML / JSON sin "error" -> mensaje genérico del código, sin lanzar.
 *  4. traducir(HttpException con cuerpo JSON) -> Error con el mensaje del servidor (usa errorHttp de Fakes.kt).
 *  5. traducir(SocketTimeoutException) -> SinConexion(MSG_TIEMPO_AGOTADO); traducir(IOException) / UnknownHostException -> SinConexion(MSG_SIN_CONEXION).
 *  6. traducir(JsonSyntaxException) -> Error(0, MSG_RESPUESTA_INVALIDA).
 *  7. traducir(ConexionNoPermitidaException("x")) -> Error(0, "x") y NO SinConexion.
 *  8. traducir(RuntimeException) -> Error(0, MSG_INESPERADO); traducir(CancellationException) la vuelve a lanzar.
 *  9. llamarApi { 5 } -> Exito(5); llamarApi { throw IOException() } -> SinConexion.
 */
class ErroresApiTest {

    @Test
    fun mensajePorCodigo_cubreLosCodigosDelContrato() {
        assertEquals(ErroresApi.MSG_SOLICITUD, ErroresApi.mensajePorCodigo(400))
        assertEquals(ErroresApi.MSG_SESION_EXPIRADA, ErroresApi.mensajePorCodigo(401))
        assertEquals(ErroresApi.MSG_SIN_PERMISO, ErroresApi.mensajePorCodigo(403))
        assertEquals(ErroresApi.MSG_NO_ENCONTRADO, ErroresApi.mensajePorCodigo(404))
        assertEquals(ErroresApi.MSG_CONFLICTO, ErroresApi.mensajePorCodigo(409))
        assertEquals(ErroresApi.MSG_DATOS_INVALIDOS, ErroresApi.mensajePorCodigo(422))
        assertEquals(ErroresApi.MSG_SERVIDOR, ErroresApi.mensajePorCodigo(500))
        assertEquals(ErroresApi.MSG_INESPERADO, ErroresApi.mensajePorCodigo(302))
    }

    @Test
    fun errorDeCuerpo_conJsonDelServidor_yConCuerposInvalidos() {
        assertEquals(
            ApiResult.Error(409, "x", "y"),
            ErroresApi.errorDeCuerpo(409, """{"error":"x","campo":"y"}""")
        )
        for (cuerpo in listOf(null, "", "<html>", """{"otro":"x"}""")) {
            assertEquals(
                ApiResult.Error(500, ErroresApi.MSG_SERVIDOR, null),
                ErroresApi.errorDeCuerpo(500, cuerpo)
            )
        }
    }

    @Test
    fun traducir_httpException_usaElCuerpoDelServidor() {
        val traducido = ErroresApi.traducir(errorHttp(409, """{"error":"Sin intentos","campo":"respuestas"}"""))
        assertEquals(ApiResult.Error(409, "Sin intentos", "respuestas"), traducido)
    }

    @Test
    fun traducir_timeout_sinRed_yFormato() {
        assertEquals(
            ApiResult.SinConexion(ErroresApi.MSG_TIEMPO_AGOTADO),
            ErroresApi.traducir(SocketTimeoutException())
        )
        assertEquals(
            ApiResult.SinConexion(ErroresApi.MSG_SIN_CONEXION),
            ErroresApi.traducir(IOException())
        )
        assertEquals(
            ApiResult.SinConexion(ErroresApi.MSG_SIN_CONEXION),
            ErroresApi.traducir(UnknownHostException())
        )
        assertEquals(
            ApiResult.Error(0, ErroresApi.MSG_RESPUESTA_INVALIDA),
            ErroresApi.traducir(JsonSyntaxException("mal"))
        )
    }

    @Test
    fun traducir_cancelacionSeRelanza_yLoInesperado() {
        assertEquals(
            ApiResult.Error(0, "x"),
            ErroresApi.traducir(ConexionNoPermitidaException("x"))
        )
        assertEquals(
            ApiResult.Error(0, ErroresApi.MSG_INESPERADO),
            ErroresApi.traducir(RuntimeException("x"))
        )
        try {
            ErroresApi.traducir(CancellationException("cancelada"))
            fail("La cancelación debía volver a lanzarse")
        } catch (_: CancellationException) {
        }
    }

    @Test
    fun llamarApi_exitoYError() {
        runBlocking {
            assertEquals(ApiResult.Exito(5), llamarApi { 5 })
            assertEquals(
                ApiResult.SinConexion(ErroresApi.MSG_SIN_CONEXION),
                llamarApi { throw IOException("caído") }
            )
        }
    }
}
