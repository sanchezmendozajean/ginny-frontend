package com.ginny.frontend.emulation

import android.view.KeyEvent

/**
 * Detecta la hotkey de pausa: **Select + Start a la vez**. (El botón Mode, si el dispositivo lo envía, lo resuelve
 * [EmulationActivity] aparte.) Configurable en Configuración queda para la fase 3.
 *
 * [onKey] debe recibir TODAS las pulsaciones de Select y Start, también las que llegan con el menú abierto, para que
 * el estado de «qué está pulsado» sea siempre el real.
 */
class PauseHotkey {
    private var selectDown = false
    private var startDown = false

    /** True si esta pulsación completa la combinación. Otras teclas se ignoran (devuelve false). */
    fun onKey(keyCode: Int, down: Boolean): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_SELECT -> selectDown = down
            KeyEvent.KEYCODE_BUTTON_START -> startDown = down
            else -> return false
        }
        return down && selectDown && startDown
    }

    fun isHotkeyKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_BUTTON_SELECT || keyCode == KeyEvent.KEYCODE_BUTTON_START
}
