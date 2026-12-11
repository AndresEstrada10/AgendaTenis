package com.example.agendatenis

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import android.content.Intent
import com.example.agendatenis.ui.AppRoot
import com.example.agendatenis.notifications.SessionReminderReceiver

class MainActivity : ComponentActivity() {
    private val abrirAgenda = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        abrirAgenda.value = intent?.action == SessionReminderReceiver.ACTION_OPEN_AGENDA
        enableEdgeToEdge()
        setContent {
            AppRoot(
                openAgendaFromReminder = abrirAgenda.value,
                onReminderNavigationHandled = { abrirAgenda.value = false }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        abrirAgenda.value = intent.action == SessionReminderReceiver.ACTION_OPEN_AGENDA
    }
}
