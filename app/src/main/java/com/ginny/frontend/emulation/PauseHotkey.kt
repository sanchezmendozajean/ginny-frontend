package com.ginny.frontend.emulation

import android.view.KeyEvent

/**
 * Combinaciones que se pueden elegir en Configuración para pausar el juego. Por defecto no hay ninguna ([NONE]): el menú
 * se abre con el botón Atrás del sistema y con el botón Mode (si el mando lo tiene), que siempre funcionan. Una
 * combinación solo se activa si el usuario la elige explícitamente.
 */
enum class PauseHotkeyPreset(val label: String, val keys: Set<Int>) {
    NONE("Solo Atrás o Mode", emptySet()),
    SELECT_START("Select + Start", setOf(KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_START)),
    L3_R3("L3 + R3 (clic de los sticks)", setOf(KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR)),
    L_R_SELECT("L + R + Select", setOf(KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_SELECT)),
}

/**
 * Detecta la hotkey de pausa: todas las teclas de [keys] pulsadas a la vez (ver [PauseHotkeyPreset]). Con [keys] vacío
 * (el valor por defecto) nunca se activa.
 *
 * [onKey] debe recibir TODAS las pulsaciones, también las que llegan con el menú abierto, para que el estado de «qué
 * está pulsado» sea siempre el real.
 */
class PauseHotkey(val keys: Set<Int>) {
    private val down = mutableSetOf<Int>()

    /** True si esta pulsación completa la combinación. Las teclas que no forman parte de ella se ignoran. */
    fun onKey(keyCode: Int, isDown: Boolean): Boolean {
        if (keyCode !in keys) return false
        if (isDown) down.add(keyCode) else down.remove(keyCode)
        return isDown && down.containsAll(keys)
    }
}
