package com.example.agendatenis.ui.viewmodel.coach

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agendatenis.data.repository.IAgendaTenisRepository
import com.example.agendatenis.model.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class CoachHomeUiState(
    val usuarioActual: Usuario? = null,
    val bannerMensaje: String? = null,
    val recordatorios: List<RecordatorioItem> = emptyList(),
    val clasesHoy: List<ClaseHoyItem> = emptyList(),
    val proximasSesiones: List<SesionProgramadaItem> = emptyList(),
    val totalJugadoresAsignados: Int = 0,
    val totalJugadoresEquipo: Int = 0,
    val totalCoachesActivos: Int = 0,
    val totalSesionesSemana: Int = 0,
    val mostrarDialogRecordatorios: Boolean = false,
    val isLoading: Boolean = false
)

class CoachHomeViewModel(
    private val repository: IAgendaTenisRepository
) : ViewModel() {

    private val _dialogRecordatoriosVisible = MutableStateFlow(false)

    private val agendaChangesFlow = combine(
        repository.horarios,
        repository.asignaciones,
        repository.canchas,
        repository.ciudades,
        combine(repository.configs, repository.usuarios) { c, u -> c to u }
    ) { _, _, _, _, (_, usuarios) -> usuarios }

    val uiState: StateFlow<CoachHomeUiState> = combine(
        repository.usuarioActual,
        repository.bannerMensaje,
        repository.pagos,
        repository.jugadores,
        combine(_dialogRecordatoriosVisible, agendaChangesFlow) { dialogVisible, usuarios -> dialogVisible to usuarios }
    ) { user, banner, _, jugadores, (dialogVisible, usuarios) ->
        val coachId = user?.id ?: ""
        val recordatorios = if (coachId.isNotBlank()) repository.obtenerRecordatoriosParaCoach(coachId) else emptyList()
        val clasesHoy = if (coachId.isNotBlank()) repository.obtenerClasesDeHoyParaCoach(coachId) else emptyList()
        val proximas = if (coachId.isNotBlank()) repository.obtenerProximasSesionesParaCoach(coachId) else emptyList()

        val jugadoresActivosPropios = jugadores.count { it.coachId == coachId && it.estado == EstadoJugador.ACTIVO }
        val jugadoresActivosTotales = jugadores.count { it.estado == EstadoJugador.ACTIVO }
        val coachesActivos = usuarios.count { it.rol == Rol.COACH && it.estado == EstadoUsuario.ACTIVO }

        CoachHomeUiState(
            usuarioActual = user,
            bannerMensaje = banner,
            recordatorios = recordatorios,
            clasesHoy = clasesHoy,
            proximasSesiones = proximas,
            totalJugadoresAsignados = jugadoresActivosPropios,
            totalJugadoresEquipo = jugadoresActivosTotales,
            totalCoachesActivos = coachesActivos,
            totalSesionesSemana = proximas.size,
            mostrarDialogRecordatorios = dialogVisible,
            isLoading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = CoachHomeUiState(isLoading = true)
    )

    fun setMostrarDialogRecordatorios(visible: Boolean) {
        _dialogRecordatoriosVisible.value = visible
    }

    fun dismissBanner() {
        viewModelScope.launch {
            repository.setBannerMensaje(null)
        }
    }
}
