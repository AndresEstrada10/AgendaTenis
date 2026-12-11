package com.example.agendatenis.ui.viewmodel.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agendatenis.data.repository.IAgendaTenisRepository
import com.example.agendatenis.model.EstadoUsuario
import com.example.agendatenis.model.Jugador
import com.example.agendatenis.model.Rol
import com.example.agendatenis.model.Usuario
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class AdminJugadoresUiState(
    val searchQuery: String = "",
    val coachFiltroId: String? = null,
    val jugadorParaReasignar: Jugador? = null,
    val coaches: List<Usuario> = emptyList(),
    val coachesActivos: List<Usuario> = emptyList(),
    val coachesMap: Map<String, Usuario> = emptyMap(),
    val jugadoresFiltrados: List<Jugador> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

class AdminJugadoresViewModel(
    private val repository: IAgendaTenisRepository
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    private val _coachFiltroId = MutableStateFlow<String?>(null)
    private val _jugadorParaReasignar = MutableStateFlow<Jugador?>(null)
    private val _errorMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<AdminJugadoresUiState> = combine(
        repository.jugadores,
        repository.usuarios,
        _searchQuery,
        _coachFiltroId,
        _jugadorParaReasignar,
        _errorMessage
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val jugadores = values[0] as List<Jugador>
        @Suppress("UNCHECKED_CAST")
        val usuarios = values[1] as List<Usuario>
        val search = values[2] as String
        val coachFiltro = values[3] as String?
        val reasignarJugador = values[4] as Jugador?
        val error = values[5] as String?

        val coachesList = usuarios.filter { it.rol == Rol.COACH }.sortedBy { it.nombre }
        val coachesActivos = coachesList.filter { it.estado == EstadoUsuario.ACTIVO }
        val coachesMap = coachesList.associateBy { it.id }

        val filtrados = jugadores
            .filter {
                if (coachFiltro == null) true else it.coachId == coachFiltro
            }
            .filter {
                if (search.isBlank()) true
                else it.nombre.contains(search, ignoreCase = true) ||
                    it.telefono.contains(search) ||
                    it.correo.contains(search, ignoreCase = true)
            }
            .sortedBy { it.nombre }

        AdminJugadoresUiState(
            searchQuery = search,
            coachFiltroId = coachFiltro,
            jugadorParaReasignar = reasignarJugador,
            coaches = coachesList,
            coachesActivos = coachesActivos,
            coachesMap = coachesMap,
            jugadoresFiltrados = filtrados,
            isLoading = false,
            errorMessage = error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AdminJugadoresUiState(isLoading = true)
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

    fun seleccionarJugadorParaReasignar(jugador: Jugador?) {
        _jugadorParaReasignar.value = jugador
        _errorMessage.value = null
    }

    fun limpiarError() {
        _errorMessage.value = null
    }

    fun reasignarCoach(jugadorId: String, nuevoCoachId: String) {
        viewModelScope.launch {
            _errorMessage.value = null
            repository.reasignarCoachAJugador(jugadorId, nuevoCoachId)
                .onFailure { err ->
                    _errorMessage.value = err.message ?: "No se pudo reasignar el coach"
                }
            _jugadorParaReasignar.value = null
        }
    }
}
