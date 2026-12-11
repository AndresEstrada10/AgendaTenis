package com.example.agendatenis.data.datasource

import com.example.agendatenis.data.remote.*
import com.example.agendatenis.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.Response
import java.io.IOException

/**
 * Implementación real del DataSource conectada a Supabase (Auth + PostgREST + Edge Functions HTTPS).
 * Actúa como Single Source of Truth (SSOT) mediante StateFlows reactivos y ejecuta
 * toda operación de red explícitamente en Dispatchers.IO.
 */
class SupabaseAgendaTenisDataSource(
    private val config: SupabaseConfig,
    private val sessionStorage: SessionStorage,
    private val authApiProvider: () -> SupabaseAuthApi,
    private val restApiProvider: () -> SupabaseRestApi
) : AgendaTenisDataSource {

    private val refreshMutex = Mutex()

    private val _usuarios = MutableStateFlow<List<Usuario>>(emptyList())
    override val usuarios: StateFlow<List<Usuario>> = _usuarios.asStateFlow()

    private val _ciudades = MutableStateFlow<List<Ciudad>>(emptyList())
    override val ciudades: StateFlow<List<Ciudad>> = _ciudades.asStateFlow()

    private val _canchas = MutableStateFlow<List<Cancha>>(emptyList())
    override val canchas: StateFlow<List<Cancha>> = _canchas.asStateFlow()

    private val _jugadores = MutableStateFlow<List<Jugador>>(emptyList())
    override val jugadores: StateFlow<List<Jugador>> = _jugadores.asStateFlow()

    private val _horarios = MutableStateFlow<List<Horario>>(emptyList())
    override val horarios: StateFlow<List<Horario>> = _horarios.asStateFlow()

    private val _asignaciones = MutableStateFlow<List<Asignacion>>(emptyList())
    override val asignaciones: StateFlow<List<Asignacion>> = _asignaciones.asStateFlow()

    private val _historialSesiones = MutableStateFlow<List<HistorialSesion>>(emptyList())
    override val historialSesiones: StateFlow<List<HistorialSesion>> = _historialSesiones.asStateFlow()

    private val _pagos = MutableStateFlow<List<Pago>>(emptyList())
    override val pagos: StateFlow<List<Pago>> = _pagos.asStateFlow()

    private val _configs = MutableStateFlow<Map<String, ConfigUsuario>>(emptyMap())
    override val configs: StateFlow<Map<String, ConfigUsuario>> = _configs.asStateFlow()

    private val _usuarioActual = MutableStateFlow<Usuario?>(null)
    override val usuarioActual: StateFlow<Usuario?> = _usuarioActual.asStateFlow()

    private val _bannerMensaje = MutableStateFlow<String?>(null)
    override val bannerMensaje: StateFlow<String?> = _bannerMensaje.asStateFlow()

    private fun ensureConfigured() {
        config.validate().getOrElse { err ->
            throw DataSourceException(
                err.message ?: "Configuración de Supabase inválida",
                err
            )
        }
    }

    private suspend fun requireBearerToken(): String {
        ensureConfigured()
        val session = sessionStorage.read()
        if (session.accessToken.isBlank()) {
            throw DataSourceException("No hay una sesión activa. Inicia sesión nuevamente.")
        }
        return "Bearer ${session.accessToken}"
    }

    private suspend fun <T> executeWithTokenRefresh(
        block: suspend (bearerToken: String) -> Response<T>
    ): T {
        val response = executeRawWithTokenRefresh(block)
        if (!response.isSuccessful) {
            throw mapHttpError(response.code(), parseErrorBody(response))
        }
        @Suppress("UNCHECKED_CAST")
        return response.body() ?: (Unit as T)
    }

    private suspend fun <T> executeRawWithTokenRefresh(
        block: suspend (bearerToken: String) -> Response<T>
    ): Response<T> {
        ensureConfigured()
        val initialSession = sessionStorage.read()
        if (initialSession.accessToken.isBlank()) {
            throw DataSourceException("No hay una sesión activa. Inicia sesión nuevamente.")
        }
        var response = try {
            block("Bearer ${initialSession.accessToken}")
        } catch (io: IOException) {
            throw DataSourceException(
                "Sin conexión a internet o servidor no disponible. Verifica tu red.",
                io
            )
        }

        if (response.code() == 401) {
            val refreshed = tryRefreshSession(failedAccessToken = initialSession.accessToken)
            if (refreshed != null) {
                response = try {
                    block("Bearer ${refreshed.accessToken}")
                } catch (io: IOException) {
                    throw DataSourceException(
                        "Sin conexión a internet o servidor no disponible. Verifica tu red.",
                        io
                    )
                }
            }
        }
        return response
    }

    private suspend fun tryRefreshSession(failedAccessToken: String? = null): StoredSession? =
        refreshMutex.withLock {
            val current = sessionStorage.read()
            if (failedAccessToken != null &&
                current.accessToken.isNotBlank() &&
                current.accessToken != failedAccessToken
            ) {
                return@withLock current
            }
            if (current.refreshToken.isBlank()) return@withLock null
            return@withLock try {
                val res = authApiProvider().refreshToken(
                    request = RefreshTokenRequest(refreshToken = current.refreshToken)
                )
                if (res.isSuccessful) {
                    val body = res.body()
                    val access = body?.accessToken.orEmpty()
                    val refresh = body?.refreshToken.orEmpty()
                    val uid = body?.user?.id?.takeIf { it.isNotBlank() }
                        ?: body?.id?.takeIf { it.isNotBlank() }
                        ?: current.authUserId
                    if (access.isNotBlank() && refresh.isNotBlank()) {
                        val updated = current.copy(
                            accessToken = access,
                            refreshToken = refresh,
                            authUserId = uid
                        )
                        sessionStorage.save(updated, persistToDisk = updated.recordarSesion)
                        updated
                    } else {
                        null
                    }
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }

    override suspend fun autenticar(
        correo: String,
        contrasena: String,
        recordarSesion: Boolean
    ): Usuario = withContext(Dispatchers.IO) {
        ensureConfigured()
        val response = try {
            authApiProvider().signInWithPassword(
                request = SignInRequest(
                    email = correo.trim().lowercase(),
                    password = contrasena
                )
            )
        } catch (io: IOException) {
            throw DataSourceException(
                "Sin conexión a internet. Verifica tu red e intenta nuevamente.",
                io
            )
        }

        if (!response.isSuccessful) {
            val detail = parseErrorBody(response)
            throw mapAuthError(response.code(), detail)
        }

        val sessionBody = response.body()
            ?: throw DataSourceException("Respuesta inválida del servidor de autenticación")
        val accessToken = sessionBody.accessToken.orEmpty()
        val refreshToken = sessionBody.refreshToken.orEmpty()
        val authUserId = sessionBody.user?.id?.takeIf { it.isNotBlank() }
            ?: sessionBody.id.orEmpty()

        if (accessToken.isBlank() || authUserId.isBlank()) {
            throw DataSourceException("No se pudo iniciar sesión. Verifica tu correo o confirmación.")
        }

        val bearer = "Bearer $accessToken"
        val profile = fetchProfileByAuthId(bearer, authUserId) ?: run {
            delay(250)
            fetchProfileByAuthId(bearer, authUserId)
        } ?: throw DataSourceException(
            "Perfil de usuario no encontrado o no vinculado en la base de datos. Contacta al administrador."
        )

        if (profile.estado == EstadoUsuario.INACTIVO) {
            runCatching { authApiProvider().signOut(bearer) }
            sessionStorage.clear()
            throw DataSourceException(
                "Esta cuenta de usuario ha sido desactivada. Comuníquese con el administrador."
            )
        }

        try {
            syncAllData(bearer, profile)
        } catch (t: Throwable) {
            _usuarioActual.value = null
            sessionStorage.clear()
            throw t
        }
        sessionStorage.save(
            StoredSession(
                accessToken = accessToken,
                refreshToken = refreshToken,
                authUserId = authUserId,
                recordarSesion = recordarSesion
            ),
            persistToDisk = recordarSesion
        )
        _usuarioActual.value = profile
        profile
    }

    override suspend fun registrarCoach(
        nombre: String,
        correo: String,
        contrasena: String
    ): Usuario = withContext(Dispatchers.IO) {
        ensureConfigured()
        val response = try {
            authApiProvider().signUp(
                request = SignUpRequest(
                    email = correo.trim().lowercase(),
                    password = contrasena,
                    data = mapOf("nombre" to nombre.trim())
                )
            )
        } catch (io: IOException) {
            throw DataSourceException(
                "Sin conexión a internet. Verifica tu red e intenta nuevamente.",
                io
            )
        }

        if (!response.isSuccessful) {
            throw mapAuthError(response.code(), parseErrorBody(response))
        }

        val body = response.body()
            ?: throw DataSourceException("No se recibió respuesta válida al registrar la cuenta")
        val accessToken = body.accessToken.orEmpty()
        val refreshToken = body.refreshToken.orEmpty()
        val authUserId = body.user?.id?.takeIf { it.isNotBlank() }
            ?: body.id.orEmpty()

        if (accessToken.isBlank() || authUserId.isBlank()) {
            throw DataSourceException(
                "Cuenta creada. Confirma tu correo electrónico antes de iniciar sesión."
            )
        }

        val bearer = "Bearer $accessToken"
        val profile = fetchProfileByAuthId(bearer, authUserId) ?: run {
            delay(250)
            fetchProfileByAuthId(bearer, authUserId)
        } ?: throw DataSourceException("No se pudo cargar el perfil del nuevo coach")

        try {
            syncAllData(bearer, profile)
        } catch (t: Throwable) {
            _usuarioActual.value = null
            sessionStorage.clear()
            throw t
        }
        sessionStorage.save(
            StoredSession(
                accessToken = accessToken,
                refreshToken = refreshToken,
                authUserId = authUserId,
                recordarSesion = true
            ),
            persistToDisk = true
        )
        _usuarioActual.value = profile
        profile
    }

    /**
     * Crea una cuenta de COACH o COACH PRINCIPAL usando la Edge Function segura
     * `gestionar-coach` (service_role exclusivo en servidor) con el JWT del ADMIN.
     * Garantiza usuario confirmado en Supabase Auth, perfil sincronizado y cero
     * afectación a la sesión actual del administrador.
     */
    override suspend fun crearCoachAdmin(
        nombre: String,
        correo: String,
        contrasena: String,
        estado: EstadoUsuario,
        esCoachPrincipal: Boolean
    ): Usuario = withContext(Dispatchers.IO) {
        requireBearerToken()
        val correoNorm = correo.trim().lowercase()
        val nombreTrim = nombre.trim()

        val response = executeRawWithTokenRefresh { bearer ->
            restApiProvider().gestionarCoach(
                bearerToken = bearer,
                body = GestionarCoachRequestDto(
                    accion = "crear",
                    nombre = nombreTrim,
                    correo = correoNorm,
                    contrasena = contrasena,
                    estado = estado.name,
                    esCoachPrincipal = esCoachPrincipal
                )
            )
        }

        if (!response.isSuccessful) {
            if (response.code() == 404) {
                throw DataSourceException(
                    "La función de servidor 'gestionar-coach' no está desplegada en Supabase. " +
                        "Despliégala para registrar coaches con inicio de sesión inmediato."
                )
            }
            val errDto = parseErrorBody(response)
            throw mapHttpError(response.code(), errDto)
        }

        val finalProfile = response.body()?.usuario?.toDomain()
            ?: throw DataSourceException("Respuesta inválida al crear el coach en el servidor")

        _usuarios.value = (_usuarios.value.filterNot { it.id == finalProfile.id } + finalProfile)
            .sortedBy { it.nombre }
        _configs.value = _configs.value + (finalProfile.id to ConfigUsuario(usuarioId = finalProfile.id))
        finalProfile
    }

    /**
     * Actualiza un COACH desde el panel ADMIN sincronizando Supabase Auth (correo / contraseña)
     * y `public.usuarios` (nombre, estado, es_coach_principal).
     */
    override suspend fun actualizarCoachAdmin(
        usuario: Usuario,
        nuevaContrasena: String
    ): Usuario = withContext(Dispatchers.IO) {
        requireBearerToken()
        val existente = _usuarios.value.firstOrNull { it.id == usuario.id }
        val correoNorm = usuario.correo.trim().lowercase()
        val nombreTrim = usuario.nombre.trim()
        val principalSeguro = usuario.rol == Rol.COACH && usuario.esCoachPrincipal

        val response = executeRawWithTokenRefresh { bearer ->
            restApiProvider().gestionarCoach(
                bearerToken = bearer,
                body = GestionarCoachRequestDto(
                    accion = "actualizar",
                    usuarioId = usuario.id,
                    nombre = nombreTrim,
                    correo = correoNorm,
                    contrasena = nuevaContrasena.takeIf { it.isNotBlank() },
                    estado = usuario.estado.name,
                    esCoachPrincipal = principalSeguro
                )
            )
        }

        val persisted = if (response.isSuccessful) {
            response.body()?.usuario?.toDomain()
                ?: throw DataSourceException("Respuesta inválida al actualizar el coach")
        } else if (
            response.code() == 404 &&
            nuevaContrasena.isBlank() &&
            (existente == null || existente.correo.trim().equals(correoNorm, ignoreCase = true))
        ) {
            // Compatibilidad segura si aún no se ha desplegado gestionar-coach y no cambian credenciales Auth
            val updatedList = executeWithTokenRefresh { bearer ->
                restApiProvider().updateUsuario(
                    bearerToken = bearer,
                    idFilter = "eq.${usuario.id}",
                    body = UsuarioUpdateDto(
                        nombre = nombreTrim,
                        correo = correoNorm,
                        estado = usuario.estado.name,
                        esCoachPrincipal = principalSeguro
                    )
                )
            }
            updatedList.firstOrNull()?.toDomain()
                ?: throw DataSourceException("Usuario no encontrado para actualizar")
        } else if (response.code() == 404) {
            throw DataSourceException(
                "Para cambiar el correo o la contraseña de un coach debes desplegar la función 'gestionar-coach' en Supabase."
            )
        } else {
            throw mapHttpError(response.code(), parseErrorBody(response))
        }

        _usuarios.value = _usuarios.value.map { if (it.id == persisted.id) persisted else it }
            .sortedBy { it.nombre }
        if (_usuarioActual.value?.id == persisted.id) {
            _usuarioActual.value = persisted
        }
        persisted
    }

    override suspend fun restaurarSesion(): Usuario? = withContext(Dispatchers.IO) {
        if (!config.isConfigured || !config.validate().isSuccess) return@withContext null
        val stored = sessionStorage.read()
        if (!stored.recordarSesion || !stored.hasTokens) return@withContext null

        val refreshed = tryRefreshSession() ?: run {
            sessionStorage.clear()
            return@withContext null
        }

        return@withContext try {
            val bearer = "Bearer ${refreshed.accessToken}"
            val profile = fetchProfileByAuthId(bearer, refreshed.authUserId)
            if (profile == null || profile.estado == EstadoUsuario.INACTIVO) {
                sessionStorage.clear()
                _usuarioActual.value = null
                null
            } else {
                syncAllData(bearer, profile)
                _usuarioActual.value = profile
                profile
            }
        } catch (_: Exception) {
            _usuarioActual.value = null
            null
        }
    }

    override suspend fun cerrarSesion() = withContext(Dispatchers.IO) {
        val session = sessionStorage.read()
        if (config.isConfigured && session.accessToken.isNotBlank()) {
            runCatching {
                authApiProvider().signOut("Bearer ${session.accessToken}")
            }
        }
        sessionStorage.clear()
        _usuarioActual.value = null
        _usuarios.value = emptyList()
        _ciudades.value = emptyList()
        _canchas.value = emptyList()
        _jugadores.value = emptyList()
        _horarios.value = emptyList()
        _asignaciones.value = emptyList()
        _historialSesiones.value = emptyList()
        _pagos.value = emptyList()
        _configs.value = emptyMap()
        _bannerMensaje.value = null
    }

    override suspend fun refrescarDatos() = withContext(Dispatchers.IO) {
        val currentUser = _usuarioActual.value ?: return@withContext
        requireBearerToken()
        syncAllDataWithRefresh(currentUser)
    }

    private suspend fun fetchProfileByAuthId(bearerToken: String, authUserId: String): Usuario? {
        val response = try {
            restApiProvider().getUsuarioByAuthId(
                bearerToken = bearerToken,
                authUserIdFilter = "eq.$authUserId"
            )
        } catch (io: IOException) {
            throw DataSourceException("Sin conexión a internet al consultar el perfil.", io)
        }
        if (!response.isSuccessful) {
            throw mapHttpError(response.code(), parseErrorBody(response))
        }
        return response.body()?.firstOrNull()?.toDomain()
    }

    private suspend fun syncAllData(bearerToken: String, currentUser: Usuario) = coroutineScope {
        val rest = restApiProvider()
        val usuariosDef = async { executeSafeGet { rest.getUsuarios(bearerToken) } }
        val ciudadesDef = async { executeSafeGet { rest.getCiudades(bearerToken) } }
        val canchasDef = async { executeSafeGet { rest.getCanchas(bearerToken) } }
        val jugadoresDef = async { executeSafeGet { rest.getJugadores(bearerToken) } }
        val horariosDef = async { executeSafeGet { rest.getHorarios(bearerToken) } }
        val asignacionesDef = async { executeSafeGet { rest.getAsignaciones(bearerToken) } }
        val historialDef = async { executeOptionalGet { rest.getHistorialSesiones(bearerToken) } }
        val pagosDef = async { executeSafeGet { rest.getPagos(bearerToken) } }
        val configsDef = async { executeSafeGet { rest.getConfiguraciones(bearerToken) } }

        applySyncedData(
            currentUser = currentUser,
            usuariosDto = usuariosDef.await(),
            ciudadesDto = ciudadesDef.await(),
            canchasDto = canchasDef.await(),
            jugadoresDto = jugadoresDef.await(),
            horariosDto = horariosDef.await(),
            asignacionesDto = asignacionesDef.await(),
            historialDto = historialDef.await(),
            pagosDto = pagosDef.await(),
            configsDto = configsDef.await()
        )
    }

    private suspend fun syncAllDataWithRefresh(currentUser: Usuario) = coroutineScope {
        val rest = restApiProvider()
        val usuariosDef = async { executeWithTokenRefresh { bearer -> rest.getUsuarios(bearer) } }
        val ciudadesDef = async { executeWithTokenRefresh { bearer -> rest.getCiudades(bearer) } }
        val canchasDef = async { executeWithTokenRefresh { bearer -> rest.getCanchas(bearer) } }
        val jugadoresDef = async { executeWithTokenRefresh { bearer -> rest.getJugadores(bearer) } }
        val horariosDef = async { executeWithTokenRefresh { bearer -> rest.getHorarios(bearer) } }
        val asignacionesDef = async { executeWithTokenRefresh { bearer -> rest.getAsignaciones(bearer) } }
        val historialDef = async {
            val res = executeRawWithTokenRefresh { bearer -> rest.getHistorialSesiones(bearer) }
            if (res.isSuccessful) res.body().orEmpty() else emptyList()
        }
        val pagosDef = async { executeWithTokenRefresh { bearer -> rest.getPagos(bearer) } }
        val configsDef = async { executeWithTokenRefresh { bearer -> rest.getConfiguraciones(bearer) } }

        applySyncedData(
            currentUser = currentUser,
            usuariosDto = usuariosDef.await(),
            ciudadesDto = ciudadesDef.await(),
            canchasDto = canchasDef.await(),
            jugadoresDto = jugadoresDef.await(),
            horariosDto = horariosDef.await(),
            asignacionesDto = asignacionesDef.await(),
            historialDto = historialDef.await(),
            pagosDto = pagosDef.await(),
            configsDto = configsDef.await()
        )
    }

    private fun applySyncedData(
        currentUser: Usuario,
        usuariosDto: List<UsuarioDto>,
        ciudadesDto: List<CiudadDto>,
        canchasDto: List<CanchaDto>,
        jugadoresDto: List<JugadorDto>,
        horariosDto: List<HorarioDto>,
        asignacionesDto: List<AsignacionDto>,
        historialDto: List<HistorialSesionDto>,
        pagosDto: List<PagoDto>,
        configsDto: List<ConfiguracionDto>
    ) {
        val usuariosList = usuariosDto.map { it.toDomain() }
        _usuarios.value = if (usuariosList.any { it.id == currentUser.id }) {
            usuariosList
        } else {
            usuariosList + currentUser
        }
        val refreshedCurrent = _usuarios.value.firstOrNull { it.id == currentUser.id }
        if (refreshedCurrent != null && _usuarioActual.value != null) {
            _usuarioActual.value = refreshedCurrent
        }
        _ciudades.value = ciudadesDto.map { it.toDomain() }
        _canchas.value = canchasDto.map { it.toDomain() }
        _jugadores.value = jugadoresDto.map { it.toDomain() }
        _horarios.value = horariosDto.map { it.toDomain() }
        _asignaciones.value = asignacionesDto.map { it.toDomain() }
        _historialSesiones.value = historialDto.map { it.toDomain() }
        _pagos.value = pagosDto.map { it.toDomain() }

        val configMap = configsDto.associate { it.usuarioId to it.toDomain() }
        _configs.value = if (configMap.containsKey(currentUser.id)) {
            configMap
        } else {
            configMap + (currentUser.id to ConfigUsuario(usuarioId = currentUser.id))
        }
    }

    private suspend fun <T> executeSafeGet(block: suspend () -> Response<List<T>>): List<T> {
        val response = try {
            block()
        } catch (io: IOException) {
            throw DataSourceException("Sin conexión a internet al sincronizar los datos.", io)
        }
        if (!response.isSuccessful) {
            throw mapHttpError(response.code(), parseErrorBody(response))
        }
        return response.body().orEmpty()
    }

    private suspend fun <T> executeOptionalGet(block: suspend () -> Response<List<T>>): List<T> {
        return try {
            val response = block()
            if (response.isSuccessful) response.body().orEmpty() else emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    // --- CRUD Usuarios ---

    override suspend fun setUsuarios(usuarios: List<Usuario>) = withContext(Dispatchers.IO) {
        _usuarios.value = usuarios
    }

    override suspend fun addUsuario(usuario: Usuario) = withContext(Dispatchers.IO) {
        _usuarios.value = (_usuarios.value.filterNot { it.id == usuario.id } + usuario)
    }

    override suspend fun updateUsuario(usuario: Usuario) = withContext(Dispatchers.IO) {
        val updatedList = executeWithTokenRefresh { bearer ->
            restApiProvider().updateUsuario(
                bearerToken = bearer,
                idFilter = "eq.${usuario.id}",
                body = UsuarioUpdateDto(
                    nombre = usuario.nombre,
                    correo = usuario.correo,
                    estado = usuario.estado.name,
                    esCoachPrincipal = usuario.rol == Rol.COACH && usuario.esCoachPrincipal
                )
            )
        }
        val persisted = updatedList.firstOrNull()?.toDomain()
            ?: throw DataSourceException("Usuario no encontrado para actualizar")
        _usuarios.value = _usuarios.value.map { if (it.id == persisted.id) persisted else it }
        if (_usuarioActual.value?.id == persisted.id) {
            _usuarioActual.value = persisted
        }
    }

    // --- CRUD Ciudades ---

    override suspend fun setCiudades(ciudades: List<Ciudad>) = withContext(Dispatchers.IO) {
        _ciudades.value = ciudades
    }

    override suspend fun addCiudad(ciudad: Ciudad) = withContext(Dispatchers.IO) {
        val created = executeWithTokenRefresh { bearer ->
            restApiProvider().insertCiudad(bearer, ciudad.toDto())
        }
        val persisted = created.firstOrNull()?.toDomain() ?: ciudad
        _ciudades.value = (_ciudades.value + persisted).sortedBy { it.nombre }
    }

    override suspend fun updateCiudad(ciudad: Ciudad) = withContext(Dispatchers.IO) {
        val updated = executeWithTokenRefresh { bearer ->
            restApiProvider().updateCiudad(bearer, "eq.${ciudad.id}", ciudad.toDto())
        }
        val persisted = updated.firstOrNull()?.toDomain()
            ?: throw DataSourceException("Ciudad no encontrada")
        _ciudades.value = _ciudades.value.map { if (it.id == persisted.id) persisted else it }
    }

    override suspend fun removeCiudad(ciudadId: String) = withContext(Dispatchers.IO) {
        executeWithTokenRefresh { bearer ->
            restApiProvider().deleteCiudad(bearer, "eq.$ciudadId")
        }
        _ciudades.value = _ciudades.value.filterNot { it.id == ciudadId }
    }

    // --- CRUD Canchas ---

    override suspend fun setCanchas(canchas: List<Cancha>) = withContext(Dispatchers.IO) {
        _canchas.value = canchas
    }

    override suspend fun addCancha(cancha: Cancha) = withContext(Dispatchers.IO) {
        val created = executeWithTokenRefresh { bearer ->
            restApiProvider().insertCancha(bearer, cancha.toDto())
        }
        val persisted = created.firstOrNull()?.toDomain() ?: cancha
        _canchas.value = (_canchas.value + persisted).sortedBy { it.nombre }
    }

    override suspend fun updateCancha(cancha: Cancha) = withContext(Dispatchers.IO) {
        val updated = executeWithTokenRefresh { bearer ->
            restApiProvider().updateCancha(bearer, "eq.${cancha.id}", cancha.toDto())
        }
        val persisted = updated.firstOrNull()?.toDomain()
            ?: throw DataSourceException("Cancha no encontrada")
        _canchas.value = _canchas.value.map { if (it.id == persisted.id) persisted else it }
    }

    override suspend fun removeCancha(canchaId: String) = withContext(Dispatchers.IO) {
        executeWithTokenRefresh { bearer ->
            restApiProvider().deleteCancha(bearer, "eq.$canchaId")
        }
        _canchas.value = _canchas.value.filterNot { it.id == canchaId }
    }

    // --- CRUD Jugadores ---

    override suspend fun setJugadores(jugadores: List<Jugador>) = withContext(Dispatchers.IO) {
        _jugadores.value = jugadores
    }

    override suspend fun addJugador(jugador: Jugador) = withContext(Dispatchers.IO) {
        val created = executeWithTokenRefresh { bearer ->
            restApiProvider().insertJugador(bearer, jugador.toDto())
        }
        val persisted = created.firstOrNull()?.toDomain() ?: jugador
        _jugadores.value = (_jugadores.value + persisted).sortedBy { it.nombre }
    }

    override suspend fun updateJugador(jugador: Jugador) = withContext(Dispatchers.IO) {
        val updated = executeWithTokenRefresh { bearer ->
            restApiProvider().updateJugador(bearer, "eq.${jugador.id}", jugador.toDto())
        }
        val persisted = updated.firstOrNull()?.toDomain()
            ?: throw DataSourceException("Jugador no encontrado")
        _jugadores.value = _jugadores.value.map { if (it.id == persisted.id) persisted else it }
    }

    override suspend fun removeJugador(jugadorId: String) = withContext(Dispatchers.IO) {
        executeWithTokenRefresh { bearer ->
            restApiProvider().deleteJugador(bearer, "eq.$jugadorId")
        }
        _jugadores.value = _jugadores.value.filterNot { it.id == jugadorId }
    }

    // --- CRUD Horarios ---

    override suspend fun setHorarios(horarios: List<Horario>) = withContext(Dispatchers.IO) {
        _horarios.value = horarios
    }

    override suspend fun addHorario(horario: Horario) = withContext(Dispatchers.IO) {
        val created = executeWithTokenRefresh { bearer ->
            restApiProvider().insertHorario(bearer, horario.toDto())
        }
        val persisted = created.firstOrNull()?.toDomain() ?: horario
        _horarios.value = _horarios.value + persisted
    }

    override suspend fun updateHorario(horario: Horario) = withContext(Dispatchers.IO) {
        val updated = executeWithTokenRefresh { bearer ->
            restApiProvider().updateHorario(bearer, "eq.${horario.id}", horario.toDto())
        }
        val persisted = updated.firstOrNull()?.toDomain()
            ?: throw DataSourceException("Horario no encontrado")
        _horarios.value = _horarios.value.map { if (it.id == persisted.id) persisted else it }
    }

    override suspend fun removeHorario(horarioId: String) = withContext(Dispatchers.IO) {
        executeWithTokenRefresh { bearer ->
            restApiProvider().deleteHorario(bearer, "eq.$horarioId")
        }
        _horarios.value = _horarios.value.filterNot { it.id == horarioId }
    }

    // --- CRUD Asignaciones ---

    override suspend fun setAsignaciones(asignaciones: List<Asignacion>) = withContext(Dispatchers.IO) {
        _asignaciones.value = asignaciones
    }

    override suspend fun addAsignacion(asignacion: Asignacion) = withContext(Dispatchers.IO) {
        val yaExiste = _asignaciones.value.any {
            it.jugadorId == asignacion.jugadorId && it.horarioId == asignacion.horarioId
        }
        if (yaExiste) return@withContext
        val created = executeWithTokenRefresh { bearer ->
            restApiProvider().insertAsignaciones(bearer, listOf(asignacion.toDto()))
        }.map { it.toDomain() }
        val persisted = created.firstOrNull() ?: asignacion
        _asignaciones.value = _asignaciones.value + persisted
    }

    override suspend fun replaceAsignacionesForJugador(
        jugadorId: String,
        nuevas: List<Asignacion>
    ) = withContext(Dispatchers.IO) {
        executeWithTokenRefresh { bearer ->
            restApiProvider().deleteAsignacionesByJugador(bearer, "eq.$jugadorId")
        }
        _asignaciones.value = _asignaciones.value.filterNot { it.jugadorId == jugadorId }
        val persisted = if (nuevas.isNotEmpty()) {
            executeWithTokenRefresh { bearer ->
                restApiProvider().insertAsignaciones(bearer, nuevas.map { it.toDto() })
            }.map { it.toDomain() }
        } else {
            emptyList()
        }
        _asignaciones.value = _asignaciones.value + persisted
    }

    override suspend fun removeAsignacionesPorJugador(jugadorId: String) = withContext(Dispatchers.IO) {
        executeWithTokenRefresh { bearer ->
            restApiProvider().deleteAsignacionesByJugador(bearer, "eq.$jugadorId")
        }
        _asignaciones.value = _asignaciones.value.filterNot { it.jugadorId == jugadorId }
    }

    override suspend fun removeAsignacionesPorHorario(horarioId: String) = withContext(Dispatchers.IO) {
        executeWithTokenRefresh { bearer ->
            restApiProvider().deleteAsignacionesByHorario(bearer, "eq.$horarioId")
        }
        _asignaciones.value = _asignaciones.value.filterNot { it.horarioId == horarioId }
    }

    // --- Historial de Sesiones ---

    override suspend fun addHistorialSesion(historial: HistorialSesion) = withContext(Dispatchers.IO) {
        val response = executeRawWithTokenRefresh { bearer ->
            restApiProvider().insertHistorialSesion(bearer, historial.toDto())
        }
        if (response.isSuccessful) {
            val persisted = response.body()?.firstOrNull()?.toDomain() ?: historial
            _historialSesiones.value = listOf(persisted) + _historialSesiones.value
        } else if (response.code() == 404) {
            // Si la migración aún no creó historial_sesiones, conservar en memoria sin interrumpir flujo
            _historialSesiones.value = listOf(historial) + _historialSesiones.value
        } else {
            throw mapHttpError(response.code(), parseErrorBody(response))
        }
    }

    // --- CRUD Pagos ---

    override suspend fun setPagos(pagos: List<Pago>) = withContext(Dispatchers.IO) {
        _pagos.value = pagos
    }

    override suspend fun addPago(pago: Pago) = withContext(Dispatchers.IO) {
        val created = executeWithTokenRefresh { bearer ->
            restApiProvider().insertPago(bearer, pago.toDto())
        }
        val persisted = created.firstOrNull()?.toDomain() ?: pago
        _pagos.value = _pagos.value + persisted
    }

    override suspend fun updatePago(pago: Pago) = withContext(Dispatchers.IO) {
        val updated = executeWithTokenRefresh { bearer ->
            restApiProvider().updatePago(bearer, "eq.${pago.id}", pago.toDto())
        }
        val persisted = updated.firstOrNull()?.toDomain()
            ?: throw DataSourceException("Pago no encontrado")
        _pagos.value = _pagos.value.map { if (it.id == persisted.id) persisted else it }
    }

    override suspend fun removePago(pagoId: String) = withContext(Dispatchers.IO) {
        executeWithTokenRefresh { bearer ->
            restApiProvider().deletePago(bearer, "eq.$pagoId")
        }
        _pagos.value = _pagos.value.filterNot { it.id == pagoId }
    }

    // --- Recordatorios de Pago Manuales (Edge Function enviar-recordatorios + Resend) ---

    override suspend fun enviarRecordatorioPagoJugador(jugadorId: String): String =
        withContext(Dispatchers.IO) {
            requireBearerToken()
            val response = executeRawWithTokenRefresh { bearer ->
                restApiProvider().enviarRecordatorioPago(
                    bearerToken = bearer,
                    body = EnviarRecordatorioRequestDto(
                        origen = "manual_app",
                        jugadorId = jugadorId
                    )
                )
            }

            if (!response.isSuccessful) {
                val errDto = parseErrorBody(response)
                throw mapHttpError(response.code(), errDto)
            }

            val body = response.body()
            if (body == null || !body.enviado || body.proveedorId.isNullOrBlank()) {
                throw DataSourceException(
                    body?.error?.takeIf { it.isNotBlank() }
                        ?: "El servidor no confirmó la entrega del correo de recordatorio."
                )
            }

            body.mensaje?.takeIf { it.isNotBlank() }
                ?: "Recordatorio de pago enviado correctamente a ${body.correo.orEmpty()}."
        }

    // --- Configuraciones & Estado UI ---

    override suspend fun setConfigs(configs: Map<String, ConfigUsuario>) = withContext(Dispatchers.IO) {
        _configs.value = configs
    }

    override suspend fun updateConfig(config: ConfigUsuario) = withContext(Dispatchers.IO) {
        sessionStorage.updateRememberSession(config.recordarSesion)
        val updated = executeWithTokenRefresh { bearer ->
            restApiProvider().upsertConfiguracion(bearer, config.toDto())
        }
        val persisted = updated.firstOrNull()?.toDomain() ?: config
        _configs.value = _configs.value + (persisted.usuarioId to persisted)
    }

    override suspend fun setUsuarioActual(usuario: Usuario?) = withContext(Dispatchers.IO) {
        _usuarioActual.value = usuario
    }

    override suspend fun setBannerMensaje(mensaje: String?) = withContext(Dispatchers.IO) {
        _bannerMensaje.value = mensaje
    }

    // --- Traducción de errores HTTP/Supabase ---

    private fun parseErrorBody(response: Response<*>): SupabaseErrorDto? {
        return try {
            val raw = response.errorBody()?.string().orEmpty()
            if (raw.isBlank()) null
            else SupabaseClientFactory.json.decodeFromString<SupabaseErrorDto>(raw)
        } catch (_: Exception) {
            null
        }
    }

    private fun mapAuthError(code: Int, dto: SupabaseErrorDto?): DataSourceException {
        val rawMsg = dto?.bestMessage().orEmpty().lowercase()
        val errorCode = dto?.errorCode.orEmpty().lowercase()
        val mensaje = when {
            errorCode == "email_not_confirmed" || rawMsg.contains("email not confirmed") ->
                "Debes confirmar tu correo electrónico antes de iniciar sesión"
            errorCode == "invalid_credentials" || rawMsg.contains("invalid login credentials") ->
                "Correo o contraseña incorrectos"
            errorCode == "user_already_exists" || rawMsg.contains("already registered") || rawMsg.contains("already exists") ->
                "El correo ya está registrado en el sistema"
            errorCode == "weak_password" || (rawMsg.contains("password") && rawMsg.contains("6")) ->
                "La contraseña debe tener al menos 6 caracteres"
            code == 400 || code == 401 -> "Credenciales inválidas"
            code == 422 -> "Datos inválidos o correo ya registrado"
            code >= 500 -> "El servidor de autenticación no responde. Intenta más tarde."
            else -> dto?.bestMessage() ?: "Error de autenticación (código $code)"
        }
        return DataSourceException(mensaje)
    }

    private fun mapHttpError(code: Int, dto: SupabaseErrorDto?): DataSourceException {
        val rawMsg = dto?.bestMessage().orEmpty().lowercase()
        val pgCode = dto?.code.orEmpty()
        val mensaje = when {
            code == 401 -> "Tu sesión ha expirado. Inicia sesión nuevamente."
            code == 403 || rawMsg.contains("row-level security") || pgCode == "42501" ->
                dto?.bestMessage()?.takeIf { !rawMsg.contains("row-level security") && it.length < 140 }
                    ?: "No tienes permisos para realizar esta operación"
            code == 404 -> dto?.bestMessage() ?: "Registro no encontrado"
            pgCode == "23505" || code == 409 ->
                dto?.bestMessage()?.takeIf { !rawMsg.contains("duplicate key") }
                    ?: "Ya existe un registro con los mismos datos"
            pgCode == "23503" -> "No se puede completar la operación porque hay registros asociados"
            pgCode == "23514" -> "Uno o más datos no cumplen las reglas de validación"
            code >= 500 -> dto?.bestMessage()?.takeIf { it.length < 140 }
                ?: "Error en el servidor de datos. Intenta nuevamente más tarde."
            else -> dto?.bestMessage() ?: "Error al comunicarse con el servidor (código $code)"
        }
        return DataSourceException(mensaje)
    }
}
