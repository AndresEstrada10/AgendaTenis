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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.agendatenis.model.*
import com.example.agendatenis.ui.components.*
import com.example.agendatenis.ui.theme.*
import com.example.agendatenis.ui.viewmodel.coach.CoachHomeUiState
import com.example.agendatenis.ui.viewmodel.coach.ConfiguracionCoachUiState
import com.example.agendatenis.ui.viewmodel.coach.JugadoresUiState
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SHORT_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("es-EC"))

@Composable
private fun formatearFechaProxima(fecha: LocalDate, diaSemana: DiaSemana): String {
    val hoy = LocalDate.now(ZONA_GUAYAQUIL)
    return when (fecha) {
        hoy -> "Hoy • ${fecha.format(SHORT_DATE_FMT)}"
        hoy.plusDays(1) -> "Mañana • ${fecha.format(SHORT_DATE_FMT)}"
        else -> "${diaSemana.nombreCompleto} • ${fecha.format(SHORT_DATE_FMT)}"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoachHomeScreen(
    uiState: CoachHomeUiState,
    onDismissBanner: () -> Unit,
    onSetMostrarDialogRecordatorios: (Boolean) -> Unit,
    onNavigateToDetalleJugador: (String) -> Unit,
    onNavigateToRegistrarPago: (String) -> Unit,
    onNavigateToGestionCoaches: () -> Unit = {},
    onNavigateToAgenda: () -> Unit = {},
    onNavigateToJugadores: () -> Unit = {},
    onNavigateToProgramarSesion: () -> Unit = {},
    onNavigateToCanchas: () -> Unit = {}
) {
    val usuarioActual = uiState.usuarioActual
    val bannerMensaje = uiState.bannerMensaje
    val recordatorios = uiState.recordatorios
    val proximasSesiones = uiState.proximasSesiones
    val esPrincipal = usuarioActual?.esCoachPrincipal == true

    if (uiState.mostrarDialogRecordatorios) {
        RecordatoriosDialog(
            recordatorios = recordatorios,
            onRecordatorioClick = { jugadorId ->
                onNavigateToDetalleJugador(jugadorId)
            },
            onDismiss = { onSetMostrarDialogRecordatorios(false) }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "AgendaTenis",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    )
                },
                actions = {
                    CampanaConContador(
                        contador = recordatorios.size,
                        onClick = { onSetMostrarDialogRecordatorios(true) }
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp)
        ) {
            // Banner de confirmación
            if (bannerMensaje != null) {
                item {
                    BannerPagoRegistrado(
                        mensaje = bannerMensaje,
                        onDismiss = onDismissBanner
                    )
                }
            }

            // 1. Tarjeta de Perfil del Entrenador
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AvatarConIniciales(
                                nombre = usuarioActual?.nombre ?: "Coach",
                                size = 54.dp
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "Hola, ${usuarioActual?.nombre ?: "Entrenador"}",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!usuarioActual?.correo.isNullOrBlank()) {
                                    Text(
                                        text = usuarioActual!!.correo,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                EtiquetaBadge(
                                    texto = if (esPrincipal) "COACH PRINCIPAL" else "COACH",
                                    containerColor = if (esPrincipal) TennisYellowAction else MaterialTheme.colorScheme.primary,
                                    contentColor = if (esPrincipal) TennisOnYellow else MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }

                        if (esPrincipal) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.15f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onNavigateToGestionCoaches() }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.SupervisorAccount,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Supervisar equipo (${uiState.totalCoachesActivos} coaches • ${uiState.totalJugadoresEquipo} jugadores)",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 2. Resumen de Trabajo (KPIs limpios y balanceados)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CoachKpiCard(
                        titulo = "Mis jugadores",
                        valor = "${uiState.totalJugadoresAsignados}",
                        subtitulo = "Asignados",
                        icono = Icons.Default.People,
                        onClick = onNavigateToJugadores,
                        modifier = Modifier.weight(1f)
                    )
                    CoachKpiCard(
                        titulo = "Sesiones hoy",
                        valor = "${uiState.clasesHoy.size}",
                        subtitulo = "${uiState.totalSesionesSemana} sem.",
                        icono = Icons.Default.EventAvailable,
                        onClick = onNavigateToAgenda,
                        modifier = Modifier.weight(1f)
                    )
                    CoachKpiCard(
                        titulo = "Alertas pago",
                        valor = "${recordatorios.size}",
                        subtitulo = if (recordatorios.any { it.esVencido }) "Con vencidos" else "Pendientes",
                        icono = Icons.Default.NotificationsActive,
                        destacado = recordatorios.isNotEmpty(),
                        onClick = { onSetMostrarDialogRecordatorios(true) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 3. Accesos Rápidos
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Accesos Rápidos",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        QuickActionTile(
                            label = "Programar sesión",
                            icon = Icons.Default.AddCircleOutline,
                            onClick = onNavigateToProgramarSesion,
                            modifier = Modifier.weight(1f)
                        )
                        QuickActionTile(
                            label = "Ver agenda",
                            icon = Icons.Default.CalendarMonth,
                            onClick = onNavigateToAgenda,
                            modifier = Modifier.weight(1f)
                        )
                        QuickActionTile(
                            label = "Canchas",
                            icon = Icons.Default.Place,
                            onClick = onNavigateToCanchas,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 4. Próximas Sesiones
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Próximas Sesiones",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    TextButton(
                        onClick = onNavigateToAgenda,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text("Ver agenda", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (proximasSesiones.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.EventNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Aún no tienes sesiones programadas con tus jugadores. Usa \"Programar sesión\" para agendar.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(proximasSesiones.take(5), key = { "${it.horario.id}_${it.jugador.id}" }) { sesion ->
                    val hoy = LocalDate.now(ZONA_GUAYAQUIL)
                    val esHoy = sesion.proximaFecha == hoy
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onNavigateToDetalleJugador(sesion.jugador.id) },
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (esHoy) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.primaryContainer
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SportsTennis,
                                    contentDescription = null,
                                    tint = if (esHoy) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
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
                                        text = sesion.jugador.nombre,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    EtiquetaBadge(
                                        texto = formatearFechaProxima(sesion.proximaFecha, sesion.horario.diaSemana),
                                        containerColor = if (esHoy) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                        contentColor = if (esHoy) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "${sesion.horario.horaInicio} - ${sesion.horario.horaFin}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = buildString {
                                        append(sesion.canchaNombre)
                                        if (sesion.ciudadNombre.isNotBlank()) append(" • ${sesion.ciudadNombre}")
                                        if (!sesion.canchaReferencia.isNullOrBlank()) append(" (${sesion.canchaReferencia})")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!sesion.horario.notas.isNullOrBlank()) {
                                    Text(
                                        text = sesion.horario.notas,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 5. Alertas de Pago (Pagos Próximos y Vencidos)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Pagos Próximos y Vencidos",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "${recordatorios.size} alerta(s)",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (recordatorios.any { it.esVencido }) TennisRedDestructive
                        else MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (recordatorios.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircleOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Todos los pagos de tus jugadores están al día.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(recordatorios, key = { it.id }) { rec ->
                    val bgColor = if (rec.esVencido) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.secondaryContainer
                    val fgColor = if (rec.esVencido) MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.onSecondaryContainer

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onNavigateToDetalleJugador(rec.jugadorId) },
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = bgColor),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AvatarConIniciales(nombre = rec.jugadorNombre, size = 42.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rec.jugadorNombre,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = fgColor
                                )
                                Text(
                                    text = rec.mensaje,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = fgColor.copy(alpha = 0.9f)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            FilledTonalButton(
                                onClick = { onNavigateToRegistrarPago(rec.jugadorId) },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = if (rec.esVencido) TennisRedDestructive else TennisYellowAction,
                                    contentColor = if (rec.esVencido) Color.White else TennisOnYellow
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text("Cobrar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoachKpiCard(
    titulo: String,
    valor: String,
    subtitulo: String,
    icono: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destacado: Boolean = false
) {
    Card(
        modifier = modifier.clickable { onClick() },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (destacado) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icono,
                contentDescription = null,
                tint = if (destacado) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = valor,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                color = if (destacado) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = titulo,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (destacado) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitulo,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (destacado) MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun QuickActionTile(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedCard(
        modifier = modifier.clickable { onClick() },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JugadoresListScreen(
    uiState: JugadoresUiState,
    onSearchQueryChange: (String) -> Unit,
    onCoachFiltroChange: (String?) -> Unit,
    onSeleccionarJugadorParaReasignar: (Jugador?) -> Unit,
    onReasignarCoach: (jugadorId: String, nuevoCoachId: String) -> Unit,
    onNavigateToDetalleJugador: (String) -> Unit,
    onNavigateToCrearJugador: () -> Unit,
    onLimpiarError: () -> Unit = {}
) {
    val isCoachPrincipal = uiState.isCoachPrincipal
    val coachId = uiState.coachId
    val searchQuery = uiState.searchQuery
    val coachFiltroId = uiState.coachFiltroId
    val jugadorParaReasignar = uiState.jugadorParaReasignar
    val coaches = uiState.coaches
    val coachesActivos = uiState.coachesActivos.ifEmpty { uiState.coaches }
    val items = uiState.jugadoresItems

    if (jugadorParaReasignar != null) {
        val jug = jugadorParaReasignar
        AlertDialog(
            onDismissRequest = { onSeleccionarJugadorParaReasignar(null) },
            title = { Text("Reasignar a ${jug.nombre}", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Selecciona el nuevo entrenador. Sus sesiones futuras se moverán automáticamente y se validará que no existan conflictos de horario:",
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
                                    style = MaterialTheme.typography.bodyMedium,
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
                TextButton(onClick = { onSeleccionarJugadorParaReasignar(null) }) {
                    Text("Cerrar")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Jugadores", fontWeight = FontWeight.Bold)
                        if (isCoachPrincipal) {
                            Text(
                                text = "Supervisión Coach Principal",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onNavigateToCrearJugador,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Default.Add, contentDescription = "Registrar nuevo jugador")
            }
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
                        .padding(top = 8.dp)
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
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Cerrar",
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            BuscadorLista(
                query = searchQuery,
                onQueryChange = onSearchQueryChange,
                placeholder = "Buscar por nombre, teléfono o correo...",
                modifier = Modifier.padding(vertical = 8.dp)
            )

            if (isCoachPrincipal) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = coachFiltroId == null,
                        onClick = { onCoachFiltroChange(null) },
                        label = { Text("Todos") }
                    )
                    FilterChip(
                        selected = coachFiltroId == coachId,
                        onClick = { onCoachFiltroChange(coachId) },
                        label = { Text("Mis jugadores") }
                    )
                    coaches.filter { it.id != coachId }.forEach { c ->
                        FilterChip(
                            selected = coachFiltroId == c.id,
                            onClick = { onCoachFiltroChange(if (coachFiltroId == c.id) null else c.id) },
                            label = { Text(c.nombre.split(" ").first()) }
                        )
                    }
                }
            }

            if (items.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (searchQuery.isBlank()) "No hay jugadores registrados en esta vista."
                        else "No se encontraron jugadores que coincidan con la búsqueda.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 84.dp, top = 4.dp)
                ) {
                    items(items, key = { it.jugador.id }) { itemUi ->
                        val jugador = itemUi.jugador
                        val coachNombre = itemUi.coachNombre
                        val diasActivos = itemUi.diasActivos
                        val horasTexto = itemUi.horasTexto
                        val estadoPago = itemUi.estadoPago

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onNavigateToDetalleJugador(jugador.id) },
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (jugador.estado == EstadoJugador.INACTIVO)
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                else MaterialTheme.colorScheme.surface
                            ),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AvatarConIniciales(nombre = jugador.nombre, size = 44.dp)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = jugador.nombre,
                                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            if (jugador.estado == EstadoJugador.INACTIVO) {
                                                EtiquetaBadge(
                                                    texto = "INACTIVO",
                                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            } else if (estadoPago != null) {
                                                val (bg, fg, txt) = when (estadoPago) {
                                                    EstadoPago.VENCIDO -> Triple(
                                                        MaterialTheme.colorScheme.errorContainer,
                                                        MaterialTheme.colorScheme.onErrorContainer,
                                                        "Vencido"
                                                    )
                                                    EstadoPago.PROXIMO -> Triple(
                                                        MaterialTheme.colorScheme.secondaryContainer,
                                                        MaterialTheme.colorScheme.onSecondaryContainer,
                                                        "Próximo"
                                                    )
                                                    EstadoPago.AL_DIA -> Triple(
                                                        MaterialTheme.colorScheme.primaryContainer,
                                                        MaterialTheme.colorScheme.onPrimaryContainer,
                                                        "Al día"
                                                    )
                                                }
                                                EtiquetaBadge(texto = txt, containerColor = bg, contentColor = fg)
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = if (isCoachPrincipal && coachNombre != null)
                                                    "Coach: $coachNombre • $${String.format("%.2f", jugador.valorMensual)}/mes"
                                                else "Cuota: $${String.format("%.2f", jugador.valorMensual)}/mes",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )

                                            if (isCoachPrincipal && jugador.estado == EstadoJugador.ACTIVO) {
                                                IconButton(
                                                    onClick = { onSeleccionarJugadorParaReasignar(jugador) },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.SwapHoriz,
                                                        contentDescription = "Reasignar entrenador",
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    DiasSemanaResaltados(diasActivos = diasActivos)

                                    if (horasTexto.isNotBlank()) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = horasTexto,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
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
fun ConfiguracionCoachScreen(
    uiState: ConfiguracionCoachUiState,
    temaSeleccionado: TemaApp?,
    onCambiarTema: (TemaApp?) -> Unit,
    onCambiarRecordarSesion: (Boolean) -> Unit,
    onCambiarDiasAnticipacion: (Int) -> Unit,
    onCambiarMinutosAnticipacionSesion: (Int) -> Unit = {},
    notificacionesPermitidas: Boolean = true,
    alarmasExactasPermitidas: Boolean = true,
    onSolicitarPermisoNotificaciones: () -> Unit = {},
    onSolicitarPermisoAlarmasExactas: () -> Unit = {},
    onSetMostrarConfirmarLogout: (Boolean) -> Unit,
    onCerrarSesion: () -> Unit,
    onLimpiarError: () -> Unit = {}
) {
    val recordarSesion = uiState.recordarSesion
    val diasAnticipacion = uiState.diasAnticipacion

    if (uiState.mostrarConfirmarLogout) {
        ConfirmacionDialog(
            titulo = "¿Cerrar Sesión?",
            mensaje = "¿Deseas cerrar tu sesión actual?",
            textoConfirmar = "Cerrar Sesión",
            esDestructivo = true,
            onConfirmar = onCerrarSesion,
            onCancelar = { onSetMostrarConfirmarLogout(false) }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ajustes", fontWeight = FontWeight.Bold) },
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
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = uiState.errorMessage,
                            color = MaterialTheme.colorScheme.onErrorContainer,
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

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Apariencia",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    SelectorTema(
                        temaSeleccionado = temaSeleccionado,
                        onCambiarTema = onCambiarTema
                    )
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Recordatorios de Pago",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Avisar $diasAnticipacion día(s) antes de finalizar el periodo mensual (aplica a alertas en la app y correos automáticos).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Slider(
                        value = diasAnticipacion.toFloat(),
                        onValueChange = { onCambiarDiasAnticipacion(it.toInt()) },
                        valueRange = 1f..7f,
                        steps = 5
                    )
                }
            }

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
                        text = "Recordatorios de sesiones",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Avisarme antes de cada sesión asignada:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    listOf(listOf(15, 30), listOf(60, 120)).forEach { fila ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            fila.forEach { minutos ->
                                FilterChip(
                                    modifier = Modifier.weight(1f),
                                    selected = uiState.minutosAnticipacionSesion == minutos,
                                    onClick = { onCambiarMinutosAnticipacionSesion(minutos) },
                                    label = { Text(if (minutos >= 60) "${minutos / 60} h" else "$minutos min") }
                                )
                            }
                        }
                    }
                    Text(
                        text = "Se programan hasta 14 días por adelantado. Los recordatorios son locales y solo corresponden al coach con sesión iniciada.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider()
                    Text(
                        text = if (notificacionesPermitidas) "Notificaciones: permitidas" else "Notificaciones: desactivadas; Android no podrá mostrar los avisos.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (!notificacionesPermitidas) {
                        OutlinedButton(onClick = onSolicitarPermisoNotificaciones, modifier = Modifier.fillMaxWidth()) {
                            Text("Permitir notificaciones")
                        }
                    }
                    Text(
                        text = if (alarmasExactasPermitidas) "Alarmas exactas: permitidas" else "Alarmas exactas: no permitidas; se usará un aviso de hora variable.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (!alarmasExactasPermitidas) {
                        OutlinedButton(onClick = onSolicitarPermisoAlarmasExactas, modifier = Modifier.fillMaxWidth()) {
                            Text("Configurar alarmas exactas")
                        }
                    }
                    Text(
                        text = "Algunos fabricantes pueden limitar avisos en segundo plano. Revisa la optimización de batería para AgendaTenis. Si fuerzas la detención desde Ajustes de Android, las alarmas se cancelan hasta volver a abrir la app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Switch Recordar Sesión
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Recordar Sesión",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "Mantener la sesión activa en este dispositivo",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = recordarSesion,
                        onCheckedChange = onCambiarRecordarSesion
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = { onSetMostrarConfirmarLogout(true) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = TennisRedDestructive,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Cerrar Sesión", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }
    }
}
