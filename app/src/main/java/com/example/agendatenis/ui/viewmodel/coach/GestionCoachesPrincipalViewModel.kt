package com.example.agendatenis.ui.viewmodel.coach

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agendatenis.data.repository.IAgendaTenisRepository
import com.example.agendatenis.model.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class GestionCoachesUiState(
    val coachesGestion: List<ResumenCoachGestion> = emptyList(),
    val canchasMap: Map<String, Cancha> = emptyMap(),
    val ciudadesMap: Map<String, Ciudad> = emptyMap(),
    val coaches: List<Usuario> = emptyList(),
    val jugadorParaReasignar: Jugador? = null,
    val horarioParaEliminar: Horario? = null,
    val usuarioActual: Usuario? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

class GestionCoachesPrincipalViewModel(
    private val repository: IAgendaTenisRepository
) : ViewModel() {

    private val _jugadorParaReasignar = MutableStateFlow<Jugador?>(null)
    private val _horarioParaEliminar = MutableStateFlow<Horario?>(null)
    private val _errorMessage = MutableStateFlow<String?>(null)

    private data class DialogsState(
        val jugador: Jugador?,
        val horario: Horario?,
        val errorMessage: String?
    )

    private val dialogsFlow = combine(
        _jugadorParaReasignar,
        _horarioParaEliminar,
        _errorMessage
    ) { j, h, e -> DialogsState(j, h, e) }

    private val agendaSyncFlow = combine(
        repository.jugadores,
        repository.horarios,
        repository.asignaciones
    ) { jugadores, horarios, asignaciones ->
        Triple(jugadores, horarios, asignaciones)
    }

    val uiState: StateFlow<GestionCoachesUiState> = combine(
        repository.usuarioActual,
        repository.usuarios,
        repository.canchas,
        repository.ciudades,
        combine(agendaSyncFlow, dialogsFlow) { sync, dialogs -> sync to dialogs }
    ) { user, usuarios, canchas, ciudades, (_, dialogs) ->
        val coachesList = usuarios.filter { it.rol == Rol.COACH }
        val canchasMap = canchas.associateBy { it.id }
        val ciudadesMap = ciudades.associateBy { it.id }
        val resumenes = repository.obtenerResumenCoachesGestion()

        GestionCoachesUiState(
            coachesGestion = resumenes,
            canchasMap = canchasMap,
            ciudadesMap = ciudadesMap,
            coaches = coachesList,
            jugadorParaReasignar = dialogs.jugador,
            horarioParaEliminar = dialogs.horario,
            usuarioActual = user,
            isLoading = false,
            errorMessage = dialogs.errorMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = GestionCoachesUiState(isLoading = true)
    )

    fun setJugadorParaReasignar(jugador: Jugador?) {
        _jugadorParaReasignar.value = jugador
        _errorMessage.value = null
    }

    fun setHorarioParaEliminar(horario: Horario?) {
        _horarioParaEliminar.value = horario
        _errorMessage.value = null
    }

    fun reasignarCoach(jugadorId: String, nuevoCoachId: String) {
        viewModelScope.launch {
            _jugadorParaReasignar.value = null
            _errorMessage.value = null
            val result = repository.reasignarCoachAJugador(jugadorId, nuevoCoachId)
            result.onFailure { error ->
                _errorMessage.value = error.message ?: "Error al reasignar coach"
            }
        }
    }

    fun eliminarHorarioConfirmado() {
        val horario = _horarioParaEliminar.value ?: return
        viewModelScope.launch {
            _horarioParaEliminar.value = null
            _errorMessage.value = null
            val result = repository.eliminarHorario(horario.id)
            result.onFailure { error ->
                _errorMessage.value = error.message ?: "Error al eliminar horario"
            }
        }
    }

    fun limpiarError() {
        _errorMessage.value = null
    }
}
