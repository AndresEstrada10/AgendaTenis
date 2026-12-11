package com.example.agendatenis.data.remote

import com.example.agendatenis.model.*
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

// --- Auth DTOs ---

@Serializable
data class SignInRequest(
    val email: String,
    val password: String
)

@Serializable
data class SignUpRequest(
    val email: String,
    val password: String,
    val data: Map<String, String> = emptyMap()
)

@Serializable
data class RefreshTokenRequest(
    @SerialName("refresh_token") val refreshToken: String
)

@Serializable
data class AuthUserDto(
    val id: String = "",
    val email: String? = null
)

@Serializable
data class AuthSessionResponse(
    val id: String? = null,
    @SerialName("access_token") val accessToken: String? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
    val user: AuthUserDto? = null
)

@Serializable
data class SupabaseErrorDto(
    val message: String? = null,
    val msg: String? = null,
    val error: String? = null,
    @SerialName("error_code") val errorCode: String? = null,
    @SerialName("error_description") val errorDescription: String? = null,
    val details: String? = null,
    val hint: String? = null,
    val code: String? = null
) {
    fun bestMessage(): String? {
        return listOfNotNull(errorDescription, message, msg, details, error)
            .firstOrNull { it.isNotBlank() }
    }
}

// --- Edge Function DTOs (gestionar-coach) ---

@Serializable
data class GestionarCoachRequestDto(
    val accion: String,
    @SerialName("usuario_id") val usuarioId: String? = null,
    val nombre: String,
    val correo: String,
    val contrasena: String? = null,
    val estado: String = "ACTIVO",
    @SerialName("es_coach_principal") val esCoachPrincipal: Boolean = false
)

@Serializable
data class GestionarCoachResponseDto(
    val usuario: UsuarioDto? = null,
    val error: String? = null
)

// --- Edge Function DTOs (enviar-recordatorios manual) ---

@Serializable
data class EnviarRecordatorioRequestDto(
    val origen: String = "manual_app",
    @SerialName("jugador_id") val jugadorId: String
)

@Serializable
data class EnviarRecordatorioResponseDto(
    val status: String? = null,
    val enviado: Boolean = false,
    @SerialName("jugador_id") val jugadorId: String? = null,
    val correo: String? = null,
    val tipo: String? = null,
    @SerialName("ciclo_fecha_pago") val cicloFechaPago: String? = null,
    @SerialName("proveedor_id") val proveedorId: String? = null,
    val mensaje: String? = null,
    val error: String? = null
)

// --- PostgREST Table DTOs ---

@Serializable
data class UsuarioDto(
    val id: String,
    @SerialName("auth_user_id") val authUserId: String? = null,
    val nombre: String,
    val correo: String,
    val rol: String,
    val estado: String = "ACTIVO",
    @SerialName("es_coach_principal") val esCoachPrincipal: Boolean = false
)

@Serializable
data class UsuarioUpdateDto(
    val nombre: String,
    val correo: String,
    val estado: String,
    @SerialName("es_coach_principal") val esCoachPrincipal: Boolean = false
)

@Serializable
data class CiudadDto(
    val id: String,
    val nombre: String
)

@Serializable
data class CanchaDto(
    val id: String,
    val nombre: String,
    val referencia: String? = null,
    @SerialName("ciudad_id") val ciudadId: String
)

@Serializable
data class JugadorDto(
    val id: String,
    val nombre: String,
    val telefono: String,
    val correo: String,
    @SerialName("fecha_inicio") val fechaInicio: String,
    @SerialName("valor_mensual") val valorMensual: Double,
    @SerialName("coach_id") val coachId: String,
    val estado: String = "ACTIVO"
)

@Serializable
data class HorarioDto(
    val id: String,
    @SerialName("coach_id") val coachId: String,
    @SerialName("cancha_id") val canchaId: String,
    @SerialName("dia_semana") val diaSemana: String,
    @SerialName("hora_inicio") val horaInicio: String,
    @SerialName("hora_fin") val horaFin: String,
    @SerialName("jugador_id") val jugadorId: String? = null,
    val estado: String = "ACTIVA",
    val notas: String? = null
)

@Serializable
data class AsignacionDto(
    val id: String,
    @SerialName("jugador_id") val jugadorId: String,
    @SerialName("horario_id") val horarioId: String
)

@Serializable
data class HistorialSesionDto(
    val id: String,
    @SerialName("horario_id") val horarioId: String? = null,
    @SerialName("jugador_id") val jugadorId: String,
    @SerialName("coach_id") val coachId: String,
    @SerialName("cancha_id") val canchaId: String? = null,
    @SerialName("dia_semana") val diaSemana: String,
    @SerialName("hora_inicio") val horaInicio: String,
    @SerialName("hora_fin") val horaFin: String,
    val motivo: String,
    val detalle: String? = null,
    @SerialName("registrado_en") val registradoEn: String? = null
)

@Serializable
data class PagoDto(
    val id: String,
    @SerialName("jugador_id") val jugadorId: String,
    val fecha: String,
    val monto: Double,
    val observacion: String? = null
)

@Serializable
data class ConfiguracionDto(
    @SerialName("usuario_id") val usuarioId: String,
    val tema: String = "CLARO",
    @SerialName("recordar_sesion") val recordarSesion: Boolean = true,
    @SerialName("dias_anticipacion") val diasAnticipacion: Int = 3,
    @SerialName("minutos_anticipacion_sesion") val minutosAnticipacionSesion: Int = 60
)

// --- Domain Mappers ---

private val PG_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

fun UsuarioDto.toDomain(): Usuario {
    val mappedRol = runCatching { Rol.valueOf(rol.uppercase()) }.getOrDefault(Rol.COACH)
    return Usuario(
        id = id,
        nombre = nombre,
        correo = correo,
        contrasena = "",
        rol = mappedRol,
        estado = runCatching { EstadoUsuario.valueOf(estado.uppercase()) }.getOrDefault(EstadoUsuario.ACTIVO),
        esCoachPrincipal = mappedRol == Rol.COACH && esCoachPrincipal
    )
}

fun CiudadDto.toDomain(): Ciudad = Ciudad(id = id, nombre = nombre)
fun Ciudad.toDto(): CiudadDto = CiudadDto(id = id, nombre = nombre)

fun CanchaDto.toDomain(): Cancha = Cancha(
    id = id,
    nombre = nombre,
    referencia = referencia,
    ciudadId = ciudadId
)
fun Cancha.toDto(): CanchaDto = CanchaDto(
    id = id,
    nombre = nombre,
    referencia = referencia,
    ciudadId = ciudadId
)

fun JugadorDto.toDomain(): Jugador = Jugador(
    id = id,
    nombre = nombre,
    telefono = telefono,
    correo = correo,
    fechaInicio = LocalDate.parse(fechaInicio.take(10)),
    valorMensual = valorMensual,
    coachId = coachId,
    estado = runCatching { EstadoJugador.valueOf(estado.uppercase()) }.getOrDefault(EstadoJugador.ACTIVO)
)

fun Jugador.toDto(): JugadorDto = JugadorDto(
    id = id,
    nombre = nombre,
    telefono = telefono,
    correo = correo,
    fechaInicio = fechaInicio.toString(),
    valorMensual = valorMensual,
    coachId = coachId,
    estado = estado.name
)

fun HorarioDto.toDomain(): Horario = Horario(
    id = id,
    coachId = coachId,
    canchaId = canchaId,
    diaSemana = runCatching { DiaSemana.valueOf(diaSemana.uppercase()) }.getOrDefault(DiaSemana.LUNES),
    horaInicio = LocalTime.parse(horaInicio.take(5)),
    horaFin = LocalTime.parse(horaFin.take(5)),
    jugadorId = jugadorId,
    estado = runCatching { EstadoHorario.valueOf(estado.uppercase()) }.getOrDefault(EstadoHorario.ACTIVA),
    notas = notas
)

fun Horario.toDto(): HorarioDto = HorarioDto(
    id = id,
    coachId = coachId,
    canchaId = canchaId,
    diaSemana = diaSemana.name,
    horaInicio = horaInicio.format(PG_TIME_FORMATTER),
    horaFin = horaFin.format(PG_TIME_FORMATTER),
    jugadorId = jugadorId,
    estado = estado.name,
    notas = notas
)

fun AsignacionDto.toDomain(): Asignacion = Asignacion(
    id = id,
    jugadorId = jugadorId,
    horarioId = horarioId
)

fun Asignacion.toDto(): AsignacionDto = AsignacionDto(
    id = id,
    jugadorId = jugadorId,
    horarioId = horarioId
)

fun HistorialSesionDto.toDomain(): HistorialSesion = HistorialSesion(
    id = id,
    horarioId = horarioId,
    jugadorId = jugadorId,
    coachId = coachId,
    canchaId = canchaId,
    diaSemana = runCatching { DiaSemana.valueOf(diaSemana.uppercase()) }.getOrDefault(DiaSemana.LUNES),
    horaInicio = LocalTime.parse(horaInicio.take(5)),
    horaFin = LocalTime.parse(horaFin.take(5)),
    motivo = runCatching { MotivoHistorialSesion.valueOf(motivo.uppercase()) }
        .getOrDefault(MotivoHistorialSesion.MODIFICADA),
    detalle = detalle,
    registradoEn = registradoEn.orEmpty()
)

fun HistorialSesion.toDto(): HistorialSesionDto = HistorialSesionDto(
    id = id,
    horarioId = horarioId,
    jugadorId = jugadorId,
    coachId = coachId,
    canchaId = canchaId,
    diaSemana = diaSemana.name,
    horaInicio = horaInicio.format(PG_TIME_FORMATTER),
    horaFin = horaFin.format(PG_TIME_FORMATTER),
    motivo = motivo.name,
    detalle = detalle
)

fun PagoDto.toDomain(): Pago = Pago(
    id = id,
    jugadorId = jugadorId,
    fecha = LocalDate.parse(fecha.take(10)),
    monto = monto,
    observacion = observacion
)

fun Pago.toDto(): PagoDto = PagoDto(
    id = id,
    jugadorId = jugadorId,
    fecha = fecha.toString(),
    monto = monto,
    observacion = observacion
)

fun ConfiguracionDto.toDomain(): ConfigUsuario = ConfigUsuario(
    usuarioId = usuarioId,
    tema = runCatching { TemaApp.valueOf(tema.uppercase()) }.getOrDefault(TemaApp.CLARO),
    recordarSesion = recordarSesion,
    diasAnticipacion = diasAnticipacion.coerceIn(1, 7),
    minutosAnticipacionSesion = minutosAnticipacionSesion.coerceIn(15, 1440)
)

fun ConfigUsuario.toDto(): ConfiguracionDto = ConfiguracionDto(
    usuarioId = usuarioId,
    tema = tema.name,
    recordarSesion = recordarSesion,
    diasAnticipacion = diasAnticipacion.coerceIn(1, 7),
    minutosAnticipacionSesion = minutosAnticipacionSesion.coerceIn(15, 1440)
)
