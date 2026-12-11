package com.example.agendatenis.data.repository

import com.example.agendatenis.model.*
import com.example.agendatenis.repository.AdminResumen
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate
import java.time.LocalTime

/**
 * Contrato del repositorio para AgendaTenis.
 * Desacopla la capa de presentación (UI/ViewModels) de las fuentes de datos.
 */
interface IAgendaTenisRepository {

    companion object {
        private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

        fun esCorreoValido(correo: String): Boolean {
            val trimmed = correo.trim()
            return trimmed.isNotEmpty() && !trimmed.contains(" ") && EMAIL_REGEX.matches(trimmed)
        }
    }

    // Flujos reactivos (SSOT)
    val usuarios: StateFlow<List<Usuario>>
    val ciudades: StateFlow<List<Ciudad>>
    val canchas: StateFlow<List<Cancha>>
    val jugadores: StateFlow<List<Jugador>>
    val horarios: StateFlow<List<Horario>>
    val asignaciones: StateFlow<List<Asignacion>>
    val historialSesiones: StateFlow<List<HistorialSesion>>
    val pagos: StateFlow<List<Pago>>
    val configs: StateFlow<Map<String, ConfigUsuario>>
    val usuarioActual: StateFlow<Usuario?>
    val bannerMensaje: StateFlow<String?>

    // Autenticación y Sesión
    suspend fun iniciarSesion(correo: String, contrasena: String, recordarSesion: Boolean = true): Result<Usuario>
    suspend fun registrarCoach(nombre: String, correo: String, contrasena: String, confirmarContrasena: String): Result<Usuario>
    suspend fun restaurarSesion(): Result<Usuario?>
    suspend fun refrescarDatos(): Result<Unit>
    suspend fun cerrarSesion()
    suspend fun setUsuarioActual(usuario: Usuario)

    // Configuración
    suspend fun obtenerConfigActual(): ConfigUsuario
    suspend fun actualizarConfig(tema: TemaApp, recordarSesion: Boolean, diasAnticipacion: Int, minutosAnticipacionSesion: Int = 60): Result<Unit>
    suspend fun sincronizarRecordatoriosSesion(): Result<Unit>
    suspend fun setBannerMensaje(mensaje: String?)

    // Cálculos de Negocio
    suspend fun calcularEstadoPago(jugadorId: String): PagoCalculado?
    suspend fun obtenerRecordatoriosParaCoach(coachId: String): List<RecordatorioItem>
    suspend fun obtenerClasesDeHoyParaCoach(coachId: String): List<ClaseHoyItem>
    suspend fun obtenerProximasSesionesParaCoach(coachId: String?): List<SesionProgramadaItem>
    suspend fun obtenerCanchasPorCiudad(): List<CanchasPorCiudadResumen>

    // Pagos
    suspend fun registrarPago(jugadorId: String, fecha: LocalDate, monto: Double, observacion: String?): Result<Pago>
    suspend fun actualizarPago(pagoId: String, fecha: LocalDate, monto: Double, observacion: String?): Result<Pago>
    suspend fun eliminarPago(pagoId: String): Result<Unit>
    suspend fun obtenerPagosPorJugador(jugadorId: String): List<Pago>
    suspend fun enviarRecordatorioPagoJugador(jugadorId: String): Result<String>

    // Jugadores
    suspend fun guardarJugador(
        id: String?,
        nombre: String,
        telefono: String,
        correo: String,
        fechaInicio: LocalDate,
        valorMensual: Double,
        coachId: String,
        horariosIds: List<String> = emptyList(),
        actualizarAsignaciones: Boolean = false
    ): Result<Jugador>
    suspend fun eliminarJugador(jugadorId: String): Result<String>

    // Horarios / Sesiones por Jugador
    suspend fun guardarSesionesJugador(
        jugadorId: String,
        canchaId: String,
        diasSemana: List<DiaSemana>,
        horaInicio: LocalTime,
        horaFin: LocalTime,
        notas: String? = null
    ): Result<List<Horario>>

    suspend fun guardarHorario(
        id: String?,
        coachId: String,
        canchaId: String,
        diaSemana: DiaSemana,
        horaInicio: LocalTime,
        horaFin: LocalTime,
        jugadorId: String? = null,
        notas: String? = null
    ): Result<Horario>

    suspend fun eliminarHorario(horarioId: String): Result<Unit>

    // Catálogos (Ciudades y Canchas)
    suspend fun guardarCiudad(id: String?, nombre: String): Result<Ciudad>
    suspend fun eliminarCiudad(ciudadId: String): Result<Unit>
    suspend fun guardarCancha(id: String?, nombre: String, referencia: String?, ciudadId: String): Result<Cancha>
    suspend fun eliminarCancha(canchaId: String): Result<Unit>

    // Administración
    suspend fun guardarCoachAdmin(
        id: String?,
        nombre: String,
        correo: String,
        contrasena: String,
        estado: EstadoUsuario,
        esCoachPrincipal: Boolean = false
    ): Result<Usuario>
    suspend fun reasignarCoachAJugador(jugadorId: String, nuevoCoachId: String): Result<Unit>
    suspend fun obtenerResumenAdmin(): AdminResumen
    suspend fun obtenerResumenCoachesGestion(): List<ResumenCoachGestion>
}
