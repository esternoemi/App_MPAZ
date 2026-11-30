package com.mpazpro3.app.data.remote

import com.mpazpro3.app.data.Instantanea
import com.mpazpro3.app.model.Perfil
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Fuente de datos remota: la única clase que habla con el ApiService. El repositorio le pide datos y
 * recibe siempre un ApiResult (nunca excepciones), ya con los textos de error en español.
 *
 * Se arma en AppContenedor y solo se usa en modo servidor (interruptor "Modo local" apagado).
 */
class FuenteRemota(
    private val api: () -> ApiService,
    private val conectividad: Conectividad,
    private val sesion: SesionApi
) {

    /**
     * TODO(E3-5a) Ejecuta una llamada a la API si hay red (y sesión, salvo en el login). Nunca lanza excepciones.
     *
     * Archivo: este. Qué hacer, en este orden:
     *  1. Si !conectividad.hayRed() -> ApiResult.SinConexion(ErroresApi.MSG_SIN_CONEXION) (sin intentar la llamada).
     *  2. Si [requiereSesion] y !sesion.activa -> ApiResult.SinConexion(ErroresApi.MSG_SIN_SESION_REMOTA).
     *  3. Si no, llamarApi { llamada(api()) }.
     * Aceptación: sin red, la llamada ni se intenta; con red y error 409 del servidor devuelve
     * ApiResult.Error(409, <mensaje del servidor>); en el login (requiereSesion = false) funciona sin token.
     */
    suspend fun <T> llamar(requiereSesion: Boolean = true, llamada: suspend (ApiService) -> T): ApiResult<T> {
        if (!conectividad.hayRed()) return ApiResult.SinConexion(ErroresApi.MSG_SIN_CONEXION)
        if (requiereSesion && !sesion.activa) {
            return ApiResult.SinConexion(ErroresApi.MSG_SIN_SESION_REMOTA)
        }
        return llamarApi { llamada(api()) }
    }

    /**
     * TODO(E3-5b) Descarga todo lo que el servidor entrega al perfil y lo devuelve ya convertido al modelo.
     *
     * Qué hacer: con [llamar], pedir contenidos, recursos, actividades y asignaciones a todos los perfiles; estudiantes y
     * seguimientos solo si el perfil NO es UTP; informes solo si es DOCENTE (el servidor responde 403 si no).
     * Convertir cada lista con los mapeadores (E3-4) usando ApiResult.transformar y armar una Instantanea.
     * Las siete peticiones son independientes: se pueden lanzar en paralelo con coroutineScope { async { ... } }.
     * Si alguna falla, devolver ese fallo (SinConexion o Error) y NO una copia a medias.
     * Aceptación: para un docente se hacen 7 peticiones, para un estudiante 6 y para UTP 4; si /informes
     * responde 500 el resultado es Error y no se entrega ninguna lista.
     */
    suspend fun descargarInstantanea(perfil: Perfil): ApiResult<Instantanea> = coroutineScope {
        val contenidos = async {
            llamar { it.contenidos(null, null) }.transformar { lista -> lista.map { dto -> dto.aDominio() } }
        }
        val recursos = async {
            llamar { it.recursos(null) }.transformar { lista -> lista.map { dto -> dto.aDominio() } }
        }
        val actividades = async {
            llamar { it.actividades(null, null) }.transformar { lista -> lista.map { dto -> dto.aDominio() } }
        }
        val asignaciones = async {
            llamar { it.asignaciones(null) }.transformar { lista -> lista.map { dto -> dto.aDominio() } }
        }
        val estudiantes = if (perfil != Perfil.UTP) async {
            llamar { it.estudiantes(null) }.transformar { lista -> lista.map { dto -> dto.aDominio() } }
        } else null
        val seguimientos = if (perfil != Perfil.UTP) async {
            llamar { it.seguimientos(null, null) }.transformar { lista -> lista.map { dto -> dto.aDominio() } }
        } else null
        val informes = if (perfil == Perfil.DOCENTE) async {
            llamar { it.informes(null) }.transformar { lista -> lista.map { dto -> dto.aDominio() } }
        } else null

        val contenidosResultado = contenidos.await()
        val contenidosDatos = when (contenidosResultado) {
            is ApiResult.Exito -> contenidosResultado.datos
            is ApiResult.Error -> return@coroutineScope contenidosResultado
            is ApiResult.SinConexion -> return@coroutineScope contenidosResultado
        }
        val recursosResultado = recursos.await()
        val recursosDatos = when (recursosResultado) {
            is ApiResult.Exito -> recursosResultado.datos
            is ApiResult.Error -> return@coroutineScope recursosResultado
            is ApiResult.SinConexion -> return@coroutineScope recursosResultado
        }
        val actividadesResultado = actividades.await()
        val actividadesDatos = when (actividadesResultado) {
            is ApiResult.Exito -> actividadesResultado.datos
            is ApiResult.Error -> return@coroutineScope actividadesResultado
            is ApiResult.SinConexion -> return@coroutineScope actividadesResultado
        }
        val asignacionesResultado = asignaciones.await()
        val asignacionesDatos = when (asignacionesResultado) {
            is ApiResult.Exito -> asignacionesResultado.datos
            is ApiResult.Error -> return@coroutineScope asignacionesResultado
            is ApiResult.SinConexion -> return@coroutineScope asignacionesResultado
        }

        val estudiantesDatos = if (estudiantes == null) emptyList() else {
            when (val resultado = estudiantes.await()) {
                is ApiResult.Exito -> resultado.datos
                is ApiResult.Error -> return@coroutineScope resultado
                is ApiResult.SinConexion -> return@coroutineScope resultado
            }
        }
        val seguimientosDatos = if (seguimientos == null) emptyList() else {
            when (val resultado = seguimientos.await()) {
                is ApiResult.Exito -> resultado.datos
                is ApiResult.Error -> return@coroutineScope resultado
                is ApiResult.SinConexion -> return@coroutineScope resultado
            }
        }
        val informesDatos = if (informes == null) emptyList() else {
            when (val resultado = informes.await()) {
                is ApiResult.Exito -> resultado.datos
                is ApiResult.Error -> return@coroutineScope resultado
                is ApiResult.SinConexion -> return@coroutineScope resultado
            }
        }

        ApiResult.Exito(
            Instantanea(
                contenidos = contenidosDatos,
                recursos = recursosDatos,
                actividades = actividadesDatos,
                asignaciones = asignacionesDatos,
                estudiantes = estudiantesDatos,
                seguimientos = seguimientosDatos,
                informes = informesDatos
            )
        )
    }
}
