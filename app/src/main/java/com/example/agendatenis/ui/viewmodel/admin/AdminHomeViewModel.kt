package com.example.agendatenis.ui.viewmodel.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agendatenis.data.repository.IAgendaTenisRepository
import com.example.agendatenis.model.CanchasPorCiudadResumen
import com.example.agendatenis.model.Usuario
import com.example.agendatenis.repository.AdminResumen
import kotlinx.coroutines.flow.*

data class AdminHomeUiState(
    val usuarioActual: Usuario? = null,
    val resumen: AdminResumen = AdminResumen(0, 0, 0, 0),
    val canchasPorCiudad: List<CanchasPorCiudadResumen> = emptyList(),
    val totalCanchas: Int = 0,
    val isLoading: Boolean = false
)

class AdminHomeViewModel(
    private val repository: IAgendaTenisRepository
) : ViewModel() {

    private val catalogosFlow = combine(
        repository.ciudades,
        repository.canchas
    ) { ciudades, canchas -> ciudades to canchas }

    private val actividadFlow = combine(
        repository.jugadores,
        repository.pagos,
        repository.configs
    ) { _, _, _ -> Unit }

    val uiState: StateFlow<AdminHomeUiState> = combine(
        repository.usuarioActual,
        repository.usuarios,
        catalogosFlow,
        actividadFlow
    ) { user, _, (_, canchas), _ ->
        val resumen = repository.obtenerResumenAdmin()
        val canchasPorCiudad = repository.obtenerCanchasPorCiudad()
        AdminHomeUiState(
            usuarioActual = user,
            resumen = resumen,
            canchasPorCiudad = canchasPorCiudad,
            totalCanchas = canchas.size,
            isLoading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AdminHomeUiState(isLoading = true)
    )
}
