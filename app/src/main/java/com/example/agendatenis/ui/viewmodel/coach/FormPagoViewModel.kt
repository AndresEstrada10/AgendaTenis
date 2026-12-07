package com.example.agendatenis.ui.viewmodel.coach

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agendatenis.data.repository.IAgendaTenisRepository
import com.example.agendatenis.model.Jugador
import com.example.agendatenis.model.Pago
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

data class FormPagoUiState(
    val jugador: Jugador? = null,
    val pagoId: String? = null,
    val fecha: LocalDate = LocalDate.now(),
    val fechaTexto: String = LocalDate.now().toString(),
    val monto: String = "",
    val observacion: String = "",
    val errorMessage: String? = null,
    val isGuardando: Boolean = false,
    val esEdicion: Boolean = false
)

class FormPagoViewModel(
    private val repository: IAgendaTenisRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(FormPagoUiState())
    val uiState: StateFlow<FormPagoUiState> = _uiState.asStateFlow()
    private var initialized = false

    fun init(jugadorId: String, pagoId: String?) {
        if (!initialized) {
            val jugador = repository.jugadores.value.firstOrNull { it.id == jugadorId }
            var fecha = LocalDate.now()
            var monto = jugador?.valorMensual?.toString() ?: "50.0"
            var observacion = ""
            var errorInit: String? = if (jugador == null) "Jugador no encontrado" else null

            if (pagoId != null) {
                val pagoExistente = repository.pagos.value.firstOrNull { it.id == pagoId }
                if (pagoExistente != null) {
                    fecha = pagoExistente.fecha
                    monto = pagoExistente.monto.toString()
                    observacion = pagoExistente.observacion ?: ""
                } else {
                    errorInit = "Registro de pago no encontrado"
                }
            }

            _uiState.value = FormPagoUiState(
                jugador = jugador,
                pagoId = pagoId,
                fecha = fecha,
                fechaTexto = fecha.toString(),
                monto = monto,
                observacion = observacion,
                errorMessage = errorInit,
                esEdicion = pagoId != null
            )
            initialized = true
        }
    }

    fun onFechaChange(fecha: LocalDate) {
        _uiState.value = _uiState.value.copy(
            fecha = fecha,
            fechaTexto = fecha.toString(),
            errorMessage = null
        )
    }

    fun onFechaTextoChange(texto: String) {
        val parsed = runCatching { LocalDate.parse(texto.trim()) }.getOrNull()
        _uiState.value = _uiState.value.copy(
            fechaTexto = texto,
            fecha = parsed ?: _uiState.value.fecha,
            errorMessage = null
        )
    }

    fun onMontoChange(monto: String) {
        _uiState.value = _uiState.value.copy(monto = monto, errorMessage = null)
    }

    fun onObservacionChange(observacion: String) {
        _uiState.value = _uiState.value.copy(observacion = observacion)
    }

    fun guardar(onSuccess: () -> Unit) {
        val state = _uiState.value
        if (state.isGuardando) return

        val fechaParsed = runCatching { LocalDate.parse(state.fechaTexto.trim()) }.getOrNull()
        if (fechaParsed == null) {
            _uiState.value = state.copy(errorMessage = "La fecha debe tener formato AAAA-MM-DD")
            return
        }

        val montoDouble = state.monto.trim().replace(',', '.').toDoubleOrNull()
        if (montoDouble == null || !montoDouble.isFinite() || montoDouble <= 0) {
            _uiState.value = state.copy(errorMessage = "El monto debe ser un número válido mayor a 0")
            return
        }

        val jugadorId = state.jugador?.id
        if (jugadorId == null) {
            _uiState.value = state.copy(errorMessage = "Jugador no encontrado")
            return
        }

        viewModelScope.launch {
            _uiState.value = state.copy(isGuardando = true, errorMessage = null)
            val result: Result<Pago> = if (state.pagoId != null) {
                repository.actualizarPago(
                    pagoId = state.pagoId,
                    fecha = fechaParsed,
                    monto = montoDouble,
                    observacion = state.observacion.ifBlank { null }
                )
            } else {
                repository.registrarPago(
                    jugadorId = jugadorId,
                    fecha = fechaParsed,
                    monto = montoDouble,
                    observacion = state.observacion.ifBlank { null }
                )
            }

            result.onSuccess {
                onSuccess()
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    isGuardando = false,
                    errorMessage = error.message ?: "Error al guardar el pago"
                )
            }
        }
    }

    fun guardarPago(onSuccess: () -> Unit) {
        guardar(onSuccess)
    }
}
