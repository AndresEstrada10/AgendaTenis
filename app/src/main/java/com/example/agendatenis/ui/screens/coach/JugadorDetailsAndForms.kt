package com.example.agendatenis.ui.screens.coach

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.agendatenis.model.*
import com.example.agendatenis.ui.components.*
import com.example.agendatenis.ui.theme.*
import com.example.agendatenis.ui.viewmodel.coach.DetalleJugadorUiState
import com.example.agendatenis.ui.viewmodel.coach.FormJugadorUiState
import com.example.agendatenis.ui.viewmodel.coach.FormPagoUiState
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetalleJugadorScreen(
    uiState: DetalleJugadorUiState,
    onBack: () -> Unit,
    onNavigateToEditarJugador: (String) -> Unit,
    onNavigateToRegistrarPago: (String) -> Unit,
    onNavigateToEditarPago: (jugadorId: String, pagoId: String) -> Unit,
    onNavigateToProgramarSesion: (jugadorId: String, coachId: String) -> Unit = { _, _ -> },
    onNavigateToEditarSesion: (coachId: String, horarioId: String, jugadorId: String) -> Unit = { _, _, _ -> },
    onSetHorarioParaEliminar: (Horario?) -> Unit = {},
    onConfirmarEliminarHorario: () -> Unit = {},
    onSetMostrarDialogReasignar: (Boolean) -> Unit = {},
    onConfirmarReasignarCoach: (String) -> Unit = {},
    onSetMostrarConfirmarEliminar: (Boolean) -> Unit,
    onConfirmarEliminarJugador: () -> Unit,
    onSetPagoAEliminar: (Pago?) -> Unit,
    onConfirmarEliminarPago: () -> Unit,
    onSolicitarEnviarRecordatorio: () -> Unit = {},
    onCancelarDialogEnviarRecordatorio: () -> Unit = {},
    onConfirmarEnviarRecordatorio: () -> Unit = {},
    onDismissMensaje: () -> Unit = {}
) {
    val jugador = uiState.jugador

    if (jugador == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Detalle de Jugador") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                        }
                    }
                )
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text("Jugador no encontrado")
            }
        }
        return
    }

    val coachAsignado = uiState.coachAsignado
    val jugadorHorarios = uiState.horariosAsignados
    val diasActivos = remember(jugadorHorarios) { jugadorHorarios.map { it.diaSemana }.toSet() }
    val historialSesiones = uiState.historialSesiones
    val historialPagos = uiState.pagos
    val estadoCalculado = uiState.pagoCalculado
    val canchasMap = uiState.canchasMap
    val ciudadesMap = uiState.ciudadesMap

    // Diálogo Reasignar Coach (Coach Principal / Admin)
    if (uiState.mostrarDialogReasignar) {
        AlertDialog(
            onDismissRequest = { onSetMostrarDialogReasignar(false) },
            title = { Text("Reasignar a ${jugador.nombre}", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Al confirmar se actualizarán sus sesiones futuras, se retirarán de la agenda anterior y se conservará el historial:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    uiState.coachesActivos.forEach { c ->
                        val isCurrent = c.id == jugador.coachId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !isCurrent) { onConfirmarReasignarCoach(c.id) }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isCurrent,
                                onClick = { if (!isCurrent) onConfirmarReasignarCoach(c.id) }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${c.nombre} ${if (isCurrent) "(Actual)" else ""}",
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onSetMostrarDialogReasignar(false) }) {
                    Text("Cerrar")
                }
            }
        )
    }

    // Diálogo cancelar sesión
    if (uiState.horarioParaEliminar != null) {
        val h = uiState.horarioParaEliminar
        ConfirmacionDialog(
            titulo = "¿Cancelar Sesión?",
            mensaje = "Se retirará la sesión de ${h.diaSemana.nombreCompleto} (${h.horaInicio} - ${h.horaFin}) y se conservará el registro en el historial.",
            textoConfirmar = "Cancelar Sesión",
            esDestructivo = true,
            onConfirmar = onConfirmarEliminarHorario,
            onCancelar = { onSetHorarioParaEliminar(null) }
        )
    }

    // Diálogo eliminar / desactivar jugador
    if (uiState.mostrarDialogEliminarJugador) {
        val tienePagos = historialPagos.isNotEmpty()
        ConfirmacionDialog(
            titulo = if (tienePagos) "¿Desactivar Jugador?" else "¿Eliminar Jugador?",
            mensaje = if (tienePagos)
                "El jugador '${jugador.nombre}' tiene pagos registrados en su historial. Pasará a estado INACTIVO para preservar sus registros."
            else
                "El jugador '${jugador.nombre}' no registra pagos. Se eliminará definitivamente de la base de datos.",
            textoConfirmar = if (tienePagos) "Desactivar" else "Eliminar definitivamente",
            esDestructivo = true,
            onConfirmar = onConfirmarEliminarJugador,
            onCancelar = { onSetMostrarConfirmarEliminar(false) }
        )
    }

    // Diálogo confirmar envío de recordatorio de pago
    if (uiState.mostrarDialogEnviarRecordatorio && estadoCalculado != null) {
        val estadoEtiqueta = when (estadoCalculado.estado) {
            EstadoPago.VENCIDO -> "Pago vencido"
            EstadoPago.PROXIMO -> "Próximo a vencer"
            EstadoPago.AL_DIA -> "Al día"
        }
        AlertDialog(
            onDismissRequest = onCancelarDialogEnviarRecordatorio,
            icon = {
                Icon(
                    imageVector = Icons.Default.Email,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = "¿Enviar recordatorio de pago?",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Se enviará un correo real de recordatorio de pago con los siguientes datos:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Jugador: ${jugador.nombre}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Correo: ${jugador.correo}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Cuota mensual: $${String.format("%.2f", estadoCalculado.valorMensual)}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Vencimiento: ${estadoCalculado.proximaFecha} ($estadoEtiqueta)",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = onConfirmarEnviarRecordatorio,
                    enabled = !uiState.enviandoRecordatorio
                ) {
                    Text("Enviar recordatorio", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onCancelarDialogEnviarRecordatorio,
                    enabled = !uiState.enviandoRecordatorio
                ) {
                    Text("Cancelar")
                }
            }
        )
    }

    // Diálogo eliminar pago
    if (uiState.pagoParaEliminar != null) {
        val pago = uiState.pagoParaEliminar
        ConfirmacionDialog(
            titulo = "¿Eliminar Registro de Pago?",
            mensaje = "Se eliminará el pago de $${String.format("%.2f", pago.monto)} registrado el ${pago.fecha}. Esto recalculará automáticamente la próxima fecha de vencimiento.",
            textoConfirmar = "Eliminar",
            esDestructivo = true,
            onConfirmar = onConfirmarEliminarPago,
            onCancelar = { onSetPagoAEliminar(null) }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(jugador.nombre, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                },
                actions = {
                    IconButton(onClick = { onNavigateToEditarJugador(jugador.id) }) {
                        Icon(Icons.Default.Edit, contentDescription = "Editar Jugador")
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
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(top = 10.dp, bottom = 44.dp)
        ) {
            if (uiState.mensajeResultado != null) {
                item {
                    val bannerBg = if (uiState.esMensajeError) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    }
                    val bannerFg = if (uiState.esMensajeError) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = bannerBg),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (uiState.esMensajeError) Icons.Default.ErrorOutline else Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = bannerFg,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = uiState.mensajeResultado,
                                color = bannerFg,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = onDismissMensaje, modifier = Modifier.size(28.dp)) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Cerrar",
                                    tint = bannerFg
                                )
                            }
                        }
                    }
                }
            }

            // Tarjeta de Perfil
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            AvatarConIniciales(nombre = jugador.nombre, size = 56.dp)
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = jugador.nombre,
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    text = "Coach: ${coachAsignado?.nombre ?: "Sin asignar"}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Inicio: ${jugador.fechaInicio}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (jugador.estado == EstadoJugador.INACTIVO) {
                                EtiquetaBadge(
                                    texto = "INACTIVO",
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Spacer(modifier = Modifier.height(10.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Phone, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = jugador.telefono, style = MaterialTheme.typography.bodyMedium)
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Email, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = jugador.correo, style = MaterialTheme.typography.bodyMedium)
                        }

                        if (uiState.puedeReasignar && jugador.estado == EstadoJugador.ACTIVO) {
                            Spacer(modifier = Modifier.height(12.dp))
                            OutlinedButton(
                                onClick = { onSetMostrarDialogReasignar(true) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Reasignar a otro entrenador", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // Estado de Pago y Cuota Mensual Individual
            if (estadoCalculado != null) {
                item {
                    val calc = estadoCalculado
                    val (bgColor, accentColor, estadoTitulo) = when (calc.estado) {
                        EstadoPago.VENCIDO -> Triple(
                            MaterialTheme.colorScheme.errorContainer,
                            MaterialTheme.colorScheme.onErrorContainer,
                            "PAGO VENCIDO"
                        )
                        EstadoPago.PROXIMO -> Triple(
                            MaterialTheme.colorScheme.secondaryContainer,
                            MaterialTheme.colorScheme.onSecondaryContainer,
                            "PAGO PRÓXIMO A VENCER"
                        )
                        EstadoPago.AL_DIA -> Triple(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.onPrimaryContainer,
                            "PAGO AL DÍA"
                        )
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = bgColor)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = estadoTitulo,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = accentColor,
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "$${String.format("%.2f", calc.valorMensual)} / mes",
                                    fontWeight = FontWeight.ExtraBold,
                                    color = accentColor,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Text(
                                text = "Próximo vencimiento: ${calc.proximaFecha}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = accentColor
                            )
                            Text(
                                text = "Fecha ancla: ${calc.fechaAncla}",
                                style = MaterialTheme.typography.bodySmall,
                                color = accentColor.copy(alpha = 0.85f)
                            )
                            Text(
                                text = when {
                                    calc.diasRestantes < 0 -> "Venció hace ${-calc.diasRestantes} día(s)"
                                    calc.diasRestantes == 0L -> "Finaliza hoy (corresponde pagar siguiente periodo)"
                                    else -> "Faltan ${calc.diasRestantes} día(s) para el siguiente periodo"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = accentColor
                            )

                            if (uiState.puedeEnviarRecordatorio) {
                                Spacer(modifier = Modifier.height(8.dp))
                                if (calc.estado == EstadoPago.AL_DIA) {
                                    OutlinedButton(
                                        onClick = onSolicitarEnviarRecordatorio,
                                        enabled = !uiState.enviandoRecordatorio,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        if (uiState.enviandoRecordatorio) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Enviando recordatorio...", fontWeight = FontWeight.SemiBold)
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.Email,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Enviar recordatorio de pago", fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                } else {
                                    Button(
                                        onClick = onSolicitarEnviarRecordatorio,
                                        enabled = !uiState.enviandoRecordatorio,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (calc.estado == EstadoPago.VENCIDO) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            },
                                            contentColor = if (calc.estado == EstadoPago.VENCIDO) {
                                                MaterialTheme.colorScheme.onError
                                            } else {
                                                MaterialTheme.colorScheme.onPrimary
                                            }
                                        )
                                    ) {
                                        if (uiState.enviandoRecordatorio) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = if (calc.estado == EstadoPago.VENCIDO) {
                                                    MaterialTheme.colorScheme.onError
                                                } else {
                                                    MaterialTheme.colorScheme.onPrimary
                                                }
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Enviando recordatorio...", fontWeight = FontWeight.SemiBold)
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.Email,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Enviar recordatorio de pago", fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Sesiones Programadas del Jugador
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Sesiones Programadas",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            if (jugador.estado == EstadoJugador.ACTIVO) {
                                FilledTonalButton(
                                    onClick = { onNavigateToProgramarSesion(jugador.id, jugador.coachId) },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Programar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        DiasSemanaResaltados(diasActivos = diasActivos)

                        if (jugadorHorarios.isEmpty()) {
                            Text(
                                text = "Este jugador aún no tiene sesiones programadas. Presiona \"Programar\" para configurar sus días, horarios y cancha.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            jugadorHorarios.forEach { h ->
                                val cancha = canchasMap[h.canchaId]
                                val ciudad = cancha?.let { ciudadesMap[it.ciudadId] }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AccessTime,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${h.diaSemana.nombreCompleto} • ${h.horaInicio} - ${h.horaFin}",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                        Text(
                                            text = buildString {
                                                append(cancha?.nombre ?: "Cancha")
                                                if (ciudad != null) append(" (${ciudad.nombre})")
                                                if (!h.notas.isNullOrBlank()) append(" • ${h.notas}")
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = { onNavigateToEditarSesion(h.coachId, h.id, jugador.id) },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = "Editar sesión", modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(
                                        onClick = { onSetHorarioParaEliminar(h) },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.Cancel, contentDescription = "Cancelar sesión", tint = TennisRedDestructive, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Historial de Sesiones preservado (reasignaciones, cambios, cancelaciones)
            if (historialSesiones.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Historial de Sesiones (${historialSesiones.size})",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            historialSesiones.take(6).forEach { hist ->
                                val coachHist = uiState.coachesMap[hist.coachId]
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surface)
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "${hist.diaSemana.nombreCompleto} (${hist.horaInicio} - ${hist.horaFin})",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    Text(
                                        text = "Coach: ${coachHist?.nombre ?: "Coach"} • ${hist.detalle ?: hist.motivo.name}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Historial de Pagos
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Historial de Pagos (${historialPagos.size})",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Button(
                        onClick = { onNavigateToRegistrarPago(jugador.id) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TennisYellowAction,
                            contentColor = TennisOnYellow
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Registrar Pago", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }

            if (historialPagos.isEmpty()) {
                item {
                    Text(
                        text = "No hay registros de pago. El estado se calcula a partir de la fecha de inicio.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(historialPagos, key = { it.id }) { pago ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "$${String.format("%.2f", pago.monto)}",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                )
                                Text(
                                    text = "Fecha: ${pago.fecha}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!pago.observacion.isNullOrBlank()) {
                                    Text(
                                        text = pago.observacion,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                            IconButton(onClick = { onNavigateToEditarPago(jugador.id, pago.id) }) {
                                Icon(Icons.Default.Edit, contentDescription = "Editar Pago", tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = { onSetPagoAEliminar(pago) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Eliminar Pago", tint = TennisRedDestructive)
                            }
                        }
                    }
                }
            }

            // Botón Eliminar / Desactivar Jugador
            item {
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { onSetMostrarConfirmarEliminar(true) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = TennisRedDestructive
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (historialPagos.isNotEmpty()) "Desactivar Jugador (Conservar Historial)" else "Eliminar Jugador",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormJugadorScreen(
    uiState: FormJugadorUiState,
    isCoachPrincipal: Boolean,
    isAdmin: Boolean,
    onNombreChange: (String) -> Unit,
    onTelefonoChange: (String) -> Unit,
    onCorreoChange: (String) -> Unit,
    onFechaInicioChange: (LocalDate) -> Unit,
    onFechaInicioTextoChange: (String) -> Unit = { texto ->
        runCatching { LocalDate.parse(texto.trim()) }.getOrNull()?.let(onFechaInicioChange)
    },
    onValorMensualChange: (String) -> Unit,
    onCoachIdChange: (String) -> Unit,
    onToggleHorario: (String) -> Unit = {},
    onGuardarClick: () -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (!uiState.esEdicion) "Nuevo Jugador" else "Editar Jugador", fontWeight = FontWeight.Bold) },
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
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

            OutlinedTextField(
                value = uiState.nombre,
                onValueChange = onNombreChange,
                label = { Text("Nombre completo *") },
                leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            OutlinedTextField(
                value = uiState.telefono,
                onValueChange = onTelefonoChange,
                label = { Text("Teléfono de contacto *") },
                leadingIcon = { Icon(Icons.Default.Phone, contentDescription = null) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            OutlinedTextField(
                value = uiState.correo,
                onValueChange = onCorreoChange,
                label = { Text("Correo electrónico (para recordatorios) *") },
                leadingIcon = { Icon(Icons.Default.Email, contentDescription = null) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            OutlinedTextField(
                value = uiState.fechaInicioTexto,
                onValueChange = onFechaInicioTextoChange,
                label = { Text("Fecha de inicio (AAAA-MM-DD) *") },
                leadingIcon = { Icon(Icons.Default.CalendarToday, contentDescription = null) },
                placeholder = { Text("2026-12-10") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            OutlinedTextField(
                value = uiState.valorMensual,
                onValueChange = onValorMensualChange,
                label = { Text("Cuota mensual individual ($) *") },
                leadingIcon = { Icon(Icons.Default.AttachMoney, contentDescription = null) },
                placeholder = { Text("Ej. 75.00") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            // Asignación de Entrenador para Administrador o Coach Principal
            if (isAdmin || isCoachPrincipal) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Entrenador Asignado *",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        if (uiState.coaches.isEmpty()) {
                            Text(
                                text = "No hay entrenadores activos disponibles para asignar.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else {
                            uiState.coaches.forEach { c ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onCoachIdChange(c.id) }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = uiState.coachId == c.id,
                                        onClick = { onCoachIdChange(c.id) }
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (c.esCoachPrincipal) "${c.nombre} (Coach Principal)" else c.nombre,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Nota informativa sobre programación de sesiones por jugador
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Horarios y Sesiones",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                    if (uiState.esEdicion && uiState.sesionesActuales.isNotEmpty()) {
                        Text(
                            text = "Este jugador tiene ${uiState.sesionesActuales.size} sesión(es) activa(s). Puedes agregarlas o editarlas desde su perfil o desde Agenda.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "Una vez guardado el jugador, configura sus días, horarios y cancha desde su perfil o desde la sección Agenda.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Button(
                onClick = onGuardarClick,
                enabled = !uiState.isGuardando,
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
                    Text("Guardar Jugador", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormPagoScreen(
    uiState: FormPagoUiState,
    onFechaChange: (LocalDate) -> Unit,
    onFechaTextoChange: (String) -> Unit = { texto ->
        runCatching { LocalDate.parse(texto.trim()) }.getOrNull()?.let(onFechaChange)
    },
    onMontoChange: (String) -> Unit,
    onObservacionChange: (String) -> Unit,
    onGuardarClick: () -> Unit,
    onBack: () -> Unit
) {
    val jugador = uiState.jugador

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (!uiState.esEdicion) "Registrar Pago" else "Editar Pago", fontWeight = FontWeight.Bold) },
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
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = jugador?.nombre ?: "Jugador",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "Cuota mensual individual: $${String.format("%.2f", jugador?.valorMensual ?: 0.0)}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f)
                    )
                }
            }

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

            OutlinedTextField(
                value = uiState.monto,
                onValueChange = onMontoChange,
                label = { Text("Monto a registrar ($) *") },
                leadingIcon = { Icon(Icons.Default.AttachMoney, contentDescription = null) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            OutlinedTextField(
                value = uiState.fechaTexto,
                onValueChange = onFechaTextoChange,
                label = { Text("Fecha de pago (AAAA-MM-DD) *") },
                leadingIcon = { Icon(Icons.Default.CalendarToday, contentDescription = null) },
                placeholder = { Text("2026-12-10") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            OutlinedTextField(
                value = uiState.observacion,
                onValueChange = onObservacionChange,
                label = { Text("Observación (opcional)") },
                placeholder = { Text("Ej. Efectivo / Transferencia bancaria") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            Spacer(modifier = Modifier.height(6.dp))

            Button(
                onClick = onGuardarClick,
                enabled = !uiState.isGuardando,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = TennisYellowAction,
                    contentColor = TennisOnYellow
                ),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (uiState.isGuardando) {
                    CircularProgressIndicator(
                        color = TennisOnYellow,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(22.dp)
                    )
                } else {
                    Text("Guardar Pago", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }
    }
}
