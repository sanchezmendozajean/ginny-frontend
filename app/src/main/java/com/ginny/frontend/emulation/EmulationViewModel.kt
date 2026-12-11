package com.ginny.frontend.emulation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.ginny.frontend.audio.SoundManager
import com.ginny.frontend.data.LogicalButton

/** Qué pantalla del menú de pausa se ve. */
enum class PauseScreen { Main, Load, SavePick, Exit }

/**
 * Estado y navegación del menú de pausa. Es una máquina de estados pura: [onButton] recibe los botones lógicos de Ginny
 * (ya traducidos con el `ButtonMapping`) y cambia el estado; lo que necesita el juego (guardar, cargar, salir) lo pide
 * a [actions], que implementa `EmulationActivity`. La interfaz (`ui/`) solo dibuja este estado.
 *
 * El «estado de la emulación» (pausada o no) y las animaciones NO viven aquí: [shown] es solo «el menú debe verse»; la
 * animación de entrada/salida la lleva `PauseOverlay` y, al terminar la de salida, avisa a la Activity para reanudar.
 */
class EmulationViewModel : ViewModel() {

    interface Actions {
        fun saveToSlot(index: Int)
        fun loadSlot(index: Int)
        fun exitGame(saveState: Boolean)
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

    fun open() {
        screen = PauseScreen.Main
        mainIndex = 0
        warnedSlot = -1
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
    fun onBack() = onButton(LogicalButton.B)

    fun onButton(button: LogicalButton) {
        when (screen) {
            PauseScreen.Main -> onMainButton(button)
            PauseScreen.Load, PauseScreen.SavePick -> onSlotsButton(button)
            PauseScreen.Exit -> onExitButton(button)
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
        when (mainIndex) {
            0 -> close()
            1 -> {
                val free = (1..SaveStateRepository.SLOT_COUNT).firstOrNull { slots.getOrNull(it) == null }
                if (free != null) {
                    actions?.saveToSlot(free)
                } else {
                    // Todos los slots están ocupados: se elige cuál sobrescribir.
                    slotIndex = 1
                    screen = PauseScreen.SavePick
                }
            }
            2 -> {
                slotIndex = slots.indexOfFirst { it != null }.takeIf { it >= 0 } ?: 1
                warnedSlot = -1
                screen = PauseScreen.Load
            }
            3 -> { exitIndex = 0; screen = PauseScreen.Exit }
        }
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
        val MainItems = listOf("Continuar", "Guardar", "Cargar", "Salir")
        val ExitOptions = listOf("Sí", "No", "Cancelar")
        const val SlotColumns = 4
    }
}
