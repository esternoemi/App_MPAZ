package com.mpazpro3.app.data.remote

import com.mpazpro3.app.model.Asignatura
import com.mpazpro3.app.model.EstadoAprobacion
import com.mpazpro3.app.model.Perfil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Pruebas de los mapeadores DTO <-> modelo.
 *
 * Casos que debe cubrir (usa los datos de ejemplo de DatosIniciales para armar los objetos):
 *  1. Contenido: contenido.aDto().aDominio() == contenido, con codigoOA nulo y con valor.
 *  2. Actividad: conserva alternativas (texto y esCorrecta), dificultad, orden y esEvaluacionFinal.
 *  3. Seguimiento: conserva material revisado, intentos usados, estado y la lista de respuestas.
 *  4. Informe: conserva fortalezas, aspectos a reforzar y estado (BORRADOR / VALIDADO).
 *  5. Usuario: UsuarioDto("U1", ..., perfil = "DOCENTE").aDominio("hash") -> Perfil.DOCENTE con el hash recibido.
 *  6. Un valor desconocido (asignatura = "ARTE", estado = "ARCHIVADO") lanza IllegalArgumentException, y
 *     ApiResult.Exito(dto).transformar { it.aDominio() } la convierte en Error(0, ErroresApi.MSG_RESPUESTA_INVALIDA).
 */
class MapeadoresTest {

    @Test
    fun contenido_idaYVuelta() {
        for (codigo in listOf(null, "OA-1")) {
            val dto = ContenidoDto(
                id = "C1",
                nivel = "3° básico",
                asignatura = "MATEMATICA",
                unidad = "Unidad",
                objetivoAprendizaje = "Objetivo",
                codigoOA = codigo,
                ejeCurricular = "Eje",
                recursoReferencia = "R1",
                estado = "APROBADO",
                observacionUtp = "Ok"
            )
            assertEquals(dto, dto.aDominio().aDto())
        }
    }

    @Test
    fun actividad_conservaLasAlternativas() {
        val dto = ActividadDto(
            id = "A1",
            contenidoId = "C1",
            enunciado = "¿Cuál?",
            alternativas = listOf(
                AlternativaDto("Sí", true),
                AlternativaDto("No", false)
            ),
            dificultad = "MEDIO",
            orden = 2,
            esEvaluacionFinal = true
        )
        assertEquals(dto, dto.aDominio().aDto())
    }

    @Test
    fun seguimiento_conservaLasRespuestas() {
        val dto = SeguimientoDto(
            estudianteId = "E1",
            contenidoId = "C1",
            materialRevisado = true,
            intentosEvaluacionUsados = 2,
            estado = "EN_PROGRESO",
            respuestas = listOf(
                RespuestaDto("A1", 0, true, 1, 123L)
            )
        )
        assertEquals(dto, dto.aDominio().aDto())
    }

    @Test
    fun informe_conservaListasYEstado() {
        val dto = InformeDto(
            id = "I1",
            estudianteId = "E1",
            rendimiento = "Alto",
            fortalezas = listOf("Lectura"),
            aspectosAReforzar = listOf("Cálculo"),
            fecha = "2026-11-29",
            estado = "VALIDADO"
        )
        assertEquals(dto, dto.aDominio().aDto())
    }

    @Test
    fun usuario_usaElHashRecibidoYElPerfil() {
        val usuario = UsuarioDto("U1", "Docente", "docente", "DOCENTE", "3°A")
            .aDominio("hash")
        assertEquals(Perfil.DOCENTE, usuario.perfil)
        assertEquals("hash", usuario.claveHash)
    }

    @Test
    fun valorDesconocido_esRespuestaInvalida() {
        assertThrows(IllegalArgumentException::class.java) {
            ContenidoDto(asignatura = "ARTE").aDominio()
        }
        assertThrows(IllegalArgumentException::class.java) {
            ContenidoDto(estado = "ARCHIVADO").aDominio()
        }
        val dto = ContenidoDto(asignatura = "ARTE")
        assertEquals(
            ApiResult.Error(0, ErroresApi.MSG_RESPUESTA_INVALIDA),
            ApiResult.Exito(dto).transformar { it.aDominio() }
        )
    }
}
