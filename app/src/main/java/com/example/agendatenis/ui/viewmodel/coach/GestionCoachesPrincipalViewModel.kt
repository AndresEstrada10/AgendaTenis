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
    val jugadoresPorHorario: Map<String, List<Jugador>> = emptyMap(),
    val coaches: List<Usuario> = emptyList(),
    val coachesActivos: List<Usuario> = emptyList(),
    val jugadorParaReasignar: Jugador? = null,
    val horarioParaEliminar: Horario? = null,
    val usuarioActual: Usuario? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null
)

class GestionCoachesPrincipalViewModel(
    private val repository: IAgendaTenisRepository
) : ViewModel() {

    private val _jugadorParaReasignar = MutableStateFlow<Jugador?>(null)
    private val _horarioParaEliminar = MutableStateFlow<Horario?>(null)
    private val _errorMessage = MutableStateFlow<String?>(null)
    private val _successMessage = MutableStateFlow<String?>(null)

    private data class DialogsState(
        val jugador: Jugador?,
        val horario: Horario?,
        val errorMessage: String?,
        val successMessage: String?
    )

    private val dialogsFlow = combine(
        _jugadorParaReasignar,
        _horarioParaEliminar,
        _errorMessage,
        _successMessage
    ) { j, h, e, s -> DialogsState(j, h, e, s) }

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
    ) { user, usuarios, canchas, ciudades, (sync, dialogs) ->
        val (jugadores, horarios, asignaciones) = sync
        val coachesList = usuarios
            .filter { it.rol == Rol.COACH }
            .sortedWith(compareByDescending<Usuario> { it.esCoachPrincipal }.thenBy { it.nombre })
        val coachesActivos = coachesList.filter { it.estado == EstadoUsuario.ACTIVO }
        val canchasMap = canchas.associateBy { it.id }
        val ciudadesMap = ciudades.associateBy { it.id }
        val jugadoresMap = jugadores.associateBy { it.id }

        val jugadoresPorHorario = horarios.associate { h ->
            val ids = buildSet {
                h.jugadorId?.let { add(it) }
                asignaciones.filter { it.horarioId == h.id }.forEach { add(it.jugadorId) }
            }
            h.id to ids.mapNotNull { jugadoresMap[it] }.filter { it.estado == EstadoJugador.ACTIVO }
        }

        val resumenes = repository.obtenerResumenCoachesGestion()
            .sortedWith(compareByDescending<ResumenCoachGestion> { it.coach.esCoachPrincipal }.thenBy { it.coach.nombre })

        GestionCoachesUiState(
            coachesGestion = resumenes,
            canchasMap = canchasMap,
            ciudadesMap = ciudadesMap,
            jugadoresPorHorario = jugadoresPorHorario,
            coaches = coachesList,
            coachesActivos = coachesActivos,
            jugadorParaReasignar = dialogs.jugador,
            horarioParaEliminar = dialogs.horario,
            usuarioActual = user,
            isLoading = false,
            errorMessage = dialogs.errorMessage,
            successMessage = dialogs.successMessage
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
            _successMessage.value = null
            val result = repository.reasignarCoachAJugador(jugadorId, nuevoCoachId)
            result.onSuccess {
                _successMessage.value = "Jugador y sesiones futuras reasignados correctamente."
            }.onFailure { error ->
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
                _errorMessage.value = error.message ?: "Error al cancelar la sesión"
            }
        }
    }

    fun limpiarError() {
        _errorMessage.value = null
        _successMessage.value = null
    }
}
