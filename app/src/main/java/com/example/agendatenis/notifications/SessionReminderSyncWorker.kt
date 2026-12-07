package com.example.agendatenis.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.agendatenis.di.DefaultAppContainer
import com.example.agendatenis.model.Rol

/** Reconcilia el calendario remoto cuando la sesión segura sigue disponible en DataStore. */
class SessionReminderSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return try {
            val container = DefaultAppContainer.getInstance(applicationContext)
            val repository = container.repository
            val user = repository.restaurarSesion().getOrElse { return Result.retry() }
                ?: return Result.success()
            if (user.rol != Rol.COACH) {
                container.getSessionReminderScheduler(applicationContext).cancelarTodas()
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
