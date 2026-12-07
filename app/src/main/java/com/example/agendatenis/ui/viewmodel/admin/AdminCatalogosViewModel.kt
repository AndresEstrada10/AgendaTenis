package com.example.agendatenis.ui.viewmodel.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agendatenis.data.repository.IAgendaTenisRepository
import com.example.agendatenis.model.Cancha
import com.example.agendatenis.model.Ciudad
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class AdminCatalogosUiState(
    val ciudades: List<Ciudad> = emptyList(),
    val canchas: List<Cancha> = emptyList(),
    val errorMessage: String? = null,
    val isGuardando: Boolean = false,
    val isLoading: Boolean = false
)

class AdminCatalogosViewModel(
    private val repository: IAgendaTenisRepository
) : ViewModel() {

    private val _errorMessage = MutableStateFlow<String?>(null)
    private val _isGuardando = MutableStateFlow(false)

    val uiState: StateFlow<AdminCatalogosUiState> = combine(
        repository.ciudades,
        repository.canchas,
        _errorMessage,
        _isGuardando
    ) { ciudades, canchas, error, guardando ->
        AdminCatalogosUiState(
            ciudades = ciudades,
            canchas = canchas,
            errorMessage = error,
            isGuardando = guardando,
            isLoading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AdminCatalogosUiState(isLoading = true)
    )

    fun guardarCiudad(id: String?, nombre: String, onResult: (Boolean, String?) -> Unit) {
        if (_isGuardando.value) return
        viewModelScope.launch {
            _isGuardando.value = true
            val result = repository.guardarCiudad(id, nombre)
            _isGuardando.value = false
            result.onSuccess {
                _errorMessage.value = null
                onResult(true, null)
            }.onFailure { error ->
                _errorMessage.value = error.message
                onResult(false, error.message)
            }
        }
    }

    fun eliminarCiudad(id: String, onResult: (Boolean, String?) -> Unit) {
        if (_isGuardando.value) return
        viewModelScope.launch {
            _isGuardando.value = true
            val result = repository.eliminarCiudad(id)
            _isGuardando.value = false
            result.onSuccess {
                _errorMessage.value = null
                onResult(true, null)
            }.onFailure { error ->
                _errorMessage.value = error.message
                onResult(false, error.message)
            }
        }
    }

    fun guardarCancha(id: String?, nombre: String, referencia: String?, ciudadId: String, onResult: (Boolean, String?) -> Unit) {
        if (_isGuardando.value) return
        viewModelScope.launch {
            _isGuardando.value = true
            val result = repository.guardarCancha(id, nombre, referencia, ciudadId)
            _isGuardando.value = false
            result.onSuccess {
                _errorMessage.value = null
                onResult(true, null)
            }.onFailure { error ->
                _errorMessage.value = error.message
                onResult(false, error.message)
            }
        }
    }

    fun eliminarCancha(id: String, onResult: (Boolean, String?) -> Unit) {
        if (_isGuardando.value) return
        viewModelScope.launch {
            _isGuardando.value = true
            val result = repository.eliminarCancha(id)
            _isGuardando.value = false
            result.onSuccess {
                _errorMessage.value = null
                onResult(true, null)
            }.onFailure { error ->
                _errorMessage.value = error.message
                onResult(false, error.message)
            }
        }
    }

    fun limpiarError() {
        _errorMessage.value = null
    }
}
