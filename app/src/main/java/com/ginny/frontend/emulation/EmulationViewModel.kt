package com.ginny.frontend.emulation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.ginny.frontend.audio.SoundManager
import com.ginny.frontend.data.LogicalButton
import com.ginny.frontend.data.model.SystemId
import com.ginny.frontend.ui.components.nextControllerControl

/** Qué pantalla del menú de pausa se ve. */
enum class PauseScreen { Main, Load, Exit, Shaders, Mapping }

/**
 * Estado y navegación del menú de pausa. Es una máquina de estados pura: [onButton] recibe los botones lógicos de Ginny
 * (ya traducidos con el `ButtonMapping`) y cambia el estado; lo que necesita el juego (guardar, cargar, salir, shader,
 * mapeo) lo pide a [actions], que implementa `EmulationActivity`. La interfaz (`ui/`) solo dibuja este estado.
 *
 * El «estado de la emulación» (pausada o no) y las animaciones NO viven aquí: [shown] es solo «el menú debe verse»; la
 * animación de entrada/salida la lleva `PauseOverlay` y, al terminar la de salida, avisa a la Activity para reanudar.
 */
class EmulationViewModel : ViewModel() {

    interface Actions {
        /** Guarda una partida nueva (con la fecha de ahora). */
        fun saveGame()

        /** Carga la partida guardada con ese id. */
        fun loadGame(id: String)
        fun exitGame(saveState: Boolean)

        /** Aplica el shader al juego (vista previa en vivo); no lo guarda. */
        fun previewShader(shader: GameShader)

        /** Guarda el shader elegido para el sistema. */
        fun saveShader(shader: GameShader)

        /** Guarda los controles del juego del sistema. */
        fun saveMapping(mapping: RetroPadMapping)
    }

    var actions: Actions? = null
    var sound: SoundManager? = null

    /** SHA-256 del core en uso: para avisar si un estado lo creó otra versión del core. */
    var currentCoreSha: String = ""

    var gameTitle by mutableStateOf("")

    /** El menú debe verse (objetivo de la animación). */
    var shown by mutableStateOf(false)
        private set
    var screen by mutableStateOf(PauseScreen.Main)
        private set
    var mainIndex by mutableIntStateOf(0)
        private set

    /** Partida resaltada en Cargar (posición en [saves]). */
    var saveIndex by mutableIntStateOf(0)
        private set
    var exitIndex by mutableIntStateOf(0)
        private set

    /** Las partidas guardadas del juego, de la más reciente a la más antigua (hasta [SaveStateRepository.MAX_SAVES]). */
    var saves by mutableStateOf<List<SavedGame>>(emptyList())

    /** Aviso breve de abajo («Partida guardada: 19/12/2026 19:37»). */
    var message by mutableStateOf<String?>(null)
        private set

    /** Partida de otro core que ya se avisó: si se vuelve a elegir, se carga de todos modos. */
    private var warnedSaveId: String? = null

    // --- Shaders ---
    /** El shader que está guardado (y aplicado fuera de la vista previa). */
    var activeShader by mutableStateOf(GameShader.NONE)
    var shaderIndex by mutableIntStateOf(0)
        private set

    // --- Definir botones ---
    /** El sistema que se está jugando (decide los nombres y los íconos de los botones). */
    var mappingSystem by mutableStateOf<SystemId?>(null)
    var mappingButtons by mutableStateOf<List<RetroPadButton>>(emptyList())
    var retroMapping by mutableStateOf(RetroPadMapping.DEFAULT)

    /** El control del mando que tiene el cursor en el dibujo. */
    var mappingCursor by mutableStateOf(PhysicalControl.FACE_BOTTOM)
        private set

    /** El cursor está en «Restablecer», debajo del dibujo. */
    var resetFocused by mutableStateOf(false)
        private set

    /** El control cuyo botón se está eligiendo (null = se ve el dibujo). */
    var pickingControl by mutableStateOf<PhysicalControl?>(null)
        private set
    var pickerIndex by mutableIntStateOf(0)
        private set

    fun open() {
        screen = PauseScreen.Main
        mainIndex = 0
        warnedSaveId = null
        pickingControl = null
        shown = true
    }

    fun close() {
        shown = false
    }

    fun showMessage(text: String) {
        message = text
    }

    fun clearMessage() {
        message = null
    }

    /** Botón atrás del sistema: igual que B. */
    fun onBack() {
        onButton(LogicalButton.B)
    }

    fun onButton(button: LogicalButton) {
        when (screen) {
            PauseScreen.Main -> onMainButton(button)
            PauseScreen.Load -> onSavesButton(button)
            PauseScreen.Exit -> onExitButton(button)
            PauseScreen.Shaders -> onShadersButton(button)
            PauseScreen.Mapping -> onMappingButton(button)
        }
    }

    // --- Menú principal ---------------------------------------------------------------------------------------

    private fun onMainButton(button: LogicalButton) {
        when (button) {
            LogicalButton.DPAD_UP -> moveMain(-1)
            LogicalButton.DPAD_DOWN -> moveMain(1)
            LogicalButton.A -> activateMain()
            LogicalButton.B -> { sound?.playBackSound(); close() }
            else -> Unit
        }
    }

    private fun moveMain(delta: Int) {
        val next = (mainIndex + delta).coerceIn(0, MainItems.lastIndex)
        if (next != mainIndex) { mainIndex = next; sound?.playFocusSound() }
    }

    /** Toque directo sobre una opción. */
    fun tapMain(index: Int) {
        mainIndex = index
        activateMain()
    }

    private fun activateMain() {
        sound?.playActivateSound()
        when (MainItems[mainIndex]) {
            MAIN_CONTINUE -> close()
            MAIN_BUTTONS -> {
                mappingCursor = PhysicalControl.FACE_BOTTOM
                resetFocused = false
                pickingControl = null
                screen = PauseScreen.Mapping
            }
            MAIN_SHADERS -> {
                shaderIndex = GameShader.entries.indexOf(activeShader).coerceAtLeast(0)
                screen = PauseScreen.Shaders
            }
            MAIN_SAVE -> actions?.saveGame() // siempre una partida nueva; si ya hay el máximo, se borra la más antigua
            MAIN_LOAD -> {
                saveIndex = 0
                warnedSaveId = null
                screen = PauseScreen.Load
            }
            MAIN_EXIT -> { exitIndex = 0; screen = PauseScreen.Exit }
        }
    }

    // --- Shaders (vista previa en vivo) -------------------------------------------------------------------------

    private fun onShadersButton(button: LogicalButton) {
        when (button) {
            LogicalButton.DPAD_UP -> moveShader(-1)
            LogicalButton.DPAD_DOWN -> moveShader(1)
            LogicalButton.A -> confirmShader()
            LogicalButton.B -> cancelShader()
            else -> Unit
        }
    }

    private fun moveShader(delta: Int) {
        val next = (shaderIndex + delta).coerceIn(0, GameShader.entries.lastIndex)
        if (next != shaderIndex) {
            shaderIndex = next
            sound?.playFocusSound()
            actions?.previewShader(GameShader.entries[next])
        }
    }

    /** Toque sobre un shader: lo muestra en vivo; un segundo toque (o A) lo confirma. */
    fun tapShader(index: Int) {
        if (index == shaderIndex) {
            confirmShader()
        } else {
            shaderIndex = index
            sound?.playFocusSound()
            actions?.previewShader(GameShader.entries[index])
        }
    }

    private fun confirmShader() {
        val shader = GameShader.entries[shaderIndex]
        sound?.playActivateSound()
        activeShader = shader
        actions?.saveShader(shader)
        screen = PauseScreen.Main
        message = "Shader: ${shader.label}"
    }

    /** B: se restaura el shader que había antes de la vista previa. */
    private fun cancelShader() {
        sound?.playBackSound()
        actions?.previewShader(activeShader)
        screen = PauseScreen.Main
    }

    // --- Definir botones ----------------------------------------------------------------------------------------

    /** Lo que se puede elegir para el control que se está asignando: los botones del sistema, «Analógico» (en un stick) y «Ninguno» (null). */
    val pickerOptions: List<RetroPadButton?>
        get() = buildList {
            addAll(mappingButtons)
            if (pickingControl?.stick != null) add(RetroPadButton.ANALOG)
            add(null)
        }

    private fun onMappingButton(button: LogicalButton) {
        if (pickingControl != null) {
            when (button) {
                LogicalButton.DPAD_UP -> movePicker(-1)
                LogicalButton.DPAD_DOWN -> movePicker(1)
                LogicalButton.A -> pick(pickerOptions.getOrNull(pickerIndex))
                LogicalButton.B -> { sound?.playBackSound(); pickingControl = null }
                else -> Unit
            }
            return
        }
        when (button) {
            LogicalButton.DPAD_UP -> moveCursor(0, -1)
            LogicalButton.DPAD_DOWN -> moveCursor(0, 1)
            LogicalButton.DPAD_LEFT -> moveCursor(-1, 0)
            LogicalButton.DPAD_RIGHT -> moveCursor(1, 0)
            LogicalButton.A -> activateMapping()
            LogicalButton.B -> { sound?.playBackSound(); screen = PauseScreen.Main }
            else -> Unit
        }
    }

    /** Mueve el cursor del dibujo hacia una dirección; desde los controles de abajo, baja a «Restablecer». */
    private fun moveCursor(dx: Int, dy: Int) {
        if (resetFocused) {
            if (dy < 0) { resetFocused = false; sound?.playFocusSound() }
            return
        }
        val next = nextControllerControl(mappingCursor, dx, dy)
        when {
            next != null -> { mappingCursor = next; sound?.playFocusSound() }
            dy > 0 -> { resetFocused = true; sound?.playFocusSound() }
        }
    }

    private fun movePicker(delta: Int) {
        val next = (pickerIndex + delta).coerceIn(0, (pickerOptions.size - 1).coerceAtLeast(0))
        if (next != pickerIndex) { pickerIndex = next; sound?.playFocusSound() }
    }

    /** Toque directo sobre un control del dibujo. */
    fun tapControl(control: PhysicalControl) {
        mappingCursor = control
        resetFocused = false
        activateMapping()
    }

    /** Toque directo sobre una opción de la lista de botones. */
    fun tapPick(index: Int) {
        pickerIndex = index
        pick(pickerOptions.getOrNull(index))
    }

    /** Toque directo sobre «Restablecer». */
    fun tapReset() {
        resetFocused = true
        activateMapping()
    }

    private fun activateMapping() {
        sound?.playActivateSound()
        if (resetFocused) {
            retroMapping = retroMapping.reset()
            actions?.saveMapping(retroMapping)
            message = "Controles restablecidos"
            return
        }
        val current = retroMapping.buttonFor(mappingCursor)
        pickingControl = mappingCursor
        pickerIndex = pickerOptions.indexOf(current).takeIf { it >= 0 } ?: 0
    }

    /** El botón elegido (null = ninguno) queda asignado al control del cursor. */
    private fun pick(button: RetroPadButton?) {
        val control = pickingControl ?: return
        retroMapping = retroMapping.assign(control.keyCode(retroMapping.layout), button)
        actions?.saveMapping(retroMapping)
        sound?.playActivateSound()
        pickingControl = null
    }

    // --- Cargar (cuadrícula de partidas: SaveColumns columnas, la más reciente primero) -----------------------------

    private fun onSavesButton(button: LogicalButton) {
        when (button) {
            LogicalButton.DPAD_LEFT -> moveSave(-1)
            LogicalButton.DPAD_RIGHT -> moveSave(1)
            LogicalButton.DPAD_UP -> moveSave(-SaveColumns)
            LogicalButton.DPAD_DOWN -> moveSave(SaveColumns)
            LogicalButton.A -> activateSave()
            LogicalButton.B -> { sound?.playBackSound(); screen = PauseScreen.Main }
            else -> Unit
        }
    }

    private fun moveSave(delta: Int) {
        val next = saveIndex + delta
        if (next in saves.indices && next != saveIndex) {
            saveIndex = next
            warnedSaveId = null
            sound?.playFocusSound()
        }
    }

    /** Toque directo sobre una partida. */
    fun tapSave(index: Int) {
        if (index !in saves.indices) return
        saveIndex = index
        activateSave()
    }

    private fun activateSave() {
        val save = saves.getOrNull(saveIndex) ?: return
        val otherCore = save.coreSha.isNotEmpty() && currentCoreSha.isNotEmpty() && save.coreSha != currentCoreSha
        if (otherCore && warnedSaveId != save.id) {
            warnedSaveId = save.id
            message = "Esta partida la guardó otra versión del core; puede no cargar. Pulsa A otra vez para intentarlo."
            sound?.playFocusSound()
            return
        }
        sound?.playActivateSound()
        actions?.loadGame(save.id)
    }

    // --- Salir ------------------------------------------------------------------------------------------------

    private fun onExitButton(button: LogicalButton) {
        when (button) {
            LogicalButton.DPAD_LEFT -> moveExit(-1)
            LogicalButton.DPAD_RIGHT -> moveExit(1)
            LogicalButton.A -> activateExit()
            LogicalButton.B -> { sound?.playBackSound(); screen = PauseScreen.Main }
            else -> Unit
        }
    }

    private fun moveExit(delta: Int) {
        val next = (exitIndex + delta).coerceIn(0, ExitOptions.lastIndex)
        if (next != exitIndex) { exitIndex = next; sound?.playFocusSound() }
    }

    /** Toque directo sobre un botón del modal de salida. */
    fun tapExit(index: Int) {
        exitIndex = index
        activateExit()
    }

    private fun activateExit() {
        sound?.playActivateSound()
        when (exitIndex) {
            0 -> actions?.exitGame(saveState = true)
            1 -> actions?.exitGame(saveState = false)
            else -> screen = PauseScreen.Main
        }
    }

    companion object {
        private const val MAIN_CONTINUE = "Continuar"
        private const val MAIN_BUTTONS = "Definir botones"
        private const val MAIN_SHADERS = "Shaders"
        private const val MAIN_SAVE = "Guardar"
        private const val MAIN_LOAD = "Cargar"
        private const val MAIN_EXIT = "Salir"

        val MainItems = listOf(MAIN_CONTINUE, MAIN_BUTTONS, MAIN_SHADERS, MAIN_SAVE, MAIN_LOAD, MAIN_EXIT)
        val ExitOptions = listOf("Sí", "No", "Cancelar")
        const val SaveColumns = 5
    }
}
