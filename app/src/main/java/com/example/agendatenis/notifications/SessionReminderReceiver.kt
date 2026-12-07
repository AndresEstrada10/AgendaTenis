package com.example.agendatenis.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.agendatenis.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

class SessionReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SHOW_SESSION) return
        val id = intent.getStringExtra(EXTRA_ID).orEmpty()
        val coachId = intent.getStringExtra(EXTRA_COACH_ID).orEmpty()
        if (id.isBlank() || coachId.isBlank()) return

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = context.sessionReminderDataStore.data.first()
                if (prefs[AndroidSessionReminderScheduler.KEY_COACH_ID] != coachId) return@launch
                val snapshot = runCatching {
                    Json.decodeFromString<List<SessionReminderSnapshot>>(
                        prefs[AndroidSessionReminderScheduler.KEY_SNAPSHOTS].orEmpty()
                    )
                }.getOrDefault(emptyList()).firstOrNull { it.id == id && it.coachId == coachId }
                    ?: return@launch
                mostrarNotificacion(context, snapshot)
            } finally {
                pending.finish()
            }
        }
    }

    private fun mostrarNotificacion(context: Context, snapshot: SessionReminderSnapshot) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) return

        crearCanal(context)
        val id = snapshot.id
        val estudiante = snapshot.jugadorNombre.ifBlank { "un jugador" }
        val hora = snapshot.horaLocal
        val fecha = snapshot.fechaLocal

        val openAgenda = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_AGENDA
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            id.hashCode(),
            openAgenda,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Próxima sesión de entrenamiento")
            .setContentText("Tienes una sesión con $estudiante a las $hora.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Tienes una sesión con $estudiante el $fecha a las $hora."))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id.hashCode(), notification) }
    }

    private fun crearCanal(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "Recordatorios de sesiones",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply { description = "Avisos previos a las sesiones de entrenamiento" }
                )
            }
        }
    }

    companion object {
        const val ACTION_SHOW_SESSION = "com.example.agendatenis.action.SHOW_SESSION_REMINDER"
        const val ACTION_OPEN_AGENDA = "com.example.agendatenis.action.OPEN_AGENDA"
        const val EXTRA_ID = "reminder_id"
        const val EXTRA_COACH_ID = "coach_id"
        const val EXTRA_STUDENT = "student_name"
        const val EXTRA_DATE = "session_date"
        const val EXTRA_TIME = "session_time"
        const val CHANNEL_ID = "sesiones_entrenamiento"
    }
}

/** Reinstala las alarmas guardadas localmente al arrancar o al cambiar la hora del sistema. */
class SessionReminderSystemReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val acciones = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        )
        if (intent.action !in acciones) return
        val pending = goAsync()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            try {
                AndroidSessionReminderScheduler(context).reprogramarPersistidas()
            } finally {
                pending.finish()
            }
        }
    }
}
