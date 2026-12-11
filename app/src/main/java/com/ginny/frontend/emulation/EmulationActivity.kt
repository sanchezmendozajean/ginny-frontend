package com.ginny.frontend.emulation

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import com.ginny.frontend.data.model.GameEntry
import com.ginny.frontend.data.model.SystemCatalog
import com.ginny.frontend.data.model.SystemId
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Pantalla de juego de la emulación integrada (fase 1): una [GLRetroView] (LibretroDroid) a pantalla completa con el
 * core de libretro que viene en el APK. Lee el ROM por SAF, carga/guarda la SRAM del juego y reenvía el gamepad.
 *
 * Provisional hasta la fase 2 (menú de pausa): se sale con el botón Atrás del sistema, con el botón Mode (si el
 * dispositivo lo envía) o manteniendo Select + Start un segundo.
 *
 * La emulación es propia de esta Activity: [GLRetroView] se enlaza a su ciclo de vida (crear/pausar/reanudar/destruir
 * el core). Por eso la SRAM se guarda en [onPause] **antes** de `super.onPause()`: con la vista ya pausada, el hilo
 * de emulación no atiende la petición y `serializeSRAM` se quedaría esperando.
 */
class EmulationActivity : ComponentActivity() {

    private var retroView by mutableStateOf<GLRetroView?>(null)

    /** True cuando el core ya dibujó su primer frame: antes no hay juego cargado y no se puede pedir la SRAM. */
    @Volatile private var gameReady = false
    private var sramFile: File? = null

    private val handler = Handler(Looper.getMainLooper())
    private var selectDown = false
    private var startDown = false
    private val exitHoldRunnable = Runnable { finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = finish()
        })
        setContent {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                retroView?.let { view -> AndroidView(factory = { view }, modifier = Modifier.fillMaxSize()) }
            }
        }
        startGame()
    }

    private fun startGame() {
        val romUri = intent.data
        val systemId = intent.getStringExtra(EXTRA_SYSTEM)?.let { name -> runCatching { SystemId.valueOf(name) }.getOrNull() }
        val core = intent.getStringExtra(EXTRA_CORE)?.let(InternalCores::byId)
        val romFileName = intent.getStringExtra(EXTRA_FILE_NAME)
        if (romUri == null || systemId == null || core == null || romFileName == null) {
            fail("Faltan datos para iniciar el juego")
            return
        }
        val corePath = File(applicationInfo.nativeLibraryDir, core.soFileName)
        if (!corePath.isFile) {
            fail("El core ${core.displayName} no está incluido en esta versión de Ginny")
            return
        }

        val saves = File(getExternalFilesDir(null), "saves/${systemId.folderName}").apply { mkdirs() }
        val system = File(getExternalFilesDir(null), "bios").apply { mkdirs() }
        val sram = File(saves, "${romFileName.substringBeforeLast('.')}.srm")
        sramFile = sram

        lifecycleScope.launch {
            val prepared = runCatching {
                withContext(Dispatchers.IO) {
                    val rom = RomLoader.load(this@EmulationActivity, romUri, romFileName, SystemCatalog.byId.getValue(systemId).romExtensions)
                    rom to sram.takeIf { it.isFile }?.readBytes()
                }
            }
            val (rom, sramBytes) = prepared.getOrElse { e ->
                Log.e(TAG, "No se pudo leer el ROM", e)
                fail("No se pudo abrir el juego: ${e.message ?: e.javaClass.simpleName}")
                return@launch
            }

            val data = GLRetroViewData(this@EmulationActivity).apply {
                coreFilePath = corePath.absolutePath
                gameFileBytes = rom.bytes
                systemDirectory = system.absolutePath
                savesDirectory = saves.absolutePath
                saveRAMState = sramBytes
            }
            val view = GLRetroView(this@EmulationActivity, data)
            lifecycle.addObserver(view)
            lifecycleScope.launch { view.getGLRetroErrors().collect { code -> fail("El core falló (código $code)") } }
            lifecycleScope.launch {
                view.getGLRetroEvents().collect { event ->
                    if (event == GLRetroView.GLRetroEvents.FrameRendered) gameReady = true
                }
            }
            retroView = view
        }
    }

    private fun fail(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }

    // --- Entrada: gamepad → RetroPad ------------------------------------------------------------------------

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val view = retroView
        val code = event.keyCode

        if (code == KeyEvent.KEYCODE_BUTTON_MODE) {
            if (event.action == KeyEvent.ACTION_DOWN) finish()
            return true
        }
        if (code == KeyEvent.KEYCODE_BUTTON_SELECT || code == KeyEvent.KEYCODE_BUTTON_START) {
            val down = event.action == KeyEvent.ACTION_DOWN
            if (code == KeyEvent.KEYCODE_BUTTON_SELECT) selectDown = down else startDown = down
            handler.removeCallbacks(exitHoldRunnable)
            if (selectDown && startDown) handler.postDelayed(exitHoldRunnable, EXIT_HOLD_MS)
        }

        if (view != null && code in GAMEPAD_KEYS) {
            if (event.repeatCount == 0) {
                val port = ((event.device?.controllerNumber ?: 1) - 1).coerceAtLeast(0)
                view.sendKeyEvent(event.action, toRetroPadKey(code), port)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val view = retroView
        val isJoystick = event.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
        if (view != null && isJoystick && event.action == MotionEvent.ACTION_MOVE) {
            val port = ((event.device?.controllerNumber ?: 1) - 1).coerceAtLeast(0)
            view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, event.getAxisValue(MotionEvent.AXIS_HAT_X), event.getAxisValue(MotionEvent.AXIS_HAT_Y), port)
            view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, event.getAxisValue(MotionEvent.AXIS_X), event.getAxisValue(MotionEvent.AXIS_Y), port)
            view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, event.getAxisValue(MotionEvent.AXIS_Z), event.getAxisValue(MotionEvent.AXIS_RZ), port)
            return true
        }
        return super.dispatchGenericMotionEvent(event)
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

    override fun onPause() {
        handler.removeCallbacks(exitHoldRunnable)
        saveSram() // antes de super.onPause(): ver la nota de la clase
        super.onPause()
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    /** Escribe la SRAM del juego (las partidas guardadas dentro del propio juego) en `saves/<sistema>/<juego>.srm`. */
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
        }.onFailure { Log.e(TAG, "No se pudo guardar la SRAM", it) }
    }

    companion object {
        private const val TAG = "EmulationActivity"
        private const val EXTRA_SYSTEM = "ginny.system"
        private const val EXTRA_CORE = "ginny.core"
        private const val EXTRA_FILE_NAME = "ginny.romFileName"
        private const val EXIT_HOLD_MS = 1000L

        /** Teclas de gamepad que se reenvían al core (las mismas que reconoce LibretroDroid). */
        private val GAMEPAD_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR,
        )

        /**
         * LibretroDroid espera el layout RetroPad, que tiene A/B y X/Y intercambiados respecto a Android (el botón
         * de la derecha del mando es B en Android y A en RetroPad). Mapeo fijo de la fase 1; la fase 3 lo hace
         * configurable ([RetroPadMapping] en el plan).
         */
        private fun toRetroPadKey(keyCode: Int): Int = when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BUTTON_A
            KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_BUTTON_B
            KeyEvent.KEYCODE_BUTTON_X -> KeyEvent.KEYCODE_BUTTON_Y
            KeyEvent.KEYCODE_BUTTON_Y -> KeyEvent.KEYCODE_BUTTON_X
            else -> keyCode
        }

        fun intent(context: Context, game: GameEntry, coreId: String): Intent =
            Intent(context, EmulationActivity::class.java).apply {
                data = game.romUri
                putExtra(EXTRA_SYSTEM, game.systemId.name)
                putExtra(EXTRA_CORE, coreId)
                putExtra(EXTRA_FILE_NAME, game.romFileName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
    }
}
