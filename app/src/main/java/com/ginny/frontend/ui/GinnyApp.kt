package com.ginny.frontend.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.unit.dp
import com.ginny.frontend.ui.components.GeometricBackground
import com.ginny.frontend.ui.components.GinnyMenuHost
import com.ginny.frontend.ui.components.GinnyMenuHostState
import com.ginny.frontend.ui.components.LocalGinnyMenuHost
import com.ginny.frontend.ui.components.game.GridEntry
import com.ginny.frontend.ui.display.SecondaryContent
import com.ginny.frontend.ui.display.SecondaryScreen
import com.ginny.frontend.ui.layout.GinnyFooter
import com.ginny.frontend.ui.layout.GinnyHeader
import com.ginny.frontend.ui.modifiers.LocalHazeState
import com.ginny.frontend.ui.navigation.Screen
import com.ginny.frontend.ui.screens.games.GamesScreen
import com.ginny.frontend.ui.screens.games.GameModal
import com.ginny.frontend.ui.screens.games.GamesViewModel
import com.ginny.frontend.ui.screens.games.GamesScope
import com.ginny.frontend.data.model.SystemId
import com.ginny.frontend.ui.screens.settings.SettingsSection
import kotlinx.coroutines.delay
import com.ginny.frontend.ui.util.appContainer
import com.ginny.frontend.ui.util.LocalSoundManager
import com.ginny.frontend.data.ButtonMapping
import com.ginny.frontend.data.model.GameEntry
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.runtime.collectAsState
import com.ginny.frontend.ui.screens.settings.SettingsModal
import com.ginny.frontend.ui.screens.settings.SaveCredentialsModal
import com.ginny.frontend.ui.screens.settings.SettingsViewModel
import com.ginny.frontend.ui.screens.scrap.ScrapLaunchModal
import com.ginny.frontend.ui.screens.scrap.ScrapProgressModal
import com.ginny.frontend.ui.screens.scrap.ScrapViewModel
import android.widget.Toast
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.ginny.frontend.ui.screens.systems.SystemsScreen
import com.ginny.frontend.ui.screens.exit.ExitConfirmModal
import com.ginny.frontend.ui.screens.welcome.WelcomeScreen
import kotlinx.coroutines.flow.combine
import com.ginny.frontend.ui.theme.GinnyThemes
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze

/** Cuánto se desenfoca la interfaz de atrás cuando Configuración está abierta. */
val SettingsBackdropBlur = 16.dp

/**
 * Raíz de la interfaz, reconstruida paso a paso (ver docs/plan-reconstruccion-ui.md).
 *
 * [settingsOpen]: si el modal de Configuración está abierto (lo controla MainActivity).
 * [onCloseSettings]: cerrarlo desde la interfaz (ej. tocando "Cerrar").
 * [onOpenSettings]: abrirlo desde la interfaz (tocando "Configuración" en el pie).
 */
@Composable
fun GinnyApp(
    settingsOpen: Boolean = false,
    onCloseSettings: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    /** Avisa a MainActivity de si hay un modal que usa Y (el de un juego, el de avance del scrapeo): Y deja de abrir Configuración. */
    onGameModalOpenChanged: (Boolean) -> Unit = {},
) {
    // El tema lo provee GinnyTheme (en MainActivity), leído de Configuración.
    val palette = GinnyThemes.current
    // Lo que el contenido informa y el footer muestra: elemento seleccionado y páginas.
    var selected by remember { mutableStateOf<GridEntry?>(null) }
    // Cuántos juegos tiene la pantalla de Juegos abierta (null = leyendo / no aplica).
    var gameCount by remember { mutableStateOf<Int?>(null) }
    var pageCount by remember { mutableIntStateOf(1) }
    var currentPage by remember { mutableIntStateOf(0) }
    // Sube cada vez que se toca "Abrir" en el pie; la grilla abre entonces el elemento seleccionado.
    var activateTick by remember { mutableIntStateOf(0) }

    // Pantalla actual. B (vía MainActivity → onBackPressedDispatcher), el gesto atrás del sistema
    // o tocar "Regresar" vuelven a Sistemas. En Sistemas no hay a dónde volver: ese BackHandler queda
    // deshabilitado y B pide confirmación para cerrar la app (más abajo, `exitConfirmOpen`).
    var screen by remember { mutableStateOf<Screen>(Screen.Systems) }
    val goBack = { screen = Screen.Systems }
    BackHandler(enabled = screen != Screen.Systems && !settingsOpen, onBack = goBack)

    // Juego abierto (su modal), o null. Se declara después del BackHandler de pantalla: con los dos
    // habilitados, B cierra primero el modal.
    var openGame by remember { mutableStateOf<GameEntry?>(null) }
    BackHandler(enabled = openGame != null && !settingsOpen) { openGame = null }

    // Scrapper: el modal que lo lanza (lista de sistemas) y el que muestra su avance. Se declaran aquí,
    // después de los otros BackHandler, para que B cierre primero lo que está más arriba.
    val appContainer = appContainer()
    val scrapViewModel: ScrapViewModel = viewModel(
        factory = viewModelFactory { initializer { ScrapViewModel(appContainer) } },
    )
    val scrapping by scrapViewModel.isRunning.collectAsState()

    // Primer arranque: sin Carpeta de Usuario o sin ROMs (ni general ni de algún sistema) no hay nada que
    // mostrar, así que en vez de la interfaz de tres piezas va la bienvenida; y se queda hasta que termina el
    // escaneo inicial (welcomePending, que la propia bienvenida activa). null = todavía leyendo los ajustes (no
    // se dibuja ninguna, para que quien ya tiene todo configurado no vea la bienvenida un instante).
    val needsWelcome: Boolean? by remember(appContainer) {
        val settings = appContainer.settingsRepository
        combine(
            settings.userFolderUri,
            settings.romFolderUri,
            settings.romFolderOverrides,
            settings.welcomePending,
        ) { user, rom, overrides, pending ->
            user == null || (rom == null && overrides.isEmpty()) || pending
        }
    }.collectAsState(initial = null)
    var scrapLaunchOpen by remember { mutableStateOf(false) }
    var scrapProgressOpen by remember { mutableStateOf(false) }
    val closeScrapLaunch = {
        scrapLaunchOpen = false
        scrapViewModel.cancelPrepare()
    }
    BackHandler(enabled = scrapLaunchOpen, onBack = closeScrapLaunch)
    // El sistema "en contexto" para Configuración > Carpetas > "Escanear el sistema X": el de la pantalla de Juegos abierta o,
    // en Sistemas, el de la grilla seleccionado (Favoritos no es un sistema: null).
    val contextSystem: SystemId? = when (val current = screen) {
        is Screen.Games -> (current.scope as? GamesScope.Single)?.systemId
        Screen.Systems -> selected?.key?.let { key -> SystemId.entries.firstOrNull { it.name == key } }
    }
    // Sistema al que debe abrirse Configuración (desde el menú «Más» de un juego); null = apertura normal. Se limpia un
    // momento después de cerrarla (no al instante: el modal sigue dibujándose durante su fundido de salida).
    var settingsTarget by remember { mutableStateOf<SystemId?>(null) }
    LaunchedEffect(settingsOpen) {
        if (!settingsOpen) {
            delay(600)
            settingsTarget = null
        }
    }
    // Aviso previo a guardar las credenciales en ginny.cfg (Configuración > Scrapper).
    var saveCredentialsOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = saveCredentialsOpen) { saveCredentialsOpen = false }
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = viewModelFactory { initializer { SettingsViewModel(appContainer) } },
    )
    BackHandler(enabled = scrapProgressOpen) { scrapProgressOpen = false }

    // B en la lista de Sistemas (sin nada abierto encima): pide confirmación para cerrar la aplicación.
    var exitConfirmOpen by remember { mutableStateOf(false) }
    val activity = LocalContext.current.findActivity()
    BackHandler(
        enabled = needsWelcome == false && screen == Screen.Systems && !settingsOpen && openGame == null &&
            !scrapLaunchOpen && !scrapProgressOpen && !saveCredentialsOpen && !exitConfirmOpen,
    ) { exitConfirmOpen = true }
    BackHandler(enabled = exitConfirmOpen) { exitConfirmOpen = false }
    // Con el modal de avance abierto el scrapeo va al ritmo de la pantalla (para que se vean los fundidos); cerrado, de corrido.
    LaunchedEffect(scrapProgressOpen) { scrapViewModel.setProgressVisible(scrapProgressOpen) }
    val yTakenByModal = openGame != null || scrapProgressOpen
    LaunchedEffect(yTakenByModal) { onGameModalOpenChanged(yTakenByModal) }

    // Al terminar un lote con el modal de avance cerrado, un aviso breve (el ícono animado desaparece).
    val context = LocalContext.current
    val progressOpenNow by rememberUpdatedState(scrapProgressOpen)
    var wasScrapping by remember { mutableStateOf(false) }
    LaunchedEffect(scrapping) {
        if (wasScrapping && !scrapping && !progressOpenNow) {
            val result = scrapViewModel.progress.value
            val text = when {
                result == null -> null
                result.stopReason != null -> "Scrapeo detenido: ${result.stopReason}"
                else -> "Scrapeo terminado: ${result.scraped} con datos nuevos de ${result.total}."
            }
            if (text != null) Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
        wasScrapping = scrapping
    }

    // La grilla responde solo si no hay nada encima.
    val gridActive = !settingsOpen && openGame == null && !scrapProgressOpen && !exitConfirmOpen

    // Sonido de "volver": al regresar a la lista de sistemas y al cerrar cualquier modal (cada uno suena al cerrarse).
    BackSoundOnClose(open = screen != Screen.Systems)
    BackSoundOnClose(open = settingsOpen)
    BackSoundOnClose(open = openGame != null)
    BackSoundOnClose(open = scrapLaunchOpen)
    BackSoundOnClose(open = scrapProgressOpen)
    BackSoundOnClose(open = saveCredentialsOpen)
    BackSoundOnClose(open = exitConfirmOpen)

    // Une el fondo (que se desenfoca) con los Container (que lo desenfocan detrás de sí).
    val hazeState = remember { HazeState() }

    // Desenfoque animado de la interfaz de atrás mientras Configuración está abierta.
    // Modifier.blur funciona en API 31+; en 29-30 no hace nada y queda solo la cortina oscura.
    val backdropBlur by animateDpAsState(
        targetValue = if (settingsOpen || openGame != null || scrapProgressOpen || exitConfirmOpen) SettingsBackdropBlur else 0.dp,
        label = "settingsBackdropBlur",
    )

    // Donde se dibujan los menús desplegables abiertos (misma ventana, encima de todo; ver GinnyMenu).
    val menuHost = remember { GinnyMenuHostState() }
    CompositionLocalProvider(LocalGinnyMenuHost provides menuHost) {
    Box(modifier = Modifier.fillMaxSize()) {
        // ── La interfaz de siempre (se desenfoca cuando el modal está abierto) ──────────────
        Box(modifier = Modifier.fillMaxSize().blur(backdropBlur)) {
            // Capa 1: fondo geométrico animado, marcado como "desenfocable".
            GeometricBackground(
                modifier = Modifier
                    .fillMaxSize()
                    .haze(state = hazeState, backgroundColor = palette.background),
            )

            // Capa 2: la interfaz. Todo lo de adentro puede desenfocar el fondo (ver Container).
            CompositionLocalProvider(LocalHazeState provides hazeState) {
                if (needsWelcome == true) {
                    // Un único Container en lugar de cabecera / contenido / pie.
                    WelcomeScreen(
                        active = !settingsOpen,
                        modifier = Modifier.fillMaxSize().padding(18.dp), // mismo margen que la interfaz
                    )
                }
                if (needsWelcome == false) Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(18.dp),                                // margen con los bordes de la pantalla
                    verticalArrangement = Arrangement.spacedBy(12.dp),  // separación entre las tres filas
                ) {
                    GinnyHeader(
                        title = (screen as? Screen.Games)?.title,
                        gameCount = gameCount.takeIf { screen is Screen.Games },
                        scrapping = scrapping,
                        onScrapClick = { scrapProgressOpen = true },
                    )

                    val contentModifier = Modifier.weight(1f)           // ocupa todo el alto sobrante
                    val onSelectionChanged: (GridEntry?) -> Unit = { selected = it }
                    val onPagingChanged: (Int, Int) -> Unit = { count, page ->
                        pageCount = count
                        currentPage = page
                    }
                    // Transición Sistemas ↔ Juegos: fundido corto (solo opacidad, barato en gama baja); al entrar a Juegos,
                    // además crece apenas (0.97 → 1). Cada sistema es una pantalla distinta (contentKey).
                    AnimatedContent(
                        targetState = screen,
                        modifier = contentModifier,
                        transitionSpec = {
                            val enter = fadeIn(tween(ScreenTransitionMs))
                            val exit = fadeOut(tween(ScreenTransitionMs))
                            if (targetState is Screen.Games) {
                                (enter + scaleIn(tween(ScreenTransitionMs), initialScale = 0.97f)) togetherWith exit
                            } else {
                                enter togetherWith exit
                            }
                        },
                        contentKey = { (it as? Screen.Games)?.scope ?: "systems" },
                        label = "screen",
                    ) { current ->
                        // La pantalla que se está yendo no responde a la cruceta.
                        val screenActive = gridActive && current == screen
                        when (current) {
                        Screen.Systems -> SystemsScreen(
                            onOpenSystem = { scope, title -> screen = Screen.Games(scope, title) },
                            modifier = Modifier.fillMaxSize(),
                            active = screenActive,                        // con un modal abierto, la grilla no responde
                            activateTick = activateTick,
                            onSelectionChanged = { entry ->
                                onSelectionChanged(entry)
                                // La pantalla secundaria muestra el logo (o el ícono, en Favoritos) del sistema enfocado.
                                SecondaryScreen.focus = entry?.let { SecondaryContent.Image(it.image, it.icon) }
                                    ?: SecondaryContent.None
                            },
                            onPagingChanged = onPagingChanged,
                        )
                        is Screen.Games -> // key: cada sistema es una pantalla nueva (su grilla, su foco)
                            key(current.scope) {
                                GamesScreen(
                                    scope = current.scope,
                                    onOpenGame = { openGame = it },
                                    modifier = Modifier.fillMaxSize(),
                                    active = screenActive,
                                    activateTick = activateTick,
                                    onSelectionChanged = onSelectionChanged,
                                    onPagingChanged = onPagingChanged,
                                    onCountChanged = { gameCount = it },
                                    onFocusedArtworkChanged = { uri ->
                                        SecondaryScreen.focus = if (uri != null) SecondaryContent.Image(uri) else SecondaryContent.None
                                    },
                                )
                            }
                        }
                    }
                    GinnyFooter(
                        title = selected?.title.orEmpty(),
                        subtitle = selected?.subtitle.orEmpty(),
                        pageCount = pageCount,
                        currentPage = currentPage,
                        onBack = if (screen == Screen.Systems) null else goBack,
                        onClose = if (screen == Screen.Systems) ({ exitConfirmOpen = true }) else null,
                        canOpen = selected != null,                     // sin elementos no hay nada que abrir
                        onOpen = { if (gridActive) activateTick++ },
                        onOptions = onOpenSettings,
                    )
                }
            }
        }

        // ── Modal del juego abierto ────────────────────────────────────────────────────────────
        // Usa el mismo GamesViewModel que la grilla (misma key → misma instancia).
        val gamesScope = (screen as? Screen.Games)?.scope
        val gamesViewModel: GamesViewModel? = gamesScope?.let { s ->
            val container = appContainer()
            viewModel(key = s.toString(), factory = viewModelFactory { initializer { GamesViewModel(container, s) } })
        }
        val buttonMapping by (gamesViewModel?.buttonMapping ?: remember { MutableStateFlow(ButtonMapping.DEFAULT) }).collectAsState()
        // Si el modal de avance del scrapeo o Configuración (abierta desde su menú «Más») está encima, el del juego se desenfoca.
        val gameModalBlur by animateDpAsState(
            targetValue = if (scrapProgressOpen || settingsOpen) SettingsBackdropBlur else 0.dp,
            label = "gameModalUnderScrapBlur",
        )
        Box(modifier = Modifier.fillMaxSize().blur(gameModalBlur)) {
        GameModal(
            game = openGame,
            viewModel = gamesViewModel,
            buttonMapping = buttonMapping,
            onClose = { openGame = null },
            onStartScrap = { scrapGame, overwrite ->
                if (!scrapViewModel.startGame(scrapGame, overwrite)) {
                    Toast.makeText(context, "Ya hay un scrapeo en curso.", Toast.LENGTH_SHORT).show()
                }
                // Se muestra el avance en cualquier caso (el del lote nuevo, o el que ya corría).
                scrapProgressOpen = true
            },
            onOpenSystemSettings = { systemId ->
                settingsTarget = systemId
                onOpenSettings()
            },
            blocked = scrapProgressOpen || settingsOpen,
            scrapping = scrapping,
        )
        }

        // ── Modal de Configuración, encima de todo ───────────────────────────────────────────
        // Si hay un modal del scrapper encima, Configuración se desenfoca (si no, sus opciones se
        // transparentan por la cortina como fantasmas).
        val settingsBlur by animateDpAsState(
            targetValue = if (scrapLaunchOpen || scrapProgressOpen || saveCredentialsOpen) SettingsBackdropBlur else 0.dp,
            label = "settingsUnderScrapBlur",
        )
        Box(modifier = Modifier.fillMaxSize().blur(settingsBlur)) {
        SettingsModal(
            visible = settingsOpen,
            onClose = onCloseSettings,
            nestedModalOpen = scrapLaunchOpen || scrapProgressOpen || saveCredentialsOpen,
            onOpenScrapLaunch = {
                scrapLaunchOpen = true
                scrapViewModel.prepareLaunch()
            },
            onOpenScrapProgress = { scrapProgressOpen = true },
            onRequestSaveCredentials = { saveCredentialsOpen = true },
            // Abierto desde «Configuración» del menú de un juego: va directo a Sistemas, en el sistema de ese juego.
            contextSystem = settingsTarget ?: contextSystem,
            initialSection = if (settingsTarget != null) SettingsSection.Sistemas else null,
        )
        }

        // ── Modales del scrapper, encima de Configuración ────────────────────────────────────
        ScrapLaunchModal(
            visible = scrapLaunchOpen,
            viewModel = scrapViewModel,
            onClose = closeScrapLaunch,
            onStarted = {
                scrapLaunchOpen = false
                scrapProgressOpen = true
            },
        )
        ScrapProgressModal(visible = scrapProgressOpen, viewModel = scrapViewModel, onClose = { scrapProgressOpen = false })
        SaveCredentialsModal(
            visible = saveCredentialsOpen,
            onCancel = { saveCredentialsOpen = false },
            onAccept = {
                settingsViewModel.setSaveCredentialsInConfig(true)
                saveCredentialsOpen = false
            },
        )
        ExitConfirmModal(
            visible = exitConfirmOpen,
            onCancel = { exitConfirmOpen = false },
            onConfirm = {
                exitConfirmOpen = false
                activity?.finishAffinity()
            },
        )

        // ── Menús desplegables abiertos: lo último, encima de todo (también de los modales) ───────────────
        GinnyMenuHost(menuHost)
    }
    }
}

/** Reproduce el sonido de "volver" cuando [open] pasa de verdadero a falso (se cerró un modal o se volvió a Sistemas). */
@Composable
private fun BackSoundOnClose(open: Boolean) {
    val sound = LocalSoundManager.current
    var wasOpen by remember { mutableStateOf(open) }
    LaunchedEffect(open) {
        if (wasOpen && !open) sound?.playBackSound()
        wasOpen = open
    }
}

/** La Activity que hay detrás de un Context (el de Compose puede venir envuelto), o null. */
private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Duración del fundido entre Sistemas y Juegos. */
private const val ScreenTransitionMs = 180
