package com.mpazpro3.app.data.remote

import com.mpazpro3.app.model.Actividad
import com.mpazpro3.app.model.Alternativa
import com.mpazpro3.app.model.Asignacion
import com.mpazpro3.app.model.Asignatura
import com.mpazpro3.app.model.Contenido
import com.mpazpro3.app.model.Dificultad
import com.mpazpro3.app.model.EstadoAprobacion
import com.mpazpro3.app.model.EstadoAvance
import com.mpazpro3.app.model.EstadoValidacion
import com.mpazpro3.app.model.Estudiante
import com.mpazpro3.app.model.InformeDocente
import com.mpazpro3.app.model.Perfil
import com.mpazpro3.app.model.RecursoDidactico
import com.mpazpro3.app.model.RespuestaEstudiante
import com.mpazpro3.app.model.SeguimientoAvance
import com.mpazpro3.app.model.Usuario

/*
 * TODO(E3-4) Mapeadores DTO <-> modelo de dominio.
 *
 * Archivo: este. Dos funciones ya están hechas como ejemplo (Estudiante y Asignacion, en ambos sentidos);
 * completa las demás. Reglas:
 *  - Copiar campo a campo (los nombres coinciden con el JSON del servidor; ver Dtos.kt y los modelos de model/).
 *  - Los textos que representan enumeraciones (perfil, asignatura, estado, dificultad) se convierten con
 *    valueOf(...) al leer y con .name al escribir. Un valor desconocido lanza IllegalArgumentException: no la
 *    captures aquí; ApiResult.transformar la convierte en un Error "respuesta inválida" (MSG_RESPUESTA_INVALIDA).
 *  - Las alternativas de una actividad y las respuestas de un seguimiento son listas: mapear cada elemento.
 *  - El servidor nunca envía el hash de la clave: UsuarioDto.aDominio recibe el hash calculado por la app.
 * Aceptación: para cada tipo, dto.aDominio().aDto() == dto (ida y vuelta sin pérdidas) y un estado
 * inexistente (por ejemplo "ARCHIVADO") lanza IllegalArgumentException.
 */

// ---- DTO -> dominio ------------------------------------------------------------------------

/** El servidor no envía el hash de la clave; la app lo calcula con la clave escrita (para el ingreso sin conexión). */
fun UsuarioDto.aDominio(claveHash: String): Usuario = Usuario(
    id = id,
    nombre = nombre,
    usuario = usuario,
    claveHash = claveHash,
    perfil = Perfil.valueOf(perfil),
    curso = curso
)

// Ejemplo ya resuelto:
fun EstudianteDto.aDominio() = Estudiante(id = id, nombreFicticio = nombreFicticio, curso = curso)

fun ContenidoDto.aDominio(): Contenido = Contenido(
    id = id,
    nivel = nivel,
    asignatura = Asignatura.valueOf(asignatura),
    unidad = unidad,
    objetivoAprendizaje = objetivoAprendizaje,
    codigoOA = codigoOA,
    ejeCurricular = ejeCurricular,
    recursoReferencia = recursoReferencia,
    estado = EstadoAprobacion.valueOf(estado),
    observacionUtp = observacionUtp
)

fun RecursoDto.aDominio(): RecursoDidactico = RecursoDidactico(
    id = id,
    contenidoId = contenidoId,
    titulo = titulo,
    explicacion = explicacion,
    ejemplo = ejemplo,
    instrucciones = instrucciones,
    descripcionImagen = descripcionImagen,
    audioDisponible = audioDisponible
)

fun ActividadDto.aDominio(): Actividad = Actividad(
    id = id,
    contenidoId = contenidoId,
    enunciado = enunciado,
    alternativas = alternativas.map { Alternativa(it.texto, it.esCorrecta) },
    dificultad = Dificultad.valueOf(dificultad),
    orden = orden,
    esEvaluacionFinal = esEvaluacionFinal
)

// Ejemplo ya resuelto:
fun AsignacionDto.aDominio() = Asignacion(
    id = id, curso = curso, contenidoId = contenidoId, maxIntentosEvaluacion = maxIntentosEvaluacion
)

fun RespuestaDto.aDominio(): RespuestaEstudiante = RespuestaEstudiante(
    actividadId = actividadId,
    alternativaElegida = alternativaElegida,
    esCorrecta = esCorrecta,
    numeroIntento = numeroIntento,
    fecha = fecha
)

fun SeguimientoDto.aDominio(): SeguimientoAvance = SeguimientoAvance(
    estudianteId = estudianteId,
    contenidoId = contenidoId,
    respuestas = respuestas.map { it.aDominio() },
    intentosEvaluacionUsados = intentosEvaluacionUsados,
    estado = EstadoAvance.valueOf(estado),
    materialRevisado = materialRevisado
)

fun InformeDto.aDominio(): InformeDocente = InformeDocente(
    id = id,
    estudianteId = estudianteId,
    rendimiento = rendimiento,
    fortalezas = fortalezas,
    aspectosAReforzar = aspectosAReforzar,
    fecha = fecha,
    estado = EstadoValidacion.valueOf(estado)
)

// ---- Dominio -> DTO ------------------------------------------------------------------------

fun Usuario.aDto(): UsuarioDto = UsuarioDto(
    id = id,
    nombre = nombre,
    usuario = usuario,
    perfil = perfil.name,
    curso = curso
)

// Ejemplo ya resuelto:
fun Estudiante.aDto() = EstudianteDto(id = id, nombreFicticio = nombreFicticio, curso = curso)

fun Contenido.aDto(): ContenidoDto = ContenidoDto(
    id = id,
    nivel = nivel,
    asignatura = asignatura.name,
    unidad = unidad,
    objetivoAprendizaje = objetivoAprendizaje,
    codigoOA = codigoOA,
    ejeCurricular = ejeCurricular,
    recursoReferencia = recursoReferencia,
    estado = estado.name,
    observacionUtp = observacionUtp
)

fun RecursoDidactico.aDto(): RecursoDto = RecursoDto(
    id = id,
    contenidoId = contenidoId,
    titulo = titulo,
    explicacion = explicacion,
    ejemplo = ejemplo,
    instrucciones = instrucciones,
    descripcionImagen = descripcionImagen,
    audioDisponible = audioDisponible
)

fun Actividad.aDto(): ActividadDto = ActividadDto(
    id = id,
    contenidoId = contenidoId,
    enunciado = enunciado,
    alternativas = alternativas.map { AlternativaDto(it.texto, it.esCorrecta) },
    dificultad = dificultad.name,
    orden = orden,
    esEvaluacionFinal = esEvaluacionFinal
)

// Ejemplo ya resuelto:
fun Asignacion.aDto() = AsignacionDto(
    id = id, curso = curso, contenidoId = contenidoId, maxIntentosEvaluacion = maxIntentosEvaluacion
)

fun RespuestaEstudiante.aDto(): RespuestaDto = RespuestaDto(
    actividadId = actividadId,
    alternativaElegida = alternativaElegida,
    esCorrecta = esCorrecta,
    numeroIntento = numeroIntento,
    fecha = fecha
)

fun SeguimientoAvance.aDto(): SeguimientoDto = SeguimientoDto(
    estudianteId = estudianteId,
    contenidoId = contenidoId,
    materialRevisado = materialRevisado,
    intentosEvaluacionUsados = intentosEvaluacionUsados,
    estado = estado.name,
    respuestas = respuestas.map { it.aDto() }
)

fun InformeDocente.aDto(): InformeDto = InformeDto(
    id = id,
    estudianteId = estudianteId,
    rendimiento = rendimiento,
    fortalezas = fortalezas,
    aspectosAReforzar = aspectosAReforzar,
    fecha = fecha,
    estado = estado.name
)
