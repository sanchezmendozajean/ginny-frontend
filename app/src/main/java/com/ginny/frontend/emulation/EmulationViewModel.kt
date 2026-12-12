package com.ginny.frontend.emulation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.ginny.frontend.audio.SoundManager
import com.ginny.frontend.data.LogicalButton

/** Qué pantalla del menú de pausa se ve. */
enum class PauseScreen { Main, Load, SavePick, Exit, Shaders, Mapping }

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
        fun saveToSlot(index: Int)
        fun loadSlot(index: Int)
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

    /** Slot resaltado en Cargar / Guardar en…: 0 = automático, 1..[SaveStateRepository.SLOT_COUNT]. */
    var slotIndex by mutableIntStateOf(1)
        private set
    var exitIndex by mutableIntStateOf(0)
        private set

    /** Índice 0 = automático, 1..6 = slots. `null` = vacío. */
    var slots by mutableStateOf<List<SaveSlot?>>(List(SaveStateRepository.SLOT_COUNT + 1) { null })

    /** Aviso breve de abajo («Guardado en slot 3»). */
    var message by mutableStateOf<String?>(null)
        private set

    /** Slot de otro core que ya se avisó: si se vuelve a elegir, se carga de todos modos. */
    private var warnedSlot = -1

    // --- Shaders ---
    /** El shader que está guardado (y aplicado fuera de la vista previa). */
    var activeShader by mutableStateOf(GameShader.NONE)
    var shaderIndex by mutableIntStateOf(0)
        private set

    // --- Definir botones ---
    var mappingButtons by mutableStateOf<List<RetroPadButton>>(emptyList())
    var retroMapping by mutableStateOf(RetroPadMapping.DEFAULT)

    /** Teclas de la hotkey de pausa configurada: asignarlas a un botón pide confirmación. */
    var hotkeyKeys: Set<Int> = emptySet()
    var mappingIndex by mutableIntStateOf(0)
        private set

    /** Índice de la fila que espera una pulsación (−1 = ninguna). */
    var listeningIndex by mutableIntStateOf(-1)
        private set
    var listeningSeconds by mutableIntStateOf(0)

    /** Cambia cada vez que se reinicia la cuenta regresiva de la escucha (la UI la observa). */
    var listeningToken by mutableIntStateOf(0)
        private set
    private var warnedHotkeyKey = -1

    val isListening: Boolean get() = listeningIndex >= 0

    fun open() {
        screen = PauseScreen.Main
        mainIndex = 0
        warnedSlot = -1
        cancelListening()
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

    /** Botón atrás del sistema: cancela la escucha de un botón si la hay; si no, igual que B. */
    fun onBack() {
        if (isListening) cancelListening() else onButton(LogicalButton.B)
    }

    fun onButton(button: LogicalButton) {
        when (screen) {
            PauseScreen.Main -> onMainButton(button)
            PauseScreen.Load, PauseScreen.SavePick -> onSlotsButton(button)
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
                mappingIndex = 0
                cancelListening()
                screen = PauseScreen.Mapping
            }
            MAIN_SHADERS -> {
                shaderIndex = GameShader.entries.indexOf(activeShader).coerceAtLeast(0)
                screen = PauseScreen.Shaders
            }
            MAIN_SAVE -> {
                val free = (1..SaveStateRepository.SLOT_COUNT).firstOrNull { slots.getOrNull(it) == null }
                if (free != null) {
                    actions?.saveToSlot(free)
                } else {
                    // Todos los slots están ocupados: se elige cuál sobrescribir.
                    slotIndex = 1
                    screen = PauseScreen.SavePick
                }
            }
            MAIN_LOAD -> {
                slotIndex = slots.indexOfFirst { it != null }.takeIf { it >= 0 } ?: 1
                warnedSlot = -1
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

    /** Filas de la pantalla: un botón del RetroPad por fila y, al final, «Restablecer». */
    val mappingRowCount: Int get() = mappingButtons.size + 1

    private fun onMappingButton(button: LogicalButton) {
        when (button) {
            LogicalButton.DPAD_UP -> moveMapping(-1)
            LogicalButton.DPAD_DOWN -> moveMapping(1)
            LogicalButton.A -> activateMapping()
            LogicalButton.B -> { sound?.playBackSound(); screen = PauseScreen.Main }
            else -> Unit
        }
    }

    private fun moveMapping(delta: Int) {
        val next = (mappingIndex + delta).coerceIn(0, mappingRowCount - 1)
        if (next != mappingIndex) { mappingIndex = next; sound?.playFocusSound() }
    }

    /** Toque directo sobre una fila. */
    fun tapMapping(index: Int) {
        mappingIndex = index
        activateMapping()
    }

    private fun activateMapping() {
        sound?.playActivateSound()
        if (mappingIndex < mappingButtons.size) {
            startListening(mappingIndex)
        } else {
            retroMapping = RetroPadMapping.DEFAULT
            actions?.saveMapping(retroMapping)
            message = "Controles restablecidos"
        }
    }

    private fun startListening(index: Int) {
        warnedHotkeyKey = -1
        listeningIndex = index
        listeningToken++
    }

    fun cancelListening() {
        listeningIndex = -1
        warnedHotkeyKey = -1
    }

    /** La próxima tecla física pulsada mientras se espera una asignación. Lo llama la Activity. */
    fun onKeyCaptured(keyCode: Int) {
        val index = listeningIndex
        val button = mappingButtons.getOrNull(index) ?: return cancelListening()
        if (keyCode in hotkeyKeys && warnedHotkeyKey != keyCode) {
            // Esta tecla forma parte de la hotkey de pausa: se avisa y hay que pulsarla de nuevo para confirmar.
            warnedHotkeyKey = keyCode
            message = "Esa tecla forma parte de la hotkey de pausa. Púlsala otra vez para asignarla igualmente."
            listeningToken++
            return
        }
        retroMapping = retroMapping.with(button, keyCode)
        actions?.saveMapping(retroMapping)
        sound?.playActivateSound()
        cancelListening()
    }

    // --- Cargar / Guardar en… (cuadrícula de slots: 4 columnas) -----------------------------------------------

    private fun onSlotsButton(button: LogicalButton) {
        val min = if (screen == PauseScreen.SavePick) 1 else 0
        when (button) {
            LogicalButton.DPAD_LEFT -> moveSlot(-1, min)
            LogicalButton.DPAD_RIGHT -> moveSlot(1, min)
            LogicalButton.DPAD_UP -> moveSlot(-SlotColumns, min)
            LogicalButton.DPAD_DOWN -> moveSlot(SlotColumns, min)
            LogicalButton.A -> activateSlot()
            LogicalButton.B -> { sound?.playBackSound(); screen = PauseScreen.Main }
            else -> Unit
        }
    }

    private fun moveSlot(delta: Int, min: Int) {
        val next = slotIndex + delta
        if (next in min..SaveStateRepository.SLOT_COUNT && next != slotIndex) {
            slotIndex = next
            warnedSlot = -1
            sound?.playFocusSound()
        }
    }

    /** Toque directo sobre un slot. */
    fun tapSlot(index: Int) {
        if (screen == PauseScreen.SavePick && index == 0) return
        slotIndex = index
        activateSlot()
    }

    private fun activateSlot() {
        if (screen == PauseScreen.SavePick) {
            sound?.playActivateSound()
            screen = PauseScreen.Main
            actions?.saveToSlot(slotIndex)
            return
        }
        val slot = slots.getOrNull(slotIndex) ?: return // vacío: A no hace nada
        val otherCore = slot.coreSha.isNotEmpty() && currentCoreSha.isNotEmpty() && slot.coreSha != currentCoreSha
        if (otherCore && warnedSlot != slotIndex) {
            warnedSlot = slotIndex
            message = "Este estado lo guardó otra versión del core; puede no cargar. Pulsa A otra vez para intentarlo."
            sound?.playFocusSound()
            return
        }
        sound?.playActivateSound()
        actions?.loadSlot(slotIndex)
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
        const val SlotColumns = 4
        const val LISTEN_SECONDS = 5
    }
}
