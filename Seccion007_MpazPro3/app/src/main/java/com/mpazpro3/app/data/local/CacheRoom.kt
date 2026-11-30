package com.mpazpro3.app.data.local

import com.mpazpro3.app.data.CacheLocal
import com.mpazpro3.app.data.Instantanea
import com.mpazpro3.app.data.RespuestaLocal
import com.mpazpro3.app.model.Asignacion
import com.mpazpro3.app.model.Contenido
import com.mpazpro3.app.model.InformeDocente
import com.mpazpro3.app.model.SeguimientoAvance
import com.mpazpro3.app.model.Usuario
import androidx.room.withTransaction
import com.mpazpro3.app.model.EstadoAvance
import com.mpazpro3.app.model.EstadoAprobacion
import com.mpazpro3.app.domain.ReglasDesafio

/**
 * Copia local de los datos del servidor en Room. Sirve de caché de lectura (la interfaz observa
 * estas tablas) y de respaldo cuando no hay conexión.
 *
 * Ya existen, para que los uses: los DAO con las consultas de borrado (borrarTodos, borrarTodas,
 * borrarAlternativas, borrarActividades, borrarDelCurso, borrarDe), los mapeos entidad <-> modelo
 * (aEntidad, aDominio, alternativasAEntidad, respuestasAEntidad) y db.withTransaction { }.
 *
 * Cuidado con las claves foráneas: borrar o reemplazar una fila de "contenidos" borra en cascada sus
 * recursos, actividades, asignaciones y seguimientos. Por eso los contenidos ya existentes se actualizan
 * con actualizarEstado (UPDATE) y no con insertarTodos (REPLACE).
 */
class CacheRoom(private val db: AppDatabase) : CacheLocal {

    /**
     * TODO(E3-6a) Reemplaza todo el contenido de la copia, de forma atómica.
     *
     * Archivo: este. Qué hacer, dentro de UNA transacción (db.withTransaction): borrar primero los hijos
     * (respuestas, seguimientos, informes, asignaciones, alternativas, actividades, recursos) y luego contenidos
     * y estudiantes; después insertar, en este orden: estudiantes, contenidos, recursos, actividades, alternativas,
     * asignaciones, seguimientos, respuestas e informes de la [instantanea].
     * Aceptación: si un insert falla a la mitad, la copia anterior queda intacta (transacción); después de
     * reemplazarTodo las tablas contienen exactamente lo recibido (ni más ni menos).
     */
    override suspend fun reemplazarTodo(instantanea: Instantanea) {
        db.withTransaction {
            db.respuestaDao().borrarTodas()
            db.seguimientoDao().borrarTodos()
            db.informeDao().borrarTodos()
            db.asignacionDao().borrarTodas()
            db.actividadDao().borrarAlternativas()
            db.actividadDao().borrarActividades()
            db.recursoDao().borrarTodos()
            db.contenidoDao().borrarTodos()
            db.estudianteDao().borrarTodos()

            db.estudianteDao().insertarTodos(instantanea.estudiantes.map { it.aEntidad() })
            db.contenidoDao().insertarTodos(instantanea.contenidos.map { it.aEntidad() })
            db.recursoDao().insertarTodos(instantanea.recursos.map { it.aEntidad() })
            val actividades = instantanea.actividades
            db.actividadDao().insertarActividades(actividades.map { it.aEntidad() })
            db.actividadDao().insertarAlternativas(
                actividades.flatMap { it.alternativasAEntidad() }
            )
            db.asignacionDao().insertarTodas(instantanea.asignaciones.map { it.aEntidad() })
            db.seguimientoDao().insertarTodos(instantanea.seguimientos.map { it.aEntidad() })
            db.respuestaDao().insertarTodas(
                instantanea.seguimientos.flatMap { it.respuestasAEntidad() }
            )
            db.informeDao().let { dao ->
                instantanea.informes.forEach { dao.guardar(it.aEntidad()) }
            }
        }
    }

    /**
     * TODO(E3-6b) Actualiza estado y observación de un contenido sin tocar lo que depende de él.
     *
     * Qué hacer: dentro de una transacción, si el contenido no existe en Room insertarlo; si existe,
     * db.contenidoDao().actualizarEstado(id, estado.name, observacionUtp).
     * Aceptación: aprobar un contenido asignado no borra sus recursos, actividades ni asignaciones.
     */
    override suspend fun guardarContenido(contenido: Contenido) {
        db.withTransaction {
            val existente = db.contenidoDao().porId(contenido.id)
            if (existente == null) {
                db.contenidoDao().insertarTodos(listOf(contenido.aEntidad()))
            } else {
                db.contenidoDao().actualizarEstado(
                    contenido.id,
                    contenido.estado.name,
                    contenido.observacionUtp
                )
            }
        }
    }

    /**
     * TODO(E3-6c) Reemplaza las asignaciones de un curso.
     *
     * Qué hacer: en una transacción, borrar las del curso (borrarDelCurso) e insertar las recibidas cuyo
     * contenido exista en Room (si no, la clave foránea fallaría).
     * Aceptación: reasignar con otro máximo de intentos deja una sola fila por contenido y curso.
     */
    override suspend fun guardarAsignaciones(curso: String, asignaciones: List<Asignacion>) {
        db.withTransaction {
            db.asignacionDao().borrarDelCurso(curso)
            val validas = asignaciones
                .distinctBy { it.contenidoId }
                .filter { db.contenidoDao().porId(it.contenidoId) != null }
            db.asignacionDao().insertarTodas(validas.map { it.aEntidad() })
        }
    }

    /**
     * TODO(E3-6d) Reemplaza el seguimiento de un estudiante en un contenido junto con todas sus respuestas.
     *
     * Qué hacer: en una transacción, si existen el estudiante y el contenido: guardar el seguimiento, borrar sus
     * respuestas (respuestaDao().borrarDe) e insertar las recibidas cuya actividad exista.
     * Aceptación: guardar dos veces el mismo seguimiento no duplica respuestas.
     */
    override suspend fun guardarSeguimiento(seguimiento: SeguimientoAvance) {
        db.withTransaction {
            val estudianteExiste = db.estudianteDao().porId(seguimiento.estudianteId) != null
            val contenidoExiste = db.contenidoDao().porId(seguimiento.contenidoId) != null
            if (estudianteExiste && contenidoExiste) {
                db.seguimientoDao().guardar(seguimiento.aEntidad())
                db.respuestaDao().borrarDe(seguimiento.estudianteId, seguimiento.contenidoId)
                val respuestasValidas = seguimiento.respuestas.filter {
                    db.actividadDao().porId(it.actividadId) != null
                }.map { respuesta ->
                    RespuestaEntity(
                        estudianteId = seguimiento.estudianteId,
                        actividadId = respuesta.actividadId,
                        contenidoId = seguimiento.contenidoId,
                        alternativaElegida = respuesta.alternativaElegida,
                        esCorrecta = respuesta.esCorrecta,
                        numeroIntento = respuesta.numeroIntento,
                        fecha = respuesta.fecha
                    )
                }
                db.respuestaDao().insertarTodas(respuestasValidas)
            }
        }
    }

    /**
     * TODO(E3-6e) Guarda (inserta o reemplaza) un informe si existe el estudiante al que pertenece.
     * Aceptación: validar un informe cambia su estado en Room sin crear un segundo informe.
     */
    override suspend fun guardarInforme(informe: InformeDocente) {
        db.withTransaction {
            if (db.estudianteDao().porId(informe.estudianteId) != null) {
                db.informeDao().guardar(informe.aEntidad())
            }
        }
    }

    /**
     * TODO(E3-8a) Guarda al usuario que ingresó, para poder ingresar sin conexión la próxima vez.
     * Qué hacer: db.usuarioDao().insertarTodos(listOf(usuario.aEntidad())).
     */
    override suspend fun guardarUsuario(usuario: Usuario) {
        db.usuarioDao().insertarTodos(listOf(usuario.aEntidad()))
    }

    /**
     * TODO(E3-8b) Ingreso sin conexión: usuario ya normalizado (minúsculas, sin espacios) y SHA-256 de la clave.
     * Qué hacer: db.usuarioDao().buscarPorCredenciales(usuarioNormalizado, claveHash)?.aDominio().
     * Aceptación: un usuario con clave equivocada devuelve null.
     */
    override suspend fun autenticarLocal(usuarioNormalizado: String, claveHash: String): Usuario? =
        db.usuarioDao().buscarPorCredenciales(usuarioNormalizado, claveHash)?.aDominio()

    // ---- Respaldo sin conexión (opcional: se reenvía al servidor cuando vuelve la red) ----

    /**
     * TODO(E3-8c) (avanzado) Marca el material como revisado de forma provisional; false si el contenido no está
     * asignado al estudiante (o ya no está APROBADO). Reglas: igual que MpazProRepositorio.confirmarMaterialRevisado.
     */
    override suspend fun marcarMaterialLocal(estudianteId: String, contenidoId: String): Boolean =
        db.withTransaction {
            val estudiante = db.estudianteDao().porId(estudianteId) ?: return@withTransaction false
            val contenido = db.contenidoDao().porId(contenidoId) ?: return@withTransaction false
            if (contenido.estado != EstadoAprobacion.APROBADO.name) return@withTransaction false
            if (db.asignacionDao().buscar(estudiante.curso, contenidoId) == null) {
                return@withTransaction false
            }
            val actual = db.seguimientoDao().buscar(estudianteId, contenidoId)
                ?: SeguimientoEntity(
                    estudianteId = estudianteId,
                    contenidoId = contenidoId,
                    materialRevisado = false,
                    intentosEvaluacionUsados = 0,
                    estado = EstadoAvance.NO_INICIADO.name
                )
            val estado = if (actual.estado == EstadoAvance.NO_INICIADO.name) {
                EstadoAvance.EN_PROGRESO.name
            } else {
                actual.estado
            }
            db.seguimientoDao().guardar(actual.copy(materialRevisado = true, estado = estado))
            true
        }

    /**
     * TODO(E3-8d) (avanzado) Registro provisional de una respuesta a un desafío hecha sin conexión; null si la
     * actividad, la alternativa o la asignación no son válidas. Reglas: igual que MpazProRepositorio.responderDesafio.
     */
    override suspend fun registrarRespuestaLocal(estudianteId: String, actividadId: String, alternativa: Int): RespuestaLocal? =
        db.withTransaction {
            val estudiante = db.estudianteDao().porId(estudianteId) ?: return@withTransaction null
            val actividad = db.actividadDao().porId(actividadId)?.aDominio()
                ?: return@withTransaction null
            val correcta = ReglasDesafio.esRespuestaCorrecta(actividad, alternativa)
                ?: return@withTransaction null
            if (actividad.esEvaluacionFinal) return@withTransaction null
            val contenido = db.contenidoDao().porId(actividad.contenidoId) ?: return@withTransaction null
            if (contenido.estado != EstadoAprobacion.APROBADO.name) return@withTransaction null
            if (db.asignacionDao().buscar(estudiante.curso, actividad.contenidoId) == null) {
                return@withTransaction null
            }

            val numeroIntento = db.respuestaDao()
                .ultimoIntento(estudianteId, actividadId) + 1
            db.respuestaDao().insertar(
                RespuestaEntity(
                    estudianteId = estudianteId,
                    actividadId = actividadId,
                    contenidoId = actividad.contenidoId,
                    alternativaElegida = alternativa,
                    esCorrecta = correcta,
                    numeroIntento = numeroIntento,
                    fecha = System.currentTimeMillis()
                )
            )
            val actual = db.seguimientoDao().buscar(estudianteId, actividad.contenidoId)
                ?: SeguimientoEntity(
                    estudianteId = estudianteId,
                    contenidoId = actividad.contenidoId,
                    materialRevisado = false,
                    intentosEvaluacionUsados = 0,
                    estado = EstadoAvance.NO_INICIADO.name
                )
            val estado = if (actual.estado == EstadoAvance.NO_INICIADO.name) {
                EstadoAvance.EN_PROGRESO.name
            } else {
                actual.estado
            }
            db.seguimientoDao().guardar(actual.copy(estado = estado))
            RespuestaLocal(correcta, actividad.contenidoId)
        }
}
