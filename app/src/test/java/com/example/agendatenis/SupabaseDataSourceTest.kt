package com.example.agendatenis

import com.example.agendatenis.data.datasource.DataSourceException
import com.example.agendatenis.data.datasource.SupabaseAgendaTenisDataSource
import com.example.agendatenis.data.remote.*
import com.example.agendatenis.model.*
import com.example.agendatenis.repository.AgendaTenisRepository
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicInteger

class SupabaseDataSourceTest {

    private lateinit var server: MockWebServer
    private lateinit var sessionStorage: InMemorySessionStorage
    private lateinit var dataSource: SupabaseAgendaTenisDataSource
    private lateinit var repository: AgendaTenisRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()

        sessionStorage = InMemorySessionStorage()
        val baseUrl = "http://localhost:${server.port}"
        val config = SupabaseConfig(
            url = baseUrl,
            anonKey = "test-anon-key-public"
        )
        val retrofit = SupabaseClientFactory.createRetrofit(config)
        val authApi = retrofit.create(SupabaseAuthApi::class.java)
        val restApi = retrofit.create(SupabaseRestApi::class.java)

        dataSource = SupabaseAgendaTenisDataSource(
            config = config,
            sessionStorage = sessionStorage,
            authApiProvider = { authApi },
            restApiProvider = { restApi }
        )
        repository = AgendaTenisRepository.createForDataSource(dataSource)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun testSupabaseConfigSecurityValidation() {
        assertTrue(SupabaseConfig(url = "", anonKey = "").validate().isFailure)
        assertTrue(
            SupabaseConfig(url = "http://mi-proyecto.supabase.co", anonKey = "key")
                .validate().isFailure
        )
        assertTrue(
            SupabaseConfig(url = "http://laptop-local:8080", anonKey = "key")
                .validate().isFailure
        )
        assertTrue(
            SupabaseConfig(url = "https://mi-proyecto.supabase.co", anonKey = "key")
                .validate().isSuccess
        )
        assertTrue(
            SupabaseConfig(url = "http://localhost:8080", anonKey = "key")
                .validate().isSuccess
        )
        assertTrue(
            SupabaseConfig(url = "http://[::1]:8080", anonKey = "key")
                .validate().isSuccess
        )
    }

    @Test
    fun testAutenticarYSincronizacionCompletaPorHttp(): Unit = runBlocking {
        installStandardAuthAndSyncDispatcher()

        val result = repository.iniciarSesion("jorge@agendatenis.com", "secret123", recordarSesion = true)
        assertTrue(result.isSuccess)

        val user = result.getOrThrow()
        assertEquals("user_coach_1", user.id)
        assertEquals("Jorge Sanmartin", user.nombre)
        assertEquals(Rol.COACH, user.rol)

        // Verifica que los StateFlows quedaron poblados desde PostgREST
        assertEquals(1, repository.ciudades.value.size)
        assertEquals("Manta", repository.ciudades.value.first().nombre)
        assertEquals(1, repository.canchas.value.size)
        assertEquals(1, repository.jugadores.value.size)
        assertEquals("Angel Veliz", repository.jugadores.value.first().nombre)
        assertEquals(1, repository.horarios.value.size)
        assertEquals(1, repository.asignaciones.value.size)
        assertEquals(1, repository.pagos.value.size)
        assertEquals(3, repository.configs.value["user_coach_1"]?.diasAnticipacion)

        val stored = sessionStorage.read()
        assertTrue(stored.hasTokens)
        assertEquals("access_tok_1", stored.accessToken)
        assertEquals("refresh_tok_1", stored.refreshToken)
    }

    @Test
    fun testAutenticarRechazaUsuarioInactivo(): Unit = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/auth/v1/token") -> jsonResponse(
                        200,
                        """{"access_token":"tok_inactivo","refresh_token":"ref_inactivo","user":{"id":"auth-2","email":"mariana@agendatenis.com"}}"""
                    )
                    path.startsWith("/rest/v1/usuarios") && path.contains("auth_user_id") -> jsonResponse(
                        200,
                        """[{"id":"user_coach_2","auth_user_id":"auth-2","nombre":"Mariana Silva","correo":"mariana@agendatenis.com","rol":"COACH","estado":"INACTIVO","es_coach_principal":false}]"""
                    )
                    path.startsWith("/auth/v1/logout") -> MockResponse().setResponseCode(204)
                    else -> jsonResponse(404, """{"message":"not found"}""")
                }
            }
        }

        val result = repository.iniciarSesion("mariana@agendatenis.com", "secret123")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("desactivada") == true)
        assertNull(repository.usuarioActual.value)
        assertFalse(sessionStorage.read().hasTokens)
    }

    @Test
    fun testCredencialesInvalidasYRegistroDuplicado(): Unit = runBlocking {
        server.enqueue(
            jsonResponse(400, """{"error":"invalid_grant","error_description":"Invalid login credentials"}""")
        )
        val loginRes = repository.iniciarSesion("jorge@agendatenis.com", "wrong_pass")
        assertTrue(loginRes.isFailure)
        assertEquals("Correo o contraseña incorrectos", loginRes.exceptionOrNull()?.message)

        server.enqueue(
            jsonResponse(422, """{"msg":"User already registered"}""")
        )
        val regRes = repository.registrarCoach("Otro", "jorge@agendatenis.com", "123456", "123456")
        assertTrue(regRes.isFailure)
        assertEquals("El correo ya está registrado en el sistema", regRes.exceptionOrNull()?.message)
    }

    @Test
    fun testTokenRefreshAutomaticoEn401YCrudCompleto(): Unit = runBlocking {
        installStandardAuthAndSyncDispatcher()
        assertTrue(repository.iniciarSesion("jorge@agendatenis.com", "secret123").isSuccess)

        // Simula 401 en primer intento POST /rest/v1/ciudades -> refresh_token -> reintento exitoso
        var ciudadAttempts = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val method = request.method.orEmpty()
                val authHeader = request.getHeader("Authorization").orEmpty()
                return when {
                    path.startsWith("/auth/v1/token") && path.contains("refresh_token") -> jsonResponse(
                        200,
                        """{"access_token":"access_tok_refreshed","refresh_token":"refresh_tok_2","user":{"id":"auth-1","email":"jorge@agendatenis.com"}}"""
                    )
                    path.startsWith("/rest/v1/ciudades") && method == "POST" -> {
                        ciudadAttempts++
                        if (authHeader == "Bearer access_tok_1") {
                            jsonResponse(401, """{"message":"JWT expired"}""")
                        } else {
                            jsonResponse(201, request.body.readUtf8().let { "[$it]" })
                        }
                    }
                    path.startsWith("/rest/v1/ciudades") && method == "PATCH" ->
                        jsonResponse(200, request.body.readUtf8().let { "[$it]" })
                    path.startsWith("/rest/v1/ciudades") && method == "DELETE" ->
                        MockResponse().setResponseCode(204)
                    path.startsWith("/rest/v1/jugadores") && method == "POST" ->
                        jsonResponse(201, request.body.readUtf8().let { "[$it]" })
                    path.startsWith("/rest/v1/jugadores") && method == "PATCH" ->
                        jsonResponse(200, request.body.readUtf8().let { "[$it]" })
                    path.startsWith("/rest/v1/jugadores") && method == "DELETE" ->
                        MockResponse().setResponseCode(204)
                    path.startsWith("/rest/v1/horarios") && method == "POST" ->
                        jsonResponse(201, request.body.readUtf8().let { "[$it]" })
                    path.startsWith("/rest/v1/horarios") && method == "DELETE" ->
                        MockResponse().setResponseCode(204)
                    path.startsWith("/rest/v1/asignaciones") && method == "DELETE" ->
                        MockResponse().setResponseCode(204)
                    path.startsWith("/rest/v1/asignaciones") && method == "POST" ->
                        jsonResponse(201, request.body.readUtf8())
                    path.startsWith("/rest/v1/historial_sesiones") && method == "POST" ->
                        jsonResponse(201, request.body.readUtf8().let { "[$it]" })
                    path.startsWith("/rest/v1/pagos") && method == "POST" ->
                        jsonResponse(201, request.body.readUtf8().let { "[$it]" })
                    path.startsWith("/rest/v1/pagos") && method == "PATCH" ->
                        jsonResponse(200, request.body.readUtf8().let { "[$it]" })
                    path.startsWith("/rest/v1/pagos") && method == "DELETE" ->
                        MockResponse().setResponseCode(204)
                    path.startsWith("/rest/v1/configuraciones") && method == "POST" ->
                        jsonResponse(201, request.body.readUtf8().let { "[$it]" })
                    else -> jsonResponse(404, """{"message":"unexpected $method $path"}""")
                }
            }
        }

        val ciudadCreada = repository.guardarCiudad(null, "Guayaquil").getOrThrow()
        assertEquals(2, ciudadAttempts)
        assertEquals("access_tok_refreshed", sessionStorage.read().accessToken)
        assertTrue(repository.ciudades.value.any { it.id == ciudadCreada.id && it.nombre == "Guayaquil" })

        val ciudadEditada = repository.guardarCiudad(ciudadCreada.id, "Guayaquil Norte").getOrThrow()
        assertEquals("Guayaquil Norte", ciudadEditada.nombre)

        assertTrue(repository.eliminarCiudad(ciudadCreada.id).isSuccess)
        assertFalse(repository.ciudades.value.any { it.id == ciudadCreada.id })

        val horarioCreado = repository.guardarHorario(
            id = null,
            coachId = "user_coach_1",
            canchaId = "can_1",
            diaSemana = DiaSemana.VIERNES,
            horaInicio = LocalTime.of(15, 0),
            horaFin = LocalTime.of(16, 30)
        ).getOrThrow()
        assertTrue(repository.horarios.value.any { it.id == horarioCreado.id })

        val jugadorCreado = repository.guardarJugador(
            id = null,
            nombre = "Carlos Perez",
            telefono = "0988776655",
            correo = "carlos@ejemplo.com",
            fechaInicio = LocalDate.of(2026, 3, 1),
            valorMensual = 85.0,
            coachId = "user_coach_1",
            horariosIds = listOf("hor_1", horarioCreado.id)
        ).getOrThrow()
        assertTrue(repository.jugadores.value.any { it.id == jugadorCreado.id })
        assertTrue(repository.asignaciones.value.any { it.jugadorId == jugadorCreado.id && it.horarioId == "hor_1" })

        val jugadorEditado = repository.guardarJugador(
            id = jugadorCreado.id,
            nombre = "Carlos Perez Editado",
            telefono = "0988776600",
            correo = "carlos.edit@ejemplo.com",
            fechaInicio = LocalDate.of(2026, 3, 1),
            valorMensual = 95.0,
            coachId = "user_coach_1",
            horariosIds = listOf("hor_1")
        ).getOrThrow()
        assertEquals(95.0, jugadorEditado.valorMensual, 0.001)
        assertEquals("Carlos Perez Editado", repository.jugadores.value.first { it.id == jugadorCreado.id }.nombre)

        val pagoCreado = repository.registrarPago(jugadorCreado.id, LocalDate.of(2026, 3, 1), 85.0, "Efectivo").getOrThrow()
        assertTrue(repository.pagos.value.any { it.id == pagoCreado.id && it.monto == 85.0 })

        val pagoEditado = repository.actualizarPago(pagoCreado.id, LocalDate.of(2026, 3, 2), 95.0, "Transferencia").getOrThrow()
        assertEquals(95.0, pagoEditado.monto, 0.001)

        // RN-20: jugador con pagos pasa a INACTIVO
        val softDelRes = repository.eliminarJugador(jugadorCreado.id)
        assertTrue(softDelRes.isSuccess)
        assertEquals(EstadoJugador.INACTIVO, repository.jugadores.value.first { it.id == jugadorCreado.id }.estado)

        // Eliminar pago y probar jugador sin pagos -> DELETE definitivo
        assertTrue(repository.eliminarPago(pagoCreado.id).isSuccess)
        assertFalse(repository.pagos.value.any { it.id == pagoCreado.id })

        val sinPagos = repository.guardarJugador(
            id = null,
            nombre = "Temporal",
            telefono = "0977665544",
            correo = "temp@ejemplo.com",
            fechaInicio = LocalDate.of(2026, 3, 1),
            valorMensual = 60.0,
            coachId = "user_coach_1",
            horariosIds = emptyList()
        ).getOrThrow()
        assertTrue(repository.eliminarJugador(sinPagos.id).isSuccess)
        assertFalse(repository.jugadores.value.any { it.id == sinPagos.id })

        assertTrue(repository.eliminarHorario(horarioCreado.id).isSuccess)
        assertFalse(repository.horarios.value.any { it.id == horarioCreado.id })

        assertTrue(repository.actualizarConfig(TemaApp.CLARO, true, diasAnticipacion = 5).isSuccess)
        assertEquals(5, repository.configs.value["user_coach_1"]?.diasAnticipacion)
    }

    @Test
    fun testCrearCoachAdminUsaEdgeFunctionYConservaSesionAdminYCoachPrincipal(): Unit = runBlocking {
        installStandardAuthAndSyncDispatcher()
        assertTrue(repository.iniciarSesion("admin@agendatenis.com", "secret123").isSuccess)

        var lastAuthHeader = ""
        var lastRequestBody = ""
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val method = request.method.orEmpty()
                return when {
                    path.startsWith("/functions/v1/gestionar-coach") && method == "POST" -> {
                        lastAuthHeader = request.getHeader("Authorization").orEmpty()
                        lastRequestBody = request.body.readUtf8()
                        jsonResponse(
                            201,
                            """{"usuario":{"id":"user_nuevo_1","auth_user_id":"auth-nuevo-coach","nombre":"Nuevo Coach Principal","correo":"nuevo.coach@agendatenis.com","rol":"COACH","estado":"ACTIVO","es_coach_principal":true}}"""
                        )
                    }
                    else -> jsonResponse(404, """{"message":"unexpected $method $path"}""")
                }
            }
        }

        val creado = repository.guardarCoachAdmin(
            id = null,
            nombre = "Nuevo Coach Principal",
            correo = "nuevo.coach@agendatenis.com",
            contrasena = "password123",
            estado = EstadoUsuario.ACTIVO,
            esCoachPrincipal = true
        ).getOrThrow()

        assertEquals("user_nuevo_1", creado.id)
        assertEquals(Rol.COACH, creado.rol)
        assertTrue(creado.esCoachPrincipal)
        assertEquals(EstadoUsuario.ACTIVO, creado.estado)
        assertEquals("Bearer access_tok_1", lastAuthHeader)
        assertTrue(lastRequestBody.contains("\"es_coach_principal\":true"))
        assertEquals("access_tok_1", sessionStorage.read().accessToken)
        assertTrue(repository.usuarios.value.any { it.id == "user_nuevo_1" && it.esCoachPrincipal })
    }

    @Test
    fun testRefrescarDatosConcurrencia401RefrescaUnaSolaVez(): Unit = runBlocking {
        installStandardAuthAndSyncDispatcher()
        assertTrue(repository.iniciarSesion("jorge@agendatenis.com", "secret123").isSuccess)

        val refreshCalls = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val authHeader = request.getHeader("Authorization").orEmpty()
                return when {
                    path.startsWith("/auth/v1/token") && path.contains("refresh_token") -> {
                        refreshCalls.incrementAndGet()
                        jsonResponse(
                            200,
                            """{"access_token":"access_tok_concurrent","refresh_token":"refresh_tok_concurrent","user":{"id":"auth-1","email":"jorge@agendatenis.com"}}"""
                        )
                    }
                    authHeader == "Bearer access_tok_1" ->
                        jsonResponse(401, """{"message":"JWT expired"}""")
                    else -> syncTablesResponse(path)
                }
            }
        }

        val refreshResult = repository.refrescarDatos()
        assertTrue(refreshResult.isSuccess)
        assertEquals(1, refreshCalls.get())
        assertEquals("access_tok_concurrent", sessionStorage.read().accessToken)
    }

    @Test
    fun testErroresRlsYRedDesconectadaYCerrarSesion(): Unit = runBlocking {
        installStandardAuthAndSyncDispatcher()
        assertTrue(repository.iniciarSesion("jorge@agendatenis.com", "secret123").isSuccess)

        // Error 403 RLS al insertar
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return jsonResponse(403, """{"code":"42501","message":"new row violates row-level security policy"}""")
            }
        }
        val rlsRes = repository.guardarCiudad(null, "Quito")
        assertTrue(rlsRes.isFailure)
        assertFalse(rlsRes.exceptionOrNull() is DataSourceException)
        assertEquals("No tienes permisos para realizar esta operación", rlsRes.exceptionOrNull()?.message)

        // Simula caída de red cerrando MockWebServer
        server.shutdown()
        val networkRes = repository.guardarCiudad(null, "Cuenca")
        assertTrue(networkRes.isFailure)
        assertTrue(networkRes.exceptionOrNull()?.message?.contains("conexión", ignoreCase = true) == true)

        // Cerrar sesión limpia estado aunque no haya red
        repository.cerrarSesion()
        assertNull(repository.usuarioActual.value)
        assertTrue(repository.jugadores.value.isEmpty())
        assertFalse(sessionStorage.read().hasTokens)
    }

    @Test
    fun testRestaurarSesionRecuerdaYValidaToken(): Unit = runBlocking {
        sessionStorage.save(
            StoredSession(
                accessToken = "old_access",
                refreshToken = "old_refresh",
                authUserId = "auth-1",
                recordarSesion = true
            ),
            persistToDisk = true
        )

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/auth/v1/token") && path.contains("refresh_token") -> jsonResponse(
                        200,
                        """{"access_token":"new_access","refresh_token":"new_refresh","user":{"id":"auth-1","email":"jorge@agendatenis.com"}}"""
                    )
                    path.startsWith("/rest/v1/usuarios") && path.contains("auth_user_id") -> jsonResponse(
                        200,
                        """[{"id":"user_coach_1","auth_user_id":"auth-1","nombre":"Jorge Sanmartin","correo":"jorge@agendatenis.com","rol":"COACH","estado":"ACTIVO","es_coach_principal":true}]"""
                    )
                    else -> syncTablesResponse(path)
                }
            }
        }

        val restored = repository.restaurarSesion().getOrNull()
        assertNotNull(restored)
        assertEquals("Jorge Sanmartin", restored?.nombre)
        assertEquals("new_access", sessionStorage.read().accessToken)
    }

    @Test
    fun testFalloSyncEnAutenticarYRestaurarNoDejaEstadoSemiAutenticado(): Unit = runBlocking {
        // 1) Fallo de red/servidor durante syncAllData en iniciarSesion
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/auth/v1/token") -> jsonResponse(
                        200,
                        """{"access_token":"access_tok_fail","refresh_token":"refresh_tok_fail","user":{"id":"auth-1","email":"jorge@agendatenis.com"}}"""
                    )
                    path.startsWith("/rest/v1/usuarios") && path.contains("auth_user_id") -> jsonResponse(
                        200,
                        """[{"id":"user_coach_1","auth_user_id":"auth-1","nombre":"Jorge Sanmartin","correo":"jorge@agendatenis.com","rol":"COACH","estado":"ACTIVO","es_coach_principal":true}]"""
                    )
                    path.startsWith("/rest/v1/jugadores") -> jsonResponse(
                        500,
                        """{"message":"server failure"}"""
                    )
                    else -> syncTablesResponse(path)
                }
            }
        }

        val loginFail = repository.iniciarSesion("jorge@agendatenis.com", "secret123", recordarSesion = true)
        assertTrue(loginFail.isFailure)
        assertNull(repository.usuarioActual.value)
        assertFalse(sessionStorage.read().hasTokens)

        // 2) Fallo de syncAllData en restaurarSesion mantiene usuarioActual en null
        sessionStorage.save(
            StoredSession(
                accessToken = "old_access",
                refreshToken = "old_refresh",
                authUserId = "auth-1",
                recordarSesion = true
            ),
            persistToDisk = true
        )
        val restored = repository.restaurarSesion().getOrNull()
        assertNull(restored)
        assertNull(repository.usuarioActual.value)
    }

    @Test
    fun testReplaceAsignacionesFalloParcialNoDejaAsignacionesObsoletasEnMemoria(): Unit = runBlocking {
        installStandardAuthAndSyncDispatcher()
        assertTrue(repository.iniciarSesion("jorge@agendatenis.com", "secret123").isSuccess)
        assertTrue(repository.asignaciones.value.any { it.jugadorId == "jug_1" })

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val method = request.method.orEmpty()
                return when {
                    path.startsWith("/rest/v1/jugadores") && method == "PATCH" ->
                        jsonResponse(200, """[{"id":"jug_1","nombre":"Angel Veliz","telefono":"0987654321","correo":"angel.veliz@ejemplo.com","fecha_inicio":"2026-01-10","valor_mensual":75.0,"coach_id":"user_coach_1","estado":"ACTIVO"}]""")
                    path.startsWith("/rest/v1/asignaciones") && method == "DELETE" ->
                        MockResponse().setResponseCode(204)
                    path.startsWith("/rest/v1/asignaciones") && method == "POST" ->
                        jsonResponse(500, """{"message":"insert error"}""")
                    else -> jsonResponse(404, """{"message":"unexpected $method $path"}""")
                }
            }
        }

        val res = repository.guardarJugador(
            id = "jug_1",
            nombre = "Angel Veliz",
            telefono = "0987654321",
            correo = "angel.veliz@ejemplo.com",
            fechaInicio = LocalDate.of(2026, 1, 10),
            valorMensual = 75.0,
            coachId = "user_coach_1",
            horariosIds = listOf("hor_1")
        )
        assertTrue(res.isFailure)
        assertFalse(repository.asignaciones.value.any { it.jugadorId == "jug_1" })
    }

    @Test
    fun testEnviarRecordatorioPagoLlamaEdgeFunctionYPropagaErroresReales(): Unit = runBlocking {
        installStandardAuthAndSyncDispatcher()
        assertTrue(repository.iniciarSesion("jorge@agendatenis.com", "secret123").isSuccess)

        var lastRequestBody = ""
        var lastAuthHeader = ""
        var callCount = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/functions/v1/enviar-recordatorios" -> {
                        callCount++
                        lastRequestBody = request.body.readUtf8()
                        lastAuthHeader = request.getHeader("Authorization").orEmpty()
                        when (callCount) {
                            1 -> jsonResponse(
                                200,
                                """{"ok":true,"enviado":true,"jugador_id":"jug_1","correo":"angel.veliz@ejemplo.com","proveedor_id":"re_test_12345","tipo_recordatorio":"VENCIDO","proxima_fecha":"2026-02-10","mensaje":"Recordatorio de pago enviado correctamente a angel.veliz@ejemplo.com."}"""
                            )
                            2 -> jsonResponse(
                                409,
                                """{"ok":false,"enviado":false,"error":"Ya se envió un recordatorio de pago para este periodo (2026-02-10)."}"""
                            )
                            else -> jsonResponse(
                                502,
                                """{"ok":false,"enviado":false,"error":"El proveedor de correo rechazó el envío (Resend HTTP 403)."}"""
                            )
                        }
                    }
                    else -> syncTablesResponse(path)
                }
            }
        }

        // 1) Envío exitoso con proveedor_id verificado
        val okRes = repository.enviarRecordatorioPagoJugador("jug_1")
        assertTrue("Esperado éxito, obtenido: ${okRes.exceptionOrNull()?.message}", okRes.isSuccess)
        assertTrue(okRes.getOrThrow().contains("angel.veliz@ejemplo.com"))
        assertEquals("Bearer access_tok_1", lastAuthHeader)
        assertTrue(lastRequestBody.contains("\"jugador_id\":\"jug_1\""))
        assertTrue(lastRequestBody.contains("\"origen\":\"manual_app\""))

        // 2) Error 409 por duplicado
        val dupRes = repository.enviarRecordatorioPagoJugador("jug_1")
        assertTrue(dupRes.isFailure)
        assertTrue(dupRes.exceptionOrNull()?.message?.contains("Ya se envió", ignoreCase = true) == true)

        // 3) Error 502 real de Resend
        val resendErr = repository.enviarRecordatorioPagoJugador("jug_1")
        assertTrue(resendErr.isFailure)
        assertTrue(resendErr.exceptionOrNull()?.message?.contains("Resend", ignoreCase = true) == true)
    }

    private fun installStandardAuthAndSyncDispatcher() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/auth/v1/token") -> jsonResponse(
                        200,
                        """{"access_token":"access_tok_1","refresh_token":"refresh_tok_1","user":{"id":"auth-1","email":"jorge@agendatenis.com"}}"""
                    )
                    path.startsWith("/rest/v1/usuarios") && path.contains("auth_user_id") -> jsonResponse(
                        200,
                        """[{"id":"user_coach_1","auth_user_id":"auth-1","nombre":"Jorge Sanmartin","correo":"jorge@agendatenis.com","rol":"COACH","estado":"ACTIVO","es_coach_principal":true}]"""
                    )
                    else -> syncTablesResponse(path)
                }
            }
        }
    }

    private fun syncTablesResponse(path: String): MockResponse {
        return when {
            path.startsWith("/rest/v1/usuarios") -> jsonResponse(
                200,
                """[{"id":"user_coach_1","auth_user_id":"auth-1","nombre":"Jorge Sanmartin","correo":"jorge@agendatenis.com","rol":"COACH","estado":"ACTIVO","es_coach_principal":true}]"""
            )
            path.startsWith("/rest/v1/ciudades") -> jsonResponse(
                200,
                """[{"id":"ciu_1","nombre":"Manta"}]"""
            )
            path.startsWith("/rest/v1/canchas") -> jsonResponse(
                200,
                """[{"id":"can_1","nombre":"Cancha 1","referencia":"Club ULEAM","ciudad_id":"ciu_1"}]"""
            )
            path.startsWith("/rest/v1/jugadores") -> jsonResponse(
                200,
                """[{"id":"jug_1","nombre":"Angel Veliz","telefono":"0987654321","correo":"angel.veliz@ejemplo.com","fecha_inicio":"2026-01-10","valor_mensual":75.0,"coach_id":"user_coach_1","estado":"ACTIVO"}]"""
            )
            path.startsWith("/rest/v1/horarios") -> jsonResponse(
                200,
                """[{"id":"hor_1","coach_id":"user_coach_1","cancha_id":"can_1","dia_semana":"LUNES","hora_inicio":"08:00:00","hora_fin":"09:30:00"}]"""
            )
            path.startsWith("/rest/v1/asignaciones") -> jsonResponse(
                200,
                """[{"id":"asig_1","jugador_id":"jug_1","horario_id":"hor_1"}]"""
            )
            path.startsWith("/rest/v1/historial_sesiones") -> jsonResponse(
                200,
                """[]"""
            )
            path.startsWith("/rest/v1/pagos") -> jsonResponse(
                200,
                """[{"id":"pag_1","jugador_id":"jug_1","fecha":"2026-01-10","monto":75.0,"observacion":"Mensualidad"}]"""
            )
            path.startsWith("/rest/v1/configuraciones") -> jsonResponse(
                200,
                """[{"usuario_id":"user_coach_1","tema":"CLARO","recordar_sesion":true,"dias_anticipacion":3}]"""
            )
            else -> jsonResponse(404, """{"message":"not found $path"}""")
        }
    }

    private fun jsonResponse(code: Int, body: String): MockResponse {
        return MockResponse()
            .setResponseCode(code)
            .addHeader("Content-Type", "application/json")
            .setBody(body)
    }
}
