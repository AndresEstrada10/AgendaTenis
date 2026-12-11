package com.example.agendatenis.ui.viewmodel.coach

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agendatenis.data.repository.IAgendaTenisRepository
import com.example.agendatenis.model.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class JugadorItemUi(
    val jugador: Jugador,
    val coachNombre: String?,
    val estadoPago: EstadoPago?,
    val diasActivos: Set<DiaSemana>,
    val horasTexto: String
)

data class JugadoresUiState(
    val searchQuery: String = "",
    val coachFiltroId: String? = null,
    val jugadorParaReasignar: Jugador? = null,
    val coaches: List<Usuario> = emptyList(),
    val coachesActivos: List<Usuario> = emptyList(),
    val jugadoresItems: List<JugadorItemUi> = emptyList(),
    val isCoachPrincipal: Boolean = false,
    val coachId: String = "",
    val errorMessage: String? = null
)

class JugadoresViewModel(
    private val repository: IAgendaTenisRepository
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    private val _coachFiltroId = MutableStateFlow<String?>(null)
    private val _jugadorParaReasignar = MutableStateFlow<Jugador?>(null)
    private val _errorMessage = MutableStateFlow<String?>(null)
    private var initialized = false
    private var defaultCoachId = ""

    fun init(coachId: String) {
        if (!initialized) {
            defaultCoachId = coachId
            val user = repository.usuarioActual.value
            val isPrincipal = user?.esCoachPrincipal == true
            _coachFiltroId.value = if (isPrincipal) null else coachId
            initialized = true
        }
    }

    private data class FilterState(
        val search: String,
        val coachFiltro: String?,
        val reasignar: Jugador?,
        val errorMessage: String?
    )

    private data class DomainData(
        val jugadores: List<Jugador>,
        val usuarios: List<Usuario>,
        val pagos: List<Pago>,
        val horarios: List<Horario>,
        val asignaciones: List<Asignacion>
    )

    private val filterState = combine(
        _searchQuery,
        _coachFiltroId,
        _jugadorParaReasignar,
        _errorMessage
    ) { search, coachFiltro, reasignar, error ->
        FilterState(search, coachFiltro, reasignar, error)
    }

    private val domainDataFlow = combine(
        repository.jugadores,
        repository.usuarios,
        repository.pagos,
        repository.horarios,
        combine(repository.asignaciones, repository.configs) { asignaciones, _ -> asignaciones }
    ) { jugadores, usuarios, pagos, horarios, asignaciones ->
        DomainData(jugadores, usuarios, pagos, horarios, asignaciones)
    }

    val uiState: StateFlow<JugadoresUiState> = combine(
        repository.usuarioActual,
        domainDataFlow,
        filterState
    ) { user, domain, filters ->
        val isPrincipal = user?.esCoachPrincipal == true
        val currentCoachId = user?.id ?: defaultCoachId
        val coachesList = domain.usuarios.filter { it.rol == Rol.COACH }.sortedBy { it.nombre }
        val coachesActivos = coachesList.filter { it.estado == EstadoUsuario.ACTIVO }
        val coachesMap = coachesList.associateBy { it.id }

        val filtrados = domain.jugadores
            .filter {
                if (isPrincipal) {
                    if (filters.coachFiltro == null) true else it.coachId == filters.coachFiltro
                } else {
                    it.coachId == currentCoachId
                }
            }
            .filter {
                if (filters.search.isBlank()) true
                else it.nombre.contains(filters.search, ignoreCase = true) ||
                    it.telefono.contains(filters.search) ||
                    it.correo.contains(filters.search, ignoreCase = true)
            }
            .sortedBy { it.nombre }

        val items = filtrados.map { jugador ->
            val coach = coachesMap[jugador.coachId]
            val asignadosIds = domain.asignaciones
                .filter { it.jugadorId == jugador.id }
                .map { it.horarioId }
                .toSet()
            val jugadorHorarios = domain.horarios
                .filter { h -> h.estado == EstadoHorario.ACTIVA && (h.jugadorId == jugador.id || h.id in asignadosIds) }
                .sortedWith(compareBy({ it.diaSemana.diaIso }, { it.horaInicio }))
            val diasActivos = jugadorHorarios.map { it.diaSemana }.toSet()
            val horasTexto = jugadorHorarios
                .map { "${it.horaInicio}-${it.horaFin}" }
                .distinct()
                .joinToString(", ")
            val calc = repository.calcularEstadoPago(jugador.id)

            JugadorItemUi(
                jugador = jugador,
                coachNombre = coach?.nombre,
                estadoPago = calc?.estado,
                diasActivos = diasActivos,
                horasTexto = horasTexto
            )
        }

        JugadoresUiState(
            searchQuery = filters.search,
            coachFiltroId = filters.coachFiltro,
            jugadorParaReasignar = filters.reasignar,
            coaches = coachesList,
            coachesActivos = coachesActivos,
            jugadoresItems = items,
            isCoachPrincipal = isPrincipal,
            coachId = currentCoachId,
            errorMessage = filters.errorMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = JugadoresUiState()
    )

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun onCoachFiltroChange(coachId: String?) {
        _coachFiltroId.value = coachId
    }

    fun onSeleccionarJugadorParaReasignar(jugador: Jugador?) {
        _jugadorParaReasignar.value = jugador
        _errorMessage.value = null
    }

    fun reasignarCoach(jugadorId: String, nuevoCoachId: String) {
        viewModelScope.launch {
            _errorMessage.value = null
            val result = repository.reasignarCoachAJugador(jugadorId, nuevoCoachId)
            result.onSuccess {
                _jugadorParaReasignar.value = null
            }.onFailure { error ->
                _errorMessage.value = error.message ?: "Error al reasignar coach"
                _jugadorParaReasignar.value = null
            }
        }
    }

    fun limpiarError() {
        _errorMessage.value = null
    }
}
