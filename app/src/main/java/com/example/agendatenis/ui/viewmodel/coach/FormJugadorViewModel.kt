package com.example.agendatenis.ui.viewmodel.coach

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agendatenis.data.repository.IAgendaTenisRepository
import com.example.agendatenis.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

data class FormJugadorUiState(
    val jugadorId: String? = null,
    val nombre: String = "",
    val telefono: String = "",
    val correo: String = "",
    val fechaInicio: LocalDate = LocalDate.now(ZONA_GUAYAQUIL),
    val fechaInicioTexto: String = LocalDate.now(ZONA_GUAYAQUIL).toString(),
    val valorMensual: String = "50.0",
    val coachId: String = "",
    val horariosSeleccionados: Set<String> = emptySet(),
    val sesionesActuales: List<Horario> = emptyList(),
    val coaches: List<Usuario> = emptyList(),
    val horariosDisponibles: List<Horario> = emptyList(),
    val canchasMap: Map<String, Cancha> = emptyMap(),
    val ciudadesMap: Map<String, Ciudad> = emptyMap(),
    val errorMessage: String? = null,
    val isGuardando: Boolean = false,
    val esEdicion: Boolean = false
)

class FormJugadorViewModel(
    private val repository: IAgendaTenisRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(FormJugadorUiState())
    val uiState: StateFlow<FormJugadorUiState> = _uiState.asStateFlow()
    private var initialized = false
    private var horariosModificadosManualmente = false

    fun init(coachId: String, jugadorId: String?) {
        if (!initialized) {
            val allCoaches = repository.usuarios.value.filter { it.rol == Rol.COACH }
            val canchasMap = repository.canchas.value.associateBy { it.id }
            val ciudadesMap = repository.ciudades.value.associateBy { it.id }

            var nombre = ""
            var telefono = ""
            var correo = ""
            var fechaInicio = LocalDate.now(ZONA_GUAYAQUIL)
            var valorMensual = "50.0"
            var targetCoachId = if (allCoaches.any { it.id == coachId && it.estado == EstadoUsuario.ACTIVO }) {
                coachId
            } else {
                allCoaches.firstOrNull { it.estado == EstadoUsuario.ACTIVO }?.id
                    ?: allCoaches.firstOrNull()?.id
                    ?: ""
            }
            var horariosSel = emptySet<String>()
            var sesionesActuales = emptyList<Horario>()
            var errorInit: String? = null

            if (jugadorId != null) {
                val j = repository.jugadores.value.firstOrNull { it.id == jugadorId }
                if (j != null) {
                    nombre = j.nombre
                    telefono = j.telefono
                    correo = j.correo
                    fechaInicio = j.fechaInicio
                    valorMensual = j.valorMensual.toString()
                    targetCoachId = j.coachId
                    val asigIds = repository.asignaciones.value
                        .filter { it.jugadorId == jugadorId }
                        .map { it.horarioId }
                        .toSet()
                    sesionesActuales = repository.horarios.value
                        .filter { it.estado == EstadoHorario.ACTIVA && (it.jugadorId == jugadorId || it.id in asigIds) }
                        .sortedWith(compareBy({ it.diaSemana.diaIso }, { it.horaInicio }))
                    horariosSel = sesionesActuales.map { it.id }.toSet()
                } else {
                    errorInit = "No se encontró el jugador solicitado"
                }
            }

            val coachesDisponibles = allCoaches.filter {
                it.estado == EstadoUsuario.ACTIVO || it.id == targetCoachId
            }.sortedBy { it.nombre }

            val horariosDisponibles = repository.horarios.value.filter {
                it.coachId == targetCoachId && it.estado == EstadoHorario.ACTIVA
            }

            _uiState.value = FormJugadorUiState(
                jugadorId = jugadorId,
                nombre = nombre,
                telefono = telefono,
                correo = correo,
                fechaInicio = fechaInicio,
                fechaInicioTexto = fechaInicio.toString(),
                valorMensual = valorMensual,
                coachId = targetCoachId,
                horariosSeleccionados = horariosSel,
                sesionesActuales = sesionesActuales,
                coaches = coachesDisponibles,
                horariosDisponibles = horariosDisponibles,
                canchasMap = canchasMap,
                ciudadesMap = ciudadesMap,
                errorMessage = errorInit,
                esEdicion = jugadorId != null
            )
            initialized = true
        }
    }

    fun onNombreChange(nombre: String) {
        _uiState.update { it.copy(nombre = nombre, errorMessage = null) }
    }

    fun onTelefonoChange(telefono: String) {
        _uiState.update { it.copy(telefono = telefono, errorMessage = null) }
    }

    fun onCorreoChange(correo: String) {
        _uiState.update { it.copy(correo = correo, errorMessage = null) }
    }

    fun onFechaInicioChange(fecha: LocalDate) {
        _uiState.update {
            it.copy(
                fechaInicio = fecha,
                fechaInicioTexto = fecha.toString(),
                errorMessage = null
            )
        }
    }

    fun onFechaInicioTextoChange(texto: String) {
        val parsed = runCatching { LocalDate.parse(texto.trim()) }.getOrNull()
        _uiState.update {
            it.copy(
                fechaInicioTexto = texto,
                fechaInicio = parsed ?: it.fechaInicio,
                errorMessage = null
            )
        }
    }

    fun onValorMensualChange(valor: String) {
        _uiState.update { it.copy(valorMensual = valor, errorMessage = null) }
    }

    fun onCoachIdChange(coachId: String) {
        val nuevosHorariosDisponibles = repository.horarios.value.filter {
            it.coachId == coachId && it.estado == EstadoHorario.ACTIVA
        }
        _uiState.update {
            it.copy(
                coachId = coachId,
                horariosDisponibles = nuevosHorariosDisponibles,
                errorMessage = null
            )
        }
    }

    fun toggleHorario(horarioId: String) {
        horariosModificadosManualmente = true
        _uiState.update { state ->
            val set = if (state.horariosSeleccionados.contains(horarioId)) {
                state.horariosSeleccionados - horarioId
            } else {
                state.horariosSeleccionados + horarioId
            }
            state.copy(horariosSeleccionados = set)
        }
    }

    fun guardar(onSuccess: () -> Unit) {
        val state = _uiState.value
        if (state.isGuardando) return

        val nombre = state.nombre.trim()
        val telefono = state.telefono.trim()
        val correo = state.correo.trim()
        val fechaParsed = runCatching { LocalDate.parse(state.fechaInicioTexto.trim()) }.getOrNull()
        val valorDouble = state.valorMensual.trim().replace(',', '.').toDoubleOrNull()

        if (nombre.isBlank()) {
            _uiState.update { it.copy(errorMessage = "El nombre es obligatorio") }
            return
        }
        val digitosTelefono = telefono.count { it.isDigit() }
        val formatoTelefonoValido = telefono.all { it.isDigit() || it in " +-()" }
        if (telefono.isBlank() || digitosTelefono < 7 || !formatoTelefonoValido) {
            _uiState.update {
                it.copy(errorMessage = "El teléfono es obligatorio y debe contener al menos 7 dígitos válidos")
            }
            return
        }
        if (!IAgendaTenisRepository.esCorreoValido(correo)) {
            _uiState.update {
                it.copy(errorMessage = "El correo electrónico es obligatorio y debe tener un formato válido")
            }
            return
        }
        if (fechaParsed == null) {
            _uiState.update {
                it.copy(errorMessage = "La fecha de inicio debe tener el formato válido AAAA-MM-DD")
            }
            return
        }
        if (valorDouble == null || !valorDouble.isFinite() || valorDouble <= 0) {
            _uiState.update {
                it.copy(errorMessage = "El valor mensual debe ser un número válido mayor a 0")
            }
            return
        }
        if (state.coachId.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Debe seleccionar un coach responsable") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isGuardando = true, errorMessage = null) }
            val result = repository.guardarJugador(
                id = state.jugadorId,
                nombre = nombre,
                telefono = telefono,
                correo = correo,
                fechaInicio = fechaParsed,
                valorMensual = valorDouble,
                coachId = state.coachId,
                horariosIds = if (horariosModificadosManualmente) state.horariosSeleccionados.toList() else emptyList(),
                actualizarAsignaciones = horariosModificadosManualmente
            )
            result.onSuccess {
                onSuccess()
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isGuardando = false,
                        errorMessage = error.message ?: "Error al guardar jugador"
                    )
                }
            }
        }
    }

    fun guardarJugador(onSuccess: () -> Unit) {
        guardar(onSuccess)
    }
}
