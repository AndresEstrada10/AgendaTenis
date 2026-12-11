package com.example.agendatenis

import com.example.agendatenis.model.Asignacion
import com.example.agendatenis.model.DiaSemana
import com.example.agendatenis.model.EstadoJugador
import com.example.agendatenis.model.Horario
import com.example.agendatenis.model.Jugador
import com.example.agendatenis.notifications.SessionReminderPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class SessionReminderPlannerTest {
    private val zone = ZoneId.of("America/Guayaquil")
    private val coachId = "coach-1"
    private val horario = Horario(
        id = "horario-1",
        coachId = coachId,
        canchaId = "cancha-1",
        diaSemana = DiaSemana.MIERCOLES,
        horaInicio = LocalTime.of(17, 0),
        horaFin = LocalTime.of(18, 0)
    )
    private val jugador = Jugador(
        id = "jugador-1",
        nombre = "Ana Ejemplo",
        telefono = "0991234567",
        correo = "ana@example.com",
        fechaInicio = LocalDate.of(2026, 1, 1),
        valorMensual = 30.0,
        coachId = coachId
    )
    private val asignacion = Asignacion("asig-1", jugador.id, horario.id)

    @Test
    fun calculaLaAnticipacionEnLaZonaDeGuayaquil() {
        val clock = Clock.fixed(Instant.parse("2026-12-08T20:45:00Z"), zone) // martes 15:45

        val result = SessionReminderPlanner.planificar(
            coachId, 60, listOf(horario), listOf(asignacion), listOf(jugador), clock
        )

        val primerAviso = result.first()
        assertEquals("2026-12-09", primerAviso.fechaLocal)
        assertEquals("16:00", java.time.Instant.ofEpochMilli(primerAviso.triggerAtMillis)
            .atZone(zone).toLocalTime().toString().take(5))
        assertEquals("Ana Ejemplo", primerAviso.jugadorNombre)
    }

    @Test
    fun excluyeJugadoresInactivosYHorariosDeOtrosCoaches() {
        val clock = Clock.fixed(Instant.parse("2026-12-08T20:45:00Z"), zone)
        val inactivo = jugador.copy(id = "jugador-inactivo", estado = EstadoJugador.INACTIVO)
        val otroHorario = horario.copy(id = "otro-horario", coachId = "coach-2")
        val result = SessionReminderPlanner.planificar(
            coachId, 30, listOf(horario, otroHorario),
            listOf(asignacion, Asignacion("asig-2", "jugador-inactivo", horario.id), Asignacion("asig-3", jugador.id, otroHorario.id)),
            listOf(inactivo, jugador), clock
        )

        assertTrue(result.all { it.coachId == coachId && it.jugadorNombre == jugador.nombre })
        assertTrue(result.all { it.triggerAtMillis > clock.millis() })
    }
}

