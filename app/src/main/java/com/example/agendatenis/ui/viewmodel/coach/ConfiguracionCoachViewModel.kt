package com.example.agendatenis.ui.viewmodel.coach

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agendatenis.data.repository.IAgendaTenisRepository
import com.example.agendatenis.model.ConfigUsuario
import com.example.agendatenis.model.TemaApp
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class ConfiguracionCoachUiState(
    val config: ConfigUsuario = ConfigUsuario("default"),
    val tema: TemaApp = TemaApp.CLARO,
    val recordarSesion: Boolean = true,
    val diasAnticipacion: Int = 3,
    val minutosAnticipacionSesion: Int = 60,
    val mostrarConfirmarLogout: Boolean = false,
    val errorMessage: String? = null
)

class ConfiguracionCoachViewModel(
    private val repository: IAgendaTenisRepository
) : ViewModel() {

    private val _mostrarConfirmarLogout = MutableStateFlow(false)
    private val _errorMessage = MutableStateFlow<String?>(null)
    private var coachId: String = ""

    fun init(coachId: String) {
        this.coachId = coachId
    }

    val uiState: StateFlow<ConfiguracionCoachUiState> = combine(
        repository.configs,
        _mostrarConfirmarLogout,
        _errorMessage
    ) { configs, mostrarLogout, error ->
        val user = repository.usuarioActual.value
        val targetId = coachId.ifBlank { user?.id ?: "user_coach_1" }
        val config = configs[targetId] ?: ConfigUsuario(targetId)

        ConfiguracionCoachUiState(
            config = config,
            tema = config.tema,
            recordarSesion = config.recordarSesion,
            diasAnticipacion = config.diasAnticipacion,
            minutosAnticipacionSesion = config.minutosAnticipacionSesion,
            mostrarConfirmarLogout = mostrarLogout,
            errorMessage = error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ConfiguracionCoachUiState()
    )

    fun cambiarTema(tema: TemaApp) {
        val current = uiState.value
        viewModelScope.launch {
            _errorMessage.value = null
            repository.actualizarConfig(tema, current.recordarSesion, current.diasAnticipacion, current.minutosAnticipacionSesion)
                .onFailure { error ->
                    _errorMessage.value = error.message ?: "No se pudo actualizar el tema"
                }
        }
    }

    fun cambiarRecordarSesion(recordar: Boolean) {
        val current = uiState.value
        viewModelScope.launch {
            _errorMessage.value = null
            repository.actualizarConfig(current.tema, recordar, current.diasAnticipacion, current.minutosAnticipacionSesion)
                .onFailure { error ->
                    _errorMessage.value = error.message ?: "No se pudo actualizar recordar sesión"
                }
        }
    }

    fun cambiarDiasAnticipacion(dias: Int) {
        val current = uiState.value
        viewModelScope.launch {
            _errorMessage.value = null
            repository.actualizarConfig(current.tema, current.recordarSesion, dias, current.minutosAnticipacionSesion)
                .onFailure { error ->
                    _errorMessage.value = error.message ?: "No se pudo actualizar los días de anticipación"
                }
        }
    }

    fun cambiarMinutosAnticipacionSesion(minutos: Int) {
        val current = uiState.value
        viewModelScope.launch {
            _errorMessage.value = null
            repository.actualizarConfig(current.tema, current.recordarSesion, current.diasAnticipacion, minutos)
                .onFailure { error ->
                    _errorMessage.value = error.message ?: "No se pudo actualizar la anticipación de la sesión"
                }
        }
    }

    fun limpiarError() {
        _errorMessage.value = null
    }

    fun setMostrarConfirmarLogout(visible: Boolean) {
        _mostrarConfirmarLogout.value = visible
    }

    fun cerrarSesion(onLogout: () -> Unit) {
        viewModelScope.launch {
            _mostrarConfirmarLogout.value = false
            repository.cerrarSesion()
            onLogout()
        }
    }
}
