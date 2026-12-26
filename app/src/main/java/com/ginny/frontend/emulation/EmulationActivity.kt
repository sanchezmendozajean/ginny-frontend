package com.ginny.frontend.emulation

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PixelCopy
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.ginny.frontend.GinnyApplication
import com.ginny.frontend.audio.SoundManager
import com.ginny.frontend.data.ButtonMapping
import com.ginny.frontend.data.SettingsRepository
import com.ginny.frontend.data.LogicalButton
import com.ginny.frontend.data.model.ButtonLayout
import com.ginny.frontend.data.model.GameEntry
import com.ginny.frontend.data.model.SystemCatalog
import com.ginny.frontend.data.model.SystemId
import com.ginny.frontend.emulation.ui.PauseOverlay
import com.ginny.frontend.ui.components.LocalButtonLayout
import com.ginny.frontend.ui.theme.GinnyTheme
import com.ginny.frontend.ui.util.LocalSoundManager
import android.opengl.GLSurfaceView
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.Variable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.ginny.frontend.util.AllFilesAccess
import com.ginny.frontend.util.SafUtils
import java.io.File
import java.io.IOException

/**
 * Pantalla de juego de la emulación integrada: una [GLRetroView] (LibretroDroid) a pantalla completa con el core de
 * libretro que viene en el APK, y encima el menú de pausa de Ginny ([PauseOverlay]).
 *
 * - **Entrada**: con el juego en marcha, el gamepad va al core según el [RetroPadMapping] del sistema (configurable en
 *   «Definir botones»).
 *   Con el menú abierto no llega nada al core: las teclas navegan la interfaz con el `ButtonMapping` de Ginny.
 * - **Pausa**: el botón Atrás del sistema o el botón Mode (si el dispositivo lo envía); una combinación de botones solo
 *   si el usuario la elige en Configuración ([PauseHotkeyPreset]). Se congela la emulación, se silencia el audio y se
 *   captura el frame para la miniatura del save state. LibretroDroid 0.14.0 no tiene un «pausar» público: se usa
 *   `frameSpeed = 0` (el hilo de dibujo sigue vivo, no se ejecuta ningún frame del core y se repinta el último), así
 *   serializar estados y capturar siguen funcionando. Ver docs/architecture.md.
 * - **SRAM**: se guarda en [onPause] **antes** de `super.onPause()`: con la vista ya pausada, el hilo de emulación no
 *   atiende `serializeSRAM` y la llamada se bloquearía.
 */
class EmulationActivity : ComponentActivity(), EmulationViewModel.Actions {

    private val vm: EmulationViewModel by viewModels()
    private lateinit var sound: SoundManager
    private var buttonMapping: ButtonMapping = ButtonMapping.DEFAULT

    private var retroView by mutableStateOf<GLRetroView?>(null)
    /** El core activo renderiza con la GPU: la pausa detiene el repintado de la vista en lugar de usar solo frameSpeed. */
    private var hardwareRendered = false

    /** True cuando el core ya dibujó su primer frame: antes no hay juego cargado y no se puede pedir estado ni SRAM. */
    @Volatile private var gameReady = false
    private var sramFile: File? = null
    private val romCacheDir get() = File(cacheDir, "rom")
    private var saveStates: SaveStateRepository? = null
    private var userSync: UserSaveSync? = null
    private var statesDir: File? = null
    private var gameBaseName: String = ""
    private var coreId = ""

    /** La emulación está congelada por nuestra pausa (frameSpeed 0 + audio apagado). */
    private var emulationPaused = false
    private var pauseOnResume = false

    /** Captura del frame del instante de la pausa: es la miniatura del estado que se guarde. */
    @Volatile private var pendingShot: Bitmap? = null

    private val handler = Handler(Looper.getMainLooper())
    private var hotkey = PauseHotkey(emptySet())
    private var retroMapping = RetroPadMapping.DEFAULT
    private var systemId: SystemId? = null
    private lateinit var settings: SettingsRepository
    private lateinit var coreRepository: CoreRepository
    private lateinit var coreGuard: CoreLaunchGuard

    /** El core dio un error al cargar: la marca de «arrancando con core importado» se conserva para avisar al volver. */
    private var coreError = false

    /**
     * Qué botón del RetroPad (o botón virtual) mantiene pulsado cada «fuente»: una tecla física o una dirección de stick
     * digitalizada. Un botón sigue pulsado mientras alguna fuente lo mantenga (el mismo botón puede estar en varios controles).
     */
    private val buttonSources = HashMap<RetroPadButton, MutableSet<Int>>()

    /** Con qué botón se pulsó cada fuente (el mapeo no cambia mientras se juega, pero así la suelta siempre coincide). */
    private val sourceButton = HashMap<Int, RetroPadButton>()

    /** Stick derecho: lo que manda el stick físico y lo que piden los botones C del Nintendo 64 (se envía uno u otro). */
    private var physicalRight = Pair(0f, 0f)
    private var virtualRight = Pair(0f, 0f)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)

        // Esta Activity corre en el proceso `:emu`: no hay AppContainer allí, solo EmulationEnv (ver EmulationProcess).
        val env = (application as GinnyApplication).emulationEnv
        EmulationProcess.onGameStarted()
        settings = env.settingsRepository
        coreRepository = env.coreRepository
        coreGuard = env.coreLaunchGuard
        // Solo efectos de sonido del menú: la música de Ginny no debe sonar durante el juego.
        sound = SoundManager(this, env.settingsRepository, env.musicRepository, lifecycleScope, withMusic = false)
        sound.start()
        vm.sound = sound
        vm.actions = this
        vm.gameTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        lifecycleScope.launch { env.settingsRepository.buttonMapping.collect { buttonMapping = it } }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (vm.shown) vm.onBack() else pauseGame()
            }
        })

        setContent {
            GinnyTheme(settingsRepository = env.settingsRepository) {
                val layout by env.settingsRepository.buttonLayout.collectAsState(initial = ButtonLayout.YX_BA)
                CompositionLocalProvider(LocalButtonLayout provides layout, LocalSoundManager provides sound) {
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        retroView?.let { view -> AndroidView(factory = { view }, modifier = Modifier.fillMaxSize()) }
                        PauseOverlay(vm = vm, onHidden = ::onOverlayHidden)
                    }
                }
            }
        }
        startGame()
    }

    private fun startGame() {
        val romUri = intent.data
        val systemId = intent.getStringExtra(EXTRA_SYSTEM)?.let { name -> runCatching { SystemId.valueOf(name) }.getOrNull() }
        val core = intent.getStringExtra(EXTRA_CORE)?.let(InternalCores::byId)
        val romFileName = intent.getStringExtra(EXTRA_FILE_NAME)
        hardwareRendered = core?.hardwareRendered == true
        if (romUri == null || systemId == null || core == null || romFileName == null) {
            fail("Faltan datos para iniciar el juego")
            return
        }
        // Juegos de CD y arcade: no se cargan en memoria ni se copian; el core los lee por su ruta real (así encuentra el
        // romset padre y la BIOS junto al juego, y no se duplican archivos de cientos de MB).
        val cdPath: File? = if (InternalCores.needsRealPath(systemId, romFileName)) {
            if (!AllFilesAccess.granted()) {
                fail("Este juego necesita el permiso «Acceso a todos los archivos» (ajustes de Android > Apps > Ginny)")
                return
            }
            val real = SafUtils.realPathOrNull(romUri)?.let(::File)
            if (real == null || !real.canRead()) {
                fail("No se pudo leer el juego por su ruta. Debe estar en el almacenamiento interno o en una tarjeta SD")
                return
            }
            real
        } else null
        val corePath = coreRepository.resolve(core)
        if (!corePath.isFile) {
            fail("El core ${core.displayName} no está instalado. Descárgalo en Configuración > Cores")
            return
        }
        coreId = core.id
        // Un core puede fallar o cerrar el proceso: se anota antes de cargar y se borra con el primer frame.
        coreGuard.markStarting(core.id)
        this.systemId = systemId

        val gameBase = romFileName.substringBeforeLast('.')
        val saves = File(getExternalFilesDir(null), "saves/${systemId.folderName}").apply { mkdirs() }
        val system = File(getExternalFilesDir(null), "bios").apply { mkdirs() }
        val sram = File(saves, "$gameBase.srm")
        sramFile = sram
        val states = File(getExternalFilesDir(null), "states/${systemId.folderName}/$gameBase")
        saveStates = SaveStateRepository(states)
        statesDir = states
        gameBaseName = gameBase
        val sync = UserSaveSync(applicationContext, settings)
        userSync = sync

        lifecycleScope.launch {
            val prepared = runCatching {
                withContext(Dispatchers.IO) {
                    // Lo más nuevo de la Carpeta de Usuario (p. ej. traído por Syncthing) pasa a la copia local.
                    sync.pull(systemId, gameBase, saves, states)
                    sync.pushNewer(systemId, gameBase, saves, states)
                    vm.currentCoreSha = CoreRepository.sha256(corePath)
                    saveStates?.list()?.let { vm.saves = it }
                    // Se deja en cacheDir y se carga por ruta: hay cores (FCEUmm) que exigen una ruta real y rechazan los bytes
                    // (libretro: need_fullpath), y los que aceptan bytes también leen bien de un archivo. Se conserva el
                    // nombre y la extensión originales, que algunos cores usan para reconocer el formato.
                    val gameFile = if (cdPath != null) {
                        // La BIOS de un CD (p. ej. syscard3.pce) viene de la carpeta BIOS de la Carpeta de Usuario; en los
                        // arcade la BIOS (neogeo.zip) va junto a los juegos y no se comprueba aquí.
                        sync.pullBios(system)
                        // Flycast busca su BIOS en <sistema>/dc/ (dc_boot.bin, naomi.zip, awbios.zip...).
                        if (core.id == "flycast") copyBiosToDc(system)
                        InternalCores.missingCdBios(systemId, system)?.let { throw IOException(it) }
                        cdPath
                    } else {
                        val rom = RomLoader.load(this@EmulationActivity, romUri, romFileName, SystemCatalog.byId.getValue(systemId).romExtensions)
                        File(romCacheDir.apply { deleteRecursively(); mkdirs() }, rom.fileName).also { it.writeBytes(rom.bytes) }
                    }
                    gameFile to sram.takeIf { it.isFile }?.readBytes()
                }
            }
            // Preferencias del juego integrado para este sistema: shader, controles y hotkey de pausa.
            val shader = settings.emulationShaderFor(systemId).first()
            retroMapping = settings.retroPadMappingFor(systemId).first()
            val preset = settings.emulationHotkey.first()
            hotkey = PauseHotkey(preset.keys)
            vm.activeShader = shader
            vm.retroMapping = retroMapping
            vm.mappingSystem = systemId
            vm.mappingButtons = RetroPadMapping.buttonsFor(systemId)
            val (romFile, sramBytes) = prepared.getOrElse { e ->
                Log.e(TAG, "No se pudo leer el ROM", e)
                fail("No se pudo abrir el juego: ${e.message ?: e.javaClass.simpleName}")
                return@launch
            }

            val data = GLRetroViewData(this@EmulationActivity).apply {
                coreFilePath = corePath.absolutePath
                gameFilePath = romFile.absolutePath
                systemDirectory = system.absolutePath
                savesDirectory = saves.absolutePath
                saveRAMState = sramBytes
                // mGBA pinta por defecto los marcos de Super Game Boy en los juegos de GB/GBC; aquí se quitan.
                if (core.id == "mgba") variables = arrayOf(Variable("mgba_sgb_borders", "OFF"))
                this.shader = shader.config
            }
            val view = GLRetroView(this@EmulationActivity, data)
            lifecycle.addObserver(view)
            lifecycleScope.launch {
                view.getGLRetroErrors().collect { code ->
                    coreError = true
                    fail("El core falló (código $code)")
                }
            }
            lifecycleScope.launch {
                view.getGLRetroEvents().collect { event ->
                    if (event == GLRetroView.GLRetroEvents.FrameRendered && !gameReady) {
                        gameReady = true
                        coreGuard.clear() // el core arrancó bien
                    }
                }
            }
            retroView = view
        }
    }

    private fun fail(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }

    // --- Pausa --------------------------------------------------------------------------------------------------

    /**
     * Congela el juego en este instante, toma la captura y muestra el menú. [captureDelayMs] > 0 espera un poco antes
     * de capturar (al volver de segundo plano la superficie tarda en dibujar el primer frame).
     */
    private fun pauseGame(captureDelayMs: Long = 0) {
        val view = retroView ?: return
        if (!gameReady || vm.shown) return
        releaseInputs(view)
        menuAxisX = 0
        menuAxisY = 0
        emulationPaused = true
        view.frameSpeed = 0
        view.audioEnabled = false
        // Un core con render por GPU dibuja dentro de retro_run: con frameSpeed 0 no repinta y el último buffer queda
        // indefinido. Se detiene el repintado de la vista y el compositor conserva el último frame (y PixelCopy lo lee).
        if (hardwareRendered) view.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        pendingShot = null
        if (captureDelayMs > 0) handler.postDelayed({ captureFrame(view) }, captureDelayMs) else captureFrame(view)
        vm.open()
        sound.playOpenModalSound()
        lifecycleScope.launch {
            saveStates?.let { repo -> vm.saves = withContext(Dispatchers.IO) { repo.list() } }
        }
    }

    /** Reanuda cuando el juego ya está visible otra vez (lo llama el overlay al terminar la animación de salida). */
    private fun onOverlayHidden() {
        if (!emulationPaused || vm.shown) return
        val view = retroView ?: return
        emulationPaused = false
        view.frameSpeed = 1
        view.audioEnabled = true
        if (hardwareRendered) view.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
    }

    /** Copia los archivos de [system] a `[system]/dc/`, la carpeta donde Flycast busca su BIOS. */
    private fun copyBiosToDc(system: File) {
        val dc = File(system, "dc").apply { mkdirs() }
        system.listFiles()?.filter { it.isFile }?.forEach { f ->
            val target = File(dc, f.name)
            if (!target.isFile || target.lastModified() < f.lastModified()) f.copyTo(target, overwrite = true)
        }
    }

    /** Suelta todo lo que el core crea pulsado, para que el juego no se quede con un botón «atascado» al pausar. */
    private fun releaseInputs(view: GLRetroView) {
        buttonSources.keys.filter { !it.isVirtual }.forEach { view.sendKeyEvent(KeyEvent.ACTION_UP, it.retroKeyCode, 0) }
        buttonSources.clear()
        sourceButton.clear()
        physicalRight = Pair(0f, 0f)
        virtualRight = Pair(0f, 0f)
        view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, 0f, 0f, 0)
        view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, 0f, 0f, 0)
        view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, 0f, 0f, 0)
    }

    /** Copia la superficie del juego (sin el menú) a un bitmap a la mitad de resolución. */
    private fun captureFrame(view: GLRetroView) {
        if (view.width <= 0 || view.height <= 0) return
        val bitmap = Bitmap.createBitmap(view.width / 2, view.height / 2, Bitmap.Config.ARGB_8888)
        runCatching {
            PixelCopy.request(view, bitmap, { result -> if (result == PixelCopy.SUCCESS) pendingShot = bitmap }, handler)
        }.onFailure { Log.w(TAG, "No se pudo capturar el frame", it) }
    }

    // --- Acciones del menú (EmulationViewModel.Actions) -------------------------------------------------------------

    override fun saveGame() {
        val view = retroView ?: return
        val repo = saveStates ?: return
        val sha = vm.currentCoreSha
        lifecycleScope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching { repo.write(view.serializeState(), pendingShot, coreId, sha) }
                    .onFailure { Log.e(TAG, "No se pudo guardar el estado", it) }
                    .getOrNull()
            }
            if (result != null) pushSaveToUserFolder(result)
            vm.saves = withContext(Dispatchers.IO) { repo.list() }
            vm.showMessage(
                if (result == null) "No se pudo guardar la partida"
                else "Partida guardada: ${formatSaveDate(result.savedAtMillis)}" +
                    if (result.evictedIds.isNotEmpty()) " (se borró la más antigua)" else "",
            )
        }
    }

    override fun loadGame(id: String) {
        val view = retroView ?: return
        val repo = saveStates ?: return
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.Default) {
                val bytes = repo.readState(id) ?: return@withContext false
                runCatching { view.unserializeState(bytes) }
                    .onFailure { Log.e(TAG, "No se pudo cargar el estado", it) }
                    .getOrDefault(false)
            }
            if (ok) vm.close() else vm.showMessage("No se pudo cargar la partida")
        }
    }

    override fun previewShader(shader: GameShader) {
        retroView?.shader = shader.config
    }

    override fun saveShader(shader: GameShader) {
        val system = systemId ?: return
        EmulationPrefsBridge.sendShader(this, system, shader)
    }

    override fun saveMapping(mapping: RetroPadMapping) {
        retroMapping = mapping
        val system = systemId ?: return
        EmulationPrefsBridge.sendMapping(this, system, mapping)
    }

    override fun exitGame(saveState: Boolean) {
        val view = retroView
        val repo = saveStates
        if (!saveState || view == null || repo == null) {
            finish()
            return
        }
        val sha = vm.currentCoreSha
        lifecycleScope.launch {
            withContext(Dispatchers.Default) {
                runCatching { repo.write(view.serializeState(), pendingShot, coreId, sha) }
                    .onSuccess { pushSaveToUserFolder(it) }
                    .onFailure { Log.e(TAG, "No se pudo guardar el estado de salida", it) }
            }
            finish()
        }
    }

    // --- Entrada ------------------------------------------------------------------------------------------------

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN

        if (code == KeyEvent.KEYCODE_BUTTON_MODE) {
            if (down && !vm.shown) pauseGame()
            return true
        }
        if (code !in GAMEPAD_KEYS && retroMapping.buttonForKeyCode(code) == null) return super.dispatchKeyEvent(event)

        val hotkeyCompleted = hotkey.onKey(code, down)

        if (vm.shown) {
            // Menú abierto: nada llega al core; las teclas navegan la interfaz de Ginny.
            if (down) {
                val button = buttonMapping.buttonForKeyCode(code)
                val isDpad = button == LogicalButton.DPAD_UP || button == LogicalButton.DPAD_DOWN ||
                    button == LogicalButton.DPAD_LEFT || button == LogicalButton.DPAD_RIGHT
                if (button != null && (event.repeatCount == 0 || isDpad)) vm.onButton(button)
            }
            return true
        }
        if (hotkeyCompleted) {
            // La tecla que completa la combinación no se envía al core; la primera ya se envió y pauseGame() la suelta.
            pauseGame()
            return true
        }
        val view = retroView ?: return true
        if (event.repeatCount == 0) {
            val button = retroMapping.buttonForKeyCode(code) ?: return true // tecla sin asignar
            val port = ((event.device?.controllerNumber ?: 1) - 1).coerceAtLeast(0)
            if (down) pressButton(view, code, button, port) else releaseSource(view, code, port)
        }
        return true
    }

    /** Una fuente (tecla o dirección de stick) pulsa [button]. Pasa al core solo cuando es la primera que lo pulsa. */
    private fun pressButton(view: GLRetroView, source: Int, button: RetroPadButton, port: Int) {
        val previous = sourceButton[source]
        if (previous == button) return
        if (previous != null) releaseSource(view, source, port)
        sourceButton[source] = button
        val sources = buttonSources.getOrPut(button) { mutableSetOf() }
        val first = sources.isEmpty()
        sources.add(source)
        if (first) sendButton(view, button, down = true, port = port)
    }

    /** La fuente suelta lo que tenía pulsado; el botón se suelta en el core cuando ya no queda ninguna fuente que lo pulse. */
    private fun releaseSource(view: GLRetroView, source: Int, port: Int) {
        val button = sourceButton.remove(source) ?: return
        val sources = buttonSources[button] ?: return
        sources.remove(source)
        if (sources.isEmpty()) {
            buttonSources.remove(button)
            sendButton(view, button, down = false, port = port)
        }
    }

    private fun sendButton(view: GLRetroView, button: RetroPadButton, down: Boolean, port: Int) {
        when {
            button == RetroPadButton.ANALOG -> Unit // solo tiene sentido en un stick; ahí no se digitaliza
            button.isVirtual -> updateCButtons(view, port)
            else -> view.sendKeyEvent(if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, button.retroKeyCode, port)
        }
    }

    /** Los botones C del Nintendo 64 se envían como el stick derecho empujado a fondo: el core lee ese stick como los C. */
    private fun updateCButtons(view: GLRetroView, port: Int) {
        fun held(button: RetroPadButton) = if (button in buttonSources) 1f else 0f
        virtualRight = Pair(held(RetroPadButton.C_RIGHT) - held(RetroPadButton.C_LEFT), held(RetroPadButton.C_DOWN) - held(RetroPadButton.C_UP))
        sendRightStick(view, port)
    }

    private fun sendRightStick(view: GLRetroView, port: Int) {
        val (x, y) = if (virtualRight.first != 0f || virtualRight.second != 0f) virtualRight else physicalRight
        view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, x, y, port)
    }

    /**
     * Un stick. Si sus cuatro direcciones están en «Analógico» (lo normal), el movimiento pasa al core tal cual. Si el
     * usuario asignó alguna a un botón, el stick deja de ser analógico y cada dirección empujada a más de la mitad
     * pulsa su botón.
     */
    private fun handleStick(view: GLRetroView, stick: Stick, x: Float, y: Float, port: Int) {
        val layout = retroMapping.layout
        fun source(direction: StickDirection) = PhysicalControl.stickControl(stick, direction).keyCode(layout)
        if (retroMapping.isAnalogPassthrough(stick)) {
            StickDirection.entries.forEach { releaseSource(view, source(it), port) }
            if (stick == Stick.LEFT) {
                view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, x, y, port)
            } else {
                physicalRight = Pair(x, y)
                sendRightStick(view, port)
            }
            return
        }
        if (stick == Stick.LEFT) {
            view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, 0f, 0f, port)
        } else {
            physicalRight = Pair(0f, 0f)
            sendRightStick(view, port)
        }
        fun direction(direction: StickDirection, active: Boolean) {
            val button = retroMapping.stickButton(stick, direction)
            if (active && button != null && button != RetroPadButton.ANALOG) pressButton(view, source(direction), button, port)
            else releaseSource(view, source(direction), port)
        }
        direction(StickDirection.UP, y < -AXIS_THRESHOLD)
        direction(StickDirection.DOWN, y > AXIS_THRESHOLD)
        direction(StickDirection.LEFT, x < -AXIS_THRESHOLD)
        direction(StickDirection.RIGHT, x > AXIS_THRESHOLD)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val isJoystick = event.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
        if (!isJoystick || event.action != MotionEvent.ACTION_MOVE) return super.dispatchGenericMotionEvent(event)
        if (vm.shown) {
            // Con el menú abierto, la cruceta (hat) o el stick izquierdo navegan el menú. Si no se atendieran aquí, el
            // sistema los convertiría en teclas DPAD solo cuando nadie consume el evento, y este método lo consume.
            navigateMenuWithAxes(event)
            return true
        }
        val view = retroView
        if (view != null) {
            val port = ((event.device?.controllerNumber ?: 1) - 1).coerceAtLeast(0)
            view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, event.getAxisValue(MotionEvent.AXIS_HAT_X), event.getAxisValue(MotionEvent.AXIS_HAT_Y), port)
            handleStick(view, Stick.LEFT, event.getAxisValue(MotionEvent.AXIS_X), event.getAxisValue(MotionEvent.AXIS_Y), port)
            handleStick(view, Stick.RIGHT, event.getAxisValue(MotionEvent.AXIS_Z), event.getAxisValue(MotionEvent.AXIS_RZ), port)
        }
        return true
    }

    private var menuAxisX = 0
    private var menuAxisY = 0

    /** Convierte los ejes de cruceta / stick en pulsaciones de cruceta del menú (una por cada cambio de dirección). */
    private fun navigateMenuWithAxes(event: MotionEvent) {
        fun direction(value: Float) = when {
            value > AXIS_THRESHOLD -> 1
            value < -AXIS_THRESHOLD -> -1
            else -> 0
        }
        val x = direction(event.getAxisValue(MotionEvent.AXIS_HAT_X)).takeIf { it != 0 } ?: direction(event.getAxisValue(MotionEvent.AXIS_X))
        val y = direction(event.getAxisValue(MotionEvent.AXIS_HAT_Y)).takeIf { it != 0 } ?: direction(event.getAxisValue(MotionEvent.AXIS_Y))
        if (x != menuAxisX) {
            menuAxisX = x
            if (x != 0) vm.onButton(if (x > 0) LogicalButton.DPAD_RIGHT else LogicalButton.DPAD_LEFT)
        }
        if (y != menuAxisY) {
            menuAxisY = y
            if (y != 0) vm.onButton(if (y > 0) LogicalButton.DPAD_DOWN else LogicalButton.DPAD_UP)
        }
    }

    // --- Ciclo de vida y pantalla ---------------------------------------------------------------------------

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onResume() {
        super.onResume()
        // Si la app pasó a segundo plano con el juego en marcha, al volver se muestra el menú de pausa.
        if (pauseOnResume) {
            pauseOnResume = false
            pauseGame(captureDelayMs = 300)
        }
    }

    override fun onPause() {
        saveSram() // antes de super.onPause(): ver la nota de la clase
        if (gameReady && !vm.shown && !isFinishing) pauseOnResume = true
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        // Salir sin que el core diera error (ni se cayera el proceso) no es un fallo del core.
        if (!coreError) coreGuard.clear()
        vm.actions = null
        sound.release()
        val finishing = isFinishing
        if (finishing) romCacheDir.deleteRecursively()
        super.onDestroy()
        // El juego terminó: se cierra el proceso de la emulación (tras las copias pendientes a la Carpeta de Usuario).
        if (finishing) EmulationProcess.retire(userSync)
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    /** Escribe la SRAM del juego (las partidas guardadas dentro del propio juego) en `saves/<sistema>/<juego>.srm` y la copia a la Carpeta de Usuario. */
    private fun saveSram() {
        val view = retroView ?: return
        val file = sramFile ?: return
        if (!gameReady) return
        runCatching {
            val bytes = view.serializeSRAM()
            if (bytes.isEmpty()) return
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            systemId?.let { userSync?.pushSram(it, file) }
        }.onFailure { Log.e(TAG, "No se pudo guardar la SRAM", it) }
    }

    /**
     * Copia una partida recién guardada a la Carpeta de Usuario y borra de allí las más antiguas que se eliminaron al pasarse
     * del máximo (en segundo plano; ver [UserSaveSync]).
     */
    private fun pushSaveToUserFolder(result: SaveResult) {
        val system = systemId ?: return
        val dir = statesDir ?: return
        userSync?.pushStateSlot(system, gameBaseName, dir, result.id)
        result.evictedIds.forEach { userSync?.deleteStateSlot(system, gameBaseName, it) }
    }

    /** «19/12/2026 19:37»: como se muestra la fecha de una partida. */
    private fun formatSaveDate(millis: Long): String = SaveDates.format(millis)

    companion object {
        private const val TAG = "EmulationActivity"
        private const val EXTRA_SYSTEM = "ginny.system"
        private const val EXTRA_CORE = "ginny.core"
        private const val EXTRA_FILE_NAME = "ginny.romFileName"
        private const val EXTRA_TITLE = "ginny.title"
        private const val AXIS_THRESHOLD = 0.5f

        /** Teclas de gamepad que se reenvían al core (las mismas que reconoce LibretroDroid). */
        private val GAMEPAD_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR,
        )

        fun intent(context: Context, game: GameEntry, coreId: String): Intent =
            Intent(context, EmulationActivity::class.java).apply {
                data = game.romUri
                putExtra(EXTRA_SYSTEM, game.systemId.name)
                putExtra(EXTRA_CORE, coreId)
                putExtra(EXTRA_FILE_NAME, game.romFileName)
                putExtra(EXTRA_TITLE, game.displayName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
    }
}
