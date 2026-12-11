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
import java.time.LocalTime

data class FormHorarioUiState(
    val horarioId: String? = null,
    val coachId: String = "",
    val jugadorId: String = "",
    val canchaId: String = "",
    val diaSemana: DiaSemana = DiaSemana.LUNES,
    val diasSeleccionados: Set<DiaSemana> = setOf(DiaSemana.LUNES),
    val horaInicio: LocalTime = LocalTime.of(8, 0),
    val horaFin: LocalTime = LocalTime.of(9, 30),
    val horaInicioTexto: String = "08:00",
    val horaFinTexto: String = "09:30",
    val notas: String = "",
    val jugadoresDisponibles: List<Jugador> = emptyList(),
    val coachesMap: Map<String, Usuario> = emptyMap(),
    val canchas: List<Cancha> = emptyList(),
    val ciudadesMap: Map<String, Ciudad> = emptyMap(),
    val coaches: List<Usuario> = emptyList(),
    val errorMessage: String? = null,
    val isGuardando: Boolean = false,
    val esEdicion: Boolean = false
)

class FormHorarioViewModel(
    private val repository: IAgendaTenisRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(FormHorarioUiState())
    val uiState: StateFlow<FormHorarioUiState> = _uiState.asStateFlow()
    private var initialized = false

    fun init(coachId: String, horarioId: String?, jugadorIdParam: String? = null) {
        if (!initialized) {
            val currentUser = repository.usuarioActual.value
            val esAdminOPrincipal = currentUser == null ||
                currentUser.rol == Rol.ADMIN ||
                currentUser.esCoachPrincipal

            val canchasList = repository.canchas.value
            val ciudadesMap = repository.ciudades.value.associateBy { it.id }
            val coachesList = repository.usuarios.value.filter { it.rol == Rol.COACH }
            val coachesMap = coachesList.associateBy { it.id }
            val allActivePlayers = repository.jugadores.value
                .filter { it.estado == EstadoJugador.ACTIVO }
                .sortedBy { it.nombre }

            var selectedCoachId = if (coachesList.any { it.id == coachId }) {
                coachId
            } else {
                coachesList.firstOrNull { it.estado == EstadoUsuario.ACTIVO }?.id ?: coachId
            }

            val jugadoresFiltrados = if (esAdminOPrincipal) {
                if (coachId.isNotBlank() && allActivePlayers.any { it.coachId == coachId } && jugadorIdParam == null && horarioId == null) {
                    // Priorizar jugadores del coach seleccionado si viene desde gestión de ese coach, pero permitir todos
                    allActivePlayers.sortedWith(compareByDescending<Jugador> { it.coachId == coachId }.thenBy { it.nombre })
                } else {
                    allActivePlayers
                }
            } else {
                allActivePlayers.filter { it.coachId == currentUser.id }
            }

            var selectedJugadorId = when {
                !jugadorIdParam.isNullOrBlank() && jugadoresFiltrados.any { it.id == jugadorIdParam } -> jugadorIdParam
                jugadoresFiltrados.any { it.coachId == selectedCoachId } ->
                    jugadoresFiltrados.first { it.coachId == selectedCoachId }.id
                else -> jugadoresFiltrados.firstOrNull()?.id ?: ""
            }
            var selectedCanchaId = canchasList.firstOrNull()?.id ?: ""
            var selectedDia = DiaSemana.LUNES
            var selectedDias = setOf(DiaSemana.LUNES)
            var selectedInicio = LocalTime.of(8, 0)
            var selectedFin = LocalTime.of(9, 30)
            var notasInicial = ""
            var errorInit: String? = null

            if (horarioId != null) {
                val h = repository.horarios.value.firstOrNull { it.id == horarioId }
                if (h != null) {
                    selectedCoachId = h.coachId
                    selectedCanchaId = h.canchaId
                    selectedDia = h.diaSemana
                    selectedDias = setOf(h.diaSemana)
                    selectedInicio = h.horaInicio
                    selectedFin = h.horaFin
                    notasInicial = h.notas.orEmpty()
                    val jIdDeHorario = h.jugadorId
                        ?: repository.asignaciones.value.firstOrNull { it.horarioId == h.id }?.jugadorId
                    if (!jIdDeHorario.isNullOrBlank()) {
                        selectedJugadorId = jIdDeHorario
                    }
                } else {
                    errorInit = "No se encontró la sesión solicitada"
                }
            } else if (selectedJugadorId.isNotBlank()) {
                jugadoresFiltrados.firstOrNull { it.id == selectedJugadorId }?.let { jug ->
                    selectedCoachId = jug.coachId
                }
            }

            _uiState.value = FormHorarioUiState(
                horarioId = horarioId,
                coachId = selectedCoachId,
                jugadorId = selectedJugadorId,
                canchaId = selectedCanchaId,
                diaSemana = selectedDia,
                diasSeleccionados = selectedDias,
                horaInicio = selectedInicio,
                horaFin = selectedFin,
                horaInicioTexto = selectedInicio.toString().take(5),
                horaFinTexto = selectedFin.toString().take(5),
                notas = notasInicial,
                jugadoresDisponibles = jugadoresFiltrados,
                coachesMap = coachesMap,
                canchas = canchasList,
                ciudadesMap = ciudadesMap,
                coaches = coachesList,
                errorMessage = errorInit,
                esEdicion = horarioId != null
            )
            initialized = true
        }
    }

    fun onJugadorIdChange(jugadorId: String) {
        val jugador = _uiState.value.jugadoresDisponibles.firstOrNull { it.id == jugadorId }
        _uiState.update {
            it.copy(
                jugadorId = jugadorId,
                coachId = jugador?.coachId ?: it.coachId,
                errorMessage = null
            )
        }
    }

    fun onCoachIdChange(coachId: String) {
        val jugadoresDelCoach = _uiState.value.jugadoresDisponibles.filter { it.coachId == coachId }
        val jugadorActualValido = jugadoresDelCoach.any { it.id == _uiState.value.jugadorId }
        _uiState.update {
            it.copy(
                coachId = coachId,
                jugadorId = if (jugadorActualValido) it.jugadorId else (jugadoresDelCoach.firstOrNull()?.id ?: it.jugadorId),
                errorMessage = null
            )
        }
    }

    fun onCanchaIdChange(canchaId: String) {
        _uiState.update { it.copy(canchaId = canchaId, errorMessage = null) }
    }

    fun onDiaSemanaChange(dia: DiaSemana) {
        _uiState.update {
            it.copy(
                diaSemana = dia,
                diasSeleccionados = setOf(dia),
                errorMessage = null
            )
        }
    }

    fun onToggleDiaSemana(dia: DiaSemana) {
        _uiState.update { state ->
            if (state.esEdicion) {
                state.copy(diaSemana = dia, diasSeleccionados = setOf(dia), errorMessage = null)
            } else {
                val nuevos = if (dia in state.diasSeleccionados) {
                    if (state.diasSeleccionados.size > 1) state.diasSeleccionados - dia else state.diasSeleccionados
                } else {
                    state.diasSeleccionados + dia
                }
                state.copy(
                    diaSemana = nuevos.minByOrNull { it.diaIso } ?: dia,
                    diasSeleccionados = nuevos,
                    errorMessage = null
                )
            }
        }
    }

    fun onHoraInicioChange(hora: LocalTime) {
        _uiState.update {
            it.copy(
                horaInicio = hora,
                horaInicioTexto = hora.toString().take(5),
                errorMessage = null
            )
        }
    }

    fun onHoraFinChange(hora: LocalTime) {
        _uiState.update {
            it.copy(
                horaFin = hora,
                horaFinTexto = hora.toString().take(5),
                errorMessage = null
            )
        }
    }

    fun onHoraInicioTextoChange(texto: String) {
        val parsed = runCatching { LocalTime.parse(texto.trim()) }.getOrNull()
        _uiState.update {
            it.copy(
                horaInicioTexto = texto,
                horaInicio = parsed ?: it.horaInicio,
                errorMessage = null
            )
        }
    }

    fun onHoraFinTextoChange(texto: String) {
        val parsed = runCatching { LocalTime.parse(texto.trim()) }.getOrNull()
        _uiState.update {
            it.copy(
                horaFinTexto = texto,
                horaFin = parsed ?: it.horaFin,
                errorMessage = null
            )
        }
    }

    fun onNotasChange(notas: String) {
        _uiState.update { it.copy(notas = notas, errorMessage = null) }
    }

    fun guardar(onSuccess: () -> Unit) {
        val state = _uiState.value
        if (state.isGuardando) return

        val jugadorId = state.jugadorId
        val canchaId = state.canchaId
        val dias = state.diasSeleccionados.sortedBy { it.diaIso }
        val inicio = runCatching { LocalTime.parse(state.horaInicioTexto.trim()) }.getOrNull()
        val fin = runCatching { LocalTime.parse(state.horaFinTexto.trim()) }.getOrNull()

        if (jugadorId.isBlank()) {
            _uiState.update {
                it.copy(errorMessage = "Debes seleccionar un jugador asignado para programar sus sesiones")
            }
            return
        }
        if (dias.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Selecciona al menos un día de entrenamiento") }
            return
        }
        if (canchaId.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Debe seleccionar una cancha o sector") }
            return
        }
        if (inicio == null || fin == null) {
            _uiState.update {
                it.copy(errorMessage = "Las horas deben tener formato válido HH:MM (ej. 08:00)")
            }
            return
        }
        if (!fin.isAfter(inicio)) {
            _uiState.update {
                it.copy(errorMessage = "La hora de fin debe ser posterior a la hora de inicio")
            }
            return
        }

        val jugador = state.jugadoresDisponibles.firstOrNull { it.id == jugadorId }
        val coachIdEfectivo = jugador?.coachId ?: state.coachId

        viewModelScope.launch {
            _uiState.update { it.copy(isGuardando = true, errorMessage = null) }
            val result: Result<Any> = if (!state.esEdicion) {
                repository.guardarSesionesJugador(
                    jugadorId = jugadorId,
                    canchaId = canchaId,
                    diasSemana = dias,
                    horaInicio = inicio,
                    horaFin = fin,
                    notas = state.notas
                )
            } else {
                repository.guardarHorario(
                    id = state.horarioId,
                    coachId = coachIdEfectivo,
                    canchaId = canchaId,
                    diaSemana = dias.first(),
                    horaInicio = inicio,
                    horaFin = fin,
                    jugadorId = jugadorId,
                    notas = state.notas
                )
            }
            result.onSuccess {
                onSuccess()
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isGuardando = false,
                        errorMessage = error.message ?: "Error al guardar la programación"
                    )
                }
            }
        }
    }

    fun guardarHorario(onSuccess: () -> Unit) {
        guardar(onSuccess)
    }
}
