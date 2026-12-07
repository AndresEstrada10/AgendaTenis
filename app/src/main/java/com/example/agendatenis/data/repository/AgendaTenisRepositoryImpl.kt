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

    // --- CÁLCULO DE PAGOS Y RECORDATORIOS (RN-02..RN-12) ---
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

        val hoy = LocalDate.now()
        val diasRestantes = ChronoUnit.DAYS.between(hoy, proximaFecha)

        val config = obtenerConfigActual()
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
                            mensaje = "Pago vencido hace ${-dias} día(s) (venció el ${calc.proximaFecha}) • Cuota: $$valorFormateado",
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
                            mensaje = "El pago vence hoy (${calc.proximaFecha}) • Cuota: $$valorFormateado",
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
                            mensaje = "El pago vence en $dias día(s) (${calc.proximaFecha}) • Cuota: $$valorFormateado",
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
            val hoy = LocalDate.now()
            val diaHoy = DiaSemana.fromIso(hoy.dayOfWeek.value)

            val horariosHoy = horarios.value.filter { it.coachId == coachId && it.diaSemana == diaHoy }
            val canchasMap = canchas.value.associateBy { it.id }
            val ciudadesMap = ciudades.value.associateBy { it.id }
            val jugadoresMap = jugadores.value.associateBy { it.id }

            val clases = mutableListOf<ClaseHoyItem>()
            for (horario in horariosHoy) {
                val asignados = asignaciones.value.filter { it.horarioId == horario.id }
                val cancha = canchasMap[horario.canchaId]
                val ciudad = cancha?.let { ciudadesMap[it.ciudadId] }

                for (asig in asignados) {
                    val jugador = jugadoresMap[asig.jugadorId]
                    if (jugador != null && jugador.estado == EstadoJugador.ACTIVO) {
                        clases.add(
                            ClaseHoyItem(
                                horarioId = horario.id,
                                jugadorId = jugador.id,
                                jugadorNombre = jugador.nombre,
                                horaInicio = horario.horaInicio,
                                horaFin = horario.horaFin,
                                canchaNombre = cancha?.nombre ?: "Cancha desconocida",
                                ciudadNombre = ciudad?.nombre ?: ""
                            )
                        )
                    }
                }
            }

            clases.sortedBy { it.horaInicio }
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

    // --- GESTIÓN DE JUGADORES CON VALOR INDIVIDUAL Y CORREO (RF-06, RF-08, RF-09, RN-14, RN-20) ---
    override suspend fun guardarJugador(
        id: String?,
        nombre: String,
        telefono: String,
        correo: String,
        fechaInicio: LocalDate,
        valorMensual: Double,
        coachId: String,
        horariosIds: List<String>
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

        val jugadorId = id ?: "jug_${UUID.randomUUID()}"
        val jugador = if (id != null) {
            val existente = jugadores.value.firstOrNull { it.id == id }
                ?: return@withContext Result.failure(Exception("Jugador no encontrado"))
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

            val nuevasAsignaciones = horariosIds.distinct().map { horarioId ->
                Asignacion(
                    id = "asig_${UUID.randomUUID()}",
                    jugadorId = jugadorId,
                    horarioId = horarioId
                )
            }
            dataSource.replaceAsignacionesForJugador(jugadorId, nuevasAsignaciones)
            jugador
        })
    }

    override suspend fun eliminarJugador(jugadorId: String): Result<String> = withContext(Dispatchers.IO) {
        val jugador = jugadores.value.firstOrNull { it.id == jugadorId }
            ?: return@withContext Result.failure(Exception("Jugador no encontrado"))

        val tienePagos = pagos.value.any { it.jugadorId == jugadorId }
        sincronizarDespuesDeCambio(executeSafe {
            if (tienePagos) {
                dataSource.updateJugador(jugador.copy(estado = EstadoJugador.INACTIVO))
                dataSource.removeAsignacionesPorJugador(jugadorId)
                "El jugador tiene pagos registrados, por lo que fue marcado como INACTIVO para preservar su historial."
            } else {
                dataSource.removeAsignacionesPorJugador(jugadorId)
                dataSource.removeJugador(jugadorId)
                "Jugador eliminado definitivamente."
            }
        })
    }

    // --- GESTIÓN DE HORARIOS (RF-07, RF-18, RN-16, RN-17) ---
    override suspend fun guardarHorario(
        id: String?,
        coachId: String,
        canchaId: String,
        diaSemana: DiaSemana,
        horaInicio: LocalTime,
        horaFin: LocalTime
    ): Result<Horario> = withContext(Dispatchers.IO) {
        if (coachId.isBlank()) {
            return@withContext Result.failure(Exception("Debe seleccionar un coach"))
        }
        if (canchaId.isBlank()) {
            return@withContext Result.failure(Exception("Debe seleccionar una cancha"))
        }
        if (!horaFin.isAfter(horaInicio)) {
            return@withContext Result.failure(Exception("La hora de fin debe ser posterior a la hora de inicio"))
        }

        val horariosMismoDia = horarios.value.filter {
            it.coachId == coachId && it.diaSemana == diaSemana && it.id != id
        }
        val haySolapamiento = horariosMismoDia.any { h ->
            !(horaFin <= h.horaInicio || horaInicio >= h.horaFin)
        }
        if (haySolapamiento) {
            return@withContext Result.failure(Exception("El coach ya tiene una clase programada en ese rango de horas este día"))
        }

        val horario = if (id != null) {
            val existente = horarios.value.firstOrNull { it.id == id }
                ?: return@withContext Result.failure(Exception("Horario no encontrado"))
            existente.copy(coachId = coachId, canchaId = canchaId, diaSemana = diaSemana, horaInicio = horaInicio, horaFin = horaFin)
        } else {
            Horario(
                id = "hor_${UUID.randomUUID()}",
                coachId = coachId,
                canchaId = canchaId,
                diaSemana = diaSemana,
                horaInicio = horaInicio,
                horaFin = horaFin
            )
        }

        sincronizarDespuesDeCambio(executeSafe {
            if (id != null) {
                dataSource.updateHorario(horario)
            } else {
                dataSource.addHorario(horario)
            }
            horario
        })
    }

    override suspend fun eliminarHorario(horarioId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val existe = horarios.value.any { it.id == horarioId }
        if (!existe) {
            return@withContext Result.failure(Exception("Horario no encontrado"))
        }
        sincronizarDespuesDeCambio(executeSafe {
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
        val tieneHorarios = horarios.value.any { it.canchaId == canchaId }
        if (tieneHorarios) {
            return@withContext Result.failure(Exception("No se puede eliminar la cancha porque tiene horarios programados"))
        }
        executeSafe {
            dataSource.removeCancha(canchaId)
        }
    }

    // --- ADMIN: GESTIÓN DE COACHES (A-02, RN-21) ---
    override suspend fun guardarCoachAdmin(
        id: String?,
        nombre: String,
        correo: String,
        contrasena: String,
        estado: EstadoUsuario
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
                dataSource.crearCoachAdmin(nombreTrim, correoNorm, contrasena, estado)
            }
        } else {
            val existente = usuarios.value.firstOrNull { it.id == id }
                ?: return@withContext Result.failure(Exception("Usuario no encontrado"))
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
                estado = estado
            )
            executeSafe {
                dataSource.updateUsuario(actualizado)
                actualizado
            }
        }
    }

    override suspend fun reasignarCoachAJugador(
        jugadorId: String,
        nuevoCoachId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val jugador = jugadores.value.firstOrNull { it.id == jugadorId }
            ?: return@withContext Result.failure(Exception("Jugador no encontrado"))
        val coach = usuarios.value.firstOrNull { it.id == nuevoCoachId && it.rol == Rol.COACH }
            ?: return@withContext Result.failure(Exception("Coach no encontrado"))

        sincronizarDespuesDeCambio(executeSafe {
            dataSource.updateJugador(jugador.copy(coachId = coach.id))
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
                val hor = horarios.value.filter { it.coachId == coach.id }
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
