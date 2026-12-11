package com.example.agendatenis.model

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

val ZONA_GUAYAQUIL: ZoneId = ZoneId.of("America/Guayaquil")

enum class Rol {
    ADMIN,
    COACH
}

enum class EstadoUsuario {
    ACTIVO,
    INACTIVO
}

enum class EstadoJugador {
    ACTIVO,
    INACTIVO
}

enum class EstadoHorario {
    ACTIVA,
    CANCELADA
}

enum class MotivoHistorialSesion {
    REASIGNACION_COACH,
    CANCELADA,
    MODIFICADA,
    COMPLETADA
}

enum class TemaApp {
    CLARO,
    OSCURO
}

enum class DiaSemana(val abrev: String, val nombreCompleto: String, val diaIso: Int) {
    LUNES("L", "Lunes", 1),
    MARTES("M", "Martes", 2),
    MIERCOLES("X", "Miércoles", 3),
    JUEVES("J", "Jueves", 4),
    VIERNES("V", "Viernes", 5),
    SABADO("S", "Sábado", 6),
    DOMINGO("D", "Domingo", 7);

    companion object {
        fun fromIso(dayOfWeek: Int): DiaSemana {
            return entries.firstOrNull { it.diaIso == dayOfWeek } ?: LUNES
        }
    }

    fun proximaFechaDesde(referencia: LocalDate = LocalDate.now(ZONA_GUAYAQUIL)): LocalDate {
        val diff = (diaIso - referencia.dayOfWeek.value + 7) % 7
        return referencia.plusDays(diff.toLong())
    }
}

enum class EstadoPago {
    AL_DIA,
    PROXIMO,
    VENCIDO
}

data class Usuario(
    val id: String,
    val nombre: String,
    val correo: String,
    val contrasena: String,
    val rol: Rol,
    val estado: EstadoUsuario = EstadoUsuario.ACTIVO,
    val esCoachPrincipal: Boolean = false
)

val Usuario.esCoachPrincipalActivo: Boolean
    get() = rol == Rol.COACH && estado == EstadoUsuario.ACTIVO && esCoachPrincipal

val Usuario.etiquetaRol: String
    get() = when {
        rol == Rol.ADMIN -> "Administrador"
        esCoachPrincipal -> "Coach Principal"
        else -> "Coach"
    }

data class Ciudad(
    val id: String,
    val nombre: String
)

data class Cancha(
    val id: String,
    val nombre: String,
    val referencia: String? = null,
    val ciudadId: String
)

data class CanchasPorCiudadResumen(
    val ciudadId: String,
    val ciudadNombre: String,
    val cantidadCanchas: Int
)

data class Jugador(
    val id: String,
    val nombre: String,
    val telefono: String,
    val correo: String,
    val fechaInicio: LocalDate,
    val valorMensual: Double,
    val coachId: String,
    val estado: EstadoJugador = EstadoJugador.ACTIVO
)

data class Horario(
    val id: String,
    val coachId: String,
    val canchaId: String,
    val diaSemana: DiaSemana,
    val horaInicio: LocalTime,
    val horaFin: LocalTime,
    val jugadorId: String? = null,
    val estado: EstadoHorario = EstadoHorario.ACTIVA,
    val notas: String? = null
)

data class Asignacion(
    val id: String,
    val jugadorId: String,
    val horarioId: String
)

data class HistorialSesion(
    val id: String,
    val horarioId: String?,
    val jugadorId: String,
    val coachId: String,
    val canchaId: String?,
    val diaSemana: DiaSemana,
    val horaInicio: LocalTime,
    val horaFin: LocalTime,
    val motivo: MotivoHistorialSesion,
    val detalle: String? = null,
    val registradoEn: String = ""
)

data class Pago(
    val id: String,
    val jugadorId: String,
    val fecha: LocalDate,
    val monto: Double,
    val observacion: String? = null
)

data class ConfigUsuario(
    val usuarioId: String,
    val tema: TemaApp = TemaApp.CLARO,
    val recordarSesion: Boolean = true,
    val diasAnticipacion: Int = 3,
    val minutosAnticipacionSesion: Int = 60
)

// Computed representations for UI
data class PagoCalculado(
    val jugador: Jugador,
    val fechaAncla: LocalDate,
    val proximaFecha: LocalDate,
    val diasRestantes: Long,
    val estado: EstadoPago,
    val valorMensual: Double = jugador.valorMensual
)

data class ClaseHoyItem(
    val horarioId: String,
    val jugadorId: String,
    val jugadorNombre: String,
    val horaInicio: LocalTime,
    val horaFin: LocalTime,
    val canchaNombre: String,
    val ciudadNombre: String,
    val canchaReferencia: String? = null,
    val notas: String? = null
)

data class SesionProgramadaItem(
    val horario: Horario,
    val jugador: Jugador,
    val coachNombre: String,
    val canchaNombre: String,
    val canchaReferencia: String? = null,
    val ciudadNombre: String,
    val proximaFecha: LocalDate
)

data class RecordatorioItem(
    val id: String,
    val jugadorId: String,
    val jugadorNombre: String,
    val fechaVencimiento: LocalDate,
    val mensaje: String,
    val esMismoDia: Boolean,
    val esVencido: Boolean,
    val valorMensual: Double
)

data class ResumenCoachGestion(
    val coach: Usuario,
    val jugadoresDesignados: List<Jugador>,
    val horariosDesignados: List<Horario>,
    val canchasDesignadas: List<Cancha>
)
