package com.example.agendatenis

import com.example.agendatenis.data.datasource.InMemoryAgendaTenisDataSource
import com.example.agendatenis.data.repository.AgendaTenisRepositoryImpl
import com.example.agendatenis.data.repository.IAgendaTenisRepository
import com.example.agendatenis.model.DiaSemana
import com.example.agendatenis.model.EstadoUsuario
import com.example.agendatenis.ui.viewmodel.admin.AdminCatalogosViewModel
import com.example.agendatenis.ui.viewmodel.admin.AdminFormCoachViewModel
import com.example.agendatenis.ui.viewmodel.auth.AuthViewModel
import com.example.agendatenis.ui.viewmodel.coach.FormHorarioViewModel
import com.example.agendatenis.ui.viewmodel.coach.FormJugadorViewModel
import com.example.agendatenis.ui.viewmodel.coach.FormPagoViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FormViewModelsTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var repository: IAgendaTenisRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        repository = AgendaTenisRepositoryImpl(InMemoryAgendaTenisDataSource())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testAuthViewModelValidacionesLoginYRegistro(): Unit = runBlocking {
        val vm = AuthViewModel(repository)

        vm.onCorreoChange("correo-invalido")
        vm.onContrasenaChange("123456")
        vm.iniciarSesion {}
        assertTrue(vm.loginUiState.value.errorMessage?.contains("formato válido") == true)

        vm.onNombreRegistroChange("Coach Nuevo")
        vm.onCorreoRegistroChange("mal-correo")
        vm.onContrasenaRegistroChange("123456")
        vm.onConfirmarContrasenaRegistroChange("123456")
        vm.registrarCoach {}
        assertTrue(vm.registroUiState.value.errorMessage?.contains("formato válido") == true)

        vm.onCorreoRegistroChange("nuevo.coach@agendatenis.com")
        vm.onContrasenaRegistroChange("123")
        vm.onConfirmarContrasenaRegistroChange("123")
        vm.registrarCoach {}
        assertTrue(vm.registroUiState.value.errorMessage?.contains("6 caracteres") == true)

        vm.onContrasenaRegistroChange("123456")
        vm.onConfirmarContrasenaRegistroChange("654321")
        vm.registrarCoach {}
        assertTrue(vm.registroUiState.value.errorMessage?.contains("no coinciden") == true)

        vm.onConfirmarContrasenaRegistroChange("123456")
        val done = CompletableDeferred<Unit>()
        vm.registrarCoach { done.complete(Unit) }
        withTimeout(3000) { done.await() }
        assertNotNull(repository.usuarioActual.value)
        assertEquals("Coach Nuevo", repository.usuarioActual.value?.nombre)
    }

    @Test
    fun testFormJugadorViewModelCreacionEdicionYValidaciones(): Unit = runBlocking {
        // Caso Admin creando jugador: no debe quedar "user_admin_1" como coachId
        val vmAdminCreate = FormJugadorViewModel(repository)
        vmAdminCreate.init("user_admin_1", null)
        assertNotEquals("user_admin_1", vmAdminCreate.uiState.value.coachId)
        assertEquals("user_coach_1", vmAdminCreate.uiState.value.coachId)

        // Teléfono inválido muestra error claro
        vmAdminCreate.onNombreChange("Lucia Gomez")
        vmAdminCreate.onTelefonoChange("123")
        vmAdminCreate.onCorreoChange("lucia@ejemplo.com")
        vmAdminCreate.guardar {}
        assertTrue(vmAdminCreate.uiState.value.errorMessage?.contains("teléfono", ignoreCase = true) == true)

        // Fecha y correo inválidos conservan texto pero muestran error
        vmAdminCreate.onTelefonoChange("0991112233")
        vmAdminCreate.onCorreoChange("correo_sin_arroba")
        vmAdminCreate.guardar {}
        assertTrue(vmAdminCreate.uiState.value.errorMessage?.contains("correo") == true)

        vmAdminCreate.onCorreoChange("lucia@ejemplo.com")
        vmAdminCreate.onFechaInicioTextoChange("2026-99-99")
        vmAdminCreate.guardar {}
        assertEquals("2026-99-99", vmAdminCreate.uiState.value.fechaInicioTexto)
        assertTrue(vmAdminCreate.uiState.value.errorMessage?.contains("fecha") == true)

        // Coma decimal válida y horarios seleccionados
        vmAdminCreate.onFechaInicioTextoChange("2026-04-01")
        vmAdminCreate.onValorMensualChange("85,50")
        val horarioId = repository.horarios.value.first { it.coachId == "user_coach_1" }.id
        vmAdminCreate.toggleHorario(horarioId)

        val saved = CompletableDeferred<Unit>()
        vmAdminCreate.guardar { saved.complete(Unit) }
        withTimeout(3000) { saved.await() }

        val creada = repository.jugadores.value.firstOrNull { it.correo == "lucia@ejemplo.com" }
        assertNotNull(creada)
        assertEquals(85.5, creada!!.valorMensual, 0.001)
        assertTrue(repository.asignaciones.value.any { it.jugadorId == creada.id && it.horarioId == horarioId })

        // Edición existente
        val vmEdit = FormJugadorViewModel(repository)
        vmEdit.init("user_coach_1", creada.id)
        assertTrue(vmEdit.uiState.value.esEdicion)
        assertEquals("Lucia Gomez", vmEdit.uiState.value.nombre)
        vmEdit.onValorMensualChange("90.0")
        val updated = CompletableDeferred<Unit>()
        vmEdit.guardar { updated.complete(Unit) }
        withTimeout(3000) { updated.await() }
        assertEquals(90.0, repository.jugadores.value.first { it.id == creada.id }.valorMensual, 0.001)
    }

    @Test
    fun testAdminFormCoachViewModelValidacionesYCreacion(): Unit = runBlocking {
        val vm = AdminFormCoachViewModel(repository)
        vm.init(null)

        vm.onNombreChange("Pedro Tenis")
        vm.onCorreoChange("invalido")
        vm.onContrasenaChange("123456")
        vm.guardar {}
        assertTrue(vm.uiState.value.errorMessage?.contains("correo") == true)

        vm.onCorreoChange("pedro@agendatenis.com")
        vm.onContrasenaChange("123")
        vm.guardar {}
        assertTrue(vm.uiState.value.errorMessage?.contains("6 caracteres") == true)

        vm.onContrasenaChange("coachPass1")
        vm.onEstadoChange(EstadoUsuario.ACTIVO)
        vm.onEsCoachPrincipalChange(true)
        val created = CompletableDeferred<Unit>()
        vm.guardar { created.complete(Unit) }
        withTimeout(3000) { created.await() }

        assertTrue(repository.usuarios.value.any {
            it.correo == "pedro@agendatenis.com" && it.nombre == "Pedro Tenis" && it.esCoachPrincipal
        })
    }

    @Test
    fun testFormPagoViewModelValidacionesYGuardado(): Unit = runBlocking {
        val vm = FormPagoViewModel(repository)
        vm.init("jug_1", null)

        vm.onFechaTextoChange("fecha-mala")
        vm.guardar {}
        assertTrue(vm.uiState.value.errorMessage?.contains("fecha") == true)

        vm.onFechaTextoChange("2026-04-10")
        vm.onMontoChange("-10")
        vm.guardar {}
        assertTrue(vm.uiState.value.errorMessage?.contains("mayor a 0") == true)

        vm.onMontoChange("75,25")
        vm.onObservacionChange("Transferencia")
        val countBefore = repository.pagos.value.size
        val saved = CompletableDeferred<Unit>()
        vm.guardar { saved.complete(Unit) }
        withTimeout(3000) { saved.await() }

        assertEquals(countBefore + 1, repository.pagos.value.size)
        assertTrue(repository.pagos.value.any { it.observacion == "Transferencia" && it.monto == 75.25 })
    }

    @Test
    fun testFormHorarioViewModelValidacionesYSolapamiento(): Unit = runBlocking {
        val vm = FormHorarioViewModel(repository)
        vm.init("user_coach_1", null, "jug_4")

        vm.onHoraInicioTextoChange("99:00")
        vm.guardar {}
        assertTrue(vm.uiState.value.errorMessage?.contains("HH:MM") == true)

        vm.onDiaSemanaChange(DiaSemana.SABADO)
        vm.onHoraInicioTextoChange("16:00")
        vm.onHoraFinTextoChange("15:00")
        vm.guardar {}
        assertTrue(vm.uiState.value.errorMessage?.contains("posterior") == true)

        vm.onHoraInicioTextoChange("16:00")
        vm.onHoraFinTextoChange("17:30")
        vm.onNotasChange("Entrenamiento de revés")
        val saved = CompletableDeferred<Unit>()
        vm.guardar { saved.complete(Unit) }
        withTimeout(3000) { saved.await() }

        assertTrue(repository.horarios.value.any {
            it.coachId == "user_coach_1" &&
                it.jugadorId == "jug_4" &&
                it.diaSemana == DiaSemana.SABADO &&
                it.notas == "Entrenamiento de revés"
        })
    }

    @Test
    fun testAdminCatalogosViewModelErrorYCreacion(): Unit = runBlocking {
        val vm = AdminCatalogosViewModel(repository)
        val collectJob = launch {
            vm.uiState.collect()
        }

        val errRes = CompletableDeferred<Pair<Boolean, String?>>()
        vm.guardarCiudad(null, "") { ok, err -> errRes.complete(ok to err) }
        val (okEmpty, msgEmpty) = withTimeout(3000) { errRes.await() }
        assertFalse(okEmpty)
        assertNotNull(msgEmpty)

        val okRes = CompletableDeferred<Pair<Boolean, String?>>()
        vm.guardarCiudad(null, "Ambato") { ok, err -> okRes.complete(ok to err) }
        val (okSave, _) = withTimeout(3000) { okRes.await() }
        assertTrue(okSave)
        assertTrue(repository.ciudades.value.any { it.nombre == "Ambato" })
        collectJob.cancel()
    }
}
