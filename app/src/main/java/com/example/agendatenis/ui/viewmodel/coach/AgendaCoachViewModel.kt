package com.example.agendatenis.ui.viewmodel.coach

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agendatenis.data.repository.IAgendaTenisRepository
import com.example.agendatenis.model.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class AgendaCoachUiState(
    val coachSeleccionadoId: String = "",
    val diaFiltro: DiaSemana? = null,
    val horarioParaEliminar: Horario? = null,
    val coaches: List<Usuario> = emptyList(),
    val canchasMap: Map<String, Cancha> = emptyMap(),
    val ciudadesMap: Map<String, Ciudad> = emptyMap(),
    val horariosAgrupados: Map<DiaSemana, List<Horario>> = emptyMap(),
    val jugadoresPorHorario: Map<String, List<Jugador>> = emptyMap(),
    val isCoachPrincipal: Boolean = false,
    val usuarioActual: Usuario? = null,
    val errorMessage: String? = null
)

class AgendaCoachViewModel(
    private val repository: IAgendaTenisRepository
) : ViewModel() {

    private val _coachSeleccionadoId = MutableStateFlow("")
    private val _diaFiltro = MutableStateFlow<DiaSemana?>(null)
    private val _horarioParaEliminar = MutableStateFlow<Horario?>(null)
    private val _errorMessage = MutableStateFlow<String?>(null)
    private var initialized = false

    fun init(coachId: String) {
        if (!initialized) {
            _coachSeleccionadoId.value = coachId
            initialized = true
        }
    }

    private data class FilterState(
        val coachId: String,
        val dia: DiaSemana?,
        val horarioEliminar: Horario?,
        val errorMessage: String?
    )

    private data class AgendaDomainData(
        val horarios: List<Horario>,
        val canchas: List<Cancha>,
        val ciudades: List<Ciudad>,
        val usuarios: List<Usuario>,
        val jugadores: List<Jugador>,
        val asignaciones: List<Asignacion>
    )

    private val filterState = combine(
        _coachSeleccionadoId,
        _diaFiltro,
        _horarioParaEliminar,
        _errorMessage
    ) { cId, dia, hEliminar, error ->
        FilterState(cId, dia, hEliminar, error)
    }

    private val agendaDomainFlow = combine(
        repository.horarios,
        repository.canchas,
        repository.ciudades,
        repository.usuarios,
        combine(repository.jugadores, repository.asignaciones) { j, a -> j to a }
    ) { horarios, canchas, ciudades, usuarios, (jugadores, asignaciones) ->
        AgendaDomainData(horarios, canchas, ciudades, usuarios, jugadores, asignaciones)
    }

    val uiState: StateFlow<AgendaCoachUiState> = combine(
        repository.usuarioActual,
        agendaDomainFlow,
        filterState
    ) { user, domain, filters ->
        val isPrincipal = user?.esCoachPrincipal == true
        val targetCoachId = filters.coachId.ifBlank { user?.id ?: "user_coach_1" }
        val coachesList = domain.usuarios.filter { it.rol == Rol.COACH }
        val canchasMap = domain.canchas.associateBy { it.id }
        val ciudadesMap = domain.ciudades.associateBy { it.id }
        val jugadoresMap = domain.jugadores.associateBy { it.id }

        val jugadoresPorHorario = domain.asignaciones.groupBy(
            keySelector = { it.horarioId },
            valueTransform = { asig -> jugadoresMap[asig.jugadorId] }
        ).mapValues { entry -> entry.value.filterNotNull().filter { it.estado == EstadoJugador.ACTIVO } }

        val horariosFiltrados = domain.horarios
            .filter { it.coachId == targetCoachId }
            .let { list ->
                val dia = filters.dia
                if (dia != null) list.filter { it.diaSemana == dia } else list
            }
            .sortedWith(compareBy({ it.diaSemana.diaIso }, { it.horaInicio }))

        val agrupados = horariosFiltrados.groupBy { it.diaSemana }

        AgendaCoachUiState(
            coachSeleccionadoId = targetCoachId,
            diaFiltro = filters.dia,
            horarioParaEliminar = filters.horarioEliminar,
            coaches = coachesList,
            canchasMap = canchasMap,
            ciudadesMap = ciudadesMap,
            horariosAgrupados = agrupados,
            jugadoresPorHorario = jugadoresPorHorario,
            isCoachPrincipal = isPrincipal,
            usuarioActual = user,
            errorMessage = filters.errorMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AgendaCoachUiState()
    )

    fun onCoachFiltroChange(coachId: String) {
        _coachSeleccionadoId.value = coachId
    }

    fun onDiaFiltroChange(dia: DiaSemana?) {
        _diaFiltro.value = dia
    }

    fun onSeleccionarHorarioParaEliminar(horario: Horario?) {
        _horarioParaEliminar.value = horario
        _errorMessage.value = null
    }

    fun setHorarioParaEliminar(horario: Horario?) {
        _horarioParaEliminar.value = horario
        _errorMessage.value = null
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
