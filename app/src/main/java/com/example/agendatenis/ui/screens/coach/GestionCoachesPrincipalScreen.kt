package com.example.agendatenis.ui.screens.coach

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.agendatenis.model.*
import com.example.agendatenis.ui.components.AvatarConIniciales
import com.example.agendatenis.ui.components.BannerPagoRegistrado
import com.example.agendatenis.ui.components.ConfirmacionDialog
import com.example.agendatenis.ui.components.EtiquetaBadge
import com.example.agendatenis.ui.theme.*
import com.example.agendatenis.ui.viewmodel.coach.GestionCoachesUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GestionCoachesPrincipalScreen(
    uiState: GestionCoachesUiState,
    onBack: () -> Unit,
    onNavigateToCrearHorarioCoach: (coachId: String) -> Unit,
    onNavigateToEditarHorarioCoach: (coachId: String, horarioId: String) -> Unit,
    onNavigateToDetalleJugador: (jugadorId: String) -> Unit,
    onSetJugadorParaReasignar: (Jugador?) -> Unit,
    onReasignarCoach: (jugadorId: String, nuevoCoachId: String) -> Unit,
    onSetHorarioParaEliminar: (Horario?) -> Unit,
    onConfirmarEliminarHorario: () -> Unit,
    onLimpiarError: () -> Unit = {}
) {
    val canchasMap = uiState.canchasMap
    val ciudadesMap = uiState.ciudadesMap
    val coachesActivos = uiState.coachesActivos.ifEmpty { uiState.coaches }
    val jugadorParaReasignar = uiState.jugadorParaReasignar
    val horarioAEliminar = uiState.horarioParaEliminar
    val coachPrincipalNombre = uiState.usuarioActual?.nombre?.takeIf { it.isNotBlank() } ?: "Coach Principal"

    if (jugadorParaReasignar != null) {
        val jug = jugadorParaReasignar
        AlertDialog(
            onDismissRequest = { onSetJugadorParaReasignar(null) },
            title = { Text("Reasignar a ${jug.nombre}", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Selecciona el entrenador destino. Sus sesiones futuras se transferirán automáticamente si no hay conflictos de horario:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    coachesActivos.forEach { c ->
                        val isCurrent = c.id == jug.coachId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !isCurrent) {
                                    onReasignarCoach(jug.id, c.id)
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isCurrent,
                                onClick = {
                                    if (!isCurrent) onReasignarCoach(jug.id, c.id)
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "${c.nombre} ${if (isCurrent) "(Actual)" else ""}",
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                                )
                                if (c.esCoachPrincipal) {
                                    Text(
                                        text = "Coach Principal",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onSetJugadorParaReasignar(null) }) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (horarioAEliminar != null) {
        ConfirmacionDialog(
            titulo = "¿Cancelar Sesión Programada?",
            mensaje = "¿Deseas cancelar la sesión de ${horarioAEliminar.diaSemana.nombreCompleto} (${horarioAEliminar.horaInicio} - ${horarioAEliminar.horaFin})? Se conservará el registro en el historial.",
            textoConfirmar = "Cancelar Sesión",
            esDestructivo = true,
            onConfirmar = onConfirmarEliminarHorario,
            onCancelar = { onSetHorarioParaEliminar(null) }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Supervisión de Equipo", fontWeight = FontWeight.Bold)
                        Text(
                            text = "Coach Principal • $coachPrincipalNombre",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 44.dp)
        ) {
            if (uiState.successMessage != null) {
                item {
                    BannerPagoRegistrado(
                        mensaje = uiState.successMessage,
                        onDismiss = onLimpiarError
                    )
                }
            }

            if (uiState.errorMessage != null) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = uiState.errorMessage,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = onLimpiarError) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Cerrar",
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.SupervisorAccount, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Panel del Coach Principal",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                        Text(
                            text = "Supervisa entrenadores, asigna o reasigna jugadores validando disponibilidad sin conflictos y controla las sesiones programadas.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            items(uiState.coachesGestion, key = { it.coach.id }) { itemGestion ->
                val coach = itemGestion.coach
                val esElMismo = coach.id == uiState.usuarioActual?.id
                val jugadoresDelCoach = itemGestion.jugadoresDesignados
                val horariosDelCoach = itemGestion.horariosDesignados
                val canchasDesignadas = itemGestion.canchasDesignadas

                var expandido by remember(coach.id) { mutableStateOf(esElMismo) }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (coach.estado == EstadoUsuario.INACTIVO)
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        else MaterialTheme.colorScheme.surface
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AvatarConIniciales(nombre = coach.nombre, size = 48.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = coach.nombre,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                    )
                                    if (coach.esCoachPrincipal) {
                                        EtiquetaBadge(
                                            texto = "COACH PRINCIPAL",
                                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                                Text(
                                    text = coach.correo,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "${jugadoresDelCoach.size} jugador(es)",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text("•", style = MaterialTheme.typography.labelSmall)
                                    Text(
                                        text = "${horariosDelCoach.size} sesión(es)",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    Text("•", style = MaterialTheme.typography.labelSmall)
                                    Text(
                                        text = "${canchasDesignadas.size} cancha(s)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedButton(
                            onClick = { expandido = !expandido },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(if (expandido) "Ocultar detalles" else "Ver jugadores y sesiones")
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = if (expandido) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        if (expandido) {
                            Spacer(modifier = Modifier.height(14.dp))

                            // SECCIÓN 1: SESIONES PROGRAMADAS POR JUGADOR
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Sesiones Programadas",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                )
                                if (jugadoresDelCoach.isNotEmpty() && coach.estado == EstadoUsuario.ACTIVO) {
                                    TextButton(
                                        onClick = { onNavigateToCrearHorarioCoach(coach.id) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Programar sesión", fontSize = 12.sp)
                                    }
                                }
                            }

                            if (horariosDelCoach.isEmpty()) {
                                Text(
                                    text = "Sin sesiones programadas para este entrenador.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 4.dp)
                                )
                            } else {
                                horariosDelCoach.forEach { h ->
                                    val cancha = canchasMap[h.canchaId]
                                    val ciudad = cancha?.let { ciudadesMap[it.ciudadId] }
                                    val jugadoresSesion = uiState.jugadoresPorHorario[h.id].orEmpty()
                                    val nombresJug = jugadoresSesion.joinToString(", ") { it.nombre }

                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 3.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${h.diaSemana.nombreCompleto}: ${h.horaInicio} - ${h.horaFin}",
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                                )
                                                if (nombresJug.isNotBlank()) {
                                                    Text(
                                                        text = "Jugador: $nombresJug",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                                Text(
                                                    text = "${cancha?.nombre ?: "Cancha"} (${ciudad?.nombre ?: ""})",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Row {
                                                IconButton(
                                                    onClick = { onNavigateToEditarHorarioCoach(coach.id, h.id) },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(Icons.Default.Edit, contentDescription = "Editar sesión", modifier = Modifier.size(16.dp))
                                                }
                                                IconButton(
                                                    onClick = { onSetHorarioParaEliminar(h) },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(Icons.Default.Cancel, contentDescription = "Cancelar sesión", tint = TennisRedDestructive, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // SECCIÓN 2: JUGADORES ASIGNADOS
                            Text(
                                text = "Jugadores Asignados (${jugadoresDelCoach.size})",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            Spacer(modifier = Modifier.height(6.dp))

                            if (jugadoresDelCoach.isEmpty()) {
                                Text(
                                    text = "Este entrenador no tiene jugadores asignados.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                jugadoresDelCoach.forEach { jug ->
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 3.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clickable { onNavigateToDetalleJugador(jug.id) },
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                AvatarConIniciales(nombre = jug.nombre, size = 34.dp)
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Column {
                                                    Text(
                                                        text = jug.nombre,
                                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                                    )
                                                    Text(
                                                        text = jug.telefono,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }

                                            OutlinedButton(
                                                onClick = { onSetJugadorParaReasignar(jug) },
                                                shape = RoundedCornerShape(8.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                            ) {
                                                Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Reasignar", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
