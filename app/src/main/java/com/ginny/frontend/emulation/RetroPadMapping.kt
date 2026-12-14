package com.ginny.frontend.emulation

import android.view.KeyEvent
import com.ginny.frontend.data.model.SystemId

/**
 * Botón del RetroPad (el mando virtual de libretro). [retroKeyCode] es el keycode que LibretroDroid espera para ese
 * botón (usa los de Android con el layout RetroPad: `KEYCODE_BUTTON_A` = RetroPad A…); [defaultKeyCode] es la tecla
 * física de Android que lo activa por defecto. Se asigna por **posición** del botón, como el mando original: el botón
 * de la derecha (`KEYCODE_BUTTON_B` en Android) es A en el RetroPad, y el de abajo (`KEYCODE_BUTTON_A`) es B.
 */
enum class RetroPadButton(val label: String, val retroKeyCode: Int, val defaultKeyCode: Int) {
    B("B", KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_A),
    A("A", KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B),
    Y("Y", KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_X),
    X("X", KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y),
    L("L", KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_L1),
    R("R", KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_R1),
    L2("L2", KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_L2),
    R2("R2", KeyEvent.KEYCODE_BUTTON_R2, KeyEvent.KEYCODE_BUTTON_R2),
    SELECT("Select", KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_SELECT),
    START("Start", KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_START),
    UP("Arriba", KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP),
    DOWN("Abajo", KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN),
    LEFT("Izquierda", KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_LEFT),
    RIGHT("Derecha", KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT),
}

/**
 * Qué tecla física activa cada botón del RetroPad en un sistema. Es el mapeo de los **controles del juego**; no tiene
 * nada que ver con [com.ginny.frontend.data.ButtonMapping], que es para navegar la interfaz de Ginny.
 *
 * Una tecla activa un solo botón: [with] intercambia si la tecla ya la usaba otro (así nunca se pierde un botón).
 */
data class RetroPadMapping(val keyCodes: Map<RetroPadButton, Int>) {

    fun keyCodeFor(button: RetroPadButton): Int = keyCodes[button] ?: button.defaultKeyCode

    fun buttonForKeyCode(keyCode: Int): RetroPadButton? =
        RetroPadButton.entries.firstOrNull { keyCodeFor(it) == keyCode }

    /** Asigna [keyCode] a [button]; si otro botón la tenía, recibe la tecla que [button] tenía antes. */
    fun with(button: RetroPadButton, keyCode: Int): RetroPadMapping {
        val previous = keyCodeFor(button)
        val result = RetroPadButton.entries.associateWith { keyCodeFor(it) }.toMutableMap()
        result.entries.filter { it.key != button && it.value == keyCode }.forEach { result[it.key] = previous }
        result[button] = keyCode
        return RetroPadMapping(result)
    }

    /** `B=97,A=96,…` (solo lo que difiere del valor por defecto). Para DataStore. */
    fun encode(): String = RetroPadButton.entries
        .filter { keyCodeFor(it) != it.defaultKeyCode }
        .joinToString(",") { "${it.name}=${keyCodeFor(it)}" }

    companion object {
        val DEFAULT = RetroPadMapping(RetroPadButton.entries.associateWith { it.defaultKeyCode })

        fun decode(text: String?): RetroPadMapping {
            if (text.isNullOrBlank()) return DEFAULT
            val stored = text.split(',').mapNotNull { part ->
                val (name, code) = part.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
                val button = RetroPadButton.entries.firstOrNull { it.name == name } ?: return@mapNotNull null
                button to (code.toIntOrNull() ?: return@mapNotNull null)
            }.toMap()
            return RetroPadMapping(RetroPadButton.entries.associateWith { stored[it] ?: it.defaultKeyCode })
        }

        /** Los botones que tiene el mando original de cada sistema (lo que se ve en «Definir botones»). */
        fun buttonsFor(systemId: SystemId): List<RetroPadButton> {
            val dpad = listOf(RetroPadButton.UP, RetroPadButton.DOWN, RetroPadButton.LEFT, RetroPadButton.RIGHT)
            val common = listOf(RetroPadButton.SELECT, RetroPadButton.START) + dpad
            return when (systemId) {
                // PC Engine: I y II (RetroPad B y A) más Select y Run (Start).
                SystemId.GB, SystemId.GBC, SystemId.NES, SystemId.PCENGINE -> listOf(RetroPadButton.B, RetroPadButton.A) + common
                // PlayStation: Cruz, Círculo, Cuadrado y Triángulo son B, A, Y y X del RetroPad; L1/R1/L2/R2 y Select/Start.
                SystemId.PS1 -> listOf(
                    RetroPadButton.B, RetroPadButton.A, RetroPadButton.Y, RetroPadButton.X,
                    RetroPadButton.L, RetroPadButton.R, RetroPadButton.L2, RetroPadButton.R2,
                ) + common
                // Arcade: A, B, C y D del Neo Geo son B, A, Y y X del RetroPad (FBNeo); en MAME 2010 los demás botones también
                // salen de B, A, Y, X, L y R. Select es «insertar moneda» y Start es el Start del jugador 1.
                SystemId.NEOGEO, SystemId.FBNEO, SystemId.MAME -> listOf(
                    RetroPadButton.B, RetroPadButton.A, RetroPadButton.Y, RetroPadButton.X,
                    RetroPadButton.L, RetroPadButton.R,
                ) + common
                // Neo Geo Pocket: A, B y Option (Start); no tiene Select.
                SystemId.NGP, SystemId.NGPC -> listOf(RetroPadButton.B, RetroPadButton.A, RetroPadButton.START) + dpad
                SystemId.GBA -> listOf(RetroPadButton.B, RetroPadButton.A, RetroPadButton.L, RetroPadButton.R) + common
                SystemId.SNES -> listOf(
                    RetroPadButton.B, RetroPadButton.A, RetroPadButton.Y, RetroPadButton.X,
                    RetroPadButton.L, RetroPadButton.R,
                ) + common
                SystemId.GENESIS -> listOf(
                    RetroPadButton.B, RetroPadButton.A, RetroPadButton.R,
                    RetroPadButton.Y, RetroPadButton.X, RetroPadButton.L,
                ) + common
                // Master System y Game Gear: botones 1 y 2 (Genesis Plus GX los recibe como B y A) y Start / Pause.
                SystemId.MASTERSYSTEM, SystemId.GAMEGEAR -> listOf(RetroPadButton.B, RetroPadButton.A, RetroPadButton.START) + dpad
                else -> RetroPadButton.entries.toList()
            }
        }

        /** Nombre corto de una tecla física para mostrar («BUTTON_L1» → «L1»). */
        fun keyName(keyCode: Int): String = KeyEvent.keyCodeToString(keyCode)
            .removePrefix("KEYCODE_").removePrefix("BUTTON_").replace('_', ' ')
    }
}
