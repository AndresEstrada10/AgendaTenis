package com.example.agendatenis.data.repository

import com.example.agendatenis.data.datasource.AgendaTenisDataSource
import com.example.agendatenis.data.datasource.DataSourceException
import com.example.agendatenis.model.*
import com.example.agendatenis.repository.AdminResumen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * Implementación del repositorio de AgendaTenis.
 * Actúa como única fuente de verdad (SSOT) sobre los StateFlows del DataSource,
 * aplica reglas de negocio, traduce errores de red/backend a Result<T> de dominio
 * y garantiza Main-Safety delegando en Dispatchers.IO.
 */
class AgendaTenisRepositoryImpl(
    private val dataSource: AgendaTenisDataSource,
    private val sessionReminderScheduler: SessionReminderScheduler = NoOpSessionReminderScheduler
) : IAgendaTenisRepository {

    companion object {
        fun esCorreoValido(correo: String): Boolean = IAgendaTenisRepository.esCorreoValido(correo)
    }

    override val usuarios: StateFlow<List<Usuario>> = dataSource.usuarios
    override val ciudades: StateFlow<List<Ciudad>> = dataSource.ciudades
    override val canchas: StateFlow<List<Cancha>> = dataSource.canchas
    override val jugadores: StateFlow<List<Jugador>> = dataSource.jugadores
    override val horarios: StateFlow<List<Horario>> = dataSource.horarios
    override val asignaciones: StateFlow<List<Asignacion>> = dataSource.asignaciones
    override val historialSesiones: StateFlow<List<HistorialSesion>> = dataSource.historialSesiones
    override val pagos: StateFlow<List<Pago>> = dataSource.pagos
    override val configs: StateFlow<Map<String, ConfigUsuario>> = dataSource.configs
    override val usuarioActual: StateFlow<Usuario?> = dataSource.usuarioActual
    override val bannerMensaje: StateFlow<String?> = dataSource.bannerMensaje

    private suspend inline fun <T> executeSafe(crossinline block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (e: DataSourceException) {
            Result.failure(Exception(e.message ?: "Error al conectar con el servidor"))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Ocurrió un error inesperado"))
        }
    }

    private fun resolveJugadorIdForHorario(horario: Horario): String? {
        return horario.jugadorId
            ?: asignaciones.value.firstOrNull { it.horarioId == horario.id }?.jugadorId
    }

    private fun horariosActivosDeJugador(jugadorId: String): List<Horario> {
        val idsAsignados = asignaciones.value
            .filter { it.jugadorId == jugadorId }
            .map { it.horarioId }
            .toSet()
        return horarios.value.filter { h ->
            h.estado == EstadoHorario.ACTIVA && (h.jugadorId == jugadorId || h.id in idsAsignados)
        }
    }

    private fun seSolapan(inicioA: LocalTime, finA: LocalTime, inicioB: LocalTime, finB: LocalTime): Boolean {
        return !(finA <= inicioB || inicioA >= finB)
    }

    private suspend fun sincronizarRecordatoriosActuales() {
        val user = usuarioActual.value ?: return
        if (user.rol != Rol.COACH) {
            runCatching { sessionReminderScheduler.cancelarTodas() }
            return
        }
        val config = configs.value[user.id] ?: ConfigUsuario(user.id)
        runCatching {
            sessionReminderScheduler.sincronizar(
                coachId = user.id,
                minutosAnticipacion = config.minutosAnticipacionSesion,
                horarios = horarios.value,
                asignaciones = asignaciones.value,
                jugadores = jugadores.value
            )
        }
    }

    private suspend fun <T> sincronizarDespuesDeCambio(result: Result<T>): Result<T> {
        // A write touching a schedule can partially complete before the backend returns an error.
        sincronizarRecordatoriosActuales()
        return result
    }

    // --- AUTENTICACIÓN (RF-01, RF-02, RN-21, RN-22, RN-23) ---
    override suspend fun iniciarSesion(
        correo: String,
        contrasena: String,
        recordarSesion: Boolean
    ): Result<Usuario> = withContext(Dispatchers.IO) {
        val correoTrim = correo.trim()
        if (correoTrim.isBlank() || contrasena.isBlank()) {
            return@withContext Result.failure(Exception("Ingrese correo y contraseña"))
        }
        if (!esCorreoValido(correoTrim)) {
            return@withContext Result.failure(Exception("El correo electrónico no tiene un formato válido"))
        }
        val result = executeSafe {
            dataSource.autenticar(correoTrim, contrasena, recordarSesion)
        }
        if (result.isSuccess) sincronizarRecordatoriosActuales()
        result
    }

    override suspend fun registrarCoach(
        nombre: String,
        correo: String,
        contrasena: String,
        confirmarContrasena: String
    ): Result<Usuario> = withContext(Dispatchers.IO) {
        val nombreTrim = nombre.trim()
        val correoTrim = correo.trim().lowercase()
        if (nombreTrim.isBlank() || correoTrim.isBlank() || contrasena.isBlank()) {
            return@withContext Result.failure(Exception("Todos los campos son obligatorios"))
        }
        if (!esCorreoValido(correoTrim)) {
            return@withContext Result.failure(Exception("El correo electrónico no tiene un formato válido"))
        }
        if (usuarios.value.any { it.correo.trim().equals(correoTrim, ignoreCase = true) }) {
            return@withContext Result.failure(Exception("El correo ya está registrado en el sistema"))
        }
        if (contrasena.length < 6) {
            return@withContext Result.failure(Exception("La contraseña debe tener al menos 6 caracteres"))
        }
        if (contrasena != confirmarContrasena) {
            return@withContext Result.failure(Exception("Las contraseñas no coinciden"))
        }

        val result = executeSafe {
            dataSource.registrarCoach(nombreTrim, correoTrim, contrasena)
        }
        if (result.isSuccess) sincronizarRecordatoriosActuales()
        result
    }

    override suspend fun restaurarSesion(): Result<Usuario?> = withContext(Dispatchers.IO) {
        val result = executeSafe {
            dataSource.restaurarSesion()
        }
        if (result.getOrNull() != null) sincronizarRecordatoriosActuales()
        result
    }

    override suspend fun refrescarDatos(): Result<Unit> = withContext(Dispatchers.IO) {
        val result = executeSafe {
            dataSource.refrescarDatos()
        }
        if (result.isSuccess) sincronizarRecordatoriosActuales()
        result
    }

    override suspend fun cerrarSesion() = withContext(Dispatchers.IO) {
        runCatching { sessionReminderScheduler.cancelarTodas() }
        dataSource.cerrarSesion()
    }

    override suspend fun setUsuarioActual(usuario: Usuario) = withContext(Dispatchers.IO) {
        dataSource.setUsuarioActual(usuario)
        sincronizarRecordatoriosActuales()
    }

    // --- CONFIGURACIÓN (RF-03, RN-08) ---
    override suspend fun obtenerConfigActual(): ConfigUsuario = withContext(Dispatchers.IO) {
        val user = usuarioActual.value ?: return@withContext ConfigUsuario("default")
        configs.value[user.id] ?: ConfigUsuario(user.id)
    }

    override suspend fun actualizarConfig(
        tema: TemaApp,
        recordarSesion: Boolean,
        diasAnticipacion: Int,
        minutosAnticipacionSesion: Int
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val user = usuarioActual.value ?: return@withContext Result.failure(Exception("No hay sesión activa"))
        val clampedDias = diasAnticipacion.coerceIn(1, 7)
        val nuevaConfig = ConfigUsuario(
            usuarioId = user.id,
            tema = tema,
            recordarSesion = recordarSesion,
            diasAnticipacion = clampedDias,
            minutosAnticipacionSesion = minutosAnticipacionSesion.coerceIn(15, 1440)
        )
        sincronizarDespuesDeCambio(executeSafe {
            dataSource.updateConfig(nuevaConfig)
        })
    }

    override suspend fun sincronizarRecordatoriosSesion(): Result<Unit> = withContext(Dispatchers.IO) {
        if (usuarioActual.value == null) return@withContext Result.failure(Exception("No hay sesión activa"))
        runCatching { sincronizarRecordatoriosActuales() }
            .fold({ Result.success(Unit) }, { Result.failure(it) })
    }

    override suspend fun setBannerMensaje(mensaje: String?) = withContext(Dispatchers.IO) {
        dataSource.setBannerMensaje(mensaje)
    }

    // --- CÁLCULO DE PAGOS Y RECORDATORIOS (America/Guayaquil) ---
    override suspend fun calcularEstadoPago(jugadorId: String): PagoCalculado? = withContext(Dispatchers.IO) {
        val jugador = jugadores.value.firstOrNull { it.id == jugadorId } ?: return@withContext null
        val pagosJugador = pagos.value
            .filter { it.jugadorId == jugadorId }
            .sortedBy { it.fecha }

        val fechaAncla = if (pagosJugador.isNotEmpty()) {
            pagosJugador.first().fecha
        } else {
            jugador.fechaInicio
        }

        val nroPagos = pagosJugador.size
        val proximaFecha = fechaAncla.plusMonths(nroPagos.toLong())

        val hoy = LocalDate.now(ZONA_GUAYAQUIL)
        val diasRestantes = ChronoUnit.DAYS.between(hoy, proximaFecha)

        val config = configs.value[jugador.coachId] ?: obtenerConfigActual()
        val diasAnticipacion = config.diasAnticipacion

        val estado = when {
            diasRestantes < 0 -> EstadoPago.VENCIDO
            diasRestantes <= diasAnticipacion -> EstadoPago.PROXIMO
            else -> EstadoPago.AL_DIA
        }

        PagoCalculado(
            jugador = jugador,
            fechaAncla = fechaAncla,
            proximaFecha = proximaFecha,
            diasRestantes = diasRestantes,
            estado = estado,
            valorMensual = jugador.valorMensual
        )
    }

    override suspend fun obtenerRecordatoriosParaCoach(coachId: String): List<RecordatorioItem> =
        withContext(Dispatchers.IO) {
            val jugadoresCoach = jugadores.value.filter { it.coachId == coachId && it.estado == EstadoJugador.ACTIVO }
            val config = configs.value[coachId] ?: ConfigUsuario(coachId)
            val diasAnticipacion = config.diasAnticipacion

            val items = mutableListOf<RecordatorioItem>()

            for (jugador in jugadoresCoach) {
                val calc = calcularEstadoPago(jugador.id) ?: continue
                val dias = calc.diasRestantes
                val valorFormateado = String.format("%.2f", jugador.valorMensual)

                if (dias < 0) {
                    items.add(
                        RecordatorioItem(
                            id = "rec_venc_${jugador.id}",
                            jugadorId = jugador.id,
                            jugadorNombre = jugador.nombre,
                            fechaVencimiento = calc.proximaFecha,
                            mensaje = "Pago vencido hace ${-dias} día(s) (${calc.proximaFecha}) • Cuota: $$valorFormateado",
                            esMismoDia = false,
                            esVencido = true,
                            valorMensual = jugador.valorMensual
                        )
                    )
                } else if (dias == 0L) {
                    items.add(
                        RecordatorioItem(
                            id = "rec_hoy_${jugador.id}",
                            jugadorId = jugador.id,
                            jugadorNombre = jugador.nombre,
                            fechaVencimiento = calc.proximaFecha,
                            mensaje = "Periodo finaliza hoy (${calc.proximaFecha}) • Cuota: $$valorFormateado",
                            esMismoDia = true,
                            esVencido = false,
                            valorMensual = jugador.valorMensual
                        )
                    )
                } else if (dias in 1..diasAnticipacion.toLong()) {
                    items.add(
                        RecordatorioItem(
                            id = "rec_prox_${jugador.id}",
                            jugadorId = jugador.id,
                            jugadorNombre = jugador.nombre,
                            fechaVencimiento = calc.proximaFecha,
                            mensaje = "Siguiente periodo en $dias día(s) (${calc.proximaFecha}) • Cuota: $$valorFormateado",
                            esMismoDia = false,
                            esVencido = false,
                            valorMensual = jugador.valorMensual
                        )
                    )
                }
            }

            items.sortedWith(compareBy({ !it.esVencido }, { it.fechaVencimiento }))
        }

    override suspend fun obtenerClasesDeHoyParaCoach(coachId: String): List<ClaseHoyItem> =
        withContext(Dispatchers.IO) {
            val hoy = LocalDate.now(ZONA_GUAYAQUIL)
            val diaHoy = DiaSemana.fromIso(hoy.dayOfWeek.value)

            val horariosHoy = horarios.value.filter {
                it.coachId == coachId && it.diaSemana == diaHoy && it.estado == EstadoHorario.ACTIVA
            }
            val canchasMap = canchas.value.associateBy { it.id }
            val ciudadesMap = ciudades.value.associateBy { it.id }
            val jugadoresMap = jugadores.value.associateBy { it.id }

            val clases = mutableListOf<ClaseHoyItem>()
            val vistos = mutableSetOf<Pair<String, String>>()

            for (horario in horariosHoy) {
                val cancha = canchasMap[horario.canchaId]
                val ciudad = cancha?.let { ciudadesMap[it.ciudadId] }
                val jugadorIds = buildSet {
                    horario.jugadorId?.let { add(it) }
                    asignaciones.value.filter { it.horarioId == horario.id }.forEach { add(it.jugadorId) }
                }

                for (jId in jugadorIds) {
                    val key = horario.id to jId
                    if (!vistos.add(key)) continue
                    val jugador = jugadoresMap[jId]
                    if (jugador != null && jugador.estado == EstadoJugador.ACTIVO) {
                        clases.add(
                            ClaseHoyItem(
                                horarioId = horario.id,
                                jugadorId = jugador.id,
                                jugadorNombre = jugador.nombre,
                                horaInicio = horario.horaInicio,
                                horaFin = horario.horaFin,
                                canchaNombre = cancha?.nombre ?: "Cancha por definir",
                                ciudadNombre = ciudad?.nombre ?: "",
                                canchaReferencia = cancha?.referencia,
                                notas = horario.notas
                            )
                        )
                    }
                }
            }

            clases.sortedBy { it.horaInicio }
        }

    override suspend fun obtenerProximasSesionesParaCoach(coachId: String?): List<SesionProgramadaItem> =
        withContext(Dispatchers.IO) {
            val hoy = LocalDate.now(ZONA_GUAYAQUIL)
            val canchasMap = canchas.value.associateBy { it.id }
            val ciudadesMap = ciudades.value.associateBy { it.id }
            val jugadoresMap = jugadores.value.associateBy { it.id }
            val coachesMap = usuarios.value.associateBy { it.id }

            val sesiones = mutableListOf<SesionProgramadaItem>()
            val vistos = mutableSetOf<Pair<String, String>>()

            val horariosFiltrados = horarios.value.filter { h ->
                h.estado == EstadoHorario.ACTIVA && (coachId == null || h.coachId == coachId)
            }

            for (horario in horariosFiltrados) {
                val cancha = canchasMap[horario.canchaId]
                val ciudad = cancha?.let { ciudadesMap[it.ciudadId] }
                val coach = coachesMap[horario.coachId]
                val jugadorIds = buildSet {
                    horario.jugadorId?.let { add(it) }
                    asignaciones.value.filter { it.horarioId == horario.id }.forEach { add(it.jugadorId) }
                }
                val proximaFecha = horario.diaSemana.proximaFechaDesde(hoy)

                for (jId in jugadorIds) {
                    if (!vistos.add(horario.id to jId)) continue
                    val jugador = jugadoresMap[jId] ?: continue
                    if (jugador.estado != EstadoJugador.ACTIVO) continue
                    sesiones.add(
                        SesionProgramadaItem(
                            horario = horario,
                            jugador = jugador,
                            coachNombre = coach?.nombre ?: "Coach",
                            canchaNombre = cancha?.nombre ?: "Cancha por definir",
                            canchaReferencia = cancha?.referencia,
                            ciudadNombre = ciudad?.nombre ?: "",
                            proximaFecha = proximaFecha
                        )
                    )
                }
            }

            sesiones.sortedWith(compareBy({ it.proximaFecha }, { it.horario.horaInicio }))
        }

    override suspend fun obtenerCanchasPorCiudad(): List<CanchasPorCiudadResumen> =
        withContext(Dispatchers.IO) {
            val conteoPorCiudad = canchas.value.groupingBy { it.ciudadId }.eachCount()
            ciudades.value
                .sortedBy { it.nombre.lowercase() }
                .map { ciudad ->
                    CanchasPorCiudadResumen(
                        ciudadId = ciudad.id,
                        ciudadNombre = ciudad.nombre,
                        cantidadCanchas = conteoPorCiudad[ciudad.id] ?: 0
                    )
                }
        }

    // --- GESTIÓN DE PAGOS (RF-11, RF-12, RF-13, RN-01, RN-10, RN-13) ---
    override suspend fun registrarPago(
        jugadorId: String,
        fecha: LocalDate,
        monto: Double,
        observacion: String?
    ): Result<Pago> = withContext(Dispatchers.IO) {
        if (!monto.isFinite() || monto <= 0) {
            return@withContext Result.failure(Exception("El monto debe ser mayor a 0"))
        }

        val jugador = jugadores.value.firstOrNull { it.id == jugadorId }
            ?: return@withContext Result.failure(Exception("Jugador no encontrado"))

        val nuevoPago = Pago(
            id = "pago_${UUID.randomUUID()}",
            jugadorId = jugadorId,
            fecha = fecha,
            monto = monto,
            observacion = observacion?.trim()?.takeIf { it.isNotBlank() }
        )

        executeSafe {
            dataSource.addPago(nuevoPago)
            dataSource.setBannerMensaje("Pago registrado exitosamente para ${jugador.nombre}")
            nuevoPago
        }
    }

    override suspend fun actualizarPago(
        pagoId: String,
        fecha: LocalDate,
        monto: Double,
        observacion: String?
    ): Result<Pago> = withContext(Dispatchers.IO) {
        if (!monto.isFinite() || monto <= 0) {
            return@withContext Result.failure(Exception("El monto debe ser mayor a 0"))
        }
        val pagoActual = pagos.value.firstOrNull { it.id == pagoId }
            ?: return@withContext Result.failure(Exception("Pago no encontrado"))

        val pagoActualizado = pagoActual.copy(
            fecha = fecha,
            monto = monto,
            observacion = observacion?.trim()?.takeIf { it.isNotBlank() }
        )
        executeSafe {
            dataSource.updatePago(pagoActualizado)
            pagoActualizado
        }
    }

    override suspend fun eliminarPago(pagoId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val existe = pagos.value.any { it.id == pagoId }
        if (!existe) {
            return@withContext Result.failure(Exception("Pago no encontrado"))
        }
        executeSafe {
            dataSource.removePago(pagoId)
        }
    }

    override suspend fun obtenerPagosPorJugador(jugadorId: String): List<Pago> =
        withContext(Dispatchers.IO) {
            pagos.value.filter { it.jugadorId == jugadorId }.sortedByDescending { it.fecha }
        }

    override suspend fun enviarRecordatorioPagoJugador(jugadorId: String): Result<String> =
        withContext(Dispatchers.IO) {
            val jugador = jugadores.value.firstOrNull { it.id == jugadorId }
                ?: return@withContext Result.failure(Exception("Jugador no encontrado"))

            val currentUser = usuarioActual.value
                ?: return@withContext Result.failure(
                    Exception("Debes iniciar sesión para enviar recordatorios de pago")
                )
            val autorizado = currentUser.rol == Rol.ADMIN ||
                (currentUser.rol == Rol.COACH && currentUser.esCoachPrincipal) ||
                (currentUser.rol == Rol.COACH && jugador.coachId == currentUser.id)
            if (!autorizado || currentUser.estado != EstadoUsuario.ACTIVO) {
                return@withContext Result.failure(
                    Exception("No tienes permisos para enviar recordatorios de pago a este jugador")
                )
            }

            if (jugador.estado != EstadoJugador.ACTIVO) {
                return@withContext Result.failure(
                    Exception("No se puede enviar un recordatorio porque el jugador está inactivo")
                )
            }

            val correoTrim = jugador.correo.trim()
            if (!esCorreoValido(correoTrim)) {
                return@withContext Result.failure(
                    Exception("El jugador no tiene un correo electrónico válido registrado")
                )
            }

            if (!jugador.valorMensual.isFinite() || jugador.valorMensual <= 0) {
                return@withContext Result.failure(
                    Exception("El jugador no tiene una cuota mensual válida configurada")
                )
            }

            val calculoPago = calcularEstadoPago(jugador.id)
                ?: return@withContext Result.failure(
                    Exception("No se encontró información de pago para este jugador")
                )

            if (calculoPago.estado == EstadoPago.AL_DIA) {
                return@withContext Result.failure(
                    Exception(
                        "El jugador está al día en sus pagos (próximo vencimiento: ${calculoPago.proximaFecha}). No tiene un pago pendiente para recordar."
                    )
                )
            }

            executeSafe {
                dataSource.enviarRecordatorioPagoJugador(jugador.id)
            }
        }

    // --- GESTIÓN DE JUGADORES ---
    override suspend fun guardarJugador(
        id: String?,
        nombre: String,
        telefono: String,
        correo: String,
        fechaInicio: LocalDate,
        valorMensual: Double,
        coachId: String,
        horariosIds: List<String>,
        actualizarAsignaciones: Boolean
    ): Result<Jugador> = withContext(Dispatchers.IO) {
        val nombreTrim = nombre.trim()
        val telefonoTrim = telefono.trim()
        val correoNorm = correo.trim().lowercase()

        if (nombreTrim.isBlank()) return@withContext Result.failure(Exception("El nombre es obligatorio"))
        val digitosTelefono = telefonoTrim.count { it.isDigit() }
        val formatoTelefonoValido = telefonoTrim.all { it.isDigit() || it in " +-()" }
        if (telefonoTrim.isBlank() || digitosTelefono < 7 || !formatoTelefonoValido) {
            return@withContext Result.failure(Exception("El teléfono es obligatorio y debe contener al menos 7 dígitos válidos"))
        }
        if (!esCorreoValido(correoNorm)) {
            return@withContext Result.failure(Exception("El correo electrónico es obligatorio y debe tener un formato válido"))
        }
        if (!valorMensual.isFinite() || valorMensual <= 0) {
            return@withContext Result.failure(Exception("El valor mensual individual debe ser mayor a 0"))
        }
        if (coachId.isBlank()) {
            return@withContext Result.failure(Exception("Debe seleccionar un coach responsable"))
        }

        val existente = if (id != null) {
            jugadores.value.firstOrNull { it.id == id }
                ?: return@withContext Result.failure(Exception("Jugador no encontrado"))
        } else {
            null
        }

        // Si se está cambiando el coach de un jugador existente, ejecutar flujo seguro de reasignación
        if (existente != null && existente.coachId != coachId) {
            val reasigResult = reasignarCoachAJugador(existente.id, coachId)
            if (reasigResult.isFailure) {
                return@withContext Result.failure(
                    reasigResult.exceptionOrNull() ?: Exception("No se pudo reasignar el coach del jugador")
                )
            }
        }

        val jugadorId = id ?: "jug_${UUID.randomUUID()}"
        val jugador = if (existente != null) {
            existente.copy(
                nombre = nombreTrim,
                telefono = telefonoTrim,
                correo = correoNorm,
                fechaInicio = fechaInicio,
                valorMensual = valorMensual,
                coachId = coachId
            )
        } else {
            Jugador(
                id = jugadorId,
                nombre = nombreTrim,
                telefono = telefonoTrim,
                correo = correoNorm,
                fechaInicio = fechaInicio,
                valorMensual = valorMensual,
                coachId = coachId,
                estado = EstadoJugador.ACTIVO
            )
        }

        sincronizarDespuesDeCambio(executeSafe {
            if (id != null) {
                dataSource.updateJugador(jugador)
            } else {
                dataSource.addJugador(jugador)
            }

            if (actualizarAsignaciones || horariosIds.isNotEmpty()) {
                val nuevasAsignaciones = horariosIds.distinct().map { horarioId ->
                    Asignacion(
                        id = "asig_${UUID.randomUUID()}",
                        jugadorId = jugadorId,
                        horarioId = horarioId
                    )
                }
                dataSource.replaceAsignacionesForJugador(jugadorId, nuevasAsignaciones)
            }
            jugador
        })
    }

    override suspend fun eliminarJugador(jugadorId: String): Result<String> = withContext(Dispatchers.IO) {
        val jugador = jugadores.value.firstOrNull { it.id == jugadorId }
            ?: return@withContext Result.failure(Exception("Jugador no encontrado"))

        val tienePagos = pagos.value.any { it.jugadorId == jugadorId }
        val sesionesActivas = horariosActivosDeJugador(jugadorId)
        sincronizarDespuesDeCambio(executeSafe {
            for (s in sesionesActivas) {
                val otrosJugadores = asignaciones.value.any { it.horarioId == s.id && it.jugadorId != jugadorId }
                dataSource.addHistorialSesion(
                    HistorialSesion(
                        id = "hist_${UUID.randomUUID()}",
                        horarioId = s.id,
                        jugadorId = jugadorId,
                        coachId = s.coachId,
                        canchaId = s.canchaId,
                        diaSemana = s.diaSemana,
                        horaInicio = s.horaInicio,
                        horaFin = s.horaFin,
                        motivo = MotivoHistorialSesion.CANCELADA,
                        detalle = if (tienePagos) "Jugador desactivado" else "Jugador eliminado"
                    )
                )
                if (!otrosJugadores && (s.jugadorId == jugadorId || s.jugadorId == null)) {
                    dataSource.removeAsignacionesPorHorario(s.id)
                    dataSource.removeHorario(s.id)
                }
            }
            dataSource.removeAsignacionesPorJugador(jugadorId)
            if (tienePagos) {
                dataSource.updateJugador(jugador.copy(estado = EstadoJugador.INACTIVO))
                "El jugador tiene pagos registrados, por lo que fue marcado como INACTIVO para preservar su historial."
            } else {
                dataSource.removeJugador(jugadorId)
                "Jugador eliminado definitivamente."
            }
        })
    }

    // --- PROGRAMACIÓN DE SESIONES POR JUGADOR (No disponibilidad libre de coach) ---
    override suspend fun guardarSesionesJugador(
        jugadorId: String,
        canchaId: String,
        diasSemana: List<DiaSemana>,
        horaInicio: LocalTime,
        horaFin: LocalTime,
        notas: String?
    ): Result<List<Horario>> = withContext(Dispatchers.IO) {
        val jugador = jugadores.value.firstOrNull { it.id == jugadorId }
            ?: return@withContext Result.failure(Exception("Debe seleccionar un jugador asignado"))
        if (jugador.estado != EstadoJugador.ACTIVO) {
            return@withContext Result.failure(Exception("No se pueden programar sesiones para un jugador inactivo"))
        }

        val currentUser = usuarioActual.value
        if (currentUser != null && currentUser.rol == Rol.COACH && !currentUser.esCoachPrincipal) {
            if (jugador.coachId != currentUser.id) {
                return@withContext Result.failure(
                    Exception("Solo puedes programar sesiones para los jugadores asignados a ti")
                )
            }
        }

        val diasUnicos = diasSemana.distinct()
        if (diasUnicos.isEmpty()) {
            return@withContext Result.failure(Exception("Selecciona al menos un día para las sesiones"))
        }
        if (canchaId.isBlank()) {
            return@withContext Result.failure(Exception("Debe seleccionar una cancha o sector"))
        }
        if (!horaFin.isAfter(horaInicio)) {
            return@withContext Result.failure(Exception("La hora de fin debe ser posterior a la hora de inicio"))
        }

        val coachId = jugador.coachId
        val coach = usuarios.value.firstOrNull { it.id == coachId && it.rol == Rol.COACH }
        if (coach != null && coach.estado != EstadoUsuario.ACTIVO) {
            return@withContext Result.failure(Exception("El coach asignado a este jugador está desactivado"))
        }

        // Validar conflictos de horario para cada día antes de guardar cualquier registro
        val sesionesJugadorActuales = horariosActivosDeJugador(jugadorId)
        for (dia in diasUnicos) {
            val duplicadaJugador = sesionesJugadorActuales.any { h ->
                h.diaSemana == dia && seSolapan(horaInicio, horaFin, h.horaInicio, h.horaFin)
            }
            if (duplicadaJugador) {
                return@withContext Result.failure(
                    Exception("${jugador.nombre} ya tiene una sesión programada el ${dia.nombreCompleto} en ese horario")
                )
            }

            val conflictoCoach = horarios.value.any { h ->
                h.estado == EstadoHorario.ACTIVA &&
                    h.coachId == coachId &&
                    h.diaSemana == dia &&
                    seSolapan(horaInicio, horaFin, h.horaInicio, h.horaFin)
            }
            if (conflictoCoach) {
                return@withContext Result.failure(
                    Exception("El coach ya tiene una sesión programada el ${dia.nombreCompleto} en ese rango horario")
                )
            }
        }

        val notasLimpias = notas?.trim()?.takeIf { it.isNotBlank() }

        sincronizarDespuesDeCambio(executeSafe {
            val creados = mutableListOf<Horario>()
            for (dia in diasUnicos) {
                val horario = Horario(
                    id = "hor_${UUID.randomUUID()}",
                    coachId = coachId,
                    canchaId = canchaId,
                    diaSemana = dia,
                    horaInicio = horaInicio,
                    horaFin = horaFin,
                    jugadorId = jugadorId,
                    estado = EstadoHorario.ACTIVA,
                    notas = notasLimpias
                )
                dataSource.addHorario(horario)
                dataSource.addAsignacion(
                    Asignacion(
                        id = "asig_${UUID.randomUUID()}",
                        jugadorId = jugadorId,
                        horarioId = horario.id
                    )
                )
                creados.add(horario)
            }
            creados
        })
    }

    override suspend fun guardarHorario(
        id: String?,
        coachId: String,
        canchaId: String,
        diaSemana: DiaSemana,
        horaInicio: LocalTime,
        horaFin: LocalTime,
        jugadorId: String?,
        notas: String?
    ): Result<Horario> = withContext(Dispatchers.IO) {
        val existente = if (id != null) {
            horarios.value.firstOrNull { it.id == id }
                ?: return@withContext Result.failure(Exception("Sesión no encontrada"))
        } else {
            null
        }

        val jugadorEfectivoId = jugadorId ?: existente?.let { resolveJugadorIdForHorario(it) }
        val jugadorEfectivo = jugadorEfectivoId?.let { jId -> jugadores.value.firstOrNull { it.id == jId } }
        val coachEfectivoId = jugadorEfectivo?.coachId ?: coachId

        if (coachEfectivoId.isBlank()) {
            return@withContext Result.failure(Exception("Debe seleccionar un coach"))
        }
        if (canchaId.isBlank()) {
            return@withContext Result.failure(Exception("Debe seleccionar una cancha"))
        }
        if (!horaFin.isAfter(horaInicio)) {
            return@withContext Result.failure(Exception("La hora de fin debe ser posterior a la hora de inicio"))
        }

        val currentUser = usuarioActual.value
        if (currentUser != null && currentUser.rol == Rol.COACH && !currentUser.esCoachPrincipal) {
            if (coachEfectivoId != currentUser.id) {
                return@withContext Result.failure(
                    Exception("Solo puedes gestionar sesiones de tus propios jugadores")
                )
            }
        }

        val horariosMismoDia = horarios.value.filter {
            it.estado == EstadoHorario.ACTIVA &&
                it.coachId == coachEfectivoId &&
                it.diaSemana == diaSemana &&
                it.id != id
        }
        val haySolapamiento = horariosMismoDia.any { h ->
            seSolapan(horaInicio, horaFin, h.horaInicio, h.horaFin)
        }
        if (haySolapamiento) {
            return@withContext Result.failure(
                Exception("El coach ya tiene una clase programada en ese rango de horas este día")
            )
        }

        if (jugadorEfectivoId != null) {
            val conflictoJugador = horariosActivosDeJugador(jugadorEfectivoId)
                .filter { it.id != id && it.diaSemana == diaSemana }
                .any { h -> seSolapan(horaInicio, horaFin, h.horaInicio, h.horaFin) }
            if (conflictoJugador) {
                return@withContext Result.failure(
                    Exception("El jugador ya tiene otra sesión programada en ese día y horario")
                )
            }
        }

        val notasLimpias = notas?.trim()?.takeIf { it.isNotBlank() }

        val horario = if (existente != null) {
            existente.copy(
                coachId = coachEfectivoId,
                canchaId = canchaId,
                diaSemana = diaSemana,
                horaInicio = horaInicio,
                horaFin = horaFin,
                jugadorId = jugadorEfectivoId,
                estado = EstadoHorario.ACTIVA,
                notas = notasLimpias
            )
        } else {
            Horario(
                id = "hor_${UUID.randomUUID()}",
                coachId = coachEfectivoId,
                canchaId = canchaId,
                diaSemana = diaSemana,
                horaInicio = horaInicio,
                horaFin = horaFin,
                jugadorId = jugadorEfectivoId,
                estado = EstadoHorario.ACTIVA,
                notas = notasLimpias
            )
        }

        sincronizarDespuesDeCambio(executeSafe {
            if (existente != null) {
                val cambioSignificativo = existente.diaSemana != diaSemana ||
                    existente.horaInicio != horaInicio ||
                    existente.horaFin != horaFin ||
                    existente.canchaId != canchaId ||
                    existente.coachId != coachEfectivoId
                if (cambioSignificativo && jugadorEfectivoId != null) {
                    dataSource.addHistorialSesion(
                        HistorialSesion(
                            id = "hist_${UUID.randomUUID()}",
                            horarioId = existente.id,
                            jugadorId = jugadorEfectivoId,
                            coachId = existente.coachId,
                            canchaId = existente.canchaId,
                            diaSemana = existente.diaSemana,
                            horaInicio = existente.horaInicio,
                            horaFin = existente.horaFin,
                            motivo = MotivoHistorialSesion.MODIFICADA,
                            detalle = "Reprogramada a ${diaSemana.nombreCompleto} $horaInicio-$horaFin"
                        )
                    )
                }
                dataSource.updateHorario(horario)
                if (jugadorEfectivoId != null) {
                    val yaAsignado = asignaciones.value.any {
                        it.jugadorId == jugadorEfectivoId && it.horarioId == horario.id
                    }
                    if (!yaAsignado) {
                        dataSource.removeAsignacionesPorHorario(horario.id)
                        dataSource.addAsignacion(
                            Asignacion(
                                id = "asig_${UUID.randomUUID()}",
                                jugadorId = jugadorEfectivoId,
                                horarioId = horario.id
                            )
                        )
                    }
                }
            } else {
                dataSource.addHorario(horario)
                if (jugadorEfectivoId != null) {
                    dataSource.addAsignacion(
                        Asignacion(
                            id = "asig_${UUID.randomUUID()}",
                            jugadorId = jugadorEfectivoId,
                            horarioId = horario.id
                        )
                    )
                }
            }
            horario
        })
    }

    override suspend fun eliminarHorario(horarioId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val horario = horarios.value.firstOrNull { it.id == horarioId }
            ?: return@withContext Result.failure(Exception("Sesión no encontrada"))

        val jugadorId = resolveJugadorIdForHorario(horario)
        sincronizarDespuesDeCambio(executeSafe {
            if (jugadorId != null) {
                dataSource.addHistorialSesion(
                    HistorialSesion(
                        id = "hist_${UUID.randomUUID()}",
                        horarioId = horario.id,
                        jugadorId = jugadorId,
                        coachId = horario.coachId,
                        canchaId = horario.canchaId,
                        diaSemana = horario.diaSemana,
                        horaInicio = horario.horaInicio,
                        horaFin = horario.horaFin,
                        motivo = MotivoHistorialSesion.CANCELADA,
                        detalle = "Sesión cancelada desde agenda"
                    )
                )
            }
            dataSource.removeAsignacionesPorHorario(horarioId)
            dataSource.removeHorario(horarioId)
        })
    }

    // --- ADMIN: CIUDADES Y CANCHAS (A-03, A-04, RN-19) ---
    override suspend fun guardarCiudad(id: String?, nombre: String): Result<Ciudad> = withContext(Dispatchers.IO) {
        val nombreTrim = nombre.trim()
        if (nombreTrim.isBlank()) return@withContext Result.failure(Exception("El nombre de la ciudad es obligatorio"))
        val duplicada = ciudades.value.any { it.id != id && it.nombre.trim().equals(nombreTrim, ignoreCase = true) }
        if (duplicada) {
            return@withContext Result.failure(Exception("Ya existe una ciudad con ese nombre"))
        }

        val ciudad = if (id != null) {
            val existente = ciudades.value.firstOrNull { it.id == id }
                ?: return@withContext Result.failure(Exception("Ciudad no encontrada"))
            existente.copy(nombre = nombreTrim)
        } else {
            Ciudad(id = "ciu_${UUID.randomUUID()}", nombre = nombreTrim)
        }

        executeSafe {
            if (id != null) {
                dataSource.updateCiudad(ciudad)
            } else {
                dataSource.addCiudad(ciudad)
            }
            ciudad
        }
    }

    override suspend fun eliminarCiudad(ciudadId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (ciudades.value.none { it.id == ciudadId }) {
            return@withContext Result.failure(Exception("Ciudad no encontrada"))
        }
        val tieneCanchas = canchas.value.any { it.ciudadId == ciudadId }
        if (tieneCanchas) {
            return@withContext Result.failure(Exception("No se puede eliminar la ciudad porque tiene canchas asociadas"))
        }
        executeSafe {
            dataSource.removeCiudad(ciudadId)
        }
    }

    override suspend fun guardarCancha(
        id: String?,
        nombre: String,
        referencia: String?,
        ciudadId: String
    ): Result<Cancha> = withContext(Dispatchers.IO) {
        val nombreTrim = nombre.trim()
        if (nombreTrim.isBlank()) return@withContext Result.failure(Exception("El nombre de la cancha es obligatorio"))
        if (ciudadId.isBlank()) return@withContext Result.failure(Exception("Debe seleccionar una ciudad"))

        val cancha = if (id != null) {
            val existente = canchas.value.firstOrNull { it.id == id }
                ?: return@withContext Result.failure(Exception("Cancha no encontrada"))
            existente.copy(nombre = nombreTrim, referencia = referencia?.trim()?.takeIf { it.isNotBlank() }, ciudadId = ciudadId)
        } else {
            Cancha(
                id = "can_${UUID.randomUUID()}",
                nombre = nombreTrim,
                referencia = referencia?.trim()?.takeIf { it.isNotBlank() },
                ciudadId = ciudadId
            )
        }

        executeSafe {
            if (id != null) {
                dataSource.updateCancha(cancha)
            } else {
                dataSource.addCancha(cancha)
            }
            cancha
        }
    }

    override suspend fun eliminarCancha(canchaId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (canchas.value.none { it.id == canchaId }) {
            return@withContext Result.failure(Exception("Cancha no encontrada"))
        }
        val tieneHorarios = horarios.value.any { it.canchaId == canchaId && it.estado == EstadoHorario.ACTIVA }
        if (tieneHorarios) {
            return@withContext Result.failure(Exception("No se puede eliminar la cancha porque tiene sesiones programadas"))
        }
        executeSafe {
            dataSource.removeCancha(canchaId)
        }
    }

    // --- ADMIN: GESTIÓN DE COACHES (COACH / COACH PRINCIPAL) ---
    override suspend fun guardarCoachAdmin(
        id: String?,
        nombre: String,
        correo: String,
        contrasena: String,
        estado: EstadoUsuario,
        esCoachPrincipal: Boolean
    ): Result<Usuario> = withContext(Dispatchers.IO) {
        val nombreTrim = nombre.trim()
        val correoNorm = correo.trim().lowercase()
        if (nombreTrim.isBlank() || correoNorm.isBlank()) {
            return@withContext Result.failure(Exception("El nombre y correo son obligatorios"))
        }
        if (!esCorreoValido(correoNorm)) {
            return@withContext Result.failure(Exception("El correo electrónico no tiene un formato válido"))
        }

        if (id == null) {
            if (usuarios.value.any { it.correo.trim().equals(correoNorm, ignoreCase = true) }) {
                return@withContext Result.failure(Exception("El correo ya está registrado"))
            }
            if (contrasena.length < 6) {
                return@withContext Result.failure(Exception("La contraseña debe tener al menos 6 caracteres"))
            }
            executeSafe {
                dataSource.crearCoachAdmin(
                    nombre = nombreTrim,
                    correo = correoNorm,
                    contrasena = contrasena,
                    estado = estado,
                    esCoachPrincipal = esCoachPrincipal
                )
            }
        } else {
            val existente = usuarios.value.firstOrNull { it.id == id }
                ?: return@withContext Result.failure(Exception("Usuario no encontrado"))
            if (existente.rol != Rol.COACH) {
                return@withContext Result.failure(Exception("Solo se pueden editar cuentas de entrenadores desde este módulo"))
            }
            if (usuarios.value.any { it.id != id && it.correo.trim().equals(correoNorm, ignoreCase = true) }) {
                return@withContext Result.failure(Exception("El correo ya está registrado por otro usuario"))
            }
            if (contrasena.isNotBlank() && contrasena.length < 6) {
                return@withContext Result.failure(Exception("La contraseña debe tener al menos 6 caracteres"))
            }
            val actualizado = existente.copy(
                nombre = nombreTrim,
                correo = correoNorm,
                contrasena = if (contrasena.isNotBlank()) contrasena else existente.contrasena,
                estado = estado,
                rol = Rol.COACH,
                esCoachPrincipal = esCoachPrincipal
            )
            executeSafe {
                dataSource.actualizarCoachAdmin(actualizado, nuevaContrasena = contrasena)
            }
        }
    }

    /**
     * Reasigna un jugador a otro entrenador activo:
     * - Valida permisos (ADMIN o COACH PRINCIPAL).
     * - Valida que el nuevo coach esté activo y pueda atender todas las sesiones futuras sin solapamientos.
     * - Preserva el historial de sesiones del coach anterior en `historial_sesiones`.
     * - Transfiere las sesiones futuras del jugador al nuevo coach (retirándolas de la agenda anterior y mostrándolas en la nueva).
     * - Evita asignaciones duplicadas y nunca elimina historial ni pagos del jugador.
     */
    override suspend fun reasignarCoachAJugador(
        jugadorId: String,
        nuevoCoachId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val currentUser = usuarioActual.value
        if (currentUser != null && currentUser.rol != Rol.ADMIN && !currentUser.esCoachPrincipal) {
            return@withContext Result.failure(
                Exception("Solo el Coach Principal o el Administrador pueden reasignar jugadores")
            )
        }

        val jugador = jugadores.value.firstOrNull { it.id == jugadorId }
            ?: return@withContext Result.failure(Exception("Jugador no encontrado"))
        val nuevoCoach = usuarios.value.firstOrNull { it.id == nuevoCoachId && it.rol == Rol.COACH }
            ?: return@withContext Result.failure(Exception("Coach destino no encontrado"))

        if (nuevoCoach.estado != EstadoUsuario.ACTIVO) {
            return@withContext Result.failure(
                Exception("No se puede reasignar a ${nuevoCoach.nombre} porque su cuenta está desactivada")
            )
        }
        if (jugador.coachId == nuevoCoach.id) {
            return@withContext Result.failure(
                Exception("${jugador.nombre} ya está asignado a ${nuevoCoach.nombre}")
            )
        }

        val coachAnterior = usuarios.value.firstOrNull { it.id == jugador.coachId }
        val sesionesJugador = horariosActivosDeJugador(jugadorId)
        val sesionesJugadorIds = sesionesJugador.map { it.id }.toSet()

        // Verificar disponibilidad del nuevo coach para TODAS las sesiones del jugador
        val horariosNuevoCoach = horarios.value.filter { h ->
            h.estado == EstadoHorario.ACTIVA &&
                h.coachId == nuevoCoach.id &&
                h.id !in sesionesJugadorIds
        }

        for (sesion in sesionesJugador) {
            val conflicto = horariosNuevoCoach.firstOrNull { h ->
                h.diaSemana == sesion.diaSemana &&
                    seSolapan(sesion.horaInicio, sesion.horaFin, h.horaInicio, h.horaFin)
            }
            if (conflicto != null) {
                return@withContext Result.failure(
                    Exception(
                        "${nuevoCoach.nombre} tiene un conflicto de horario el ${sesion.diaSemana.nombreCompleto} " +
                            "de ${sesion.horaInicio} a ${sesion.horaFin}. Reprograma esa sesión o elige otro coach."
                    )
                )
            }
        }

        sincronizarDespuesDeCambio(executeSafe {
            val nuevosHorariosIdsParaJugador = mutableListOf<String>()

            for (sesion in sesionesJugador) {
                // 1. Conservar historial de la sesión con el coach anterior
                dataSource.addHistorialSesion(
                    HistorialSesion(
                        id = "hist_${UUID.randomUUID()}",
                        horarioId = sesion.id,
                        jugadorId = jugador.id,
                        coachId = sesion.coachId,
                        canchaId = sesion.canchaId,
                        diaSemana = sesion.diaSemana,
                        horaInicio = sesion.horaInicio,
                        horaFin = sesion.horaFin,
                        motivo = MotivoHistorialSesion.REASIGNACION_COACH,
                        detalle = "Reasignado de ${coachAnterior?.nombre ?: "Coach anterior"} a ${nuevoCoach.nombre}"
                    )
                )

                // 2. Transferir sesión futura al nuevo coach sin afectar a otros jugadores (caso legado)
                val otrosJugadoresEnSesion = asignaciones.value.any {
                    it.horarioId == sesion.id && it.jugadorId != jugador.id
                }
                if (!otrosJugadoresEnSesion) {
                    val sesionActualizada = sesion.copy(
                        coachId = nuevoCoach.id,
                        jugadorId = jugador.id,
                        estado = EstadoHorario.ACTIVA
                    )
                    dataSource.updateHorario(sesionActualizada)
                    nuevosHorariosIdsParaJugador.add(sesionActualizada.id)
                } else {
                    val nuevaSesion = Horario(
                        id = "hor_${UUID.randomUUID()}",
                        coachId = nuevoCoach.id,
                        canchaId = sesion.canchaId,
                        diaSemana = sesion.diaSemana,
                        horaInicio = sesion.horaInicio,
                        horaFin = sesion.horaFin,
                        jugadorId = jugador.id,
                        estado = EstadoHorario.ACTIVA,
                        notas = sesion.notas
                    )
                    dataSource.addHorario(nuevaSesion)
                    nuevosHorariosIdsParaJugador.add(nuevaSesion.id)
                }
            }

            // 3. Actualizar la relación del jugador con el nuevo coach
            dataSource.updateJugador(jugador.copy(coachId = nuevoCoach.id))

            // 4. Garantizar asignaciones únicas sin duplicados para el jugador
            if (nuevosHorariosIdsParaJugador.isNotEmpty()) {
                val asignacionesUnicas = nuevosHorariosIdsParaJugador.distinct().map { hId ->
                    Asignacion(
                        id = "asig_${UUID.randomUUID()}",
                        jugadorId = jugador.id,
                        horarioId = hId
                    )
                }
                dataSource.replaceAsignacionesForJugador(jugador.id, asignacionesUnicas)
            }
        })
    }

    override suspend fun obtenerResumenAdmin(): AdminResumen = withContext(Dispatchers.IO) {
        val totalCoaches = usuarios.value.count { it.rol == Rol.COACH }
        val coachesActivos = usuarios.value.count { it.rol == Rol.COACH && it.estado == EstadoUsuario.ACTIVO }
        val jugadoresActivos = jugadores.value.count { it.estado == EstadoJugador.ACTIVO }

        val pagosProximos = jugadores.value
            .filter { it.estado == EstadoJugador.ACTIVO }
            .mapNotNull { calcularEstadoPago(it.id) }
            .count { it.estado == EstadoPago.PROXIMO || it.estado == EstadoPago.VENCIDO }

        AdminResumen(
            totalCoaches = totalCoaches,
            coachesActivos = coachesActivos,
            jugadoresActivos = jugadoresActivos,
            pagosProximosGlobales = pagosProximos
        )
    }

    override suspend fun obtenerResumenCoachesGestion(): List<ResumenCoachGestion> =
        withContext(Dispatchers.IO) {
            val coaches = usuarios.value.filter { it.rol == Rol.COACH }
            val canchasMap = canchas.value.associateBy { it.id }
            coaches.map { coach ->
                val jug = jugadores.value.filter { it.coachId == coach.id && it.estado == EstadoJugador.ACTIVO }
                val hor = horarios.value.filter { it.coachId == coach.id && it.estado == EstadoHorario.ACTIVA }
                val canchasList = hor.mapNotNull { canchasMap[it.canchaId] }.distinctBy { it.id }
                ResumenCoachGestion(
                    coach = coach,
                    jugadoresDesignados = jug,
                    horariosDesignados = hor,
                    canchasDesignadas = canchasList
                )
            }
        }
}
