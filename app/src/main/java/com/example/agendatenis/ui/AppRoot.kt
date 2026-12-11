package com.example.agendatenis.ui

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import kotlinx.coroutines.launch
import com.example.agendatenis.data.repository.IAgendaTenisRepository
import com.example.agendatenis.data.repository.ThemeRepository
import com.example.agendatenis.di.DefaultAppContainer
import com.example.agendatenis.di.ViewModelFactory
import com.example.agendatenis.model.Rol
import com.example.agendatenis.model.TemaApp
import com.example.agendatenis.navigation.*
import com.example.agendatenis.ui.screens.admin.*
import com.example.agendatenis.ui.screens.auth.LoginScreen
import com.example.agendatenis.ui.screens.auth.RegistroScreen
import com.example.agendatenis.ui.screens.auth.SplashScreen
import com.example.agendatenis.ui.screens.coach.*
import com.example.agendatenis.ui.theme.AgendaTenisTheme
import com.example.agendatenis.ui.viewmodel.ThemeViewModel
import com.example.agendatenis.ui.viewmodel.admin.*
import com.example.agendatenis.ui.viewmodel.auth.AuthViewModel
import com.example.agendatenis.ui.viewmodel.coach.*

@Composable
fun AppRoot(
    repository: IAgendaTenisRepository = DefaultAppContainer.getInstance(
        LocalContext.current.applicationContext
    ).repository,
    navController: NavHostController = rememberNavController(),
    themeRepository: ThemeRepository = DefaultAppContainer.getInstance(
        LocalContext.current.applicationContext
    ).getThemeRepository(LocalContext.current.applicationContext),
    openAgendaFromReminder: Boolean = false,
    onReminderNavigationHandled: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val alarmManager = remember(context) { context.getSystemService(AlarmManager::class.java) }
    var notificationsAllowed by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var exactAlarmsAllowed by remember {
        mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms())
    }
    var notificationPermissionRequested by remember { mutableStateOf(false) }
    var showExactAlarmExplanation by remember { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationsAllowed = granted
        if (granted) {
            val user = repository.usuarioActual.value
            if (user != null) {
                val config = repository.configs.value[user.id] ?: com.example.agendatenis.model.ConfigUsuario(user.id)
                val scheduler = DefaultAppContainer.getInstance(context).getSessionReminderScheduler(context)
                coroutineScope.launch {
                    scheduler.sincronizar(user.id, config.minutosAnticipacionSesion, repository.horarios.value,
                        repository.asignaciones.value, repository.jugadores.value)
                }
            }
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsAllowed = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
                    context, Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                val previousExactPermission = exactAlarmsAllowed
                val currentExactPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
                exactAlarmsAllowed = currentExactPermission
                if (previousExactPermission != currentExactPermission && repository.usuarioActual.value != null) {
                    coroutineScope.launch { repository.sincronizarRecordatoriosSesion() }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val requestNotificationPermission = {
        if (Build.VERSION.SDK_INT >= 33) {
            val activity = context as? Activity
            val rationale = activity?.let {
                ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.POST_NOTIFICATIONS)
            } ?: false
            if (!notificationPermissionRequested || rationale) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else if (!notificationsAllowed) {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                })
            }
            notificationPermissionRequested = true
        }
    }
    val viewModelFactory = remember(repository, themeRepository) {
        ViewModelFactory(repository, themeRepository)
    }
    val themeViewModel: ThemeViewModel = viewModel(factory = viewModelFactory)
    val themeUiState by themeViewModel.uiState.collectAsStateWithLifecycle()
    val usuarioActual by repository.usuarioActual.collectAsStateWithLifecycle()
    val currentBackStackEntry by navController.currentBackStackEntryAsState()

    LaunchedEffect(openAgendaFromReminder, usuarioActual, currentBackStackEntry?.destination?.route) {
        if (openAgendaFromReminder && usuarioActual != null &&
            currentBackStackEntry?.destination?.route != Routes.SPLASH
        ) {
            val alreadyOnAgenda = currentBackStackEntry?.arguments?.getString("tab") == CoachTab.AGENDA.name
            if (usuarioActual?.rol == Rol.COACH && !alreadyOnAgenda) {
                navController.navigate(Routes.coachMain(CoachTab.AGENDA))
            }
            onReminderNavigationHandled()
        }
    }

    if (!themeUiState.cargado) return
    val isDark = when (themeUiState.tema) {
        TemaApp.OSCURO -> true
        TemaApp.CLARO -> false
        null -> isSystemInDarkTheme()
    }

    AgendaTenisTheme(darkTheme = isDark) {
        if (showExactAlarmExplanation) {
            AlertDialog(
                onDismissRequest = { showExactAlarmExplanation = false },
                title = { Text("Permitir alarmas exactas") },
                text = { Text("Android solicita este permiso especial para intentar avisarte a la hora configurada, incluso en reposo. Si no lo concedes, AgendaTenis usará alarmas con puntualidad variable.") },
                confirmButton = {
                    TextButton(onClick = {
                        showExactAlarmExplanation = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:${context.packageName}")))
                        }
                    }) { Text("Abrir ajustes") }
                },
                dismissButton = { TextButton(onClick = { showExactAlarmExplanation = false }) { Text("Ahora no") } }
            )
        }
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            val gestionCoachesContent: @Composable (() -> Unit) -> Unit = { onBack ->
                val gestionViewModel: GestionCoachesPrincipalViewModel = viewModel(factory = viewModelFactory)
                val gestionUiState by gestionViewModel.uiState.collectAsStateWithLifecycle()

                GestionCoachesPrincipalScreen(
                    uiState = gestionUiState,
                    onBack = onBack,
                    onNavigateToCrearHorarioCoach = { cId ->
                        navController.navigate(Routes.formHorario(coachId = cId))
                    },
                    onNavigateToEditarHorarioCoach = { cId, hId ->
                        navController.navigate(Routes.formHorario(coachId = cId, horarioId = hId))
                    },
                    onNavigateToDetalleJugador = { jId ->
                        navController.navigate(Routes.detalleJugador(jId))
                    },
                    onSetJugadorParaReasignar = gestionViewModel::setJugadorParaReasignar,
                    onReasignarCoach = gestionViewModel::reasignarCoach,
                    onSetHorarioParaEliminar = gestionViewModel::setHorarioParaEliminar,
                    onConfirmarEliminarHorario = gestionViewModel::eliminarHorarioConfirmado,
                    onLimpiarError = gestionViewModel::limpiarError
                )
            }

            NavHost(
                navController = navController,
                startDestination = Routes.SPLASH
            ) {
                // 1. Splash + restauración de sesión recordada
                composable(Routes.SPLASH) {
                    val authViewModel: AuthViewModel = viewModel(factory = viewModelFactory)
                    var navigated by remember { mutableStateOf(false) }

                    SplashScreen(
                        onTimeout = {
                            authViewModel.restaurarSesion { user ->
                                if (!navigated) {
                                    navigated = true
                                    val destination = if (user != null) {
                                        if (user.rol == Rol.ADMIN) Routes.adminMain()
                                        else Routes.coachMain(if (openAgendaFromReminder) CoachTab.AGENDA else CoachTab.INICIO)
                                    } else {
                                        Routes.LOGIN
                                    }
                                    navController.navigate(destination) {
                                        popUpTo(Routes.SPLASH) { inclusive = true }
                                    }
                                    if (user != null) onReminderNavigationHandled()
                                }
                            }
                        }
                    )
                }

                // 2. Login
                composable(Routes.LOGIN) {
                    val authViewModel: AuthViewModel = viewModel(factory = viewModelFactory)
                    val loginUiState by authViewModel.loginUiState.collectAsStateWithLifecycle()

                    LoginScreen(
                        uiState = loginUiState,
                        onCorreoChange = authViewModel::onCorreoChange,
                        onContrasenaChange = authViewModel::onContrasenaChange,
                        onTogglePasswordVisibility = authViewModel::togglePasswordVisibility,
                        onRecordarSesionChange = authViewModel::onRecordarSesionChange,
                        onLoginClick = {
                            authViewModel.iniciarSesion(
                                onSuccess = { user ->
                                    val destination = if (user.rol == Rol.ADMIN) Routes.adminMain() else Routes.coachMain()
                                    navController.navigate(destination) {
                                        popUpTo(Routes.LOGIN) { inclusive = true }
                                    }
                                }
                            )
                        },
                        onNavigateToRegistro = {
                            authViewModel.resetForms()
                            navController.navigate(Routes.REGISTRO)
                        }
                    )
                }

                // 3. Registro
                composable(Routes.REGISTRO) {
                    val authViewModel: AuthViewModel = viewModel(factory = viewModelFactory)
                    val registroUiState by authViewModel.registroUiState.collectAsStateWithLifecycle()

                    RegistroScreen(
                        uiState = registroUiState,
                        onNombreChange = authViewModel::onNombreRegistroChange,
                        onCorreoChange = authViewModel::onCorreoRegistroChange,
                        onContrasenaChange = authViewModel::onContrasenaRegistroChange,
                        onConfirmarContrasenaChange = authViewModel::onConfirmarContrasenaRegistroChange,
                        onTogglePasswordVisibility = authViewModel::toggleRegistroPasswordVisibility,
                        onToggleConfirmPasswordVisibility = authViewModel::toggleRegistroConfirmPasswordVisibility,
                        onRegistroClick = {
                            authViewModel.registrar(
                                onSuccess = {
                                    navController.navigate(Routes.coachMain()) {
                                        popUpTo(Routes.REGISTRO) { inclusive = true }
                                    }
                                }
                            )
                        },
                        onNavigateToLogin = {
                            authViewModel.resetForms()
                            navController.popBackStack()
                        }
                    )
                }

                // 4. Coach Main Scaffold
                composable(
                    route = Routes.COACH_MAIN,
                    arguments = listOf(
                        navArgument("tab") {
                            type = NavType.StringType
                            defaultValue = CoachTab.INICIO.name
                            nullable = true
                        }
                    )
                ) { backStackEntry ->
                    val tabName = backStackEntry.arguments?.getString("tab")
                    val initialTab = CoachTab.entries.firstOrNull { it.name == tabName } ?: CoachTab.INICIO
                    val coachId = usuarioActual?.id ?: ""
                    val isPrincipal = usuarioActual?.esCoachPrincipal == true
                    var selectedTab by remember(tabName) { mutableStateOf(initialTab) }

                    val tabsDisponibles = remember(isPrincipal) {
                        if (isPrincipal) {
                            listOf(
                                CoachTab.INICIO,
                                CoachTab.COACHES,
                                CoachTab.JUGADORES,
                                CoachTab.AGENDA,
                                CoachTab.AJUSTES
                            )
                        } else {
                            listOf(
                                CoachTab.INICIO,
                                CoachTab.JUGADORES,
                                CoachTab.AGENDA,
                                CoachTab.AJUSTES
                            )
                        }
                    }

                    LaunchedEffect(isPrincipal) {
                        if (!isPrincipal && selectedTab == CoachTab.COACHES) {
                            selectedTab = CoachTab.INICIO
                        }
                    }

                    Scaffold(
                        bottomBar = {
                            NavigationBar {
                                tabsDisponibles.forEach { tab ->
                                    NavigationBarItem(
                                        selected = selectedTab == tab,
                                        onClick = { selectedTab = tab },
                                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                                        label = { Text(tab.label) }
                                    )
                                }
                            }
                        }
                    ) { innerPadding ->
                        Surface(modifier = Modifier.padding(innerPadding)) {
                            when (selectedTab) {
                                CoachTab.INICIO -> {
                                    val homeViewModel: CoachHomeViewModel = viewModel(factory = viewModelFactory)
                                    val homeUiState by homeViewModel.uiState.collectAsStateWithLifecycle()

                                    CoachHomeScreen(
                                        uiState = homeUiState,
                                        onDismissBanner = homeViewModel::dismissBanner,
                                        onSetMostrarDialogRecordatorios = homeViewModel::setMostrarDialogRecordatorios,
                                        onNavigateToDetalleJugador = { jId ->
                                            navController.navigate(Routes.detalleJugador(jId))
                                        },
                                        onNavigateToRegistrarPago = { jId ->
                                            navController.navigate(Routes.formPago(jId))
                                        },
                                        onNavigateToGestionCoaches = {
                                            if (isPrincipal) selectedTab = CoachTab.COACHES
                                        },
                                        onNavigateToAgenda = { selectedTab = CoachTab.AGENDA },
                                        onNavigateToJugadores = { selectedTab = CoachTab.JUGADORES },
                                        onNavigateToProgramarSesion = {
                                            navController.navigate(Routes.formHorario(coachId = coachId))
                                        },
                                        onNavigateToCanchas = {
                                            navController.navigate(Routes.CANCHAS_COACH)
                                        }
                                    )
                                }

                                CoachTab.COACHES -> {
                                    if (isPrincipal) {
                                        gestionCoachesContent {
                                            selectedTab = CoachTab.INICIO
                                        }
                                    }
                                }

                                CoachTab.JUGADORES -> {
                                    val jugadoresViewModel: JugadoresViewModel = viewModel(factory = viewModelFactory)
                                    LaunchedEffect(coachId) {
                                        if (coachId.isNotBlank()) jugadoresViewModel.init(coachId)
                                    }
                                    val jugadoresUiState by jugadoresViewModel.uiState.collectAsStateWithLifecycle()

                                    JugadoresListScreen(
                                        uiState = jugadoresUiState,
                                        onSearchQueryChange = jugadoresViewModel::onSearchQueryChange,
                                        onCoachFiltroChange = jugadoresViewModel::onCoachFiltroChange,
                                        onSeleccionarJugadorParaReasignar = jugadoresViewModel::onSeleccionarJugadorParaReasignar,
                                        onReasignarCoach = jugadoresViewModel::reasignarCoach,
                                        onNavigateToDetalleJugador = { jId ->
                                            navController.navigate(Routes.detalleJugador(jId))
                                        },
                                        onNavigateToCrearJugador = {
                                            navController.navigate(Routes.formJugador())
                                        },
                                        onLimpiarError = jugadoresViewModel::limpiarError
                                    )
                                }

                                CoachTab.AGENDA -> {
                                    val agendaViewModel: AgendaCoachViewModel = viewModel(factory = viewModelFactory)
                                    LaunchedEffect(coachId) {
                                        if (coachId.isNotBlank()) agendaViewModel.init(coachId)
                                    }
                                    val agendaUiState by agendaViewModel.uiState.collectAsStateWithLifecycle()

                                    AgendaCoachScreen(
                                        uiState = agendaUiState,
                                        coachId = coachId,
                                        onCoachFiltroChange = agendaViewModel::onCoachFiltroChange,
                                        onDiaFiltroChange = agendaViewModel::onDiaFiltroChange,
                                        onSeleccionarHorarioParaEliminar = agendaViewModel::onSeleccionarHorarioParaEliminar,
                                        onConfirmarEliminarHorario = agendaViewModel::eliminarHorarioConfirmado,
                                        onNavigateToCrearHorario = {
                                            navController.navigate(Routes.formHorario(coachId = agendaUiState.coachSeleccionadoId ?: coachId))
                                        },
                                        onNavigateToEditarHorario = { hId ->
                                            navController.navigate(Routes.formHorario(coachId = coachId, horarioId = hId))
                                        },
                                        onNavigateToDetalleJugador = { jId ->
                                            navController.navigate(Routes.detalleJugador(jId))
                                        },
                                        onNavigateToVerCanchas = {
                                            navController.navigate(Routes.CANCHAS_COACH)
                                        },
                                        onNavigateToGestionCoaches = {
                                            if (isPrincipal) navController.navigate(Routes.GESTION_COACHES_PRINCIPAL)
                                        },
                                        onLimpiarError = agendaViewModel::limpiarError
                                    )
                                }

                                CoachTab.AJUSTES -> {
                                    val configCoachViewModel: ConfiguracionCoachViewModel = viewModel(factory = viewModelFactory)
                                    LaunchedEffect(coachId) {
                                        if (coachId.isNotBlank()) configCoachViewModel.init(coachId)
                                    }
                                    val configCoachUiState by configCoachViewModel.uiState.collectAsStateWithLifecycle()

                                    ConfiguracionCoachScreen(
                                        uiState = configCoachUiState,
                                        temaSeleccionado = themeUiState.tema,
                                        onCambiarTema = themeViewModel::cambiarTema,
                                        onCambiarRecordarSesion = configCoachViewModel::cambiarRecordarSesion,
                                        onCambiarDiasAnticipacion = configCoachViewModel::cambiarDiasAnticipacion,
                                        onCambiarMinutosAnticipacionSesion = configCoachViewModel::cambiarMinutosAnticipacionSesion,
                                        notificacionesPermitidas = notificationsAllowed,
                                        alarmasExactasPermitidas = exactAlarmsAllowed,
                                        onSolicitarPermisoNotificaciones = requestNotificationPermission,
                                        onSolicitarPermisoAlarmasExactas = { showExactAlarmExplanation = true },
                                        onSetMostrarConfirmarLogout = configCoachViewModel::setMostrarConfirmarLogout,
                                        onCerrarSesion = {
                                            configCoachViewModel.cerrarSesion {
                                                navController.navigate(Routes.LOGIN) {
                                                    popUpTo(0) { inclusive = true }
                                                }
                                            }
                                        },
                                        onLimpiarError = configCoachViewModel::limpiarError
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Coach Principal: Gestión y supervisión de equipo
                composable(Routes.GESTION_COACHES_PRINCIPAL) {
                    gestionCoachesContent { navController.popBackStack() }
                }

                // 6. Admin Main Scaffold
                composable(
                    route = Routes.ADMIN_MAIN,
                    arguments = listOf(
                        navArgument("tab") {
                            type = NavType.StringType
                            defaultValue = AdminTab.INICIO.name
                            nullable = true
                        }
                    )
                ) { backStackEntry ->
                    val tabName = backStackEntry.arguments?.getString("tab")
                    val initialTab = AdminTab.entries.firstOrNull { it.name == tabName } ?: AdminTab.INICIO
                    val adminId = usuarioActual?.id ?: ""
                    var selectedTab by remember(tabName) { mutableStateOf(initialTab) }

                    Scaffold(
                        bottomBar = {
                            NavigationBar {
                                AdminTab.entries.forEach { tab ->
                                    NavigationBarItem(
                                        selected = selectedTab == tab,
                                        onClick = { selectedTab = tab },
                                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                                        label = { Text(tab.label) }
                                    )
                                }
                            }
                        }
                    ) { innerPadding ->
                        Surface(modifier = Modifier.padding(innerPadding)) {
                            when (selectedTab) {
                                AdminTab.INICIO -> {
                                    val adminHomeViewModel: AdminHomeViewModel = viewModel(factory = viewModelFactory)
                                    val adminHomeUiState by adminHomeViewModel.uiState.collectAsStateWithLifecycle()

                                    AdminHomeScreen(
                                        uiState = adminHomeUiState,
                                        onNavigateToCoaches = { selectedTab = AdminTab.COACHES },
                                        onNavigateToJugadores = { selectedTab = AdminTab.JUGADORES }
                                    )
                                }

                                AdminTab.COACHES -> {
                                    val adminCoachesViewModel: AdminCoachesViewModel = viewModel(factory = viewModelFactory)
                                    val adminCoachesUiState by adminCoachesViewModel.uiState.collectAsStateWithLifecycle()

                                    AdminCoachesScreen(
                                        uiState = adminCoachesUiState,
                                        onSearchQueryChange = adminCoachesViewModel::onSearchQueryChange,
                                        onToggleEstadoCoach = adminCoachesViewModel::toggleEstadoCoach,
                                        onNavigateToCrearCoach = {
                                            navController.navigate(Routes.adminFormCoach())
                                        },
                                        onNavigateToEditarCoach = { cId ->
                                            navController.navigate(Routes.adminFormCoach(cId))
                                        },
                                        onLimpiarError = adminCoachesViewModel::limpiarError
                                    )
                                }

                                AdminTab.JUGADORES -> {
                                    val adminJugadoresViewModel: AdminJugadoresViewModel = viewModel(factory = viewModelFactory)
                                    val adminJugadoresUiState by adminJugadoresViewModel.uiState.collectAsStateWithLifecycle()

                                    AdminJugadoresScreen(
                                        uiState = adminJugadoresUiState,
                                        onSearchQueryChange = adminJugadoresViewModel::onSearchQueryChange,
                                        onCoachFiltroChange = adminJugadoresViewModel::onCoachFiltroChange,
                                        onSeleccionarJugadorParaReasignar = adminJugadoresViewModel::onSeleccionarJugadorParaReasignar,
                                        onConfirmarReasignarCoach = adminJugadoresViewModel::reasignarCoach,
                                        onNavigateToDetalleJugador = { jId ->
                                            navController.navigate(Routes.detalleJugador(jId))
                                        },
                                        onNavigateToCrearJugador = {
                                            navController.navigate(Routes.formJugador())
                                        },
                                        onLimpiarError = adminJugadoresViewModel::limpiarError
                                    )
                                }

                                AdminTab.CATALOGOS -> {
                                    val adminCatalogosViewModel: AdminCatalogosViewModel = viewModel(factory = viewModelFactory)
                                    val adminCatalogosUiState by adminCatalogosViewModel.uiState.collectAsStateWithLifecycle()

                                    AdminCatalogosScreen(
                                        uiState = adminCatalogosUiState,
                                        onGuardarCiudad = adminCatalogosViewModel::guardarCiudad,
                                        onEliminarCiudad = adminCatalogosViewModel::eliminarCiudad,
                                        onGuardarCancha = adminCatalogosViewModel::guardarCancha,
                                        onEliminarCancha = adminCatalogosViewModel::eliminarCancha,
                                        onLimpiarError = adminCatalogosViewModel::limpiarError
                                    )
                                }

                                AdminTab.AJUSTES -> {
                                    val adminConfigViewModel: AdminConfiguracionViewModel = viewModel(factory = viewModelFactory)
                                    LaunchedEffect(adminId) {
                                        if (adminId.isNotBlank()) adminConfigViewModel.init(adminId)
                                    }
                                    val adminConfigUiState by adminConfigViewModel.uiState.collectAsStateWithLifecycle()

                                    AdminConfiguracionScreen(
                                        uiState = adminConfigUiState,
                                        temaSeleccionado = themeUiState.tema,
                                        onCambiarTema = themeViewModel::cambiarTema,
                                        onSetMostrarConfirmarLogout = adminConfigViewModel::setMostrarConfirmarLogout,
                                        onLogoutConfirmado = {
                                            adminConfigViewModel.cerrarSesion {
                                                navController.navigate(Routes.LOGIN) {
                                                    popUpTo(0) { inclusive = true }
                                                }
                                            }
                                        },
                                        onLimpiarError = adminConfigViewModel::limpiarError
                                    )
                                }
                            }
                        }
                    }
                }

                // 7. Detalle de Jugador
                composable(
                    route = Routes.DETALLE_JUGADOR,
                    arguments = listOf(
                        navArgument("jugadorId") { type = NavType.StringType }
                    )
                ) { backStackEntry ->
                    val jugadorId = backStackEntry.arguments?.getString("jugadorId") ?: ""
                    val detalleViewModel: DetalleJugadorViewModel = viewModel(factory = viewModelFactory)
                    LaunchedEffect(jugadorId) {
                        detalleViewModel.init(jugadorId)
                    }
                    val detalleUiState by detalleViewModel.uiState.collectAsStateWithLifecycle()

                    DetalleJugadorScreen(
                        uiState = detalleUiState,
                        onBack = { navController.popBackStack() },
                        onNavigateToEditarJugador = { jId ->
                            navController.navigate(Routes.formJugador(jId))
                        },
                        onNavigateToRegistrarPago = { jId ->
                            navController.navigate(Routes.formPago(jId))
                        },
                        onNavigateToEditarPago = { jId, pId ->
                            navController.navigate(Routes.formPago(jId, pId))
                        },
                        onNavigateToProgramarSesion = { jId, cId ->
                            navController.navigate(Routes.formHorario(coachId = cId, jugadorId = jId))
                        },
                        onNavigateToEditarSesion = { cId, hId, jId ->
                            navController.navigate(Routes.formHorario(coachId = cId, horarioId = hId, jugadorId = jId))
                        },
                        onSetHorarioParaEliminar = detalleViewModel::setHorarioParaEliminar,
                        onConfirmarEliminarHorario = detalleViewModel::eliminarHorarioConfirmado,
                        onSetMostrarDialogReasignar = detalleViewModel::setMostrarDialogReasignar,
                        onConfirmarReasignarCoach = detalleViewModel::reasignarCoach,
                        onSetMostrarConfirmarEliminar = detalleViewModel::setMostrarConfirmarEliminar,
                        onConfirmarEliminarJugador = {
                            detalleViewModel.eliminarJugadorConfirmado {
                                navController.popBackStack()
                            }
                        },
                        onSetPagoAEliminar = detalleViewModel::setPagoAEliminar,
                        onConfirmarEliminarPago = detalleViewModel::eliminarPagoConfirmado,
                        onSolicitarEnviarRecordatorio = detalleViewModel::solicitarEnviarRecordatorio,
                        onCancelarDialogEnviarRecordatorio = detalleViewModel::cancelarDialogEnviarRecordatorio,
                        onConfirmarEnviarRecordatorio = detalleViewModel::confirmarEnviarRecordatorio,
                        onDismissMensaje = { detalleViewModel.setMensajeResultado(null) }
                    )
                }

                // 8. Formulario de Jugador (Crear / Editar)
                composable(
                    route = Routes.FORM_JUGADOR,
                    arguments = listOf(
                        navArgument("jugadorId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { backStackEntry ->
                    val jugadorId = backStackEntry.arguments?.getString("jugadorId")
                    val coachId = usuarioActual?.id ?: ""
                    val formJugadorViewModel: FormJugadorViewModel = viewModel(factory = viewModelFactory)
                    LaunchedEffect(jugadorId, coachId) {
                        formJugadorViewModel.init(coachId, jugadorId)
                    }
                    val formJugadorUiState by formJugadorViewModel.uiState.collectAsStateWithLifecycle()

                    FormJugadorScreen(
                        uiState = formJugadorUiState,
                        isCoachPrincipal = usuarioActual?.esCoachPrincipal == true,
                        isAdmin = usuarioActual?.rol == Rol.ADMIN,
                        onNombreChange = formJugadorViewModel::onNombreChange,
                        onTelefonoChange = formJugadorViewModel::onTelefonoChange,
                        onCorreoChange = formJugadorViewModel::onCorreoChange,
                        onFechaInicioChange = formJugadorViewModel::onFechaInicioChange,
                        onFechaInicioTextoChange = formJugadorViewModel::onFechaInicioTextoChange,
                        onValorMensualChange = formJugadorViewModel::onValorMensualChange,
                        onCoachIdChange = formJugadorViewModel::onCoachIdChange,
                        onToggleHorario = formJugadorViewModel::toggleHorario,
                        onGuardarClick = {
                            formJugadorViewModel.guardar {
                                navController.popBackStack()
                            }
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                // 9. Formulario de Pago (Registrar / Editar)
                composable(
                    route = Routes.FORM_PAGO,
                    arguments = listOf(
                        navArgument("jugadorId") { type = NavType.StringType },
                        navArgument("pagoId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { backStackEntry ->
                    val jugadorId = backStackEntry.arguments?.getString("jugadorId") ?: ""
                    val pagoId = backStackEntry.arguments?.getString("pagoId")
                    val formPagoViewModel: FormPagoViewModel = viewModel(factory = viewModelFactory)
                    LaunchedEffect(jugadorId, pagoId) {
                        formPagoViewModel.init(jugadorId, pagoId)
                    }
                    val formPagoUiState by formPagoViewModel.uiState.collectAsStateWithLifecycle()

                    FormPagoScreen(
                        uiState = formPagoUiState,
                        onFechaChange = formPagoViewModel::onFechaChange,
                        onFechaTextoChange = formPagoViewModel::onFechaTextoChange,
                        onMontoChange = formPagoViewModel::onMontoChange,
                        onObservacionChange = formPagoViewModel::onObservacionChange,
                        onGuardarClick = {
                            formPagoViewModel.guardar {
                                navController.popBackStack()
                            }
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                // 10. Formulario de Sesiones por Jugador (Programar / Editar)
                composable(
                    route = Routes.FORM_HORARIO,
                    arguments = listOf(
                        navArgument("coachId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        },
                        navArgument("horarioId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        },
                        navArgument("jugadorId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { backStackEntry ->
                    val paramCoachId = backStackEntry.arguments?.getString("coachId")
                    val coachId = paramCoachId ?: (usuarioActual?.id ?: "")
                    val horarioId = backStackEntry.arguments?.getString("horarioId")
                    val jugadorIdParam = backStackEntry.arguments?.getString("jugadorId")
                    val formHorarioViewModel: FormHorarioViewModel = viewModel(factory = viewModelFactory)
                    LaunchedEffect(coachId, horarioId, jugadorIdParam) {
                        formHorarioViewModel.init(coachId, horarioId, jugadorIdParam)
                    }
                    val formHorarioUiState by formHorarioViewModel.uiState.collectAsStateWithLifecycle()

                    FormHorarioScreen(
                        uiState = formHorarioUiState,
                        isCoachPrincipal = usuarioActual?.esCoachPrincipal == true || usuarioActual?.rol == Rol.ADMIN,
                        coachId = formHorarioUiState.coachId,
                        onJugadorIdChange = formHorarioViewModel::onJugadorIdChange,
                        onCoachIdChange = formHorarioViewModel::onCoachIdChange,
                        onCanchaIdChange = formHorarioViewModel::onCanchaIdChange,
                        onDiaSemanaChange = formHorarioViewModel::onDiaSemanaChange,
                        onToggleDiaSemana = formHorarioViewModel::onToggleDiaSemana,
                        onHoraInicioChange = formHorarioViewModel::onHoraInicioChange,
                        onHoraFinChange = formHorarioViewModel::onHoraFinChange,
                        onHoraInicioTextoChange = formHorarioViewModel::onHoraInicioTextoChange,
                        onHoraFinTextoChange = formHorarioViewModel::onHoraFinTextoChange,
                        onNotasChange = formHorarioViewModel::onNotasChange,
                        onGuardarClick = {
                            formHorarioViewModel.guardar {
                                navController.popBackStack()
                            }
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                // 11. Visualización de Canchas para Coach
                composable(Routes.CANCHAS_COACH) {
                    val canchasViewModel: CanchasCoachViewModel = viewModel(factory = viewModelFactory)
                    val canchasUiState by canchasViewModel.uiState.collectAsStateWithLifecycle()

                    CanchasCoachScreen(
                        uiState = canchasUiState,
                        onBack = { navController.popBackStack() }
                    )
                }

                // 12. Formulario de Entrenador en Admin (Crear / Editar)
                composable(
                    route = Routes.ADMIN_FORM_COACH,
                    arguments = listOf(
                        navArgument("coachId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { backStackEntry ->
                    val coachId = backStackEntry.arguments?.getString("coachId")
                    val formCoachViewModel: AdminFormCoachViewModel = viewModel(factory = viewModelFactory)
                    LaunchedEffect(coachId) {
                        formCoachViewModel.init(coachId)
                    }
                    val formCoachUiState by formCoachViewModel.uiState.collectAsStateWithLifecycle()

                    AdminFormCoachScreen(
                        uiState = formCoachUiState,
                        onNombreChange = formCoachViewModel::onNombreChange,
                        onCorreoChange = formCoachViewModel::onCorreoChange,
                        onContrasenaChange = formCoachViewModel::onContrasenaChange,
                        onEstadoChange = formCoachViewModel::onEstadoChange,
                        onEsCoachPrincipalChange = formCoachViewModel::onEsCoachPrincipalChange,
                        onGuardarClick = {
                            formCoachViewModel.guardar {
                                navController.popBackStack()
                            }
                        },
                        onBack = { navController.popBackStack() },
                        onTogglePasswordVisibility = formCoachViewModel::onTogglePasswordVisible
                    )
                }
            }
        }
    }
}
