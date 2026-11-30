package com.mpazpro3.app.data.remote

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas del ApiService REAL (Retrofit + OkHttp + Gson) contra un servidor simulado (MockWebServer).
 * Se ejecutan como parte de la suite JVM después de configurar E3-2 y E3-3.
 *
 * Cada caso: encolar una respuesta en [servidor], llamar con [llamar] y comprobar el ApiResult y, cuando
 * corresponda, la petición recibida (servidor.takeRequest(): método, ruta, encabezados y cuerpo).
 *
 * Casos que debe cubrir (mínimo 15 entre este archivo y los demás de capa remota y repositorio):
 *  1.  salud: 200 {"estado":"ok",...} -> Exito y la ruta pedida es /health.
 *  2.  login: envía el cuerpo {"usuario":..,"clave":..} por POST /auth/login y lee token y usuario.
 *  3.  contenidos con filtros: ?asignatura=MATEMATICA llega en la ruta; lista vacía [] es Exito.
 *  4.  asignar: el curso va codificado en la ruta (PUT /cursos/3%C2%B0A/asignaciones) y el cuerpo lleva contenidoIds y maxIntentos.
 *  5.  con sesion.token = "abc" la petición lleva "Authorization: Bearer abc"; sin sesión no lleva el encabezado.
 *  6.  400 con {"error":"..."} -> Error(400, mensaje del servidor).
 *  7.  401 -> Error(401, ...) (sesión inválida).
 *  8.  403 sin cuerpo -> Error(403, ErroresApi.MSG_SIN_PERMISO).
 *  9.  404 -> Error(404, ...).
 *  10. 409 con {"error":"...","campo":"..."} -> Error(409, mensaje, campo) (reglas RN-02/03/04).
 *  11. 422 con campo -> Error(422, mensaje, campo).
 *  12. 500 con cuerpo HTML -> Error(500, ErroresApi.MSG_SERVIDOR) sin lanzar excepciones.
 *  13. 200 con JSON mal formado -> Error(0, ErroresApi.MSG_RESPUESTA_INVALIDA).
 *  14. timeout: respuesta con SocketPolicy.NO_RESPONSE y lecturaSeg = 1 -> SinConexion(ErroresApi.MSG_TIEMPO_AGOTADO).
 *  15. servidor apagado (servidor.shutdown()) -> SinConexion(ErroresApi.MSG_SIN_CONEXION).
 *  16. resultadosCsv devuelve el texto tal cual (ResponseBody.string()).
 *  17. http:// hacia un servidor público es rechazado por ProteccionHttpInterceptor sin enviar nada.
 */
class ApiServiceMockWebServerTest {

    private lateinit var servidor: MockWebServer
    private lateinit var sesion: SesionApi
    private lateinit var api: ApiService

    @Before
    fun preparar() {
        servidor = MockWebServer()
        servidor.start()
        sesion = SesionApi()
        // Tiempos cortos para que la prueba de timeout no se demore.
        api = ApiClient.crearServicio(servidor.url("/").toString(), sesion, conexionSeg = 2, lecturaSeg = 1)
    }

    @After
    fun cerrar() {
        servidor.shutdown()
    }

    private fun json(codigo: Int, cuerpo: String) = MockResponse()
        .setResponseCode(codigo)
        .setHeader("Content-Type", "application/json; charset=utf-8")
        .setBody(cuerpo)

    /** Ejecuta la llamada igual que lo hará el repositorio: sin excepciones, siempre un ApiResult. */
    private fun <T> llamar(bloque: suspend (ApiService) -> T): ApiResult<T> =
        runBlocking { llamarApi { bloque(api) } }

    @Test
    fun salud_leeElJson() {
        servidor.enqueue(json(200, """{"estado":"ok","servicio":"mpazpro3","version":"1.0","hora":"ahora"}"""))
        val resultado = llamar { it.salud() }
        val exito = resultado as ApiResult.Exito
        assertEquals("ok", exito.datos.estado)
        assertEquals("/health", servidor.takeRequest().path)
    }

    @Test
    fun login_enviaElCuerpoYDevuelveElToken() {
        servidor.enqueue(json(200, """{"token":"abc","usuario":{"id":"U1","nombre":"UTP","usuario":"utp","perfil":"UTP","curso":null}}"""))
        val resultado = llamar { it.login(LoginRequest("utp", "1234")) }
        val exito = resultado as ApiResult.Exito
        assertEquals("abc", exito.datos.token)
        assertEquals("UTP", exito.datos.usuario.perfil)
        val peticion = servidor.takeRequest()
        assertEquals("POST", peticion.method)
        assertEquals("/auth/login", peticion.path)
        assertTrue(peticion.body.readUtf8().contains("\"usuario\":\"utp\""))
    }

    @Test
    fun contenidos_conFiltro_yListaVacia() {
        servidor.enqueue(json(200, "[]"))
        val resultado = llamar { it.contenidos("MATEMATICA", null) }
        assertTrue(resultado is ApiResult.Exito)
        val peticion = servidor.takeRequest()
        assertTrue(peticion.path!!.contains("/contenidos"))
        assertTrue(peticion.path!!.contains("asignatura=MATEMATICA"))
    }

    @Test
    fun asignar_codificaElCursoYEnviaElCuerpo() {
        servidor.enqueue(json(200, """{"mensaje":"ok","asignaciones":[]}"""))
        val resultado = llamar {
            it.asignar("3°A", AsignarRequest(listOf("C1"), 3))
        }
        assertTrue(resultado is ApiResult.Exito)
        val peticion = servidor.takeRequest()
        assertEquals("PUT", peticion.method)
        assertTrue(peticion.path!!.contains("/cursos/"))
        assertTrue(peticion.path!!.contains("asignaciones"))
        val cuerpo = peticion.body.readUtf8()
        assertTrue(cuerpo.contains("\"contenidoIds\":[\"C1\"]"))
        assertTrue(cuerpo.contains("\"maxIntentos\":3"))
    }

    @Test
    fun conSesion_agregaElEncabezadoBearer_ySinSesionNo() {
        servidor.enqueue(json(200, """{"estado":"ok","servicio":"","version":"","hora":""}"""))
        sesion.token = "abc"
        assertTrue(llamar { it.salud() } is ApiResult.Exito)
        assertEquals("Bearer abc", servidor.takeRequest().getHeader("Authorization"))

        servidor.enqueue(json(200, """{"estado":"ok","servicio":"","version":"","hora":""}"""))
        sesion.limpiar()
        assertTrue(llamar { it.salud() } is ApiResult.Exito)
        assertEquals(null, servidor.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun error400_401_403_404_usanElMensajeDelServidorOElGenerico() {
        servidor.enqueue(json(400, """{"error":"Solicitud inválida"}"""))
        assertEquals(ApiResult.Error(400, "Solicitud inválida"), llamar { it.salud() })
        servidor.enqueue(json(401, """{}"""))
        assertEquals(ApiResult.Error(401, ErroresApi.MSG_SESION_EXPIRADA), llamar { it.salud() })
        servidor.enqueue(json(403, ""))
        assertEquals(ApiResult.Error(403, ErroresApi.MSG_SIN_PERMISO), llamar { it.salud() })
        servidor.enqueue(json(404, """{"error":"No existe"}"""))
        assertEquals(ApiResult.Error(404, "No existe"), llamar { it.salud() })
    }

    @Test
    fun error409_traeMensajeYCampo() {
        servidor.enqueue(json(409, """{"error":"Ya hay una unidad aprobada","campo":"asignatura"}"""))
        assertEquals(
            ApiResult.Error(409, "Ya hay una unidad aprobada", "asignatura"),
            llamar { it.salud() }
        )
    }

    @Test
    fun error422_conCampo() {
        servidor.enqueue(json(422, """{"error":"Dato incorrecto","campo":"clave"}"""))
        assertEquals(
            ApiResult.Error(422, "Dato incorrecto", "clave"),
            llamar { it.salud() }
        )
    }

    @Test
    fun error500_conHtml_usaElMensajeGenerico() {
        servidor.enqueue(json(500, "<html>"))
        assertEquals(ApiResult.Error(500, ErroresApi.MSG_SERVIDOR), llamar { it.salud() })
    }

    @Test
    fun cuerpoMalFormado_esRespuestaInvalida() {
        servidor.enqueue(json(200, "{no es json"))
        assertEquals(
            ApiResult.Error(0, ErroresApi.MSG_RESPUESTA_INVALIDA),
            llamar { it.salud() }
        )
    }

    @Test
    fun timeout_esSinConexionConMensajeDeTiempoAgotado() {
        servidor.enqueue(MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.NO_RESPONSE))
        assertEquals(
            ApiResult.SinConexion(ErroresApi.MSG_TIEMPO_AGOTADO),
            llamar { it.salud() }
        )
    }

    @Test
    fun servidorApagado_esSinConexion() {
        servidor.shutdown()
        assertEquals(
            ApiResult.SinConexion(ErroresApi.MSG_SIN_CONEXION),
            llamar { it.salud() }
        )
    }

    @Test
    fun resultadosCsv_devuelveElTexto() {
        val csv = "Curso;Estudiante ID;Estudiante\n3°A;E1;Estudiante 1"
        servidor.enqueue(MockResponse().setResponseCode(200)
            .setHeader("Content-Type", "text/csv")
            .setBody(csv))
        val resultado = llamar { it.resultadosCsv("3°A").string() }
        assertEquals(ApiResult.Exito(csv), resultado)
    }

    @Test
    fun httpHaciaServidorPublico_seRechazaSinEnviar() {
        val publica = ApiClient.crearServicio("http://ejemplo.com/", sesion)
        val resultado = runBlocking { llamarApi { publica.salud() } }
        assertTrue(resultado is ApiResult.Error)
        assertEquals(UrlServidor.MSG_HTTP_PUBLICO, (resultado as ApiResult.Error).mensaje)
    }
}
