package com.example.agendatenis.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.agendatenis.data.repository.SessionReminderScheduler
import com.example.agendatenis.model.Asignacion
import com.example.agendatenis.model.EstadoHorario
import com.example.agendatenis.model.EstadoJugador
import com.example.agendatenis.model.Horario
import com.example.agendatenis.model.Jugador
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Clock
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore

internal val Context.sessionReminderDataStore by preferencesDataStore(name = "recordatorios_sesiones")

@Serializable
internal data class SessionReminderSnapshot(
    val id: String,
    val coachId: String,
    val jugadorNombre: String,
    val horaLocal: String,
    val fechaLocal: String,
    val triggerAtMillis: Long
)

/** Calcula sesiones recurrentes a partir de los horarios y asignaciones que existen en Supabase. */
internal object SessionReminderPlanner {
    val zonaAplicacion: ZoneId = ZoneId.of("America/Guayaquil")

    fun planificar(
        coachId: String,
        minutosAnticipacion: Int,
        horarios: List<Horario>,
        asignaciones: List<Asignacion>,
        jugadores: List<Jugador>,
        clock: Clock = Clock.system(zonaAplicacion),
        diasVentana: Long = 14
    ): List<SessionReminderSnapshot> {
        if (coachId.isBlank()) return emptyList()
        val now = ZonedDateTime.now(clock).withZoneSameInstant(zonaAplicacion)
        val horarioPorId = horarios
            .filter { it.coachId == coachId && it.estado == EstadoHorario.ACTIVA }
            .associateBy { it.id }
        val jugadoresPorId = jugadores
            .filter { it.coachId == coachId && it.estado == EstadoJugador.ACTIVO }
            .associateBy { it.id }
        val anticipacion = minutosAnticipacion.coerceIn(15, 1440).toLong()

        return asignaciones.mapNotNull { asignacion ->
            val horario = horarioPorId[asignacion.horarioId] ?: return@mapNotNull null
            val jugador = jugadoresPorId[asignacion.jugadorId] ?: return@mapNotNull null
            (0L until diasVentana).mapNotNull { offset ->
                val fecha = now.toLocalDate().plusDays(offset)
                if (fecha.dayOfWeek.value != horario.diaSemana.diaIso) return@mapNotNull null
                val inicio = fecha.atTime(horario.horaInicio).atZone(zonaAplicacion)
                val aviso = inicio.minusMinutes(anticipacion)
                if (!aviso.isAfter(now)) return@mapNotNull null
                val stableId = "$coachId|${jugador.id}|${horario.id}|$fecha"
                SessionReminderSnapshot(
                    id = stableId,
                    coachId = coachId,
                    jugadorNombre = jugador.nombre,
                    horaLocal = horario.horaInicio.toString().take(5),
                    fechaLocal = fecha.toString(),
                    triggerAtMillis = aviso.toInstant().toEpochMilli()
                )
            }
        }.flatten().distinctBy { it.id }.sortedBy { it.triggerAtMillis }
    }
}

class AndroidSessionReminderScheduler(context: Context) : SessionReminderScheduler {
    private val appContext = context.applicationContext
    private val alarms = appContext.getSystemService(AlarmManager::class.java)
    private val store = appContext.sessionReminderDataStore
    private val mutex = Mutex()

    override suspend fun sincronizar(
        coachId: String,
        minutosAnticipacion: Int,
        horarios: List<Horario>,
        asignaciones: List<Asignacion>,
        jugadores: List<Jugador>
    ) = withContext(Dispatchers.IO) {
        if (coachId.isBlank()) return@withContext
        mutex.withLock {
            val snapshots = SessionReminderPlanner.planificar(
                coachId, minutosAnticipacion, horarios, asignaciones, jugadores
            )
            val old = leerSnapshots()
            val currentIds = snapshots.mapTo(mutableSetOf()) { it.id }
            old.filter { it.id !in currentIds }
                .forEach(::cancelarAlarma)
            store.edit { prefs ->
                prefs[KEY_COACH_ID] = coachId
                prefs[KEY_SNAPSHOTS] = Json.encodeToString(snapshots)
            }
            snapshots.forEach(::programarAlarma)
            SessionReminderSyncWork.programar(appContext)
        }
    }

    suspend fun reprogramarPersistidas() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val all = leerSnapshots()
            val future = all.filter { it.triggerAtMillis > System.currentTimeMillis() }
            all.filterNot { it.triggerAtMillis > System.currentTimeMillis() }.forEach(::cancelarAlarma)
            future.forEach(::programarAlarma)
            store.edit { it[KEY_SNAPSHOTS] = Json.encodeToString(future) }
            SessionReminderSyncWork.programar(appContext)
        }
    }

    override suspend fun cancelarTodas() = withContext(Dispatchers.IO) {
        mutex.withLock {
            leerSnapshots().forEach(::cancelarAlarma)
            store.edit { it.remove(KEY_SNAPSHOTS); it.remove(KEY_COACH_ID) }
            SessionReminderSyncWork.cancelar(appContext)
        }
    }

    private suspend fun leerSnapshots(): List<SessionReminderSnapshot> {
        val encoded = store.data.first()[KEY_SNAPSHOTS].orEmpty()
        if (encoded.isBlank()) return emptyList()
        return runCatching { Json.decodeFromString<List<SessionReminderSnapshot>>(encoded) }
            .getOrDefault(emptyList())
    }

    private fun programarAlarma(snapshot: SessionReminderSnapshot) {
        val pending = pendingIntent(snapshot, PendingIntent.FLAG_UPDATE_CURRENT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarms.canScheduleExactAlarms()) {
            runCatching {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, snapshot.triggerAtMillis, pending)
            }.onFailure {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, snapshot.triggerAtMillis, pending)
            }
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, snapshot.triggerAtMillis, pending)
        }
    }

    private fun cancelarAlarma(snapshot: SessionReminderSnapshot) {
        alarms.cancel(pendingIntent(snapshot, 0))
    }

    private fun pendingIntent(snapshot: SessionReminderSnapshot, extraFlags: Int): PendingIntent {
        val intent = Intent(appContext, SessionReminderReceiver::class.java).apply {
            action = SessionReminderReceiver.ACTION_SHOW_SESSION
            data = Uri.parse("agendatenis://session-reminder/${Uri.encode(snapshot.id)}")
            putExtra(SessionReminderReceiver.EXTRA_ID, snapshot.id)
            putExtra(SessionReminderReceiver.EXTRA_COACH_ID, snapshot.coachId)
            putExtra(SessionReminderReceiver.EXTRA_STUDENT, snapshot.jugadorNombre)
            putExtra(SessionReminderReceiver.EXTRA_DATE, snapshot.fechaLocal)
            putExtra(SessionReminderReceiver.EXTRA_TIME, snapshot.horaLocal)
        }
        return PendingIntent.getBroadcast(
            appContext,
            snapshot.id.hashCode(),
            intent,
            extraFlags or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        internal val KEY_SNAPSHOTS = stringPreferencesKey("sesiones_programadas")
        internal val KEY_COACH_ID = stringPreferencesKey("coach_activo")
    }
}

internal object SessionReminderSyncWork {
    private const val UNIQUE_NAME = "agenda-tenis-sincronizacion-sesiones"

    fun programar(context: Context) {
        val request = PeriodicWorkRequestBuilder<SessionReminderSyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun cancelar(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_NAME)
    }
}

