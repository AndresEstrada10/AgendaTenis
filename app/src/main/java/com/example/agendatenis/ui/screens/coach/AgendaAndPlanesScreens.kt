package com.example.agendatenis.ui.screens.coach

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.agendatenis.model.*
import com.example.agendatenis.ui.components.AvatarConIniciales
import com.example.agendatenis.ui.components.ConfirmacionDialog
import com.example.agendatenis.ui.components.EtiquetaBadge
import com.example.agendatenis.ui.theme.TennisRedDestructive
import com.example.agendatenis.ui.viewmodel.coach.AgendaCoachUiState
import com.example.agendatenis.ui.viewmodel.coach.CanchasCoachUiState
import com.example.agendatenis.ui.viewmodel.coach.FormHorarioUiState
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val AGENDA_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.forLanguageTag("es-EC"))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgendaCoachScreen(
    uiState: AgendaCoachUiState,
    coachId: String,
    onCoachFiltroChange: (String?) -> Unit,
    onDiaFiltroChange: (DiaSemana?) -> Unit = {},
    onSeleccionarHorarioParaEliminar: (Horario?) -> Unit,
    onConfirmarEliminarHorario: () -> Unit,
    onNavigateToCrearHorario: () -> Unit,
    onNavigateToEditarHorario: (String) -> Unit,
    onNavigateToDetalleJugador: (String) -> Unit = {},
    onNavigateToVerCanchas: () -> Unit,
    onNavigateToGestionCoaches: () -> Unit = {},
    onLimpiarError: () -> Unit = {}
) {
    if (uiState.horarioParaEliminar != null) {
        val h = uiState.horarioParaEliminar
        ConfirmacionDialog(
            titulo = "¿Cancelar Sesión Programada?",
            mensaje = "¿Deseas cancelar la sesión de ${h.diaSemana.nombreCompleto} (${h.horaInicio} - ${h.horaFin})? Se retirará de la agenda y se conservará el registro en el historial.",
            textoConfirmar = "Cancelar Sesión",
            esDestructivo = true,
            onConfirmar = onConfirmarEliminarHorario,
            onCancelar = { onSeleccionarHorarioParaEliminar(null) }
        )
    }

    val hoy = remember { LocalDate.now(ZONA_GUAYAQUIL) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Agenda de Sesiones", fontWeight = FontWeight.Bold)
                        Text(
                            text = if (uiState.isCoachPrincipal) "Supervisión de sesiones del equipo"
                            else "Sesiones con tus jugadores asignados",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    if (uiState.isCoachPrincipal) {
                        IconButton(onClick = onNavigateToGestionCoaches) {
                            Icon(Icons.Default.SupervisorAccount, contentDescription = "Supervisar equipo")
                        }
                    }
                    TextButton(onClick = onNavigateToVerCanchas) {
                        Icon(Icons.Default.Place, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Canchas")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNavigateToCrearHorario,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Programar") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp)
        ) {
            if (uiState.errorMessage != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = uiState.errorMessage,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall
                        )
                        IconButton(onClick = onLimpiarError) {
                            Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }

            // Filtro por entrenador (exclusivo para Coach Principal)
            if (uiState.isCoachPrincipal) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 8.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = uiState.coachSeleccionadoId == null,
                        onClick = { onCoachFiltroChange(null) },
                        label = { Text("Todos los coaches") }
                    )
                    uiState.coaches.forEach { c ->
                        FilterChip(
                            selected = uiState.coachSeleccionadoId == c.id,
                            onClick = { onCoachFiltroChange(c.id) },
                            label = { Text(if (c.id == coachId) "Mis sesiones" else c.nombre.split(" ").first()) }
                        )
                    }
                }
            }

            // Filtro por día de la semana
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = uiState.diaFiltro == null,
                    onClick = { onDiaFiltroChange(null) },
                    label = { Text("Todos") }
                )
                DiaSemana.entries.forEach { dia ->
                    FilterChip(
                        selected = uiState.diaFiltro == dia,
                        onClick = { onDiaFiltroChange(if (uiState.diaFiltro == dia) null else dia) },
                        label = { Text(dia.nombreCompleto.take(3)) }
                    )
                }
            }

            val sesiones = uiState.sesionesProgramadas
            if (sesiones.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = "No hay sesiones programadas en esta vista.",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Selecciona un jugador con el botón \"Programar\" para agendar días, horarios y cancha.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 90.dp)
                ) {
                    items(sesiones, key = { "${it.horario.id}_${it.jugador.id}" }) { sesion ->
                        val horario = sesion.horario
                        val esHoy = sesion.proximaFecha == hoy
                        val fechaLabel = when (sesion.proximaFecha) {
                            hoy -> "Hoy • ${sesion.proximaFecha.format(AGENDA_DATE_FMT)}"
                            hoy.plusDays(1) -> "Mañana • ${sesion.proximaFecha.format(AGENDA_DATE_FMT)}"
                            else -> "${horario.diaSemana.nombreCompleto} • ${sesion.proximaFecha.format(AGENDA_DATE_FMT)}"
                        }

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onNavigateToEditarHorario(horario.id) },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // Encabezado fecha y hora + acciones
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        EtiquetaBadge(
                                            texto = fechaLabel,
                                            containerColor = if (esHoy) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = if (esHoy) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Text(
                                            text = "${horario.horaInicio} - ${horario.horaFin}",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                        )
                                    }
                                    Row {
                                        IconButton(
                                            onClick = { onNavigateToEditarHorario(horario.id) },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Edit,
                                                contentDescription = "Modificar sesión",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { onSeleccionarHorarioParaEliminar(horario) },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Cancel,
                                                contentDescription = "Cancelar sesión",
                                                tint = TennisRedDestructive,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                                // Jugador de la sesión
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onNavigateToDetalleJugador(sesion.jugador.id) }
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AvatarConIniciales(nombre = sesion.jugador.nombre, size = 38.dp)
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = sesion.jugador.nombre,
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (uiState.isCoachPrincipal) {
                                            Text(
                                                text = "Entrenador: ${sesion.coachNombre}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }

                                // Cancha / sector
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Place,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = buildString {
                                            append(sesion.canchaNombre)
                                            if (sesion.ciudadNombre.isNotBlank()) append(" (${sesion.ciudadNombre})")
                                            if (!sesion.canchaReferencia.isNullOrBlank()) append(" • ${sesion.canchaReferencia}")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                // Detalles / notas de la sesión
                                if (!horario.notas.isNullOrBlank()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Notes,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = horario.notas,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormHorarioScreen(
    uiState: FormHorarioUiState,
    isCoachPrincipal: Boolean,
    coachId: String,
    onJugadorIdChange: (String) -> Unit = {},
    onCoachIdChange: (String) -> Unit = {},
    onCanchaIdChange: (String) -> Unit,
    onDiaSemanaChange: (DiaSemana) -> Unit,
    onToggleDiaSemana: (DiaSemana) -> Unit = onDiaSemanaChange,
    onHoraInicioChange: (LocalTime) -> Unit,
    onHoraFinChange: (LocalTime) -> Unit,
    onHoraInicioTextoChange: (String) -> Unit = { texto ->
        runCatching { LocalTime.parse(texto.trim()) }.getOrNull()?.let(onHoraInicioChange)
    },
    onHoraFinTextoChange: (String) -> Unit = { texto ->
        runCatching { LocalTime.parse(texto.trim()) }.getOrNull()?.let(onHoraFinChange)
    },
    onNotasChange: (String) -> Unit = {},
    onGuardarClick: () -> Unit,
    onBack: () -> Unit
) {
    val jugadorSeleccionado = uiState.jugadoresDisponibles.firstOrNull { it.id == uiState.jugadorId }
    val coachDelJugador = jugadorSeleccionado?.let { uiState.coachesMap[it.coachId] }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = if (!uiState.esEdicion) "Programar Sesiones" else "Modificar Sesión",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Configura sesiones de entrenamiento para un jugador",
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (uiState.errorMessage != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = uiState.errorMessage,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Paso 1: Seleccionar Jugador (Obligatorio — sin disponibilidad libre de coaches)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "1. Seleccionar Jugador *",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )

                    if (uiState.jugadoresDisponibles.isEmpty()) {
                        Text(
                            text = "No tienes jugadores activos asignados. Registra o solicita la asignación de un jugador para programar sesiones.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else {
                        uiState.jugadoresDisponibles.forEach { jug ->
                            val coachJug = uiState.coachesMap[jug.coachId]
                            val isSelected = uiState.jugadorId == jug.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                                    )
                                    .clickable { onJugadorIdChange(jug.id) }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { onJugadorIdChange(jug.id) }
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = jug.nombre,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    if (isCoachPrincipal && coachJug != null) {
                                        Text(
                                            text = "Entrenador: ${coachJug.nombre}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }

                        if (coachDelJugador != null) {
                            Text(
                                text = "Coach responsable de la sesión: ${coachDelJugador.nombre}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Paso 2: Días de la semana (múltiple en creación, único en edición)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (!uiState.esEdicion) "2. Días de Entrenamiento *" else "2. Día de la Sesión *",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    if (!uiState.esEdicion) {
                        Text(
                            text = "Puedes seleccionar uno o varios días para programar el mismo horario.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        DiaSemana.entries.forEach { dia ->
                            val isSelected = dia in uiState.diasSeleccionados
                            FilledTonalButton(
                                onClick = { onToggleDiaSemana(dia) },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(0.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(dia.abrev, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Paso 3: Horario de la sesión
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "3. Horario de la Sesión *",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = uiState.horaInicioTexto,
                            onValueChange = onHoraInicioTextoChange,
                            label = { Text("Inicio (HH:MM)") },
                            placeholder = { Text("08:00") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        )
                        OutlinedTextField(
                            value = uiState.horaFinTexto,
                            onValueChange = onHoraFinTextoChange,
                            label = { Text("Fin (HH:MM)") },
                            placeholder = { Text("09:30") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }

                    // Atajos de franja rápida
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "07:00" to "08:30",
                            "08:00" to "09:30",
                            "16:00" to "17:30",
                            "17:30" to "19:00",
                            "19:00" to "20:00"
                        ).forEach { (ini, fin) ->
                            AssistChip(
                                onClick = {
                                    onHoraInicioTextoChange(ini)
                                    onHoraFinTextoChange(fin)
                                },
                                label = { Text("$ini - $fin") }
                            )
                        }
                    }
                }
            }

            // Paso 4: Cancha o sector
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "4. Cancha o Sector *",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    if (uiState.canchas.isEmpty()) {
                        Text(
                            text = "No hay canchas registradas por el administrador.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        uiState.canchas.forEach { c ->
                            val ciudad = uiState.ciudadesMap[c.ciudadId]
                            val isSelected = uiState.canchaId == c.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                                    )
                                    .clickable { onCanchaIdChange(c.id) }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { onCanchaIdChange(c.id) }
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Column {
                                    Text(
                                        text = "${c.nombre} (${ciudad?.nombre ?: ""})",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                                    )
                                    if (!c.referencia.isNullOrBlank()) {
                                        Text(
                                            text = c.referencia,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Paso 5: Detalles / notas opcionales
            OutlinedTextField(
                value = uiState.notas,
                onValueChange = onNotasChange,
                label = { Text("Detalles de la sesión (opcional)") },
                placeholder = { Text("Ej. Entrenamiento de saque, sector norte...") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            Button(
                onClick = onGuardarClick,
                enabled = !uiState.isGuardando && uiState.jugadoresDisponibles.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (uiState.isGuardando) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(22.dp)
                    )
                } else {
                    Text(
                        text = if (!uiState.esEdicion) "Guardar Programación" else "Guardar Cambios",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CanchasCoachScreen(
    uiState: CanchasCoachUiState,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Canchas Disponibles", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { paddingValues ->
        if (uiState.ciudadesConCanchas.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                Text("No hay canchas registradas.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 40.dp)
            ) {
                items(uiState.ciudadesConCanchas, key = { it.first.id }) { (ciudad, canchas) ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = ciudad.nombre,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                                EtiquetaBadge(
                                    texto = "${canchas.size} ${if (canchas.size == 1) "cancha" else "canchas"}",
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }

                            if (canchas.isEmpty()) {
                                Text(
                                    text = "Sin canchas registradas en esta ciudad.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                canchas.forEach { cancha ->
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Place,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(22.dp)
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = cancha.nombre,
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                                )
                                                if (!cancha.referencia.isNullOrBlank()) {
                                                    Text(
                                                        text = cancha.referencia,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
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
}
