package com.mpazpro3.app.data

import com.mpazpro3.app.data.remote.ColaPendientesMemoria
import com.mpazpro3.app.data.remote.FuenteRemota
import com.mpazpro3.app.data.remote.SesionApi
import com.mpazpro3.app.data.remote.*
import com.mpazpro3.app.model.*
import com.mpazpro3.app.domain.ReglasAcceso
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas del repositorio contra un ApiService falso: la API manda y Room (aquí una copia en
 * memoria) la sigue. Se completan en la Parte 4, después de E3-6 a E3-9. Las utilidades FakeApiService,
 * FakeCacheLocal, FakeConectividad y errorServidor(...) están en Fakes.kt (ya hechas).
 *
 * Patrón de cada caso:
 *   api.programar("contenidos") { listOf(...) }        // lo que responde el servidor (o lanza errorServidor(409, "...", "campo"))
 *   sesion.token = "tok-123"                           // sesión iniciada
 *   val r = repo.aprobarContenido("C1", "ok")          // acción
 *   assertEquals(...) y comprobar cache.contenidos / api.cantidad("aprobarContenido")
 *
 * Casos que debe cubrir:
 *  1.  sincronizar con el servidor encendido: la copia local queda con exactamente lo recibido (cache.reemplazos == 1) y estado Ok.
 *  2.  sincronizar sin red (red.hayRed = false): no llama a la API, no toca la copia, estado SinConexion.
 *  3.  sincronizar con un endpoint que responde 500: estado Error y la copia NO se reemplaza (nada a medias).
 *  4.  sincronizar como UTP no pide estudiantes ni informes; como estudiante no pide informes.
 *  5.  iniciarSesion correcto: guarda el token en la sesión y el usuario en la copia local; enLinea = true.
 *  6.  iniciarSesion con clave incorrecta (401): Rechazado con el mensaje del servidor y sin token.
 *  7.  iniciarSesion sin red y usuario ya guardado: ingresa con enLinea = false y sin token; sin usuario guardado: Falla.
 *  8.  aprobarContenido que el servidor rechaza con 409 (RN-04): Resultado.error con el mensaje del servidor y la copia no cambia.
 *  9.  aprobarContenido correcto: Resultado.ok y la copia refleja el nuevo estado.
 *  10. rechazarContenido sin motivo: error inmediato y api.cantidad("rechazarContenido") == 0.
 *  11. asignarAlCurso con un contenido no autorizado (409): error con el mensaje y sin cambios en la copia.
 *  12. enviarEvaluacion sin intentos restantes (409, RN-03): error con el mensaje del servidor; sin red: nunca se registra el intento.
 *  13. responderDesafio correcto devuelve esCorrecta del servidor; con error del servidor devuelve null y el mensaje.
 *  14. generarInforme de un informe ya validado (409): error con el mensaje; validarInforme correcto refleja el estado VALIDADO.
 *  15. cerrarSesion limpia el token aunque el servidor no responda.
 *  16. (avanzado) material revisado sin red: queda en la cola de pendientes (cola.todas().size == 1) y se informa.
 */
class RepositorioSincronizadoTest {

    private val api = FakeApiService()
    private val cache = FakeCacheLocal()
    private val cola = ColaPendientesMemoria()
    private val red = FakeConectividad()
    private val sesion = SesionApi()
    private val repo = RepositorioSincronizado(FuenteRemota({ api }, red, sesion), cache, cola, red, sesion)

    private fun programarDescarga(
        perfil: Perfil,
        contenidos: List<ContenidoDto> = emptyList(),
        recursos: List<RecursoDto> = emptyList(),
        actividades: List<ActividadDto> = emptyList(),
        asignaciones: List<AsignacionDto> = emptyList(),
        estudiantes: List<EstudianteDto> = emptyList(),
        seguimientos: List<SeguimientoDto> = emptyList(),
        informes: List<InformeDto> = emptyList()
    ) {
        api.programar("contenidos") { contenidos }
        api.programar("recursos") { recursos }
        api.programar("actividades") { actividades }
        api.programar("asignaciones") { asignaciones }
        if (perfil != Perfil.UTP) {
            api.programar("estudiantes") { estudiantes }
            api.programar("seguimientos") { seguimientos }
        }
        if (perfil == Perfil.DOCENTE) {
            api.programar("informes") { informes }
        }
    }

    @Test
    fun sincronizar_conServidor_reemplazaLaCopia() {
        runTest {
            sesion.token = "tok"
            programarDescarga(
                Perfil.DOCENTE,
                contenidos = listOf(
                    ContenidoDto(
                        id = "C1",
                        asignatura = "MATEMATICA",
                        unidad = "U1",
                        objetivoAprendizaje = "OA",
                        ejeCurricular = "E",
                        recursoReferencia = "R",
                        estado = "APROBADO"
                    )
                )
            )
            val estado = repo.sincronizar(
                Usuario("U1", "Docente", "docente", "hash", Perfil.DOCENTE, "3°A")
            )
            assertTrue(estado is EstadoSync.Ok)
            assertEquals(1, cache.reemplazos)
            assertEquals(1, cache.instantanea?.contenidos?.size)
        }
    }

    @Test
    fun sincronizar_sinRed_conservaLaCopia() {
        runTest {
            sesion.token = "tok"
            red.hayRed = false
            val estado = repo.sincronizar(
                Usuario("U1", "Usuario", "user", "hash", Perfil.UTP)
            )
            assertTrue(estado is EstadoSync.SinConexion)
            assertEquals(0, cache.reemplazos)
            assertEquals(0, api.llamadas.size)
        }
    }

    @Test
    fun sincronizar_conError500_noDejaCopiaAMedias() {
        runTest {
            sesion.token = "tok"
            api.programar("contenidos") { throw errorServidor(500, "Falla") }
            api.programar("recursos") { emptyList<RecursoDto>() }
            api.programar("actividades") { emptyList<ActividadDto>() }
            api.programar("asignaciones") { emptyList<AsignacionDto>() }
            val estado = repo.sincronizar(
                Usuario("U1", "UTP", "utp", "hash", Perfil.UTP)
            )
            assertTrue(estado is EstadoSync.Error)
            assertEquals(0, cache.reemplazos)
        }
    }

    @Test
    fun sincronizar_pideSoloLoQueElPerfilPuedeVer() {
        runTest {
            sesion.token = "tok"
            programarDescarga(Perfil.UTP)
            repo.sincronizar(Usuario("U1", "UTP", "utp", "hash", Perfil.UTP))
            assertEquals(0, api.cantidad("estudiantes"))
            assertEquals(0, api.cantidad("informes"))

            api.programar("estudiantes") { emptyList<EstudianteDto>() }
            api.programar("seguimientos") { emptyList<SeguimientoDto>() }
            repo.sincronizar(Usuario("E1", "Estudiante", "est", "hash", Perfil.ESTUDIANTE))
            assertTrue(api.cantidad("estudiantes") > 0)
            assertTrue(api.cantidad("seguimientos") > 0)
            assertEquals(0, api.cantidad("informes"))
        }
    }

    @Test
    fun iniciarSesion_correcto_guardaTokenYUsuario() {
        runTest {
            api.programar("login") {
                LoginResponse(
                    token = "tok-123",
                    usuario = UsuarioDto("U1", "UTP", "utp@mpazpro3.cl", "UTP", null)
                )
            }
            val resultado = repo.iniciarSesion(" utp@mpazpro3.cl ", "utp123")
            assertTrue(resultado is ResultadoLogin.Exito)
            assertTrue((resultado as ResultadoLogin.Exito).enLinea)
            assertEquals("tok-123", sesion.token)
            assertEquals(1, cache.usuarios.size)
        }
    }

    @Test
    fun iniciarSesion_claveIncorrecta_esRechazado() {
        runTest {
            api.programar("login") { throw errorServidor(401, "Usuario o clave incorrectos") }
            val resultado = repo.iniciarSesion("utp", "mala")
            assertTrue(resultado is ResultadoLogin.Rechazado)
            assertEquals("Usuario o clave incorrectos", (resultado as ResultadoLogin.Rechazado).mensaje)
            assertFalse(sesion.activa)
        }
    }

    @Test
    fun iniciarSesion_sinRed_usaLosDatosGuardados() {
        runTest {
            red.hayRed = false
            val hash = ReglasAcceso.hashClave("clave")
            val usuario = Usuario("U1", "Usuario", "user", hash, Perfil.ESTUDIANTE, "3°A")
            cache.guardarUsuario(usuario)

            val resultado = repo.iniciarSesion(" USER ", "clave")
            assertTrue(resultado is ResultadoLogin.Exito)
            val exito = resultado as ResultadoLogin.Exito
            assertFalse(exito.enLinea)
            assertFalse(sesion.activa)

            val falla = repo.iniciarSesion("otro", "clave")
            assertTrue(falla is ResultadoLogin.Falla)
        }
    }

    @Test
    fun aprobarContenido_conflicto409_muestraElMensajeDelServidor() {
        runTest {
            sesion.token = "tok"
            api.programar("aprobarContenido") {
                throw errorServidor(409, "Ya hay una unidad aprobada", "asignatura")
            }
            val resultado = repo.aprobarContenido("C2", "ok")
            assertFalse(resultado.exito)
            assertEquals("Ya hay una unidad aprobada", resultado.mensaje)
            assertEquals(0, cache.contenidos.size)
        }
    }

    @Test
    fun aprobarContenido_correcto_reflejaEnLaCopia() {
        runTest {
            sesion.token = "tok"
            api.programar("aprobarContenido") {
                ContenidoResponse(
                    mensaje = "Contenido aprobado",
                    contenido = ContenidoDto(
                        id = "C1",
                        asignatura = "MATEMATICA",
                        unidad = "U",
                        objetivoAprendizaje = "OA",
                        ejeCurricular = "E",
                        recursoReferencia = "R",
                        estado = "APROBADO"
                    )
                )
            }
            val resultado = repo.aprobarContenido("C1", "ok")
            assertTrue(resultado.exito)
            assertEquals("Contenido aprobado", resultado.mensaje)
            assertEquals(1, cache.contenidos.size)
            assertEquals(EstadoAprobacion.APROBADO, cache.contenidos.first().estado)
        }
    }

    @Test
    fun rechazarContenido_sinMotivo_noLlamaAlServidor() {
        runTest {
            sesion.token = "tok"
            val resultado = repo.rechazarContenido("C1", " ")
            assertFalse(resultado.exito)
            assertEquals(0, api.cantidad("rechazarContenido"))
        }
    }

    @Test
    fun asignarAlCurso_contenidoNoAutorizado_noCambiaLaCopia() {
        runTest {
            sesion.token = "tok"
            api.programar("asignar") {
                throw errorServidor(409, "Este contenido no está autorizado")
            }
            val resultado = repo.asignarAlCurso("3°A", listOf("C1"), 3)
            assertFalse(resultado.exito)
            assertEquals("Este contenido no está autorizado", resultado.mensaje)
            assertTrue(cache.asignaciones.isEmpty())
        }
    }

    @Test
    fun enviarEvaluacion_sinIntentos_oSinRed_noRegistraIntento() {
        runTest {
            sesion.token = "tok"
            api.programar("enviarEvaluacion") {
                throw errorServidor(409, "Ya no quedan intentos")
            }
            val conflicto = repo.enviarEvaluacion("E1", "C1", mapOf("A1" to 0))
            assertFalse(conflicto.exito)
            assertEquals("Ya no quedan intentos", conflicto.mensaje)
            assertEquals(0, cache.seguimientos.size)

            red.hayRed = false
            val sinRed = repo.enviarEvaluacion("E1", "C1", mapOf("A1" to 0))
            assertFalse(sinRed.exito)
            assertTrue(sinRed.mensaje!!.contains("No se registró ningún intento"))
        }
    }

    @Test
    fun responderDesafio_devuelveLoQueDiceElServidor() {
        runTest {
            sesion.token = "tok"
            api.programar("responderDesafio") {
                DesafioResponse(
                    esCorrecta = true,
                    numeroIntento = 1,
                    seguimiento = SeguimientoDto("E1", "C1", true, 0, "EN_PROGRESO", emptyList())
                )
            }
            val correcto = repo.responderDesafio("E1", "A1", 0)
            assertEquals(true, correcto.esCorrecta)

            api.programar("responderDesafio") {
                throw errorServidor(409, "Respuesta rechazada")
            }
            val error = repo.responderDesafio("E1", "A1", 1)
            assertNull(error.esCorrecta)
            assertEquals("Respuesta rechazada", error.mensaje)
        }
    }

    @Test
    fun informe_yaValidado_esConflicto() {
        runTest {
            sesion.token = "tok"
            api.programar("generarInforme") {
                throw errorServidor(409, "El informe ya está validado")
            }
            val conflicto = repo.generarInforme("E1")
            assertFalse(conflicto.exito)
            assertEquals("El informe ya está validado", conflicto.mensaje)

            api.programar("validarInforme") {
                InformeResponse(
                    mensaje = "Informe validado",
                    informe = InformeDto(
                        id = "I1",
                        estudianteId = "E1",
                        rendimiento = "Alto",
                        fortalezas = listOf("Lectura"),
                        aspectosAReforzar = emptyList(),
                        fecha = "2026-11-29",
                        estado = "VALIDADO"
                    )
                )
            }
            val validado = repo.validarInforme("I1")
            assertTrue(validado.exito)
            assertEquals(EstadoValidacion.VALIDADO, cache.informes.last().estado)
        }
    }

    @Test
    fun cerrarSesion_limpiaElTokenAunqueFalleElServidor() {
        runTest {
            sesion.token = "tok"
            api.programar("logout") { throw errorServidor(500, "Servidor caído") }
            repo.cerrarSesion()
            assertFalse(sesion.activa)
            assertTrue(repo.estado.value is EstadoSync.Inactivo)
        }
    }

    @Test
    fun materialSinConexion_quedaEnLaColaYSeInforma() = runTest {
        sesion.token = "tok"
        red.hayRed = false
        val resultado = repo.confirmarMaterialRevisado("E1", "C1")
        assertTrue(resultado.exito)
        assertTrue(resultado.mensaje!!.contains("sin conexión"))
        assertEquals(1, cola.todas().size)
        assertEquals(1, cache.materialesLocales.size)
    }
}
