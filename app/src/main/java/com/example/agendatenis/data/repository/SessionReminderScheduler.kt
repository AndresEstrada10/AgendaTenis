package com.example.agendatenis.data.repository

import com.example.agendatenis.model.Asignacion
import com.example.agendatenis.model.Horario
import com.example.agendatenis.model.Jugador

/** Contrato que permite a la capa de datos actualizar alarmas sin depender de Android. */
interface SessionReminderScheduler {
    suspend fun sincronizar(
        coachId: String,
        minutosAnticipacion: Int,
        horarios: List<Horario>,
        asignaciones: List<Asignacion>,
        jugadores: List<Jugador>
    )

    suspend fun cancelarTodas()
}

object NoOpSessionReminderScheduler : SessionReminderScheduler {
    override suspend fun sincronizar(
        coachId: String,
        minutosAnticipacion: Int,
        horarios: List<Horario>,
        asignaciones: List<Asignacion>,
        jugadores: List<Jugador>
    ) = Unit

    override suspend fun cancelarTodas() = Unit
}
