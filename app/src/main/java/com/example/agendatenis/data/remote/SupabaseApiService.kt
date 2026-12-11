package com.example.agendatenis.data.remote

import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.*
import java.util.concurrent.TimeUnit

interface SupabaseAuthApi {

    @POST("auth/v1/token")
    suspend fun signInWithPassword(
        @Query("grant_type") grantType: String = "password",
        @Body request: SignInRequest
    ): Response<AuthSessionResponse>

    @POST("auth/v1/token")
    suspend fun refreshToken(
        @Query("grant_type") grantType: String = "refresh_token",
        @Body request: RefreshTokenRequest
    ): Response<AuthSessionResponse>

    @POST("auth/v1/signup")
    suspend fun signUp(
        @Body request: SignUpRequest
    ): Response<AuthSessionResponse>

    @POST("auth/v1/logout")
    suspend fun signOut(
        @Header("Authorization") bearerToken: String
    ): Response<Unit>
}

interface SupabaseRestApi {

    // --- Edge Functions Administrativas (requiere JWT de ADMIN) ---
    @POST("functions/v1/gestionar-coach")
    suspend fun gestionarCoach(
        @Header("Authorization") bearerToken: String,
        @Body body: GestionarCoachRequestDto
    ): Response<GestionarCoachResponseDto>

    // --- Edge Function Recordatorios de Pago (envío manual autenticado) ---
    @POST("functions/v1/enviar-recordatorios")
    suspend fun enviarRecordatorioPago(
        @Header("Authorization") bearerToken: String,
        @Body body: EnviarRecordatorioRequestDto
    ): Response<EnviarRecordatorioResponseDto>

    // --- Usuarios ---
    @GET("rest/v1/usuarios")
    suspend fun getUsuarios(
        @Header("Authorization") bearerToken: String,
        @Query("select") select: String = "*",
        @Query("order") order: String = "nombre.asc"
    ): Response<List<UsuarioDto>>

    @GET("rest/v1/usuarios")
    suspend fun getUsuarioByAuthId(
        @Header("Authorization") bearerToken: String,
        @Query("auth_user_id") authUserIdFilter: String,
        @Query("select") select: String = "*"
    ): Response<List<UsuarioDto>>

    @PATCH("rest/v1/usuarios")
    suspend fun updateUsuario(
        @Header("Authorization") bearerToken: String,
        @Query("id") idFilter: String,
        @Body body: UsuarioUpdateDto,
        @Header("Prefer") prefer: String = "return=representation"
    ): Response<List<UsuarioDto>>

    // --- Ciudades ---
    @GET("rest/v1/ciudades")
    suspend fun getCiudades(
        @Header("Authorization") bearerToken: String,
        @Query("select") select: String = "*",
        @Query("order") order: String = "nombre.asc"
    ): Response<List<CiudadDto>>

    @POST("rest/v1/ciudades")
    suspend fun insertCiudad(
        @Header("Authorization") bearerToken: String,
        @Body body: CiudadDto,
        @Header("Prefer") prefer: String = "return=representation"
    ): Response<List<CiudadDto>>

    @PATCH("rest/v1/ciudades")
    suspend fun updateCiudad(
        @Header("Authorization") bearerToken: String,
        @Query("id") idFilter: String,
        @Body body: CiudadDto,
        @Header("Prefer") prefer: String = "return=representation"
    ): Response<List<CiudadDto>>

    @DELETE("rest/v1/ciudades")
    suspend fun deleteCiudad(
        @Header("Authorization") bearerToken: String,
        @Query("id") idFilter: String
    ): Response<Unit>

    // --- Canchas ---
    @GET("rest/v1/canchas")
    suspend fun getCanchas(
        @Header("Authorization") bearerToken: String,
        @Query("select") select: String = "*",
        @Query("order") order: String = "nombre.asc"
    ): Response<List<CanchaDto>>

    @POST("rest/v1/canchas")
    suspend fun insertCancha(
        @Header("Authorization") bearerToken: String,
        @Body body: CanchaDto,
        @Header("Prefer") prefer: String = "return=representation"
    ): Response<List<CanchaDto>>

    @PATCH("rest/v1/canchas")
    suspend fun updateCancha(
        @Header("Authorization") bearerToken: String,
        @Query("id") idFilter: String,
        @Body body: CanchaDto,
        @Header("Prefer") prefer: String = "return=representation"
    ): Response<List<CanchaDto>>

    @DELETE("rest/v1/canchas")
    suspend fun deleteCancha(
        @Header("Authorization") bearerToken: String,
        @Query("id") idFilter: String
    ): Response<Unit>

    // --- Jugadores ---
    @GET("rest/v1/jugadores")
    suspend fun getJugadores(
        @Header("Authorization") bearerToken: String,
        @Query("select") select: String = "*",
        @Query("order") order: String = "nombre.asc"
    ): Response<List<JugadorDto>>

    @POST("rest/v1/jugadores")
    suspend fun insertJugador(
        @Header("Authorization") bearerToken: String,
        @Body body: JugadorDto,
        @Header("Prefer") prefer: String = "return=representation"
    ): Response<List<JugadorDto>>

    @PATCH("rest/v1/jugadores")
    suspend fun updateJugador(
        @Header("Authorization") bearerToken: String,
        @Query("id") idFilter: String,
        @Body body: JugadorDto,
        @Header("Prefer") prefer: String = "return=representation"
    ): Response<List<JugadorDto>>

    @DELETE("rest/v1/jugadores")
    suspend fun deleteJugador(
        @Header("Authorization") bearerToken: String,
        @Query("id") idFilter: String
    ): Response<Unit>

    // --- Horarios ---
    @GET("rest/v1/horarios")
    suspend fun getHorarios(
        @Header("Authorization") bearerToken: String,
        @Query("select") select: String = "*"
    ): Response<List<HorarioDto>>

    @POST("rest/v1/horarios")
    suspend fun insertHorario(
        @Header("Authorization") bearerToken: String,
        @Body body: HorarioDto,
        @Header("Prefer") prefer: String = "return=representation"
    ): Response<List<HorarioDto>>

    @PATCH("rest/v1/horarios")
    suspend fun updateHorario(
        @Header("Authorization") bearerToken: String,
        @Query("id") idFilter: String,
        @Body body: HorarioDto,
        @Header("Prefer") prefer: String = "return=representation"
    ): Response<List<HorarioDto>>

    @DELETE("rest/v1/horarios")
    suspend fun deleteHorario(
        @Header("Authorization") bearerToken: String,
        @Query("id") idFilter: String
    ): Response<Unit>

    // --- Asignaciones ---
    @GET("rest/v1/asignaciones")
    suspend fun getAsignaciones(
        @Header("Authorization") bearerToken: String,
        @Query("select") select: String = "*"
    ): Response<List<AsignacionDto>>

    @POST("rest/v1/asignaciones")
    suspend fun insertAsignaciones(
        @Header("Authorization") bearerToken: String,
        @Body body: List<AsignacionDto>,
        @Header("Prefer") prefer: String = "return=representation"
    ): Response<List<AsignacionDto>>

    @DELETE("rest/v1/asignaciones")
    suspend fun deleteAsignacionesByJugador(
        @Header("Authorization") bearerToken: String,
        @Query("jugador_id") jugadorIdFilter: String
    ): Response<Unit>

    @DELETE("rest/v1/asignaciones")
    suspend fun deleteAsignacionesByHorario(
        @Header("Authorization") bearerToken: String,
        @Query("horario_id") horarioIdFilter: String
    ): Response<Unit>

    // --- Pagos ---
    @GET("rest/v1/pagos")
    suspend fun getPagos(
        @Header("Authorization") bearerToken: String,
        @Query("select") select: String = "*",
        @Query("order") order: String = "fecha.desc"
    ): Response<List<PagoDto>>

    @POST("rest/v1/pagos")
    suspend fun insertPago(
        @Header("Authorization") bearerToken: String,
        @Body body: PagoDto,
        @Header("Prefer") prefer: String = "return=representation"
    ): Response<List<PagoDto>>

    @PATCH("rest/v1/pagos")
    suspend fun updatePago(
        @Header("Authorization") bearerToken: String,
        @Query("id") idFilter: String,
        @Body body: PagoDto,
        @Header("Prefer") prefer: String = "return=representation"
    ): Response<List<PagoDto>>

    @DELETE("rest/v1/pagos")
    suspend fun deletePago(
        @Header("Authorization") bearerToken: String,
        @Query("id") idFilter: String
    ): Response<Unit>

    // --- Historial de Sesiones ---
    @GET("rest/v1/historial_sesiones")
    suspend fun getHistorialSesiones(
        @Header("Authorization") bearerToken: String,
        @Query("select") select: String = "*",
        @Query("order") order: String = "registrado_en.desc"
    ): Response<List<HistorialSesionDto>>

    @POST("rest/v1/historial_sesiones")
    suspend fun insertHistorialSesion(
        @Header("Authorization") bearerToken: String,
        @Body body: HistorialSesionDto,
        @Header("Prefer") prefer: String = "return=representation"
    ): Response<List<HistorialSesionDto>>

    // --- Configuraciones ---
    @GET("rest/v1/configuraciones")
    suspend fun getConfiguraciones(
        @Header("Authorization") bearerToken: String,
        @Query("select") select: String = "*"
    ): Response<List<ConfiguracionDto>>

    @POST("rest/v1/configuraciones")
    suspend fun upsertConfiguracion(
        @Header("Authorization") bearerToken: String,
        @Body body: ConfiguracionDto,
        @Header("Prefer") prefer: String = "resolution=merge-duplicates,return=representation"
    ): Response<List<ConfiguracionDto>>
}

object SupabaseClientFactory {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun createRetrofit(config: SupabaseConfig): Retrofit {
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("apikey", config.anonKey)
                    .header("Accept", "application/json")
                    .build()
                chain.proceed(request)
            }
            .build()

        val baseUrl = config.normalizedUrl.let { if (it.endsWith("/")) it else "$it/" }
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
    }
}
