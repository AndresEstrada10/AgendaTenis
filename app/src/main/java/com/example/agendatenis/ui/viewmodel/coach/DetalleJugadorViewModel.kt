package com.example.agendatenis.ui.viewmodel.coach

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agendatenis.data.repository.IAgendaTenisRepository
import com.example.agendatenis.model.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class DetalleJugadorUiState(
    val jugador: Jugador? = null,
    val pagoCalculado: PagoCalculado? = null,
    val pagos: List<Pago> = emptyList(),
    val horariosAsignados: List<Horario> = emptyList(),
    val historialSesiones: List<HistorialSesion> = emptyList(),
    val canchasMap: Map<String, Cancha> = emptyMap(),
    val ciudadesMap: Map<String, Ciudad> = emptyMap(),
    val coachesMap: Map<String, Usuario> = emptyMap(),
    val coachesActivos: List<Usuario> = emptyList(),
    val coachAsignado: Usuario? = null,
    val puedeReasignar: Boolean = false,
    val puedeEnviarRecordatorio: Boolean = false,
    val mostrarDialogEliminarJugador: Boolean = false,
    val mostrarDialogReasignar: Boolean = false,
    val mostrarDialogEnviarRecordatorio: Boolean = false,
    val enviandoRecordatorio: Boolean = false,
    val horarioParaEliminar: Horario? = null,
    val pagoParaEliminar: Pago? = null,
    val mensajeResultado: String? = null,
    val esMensajeError: Boolean = false,
    val isLoading: Boolean = false
)

class DetalleJugadorViewModel(
    private val repository: IAgendaTenisRepository
) : ViewModel() {

    private val _jugadorId = MutableStateFlow("")
    private val _mostrarDialogEliminarJugador = MutableStateFlow(false)
    private val _mostrarDialogReasignar = MutableStateFlow(false)
    private val _mostrarDialogEnviarRecordatorio = MutableStateFlow(false)
    private val _enviandoRecordatorio = MutableStateFlow(false)
    private val _horarioParaEliminar = MutableStateFlow<Horario?>(null)
    private val _pagoParaEliminar = MutableStateFlow<Pago?>(null)
    private val _mensajeResultado = MutableStateFlow<Pair<String, Boolean>?>(null)

    fun init(jugadorId: String) {
        _jugadorId.value = jugadorId
    }

    fun cargarJugador(jugadorId: String) {
        _jugadorId.value = jugadorId
    }

    private data class ReminderUiState(
        val mostrarDialog: Boolean,
        val enviando: Boolean,
        val mensaje: Pair<String, Boolean>?
    )

    private data class DialogsState(
        val dialogEliminar: Boolean,
        val dialogReasignar: Boolean,
        val horarioEliminar: Horario?,
        val pagoEliminar: Pago?,
        val reminder: ReminderUiState
    )

    private data class CatalogosExtra(
        val horarios: List<Horario>,
        val historial: List<HistorialSesion>,
        val canchas: List<Cancha>,
        val ciudades: List<Ciudad>,
        val usuarios: List<Usuario>,
        val currentUser: Usuario?
    )

    private data class DomainDetalleData(
        val jugadores: List<Jugador>,
        val pagos: List<Pago>,
        val asignaciones: List<Asignacion>,
        val extra: CatalogosExtra
    )

    private val reminderUiFlow = combine(
        _mostrarDialogEnviarRecordatorio,
        _enviandoRecordatorio,
        _mensajeResultado
    ) { dialog, enviando, msg ->
        ReminderUiState(dialog, enviando, msg)
    }

    private val dialogsState = combine(
        _mostrarDialogEliminarJugador,
        _mostrarDialogReasignar,
        _horarioParaEliminar,
        _pagoParaEliminar,
        reminderUiFlow
    ) { d, r, h, p, rem ->
        DialogsState(d, r, h, p, rem)
    }

    private val catalogosYCoachesFlow = combine(
        repository.horarios,
        repository.historialSesiones,
        repository.canchas,
        repository.ciudades,
        combine(repository.usuarios, repository.usuarioActual, repository.configs) { u, actual, _ -> u to actual }
    ) { horarios, historial, canchas, ciudades, (usuarios, actual) ->
        CatalogosExtra(horarios, historial, canchas, ciudades, usuarios, actual)
    }

    private val domainDetalleFlow = combine(
        repository.jugadores,
        repository.pagos,
        repository.asignaciones,
        catalogosYCoachesFlow
    ) { jugadores, pagos, asignaciones, extra ->
        DomainDetalleData(jugadores, pagos, asignaciones, extra)
    }

    val uiState: StateFlow<DetalleJugadorUiState> = combine(
        _jugadorId,
        domainDetalleFlow,
        dialogsState
    ) { jId, domain, dialogs ->
        val jugador = domain.jugadores.firstOrNull { it.id == jId }
        val calc = if (jugador != null) repository.calcularEstadoPago(jugador.id) else null
        val jugadorPagos = domain.pagos.filter { it.jugadorId == jId }.sortedByDescending { it.fecha }
        val asignadosHorariosIds = domain.asignaciones.filter { it.jugadorId == jId }.map { it.horarioId }.toSet()
        val jugadorHorarios = domain.extra.horarios
            .filter { it.estado == EstadoHorario.ACTIVA && (it.jugadorId == jId || it.id in asignadosHorariosIds) }
            .sortedWith(compareBy({ it.diaSemana.diaIso }, { it.horaInicio }))
        val historialJugador = domain.extra.historial.filter { it.jugadorId == jId }
        val canchasMap = domain.extra.canchas.associateBy { it.id }
        val ciudadesMap = domain.extra.ciudades.associateBy { it.id }
        val coachesList = domain.extra.usuarios.filter { it.rol == Rol.COACH }
        val coachesMap = coachesList.associateBy { it.id }
        val coachesActivos = coachesList.filter { it.estado == EstadoUsuario.ACTIVO }.sortedBy { it.nombre }
        val coach = jugador?.let { j -> domain.extra.usuarios.firstOrNull { it.id == j.coachId } }
        val currentUser = domain.extra.currentUser
        val puedeReasignar = currentUser?.rol == Rol.ADMIN || currentUser?.esCoachPrincipal == true
        val puedeEnviarRecordatorio = jugador != null && currentUser != null && currentUser.estado == EstadoUsuario.ACTIVO && (
            currentUser.rol == Rol.ADMIN ||
                (currentUser.rol == Rol.COACH && currentUser.esCoachPrincipal) ||
                (currentUser.rol == Rol.COACH && jugador.coachId == currentUser.id)
            )

        DetalleJugadorUiState(
            jugador = jugador,
            pagoCalculado = calc,
            pagos = jugadorPagos,
            horariosAsignados = jugadorHorarios,
            historialSesiones = historialJugador,
            canchasMap = canchasMap,
            ciudadesMap = ciudadesMap,
            coachesMap = coachesMap,
            coachesActivos = coachesActivos,
            coachAsignado = coach,
            puedeReasignar = puedeReasignar,
            puedeEnviarRecordatorio = puedeEnviarRecordatorio,
            mostrarDialogEliminarJugador = dialogs.dialogEliminar,
            mostrarDialogReasignar = dialogs.dialogReasignar,
            mostrarDialogEnviarRecordatorio = dialogs.reminder.mostrarDialog,
            enviandoRecordatorio = dialogs.reminder.enviando,
            horarioParaEliminar = dialogs.horarioEliminar,
            pagoParaEliminar = dialogs.pagoEliminar,
            mensajeResultado = dialogs.reminder.mensaje?.first,
            esMensajeError = dialogs.reminder.mensaje?.second == true,
            isLoading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = DetalleJugadorUiState(isLoading = true)
    )

    fun solicitarEnviarRecordatorio() {
        if (_enviandoRecordatorio.value) return
        val state = uiState.value
        val jugador = state.jugador ?: return

        if (!state.puedeEnviarRecordatorio) {
            _mensajeResultado.value = "No tienes permisos para enviar recordatorios de pago a este jugador." to true
            return
        }
        if (jugador.estado != EstadoJugador.ACTIVO) {
            _mensajeResultado.value = "No se puede enviar un recordatorio porque el jugador está inactivo." to true
            return
        }
        if (!IAgendaTenisRepository.esCorreoValido(jugador.correo)) {
            _mensajeResultado.value = "El jugador no tiene un correo electrónico válido registrado. Edita su perfil antes de enviar." to true
            return
        }
        if (!jugador.valorMensual.isFinite() || jugador.valorMensual <= 0) {
            _mensajeResultado.value = "El jugador no tiene una cuota mensual válida configurada." to true
            return
        }
        val calc = state.pagoCalculado
        if (calc == null) {
            _mensajeResultado.value = "No existe información de pago registrada para este jugador." to true
            return
        }
        if (calc.estado == EstadoPago.AL_DIA) {
            _mensajeResultado.value = "El jugador se encuentra al día en sus pagos (próximo vencimiento: ${calc.proximaFecha}). No tiene un pago pendiente para recordar." to true
            return
        }

        _mensajeResultado.value = null
        _mostrarDialogEnviarRecordatorio.value = true
    }

    fun cancelarDialogEnviarRecordatorio() {
        _mostrarDialogEnviarRecordatorio.value = false
    }

    fun confirmarEnviarRecordatorio() {
        val jId = _jugadorId.value
        if (jId.isBlank() || _enviandoRecordatorio.value) return
        _mostrarDialogEnviarRecordatorio.value = false
        _enviandoRecordatorio.value = true
        _mensajeResultado.value = null

        viewModelScope.launch {
            val result = repository.enviarRecordatorioPagoJugador(jId)
            _enviandoRecordatorio.value = false
            result.onSuccess { msg ->
                _mensajeResultado.value = msg to false
            }.onFailure { err ->
                _mensajeResultado.value = (err.message ?: "No se pudo enviar el recordatorio de pago") to true
            }
        }
    }

    fun setMostrarDialogEliminarJugador(visible: Boolean) {
        _mostrarDialogEliminarJugador.value = visible
    }

    fun setMostrarConfirmarEliminar(visible: Boolean) {
        _mostrarDialogEliminarJugador.value = visible
    }

    fun setMostrarDialogReasignar(visible: Boolean) {
        _mostrarDialogReasignar.value = visible
        if (visible) _mensajeResultado.value = null
    }

    fun setHorarioParaEliminar(horario: Horario?) {
        _horarioParaEliminar.value = horario
    }

    fun eliminarHorarioConfirmado() {
        val horario = _horarioParaEliminar.value ?: return
        viewModelScope.launch {
            _horarioParaEliminar.value = null
            repository.eliminarHorario(horario.id).onFailure { error ->
                _mensajeResultado.value = (error.message ?: "No se pudo cancelar la sesión") to true
            }
        }
    }

    fun reasignarCoach(nuevoCoachId: String) {
        val jId = _jugadorId.value
        if (jId.isBlank()) return
        viewModelScope.launch {
            _mostrarDialogReasignar.value = false
            val res = repository.reasignarCoachAJugador(jId, nuevoCoachId)
            res.onSuccess {
                _mensajeResultado.value = "Jugador y sesiones futuras reasignados correctamente." to false
            }.onFailure { err ->
                _mensajeResultado.value = (err.message ?: "No se pudo reasignar el jugador") to true
            }
        }
    }

    fun setPagoParaEliminar(pago: Pago?) {
        _pagoParaEliminar.value = pago
    }

    fun setPagoAEliminar(pago: Pago?) {
        _pagoParaEliminar.value = pago
    }

    fun setMensajeResultado(mensaje: String?) {
        _mensajeResultado.value = mensaje?.let { it to false }
    }

    fun eliminarJugador(onSuccess: (String) -> Unit) {
        val jId = _jugadorId.value
        if (jId.isBlank()) return
        viewModelScope.launch {
            _mostrarDialogEliminarJugador.value = false
            val result = repository.eliminarJugador(jId)
            result.onSuccess { mensaje ->
                _mensajeResultado.value = mensaje to false
                onSuccess(mensaje)
            }.onFailure { error ->
                _mensajeResultado.value = (error.message ?: "Error al eliminar jugador") to true
            }
        }
    }

    fun eliminarJugadorConfirmado(onSuccess: () -> Unit) {
        eliminarJugador { onSuccess() }
    }

    fun eliminarPago(onSuccess: () -> Unit) {
        val pago = _pagoParaEliminar.value ?: return
        viewModelScope.launch {
            _pagoParaEliminar.value = null
            val result = repository.eliminarPago(pago.id)
            result.onSuccess {
                onSuccess()
            }.onFailure { error ->
                _mensajeResultado.value = (error.message ?: "Error al eliminar el pago") to true
            }
        }
    }

    fun eliminarPagoConfirmado() {
        eliminarPago {}
    }
}
