package com.ginny.frontend.emulation

import android.view.KeyEvent
import com.ginny.frontend.data.model.ButtonLayout
import com.ginny.frontend.data.model.SystemId

/**
 * Botón del RetroPad (el mando virtual de libretro). [retroKeyCode] es el keycode que LibretroDroid espera para ese
 * botón (usa los de Android con el layout RetroPad: `KEYCODE_BUTTON_A` = RetroPad A…); [defaultControl] es el control
 * físico que lo activa por defecto. Se asigna por **posición**, como el mando original: el botón de abajo es B en el
 * RetroPad, el de la derecha A, el de la izquierda Y y el de arriba X, sea cual sea la letra que lleven en el mando.
 */
enum class RetroPadButton(val label: String, val retroKeyCode: Int, val defaultControl: PhysicalControl) {
    B("B", KeyEvent.KEYCODE_BUTTON_B, PhysicalControl.FACE_BOTTOM),
    A("A", KeyEvent.KEYCODE_BUTTON_A, PhysicalControl.FACE_RIGHT),
    Y("Y", KeyEvent.KEYCODE_BUTTON_Y, PhysicalControl.FACE_LEFT),
    X("X", KeyEvent.KEYCODE_BUTTON_X, PhysicalControl.FACE_TOP),
    L("L", KeyEvent.KEYCODE_BUTTON_L1, PhysicalControl.L1),
    R("R", KeyEvent.KEYCODE_BUTTON_R1, PhysicalControl.R1),
    L2("L2", KeyEvent.KEYCODE_BUTTON_L2, PhysicalControl.L2),
    R2("R2", KeyEvent.KEYCODE_BUTTON_R2, PhysicalControl.R2),
    L3("L3", KeyEvent.KEYCODE_BUTTON_THUMBL, PhysicalControl.L3),
    R3("R3", KeyEvent.KEYCODE_BUTTON_THUMBR, PhysicalControl.R3),
    SELECT("Select", KeyEvent.KEYCODE_BUTTON_SELECT, PhysicalControl.SELECT),
    START("Start", KeyEvent.KEYCODE_BUTTON_START, PhysicalControl.START),
    UP("Arriba", KeyEvent.KEYCODE_DPAD_UP, PhysicalControl.DPAD_UP),
    DOWN("Abajo", KeyEvent.KEYCODE_DPAD_DOWN, PhysicalControl.DPAD_DOWN),
    LEFT("Izquierda", KeyEvent.KEYCODE_DPAD_LEFT, PhysicalControl.DPAD_LEFT),
    RIGHT("Derecha", KeyEvent.KEYCODE_DPAD_RIGHT, PhysicalControl.DPAD_RIGHT),
}

/**
 * Qué tecla física activa cada botón del RetroPad en un sistema. Es el mapeo de los **controles del juego**; no tiene
 * nada que ver con [com.ginny.frontend.data.ButtonMapping], que es para navegar la interfaz de Ginny.
 *
 * Solo se guarda lo que el usuario cambió ([overrides], botón → tecla de Android); el resto sale de la posición del botón
 * en la distribución del mando ([layout]: Xbox o Nintendo, la misma de Configuración > Interfaz > Distribución).
 *
 * Una tecla activa un solo botón: [with] intercambia si la tecla ya la usaba otro (así nunca se pierde un botón).
 */
data class RetroPadMapping(
    val overrides: Map<RetroPadButton, Int> = emptyMap(),
    val layout: ButtonLayout = ButtonLayout.YX_BA,
) {
    fun keyCodeFor(button: RetroPadButton): Int = overrides[button] ?: button.defaultControl.keyCode(layout)

    fun buttonForKeyCode(keyCode: Int): RetroPadButton? =
        RetroPadButton.entries.firstOrNull { keyCodeFor(it) == keyCode }

    /** El control físico que activa [button] según este mapeo, o null si lo activa una tecla que no está en el dibujo. */
    fun controlFor(button: RetroPadButton): PhysicalControl? = PhysicalControl.fromKeyCode(keyCodeFor(button), layout)

    /** Asigna [keyCode] a [button]; si otro botón la tenía, recibe la tecla que [button] tenía antes. */
    fun with(button: RetroPadButton, keyCode: Int): RetroPadMapping {
        val previous = keyCodeFor(button)
        val result = RetroPadButton.entries.associateWith { keyCodeFor(it) }.toMutableMap()
        result.entries.filter { it.key != button && it.value == keyCode }.forEach { result[it.key] = previous }
        result[button] = keyCode
        return RetroPadMapping(
            overrides = result.filter { (b, code) -> code != b.defaultControl.keyCode(layout) },
            layout = layout,
        )
    }

    /** Los controles por defecto (posición del mando original) con la misma distribución. */
    fun reset(): RetroPadMapping = RetroPadMapping(emptyMap(), layout)

    /**
     * Pasa lo que el usuario cambió a otra distribución **conservando la posición** de cada control: si el mando pasó de
     * Xbox a Nintendo, el botón de la derecha cambia de B a A, y una asignación al botón de la derecha sigue en él.
     */
    fun rebased(to: ButtonLayout): RetroPadMapping {
        if (to == layout) return this
        val moved = overrides.mapValues { (_, code) -> PhysicalControl.fromKeyCode(code, layout)?.keyCode(to) ?: code }
        return RetroPadMapping(moved, to)
    }

    /** `B=97,A=96,…` (solo lo que difiere del valor por defecto). Para DataStore. */
    fun encode(): String = overrides.entries
        .sortedBy { it.key.ordinal }
        .joinToString(",") { "${it.key.name}=${it.value}" }

    companion object {
        val DEFAULT = RetroPadMapping()

        fun decode(text: String?, layout: ButtonLayout): RetroPadMapping {
            if (text.isNullOrBlank()) return RetroPadMapping(emptyMap(), layout)
            val stored = text.split(',').mapNotNull { part ->
                val (name, code) = part.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
                val button = RetroPadButton.entries.firstOrNull { it.name == name } ?: return@mapNotNull null
                button to (code.toIntOrNull() ?: return@mapNotNull null)
            }.toMap()
            return RetroPadMapping(stored.filter { (b, code) -> code != b.defaultControl.keyCode(layout) }, layout)
        }

        /** Los botones que tiene el mando original de cada sistema (lo que se ve en «Definir botones»). */
        fun buttonsFor(systemId: SystemId): List<RetroPadButton> {
            val dpad = listOf(RetroPadButton.UP, RetroPadButton.DOWN, RetroPadButton.LEFT, RetroPadButton.RIGHT)
            val common = listOf(RetroPadButton.SELECT, RetroPadButton.START) + dpad
            return when (systemId) {
                // PC Engine: I y II (RetroPad B y A) más Select y Run (Start).
                SystemId.GB, SystemId.GBC, SystemId.NES, SystemId.PCENGINE -> listOf(RetroPadButton.B, RetroPadButton.A) + common
                // PlayStation: Cruz, Círculo, Cuadrado y Triángulo son B, A, Y y X del RetroPad; L1/R1/L2/R2, L3/R3 y Select/Start.
                SystemId.PS1 -> listOf(
                    RetroPadButton.B, RetroPadButton.A, RetroPadButton.Y, RetroPadButton.X,
                    RetroPadButton.L, RetroPadButton.R, RetroPadButton.L2, RetroPadButton.R2,
                    RetroPadButton.L3, RetroPadButton.R3,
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

        /**
         * Cómo se llama [button] en el mando original de [systemId] (en la PlayStation, ✕ ○ □ △; en PC Engine, I y II; en las
         * recreativas, «Moneda»…). Es solo texto para la interfaz: lo que recibe el core sigue siendo el botón del RetroPad.
         */
        fun nativeLabel(systemId: SystemId, button: RetroPadButton): String = when (button) {
            RetroPadButton.UP -> "↑"
            RetroPadButton.DOWN -> "↓"
            RetroPadButton.LEFT -> "←"
            RetroPadButton.RIGHT -> "→"
            else -> when (systemId) {
                SystemId.PS1 -> when (button) {
                    RetroPadButton.B -> "✕"
                    RetroPadButton.A -> "○"
                    RetroPadButton.Y -> "□"
                    RetroPadButton.X -> "△"
                    RetroPadButton.L -> "L1"
                    RetroPadButton.R -> "R1"
                    else -> button.label
                }
                SystemId.PCENGINE -> when (button) {
                    RetroPadButton.B -> "I"
                    RetroPadButton.A -> "II"
                    RetroPadButton.START -> "Run"
                    else -> button.label
                }
                SystemId.NGP, SystemId.NGPC -> if (button == RetroPadButton.START) "Option" else button.label
                SystemId.MASTERSYSTEM, SystemId.GAMEGEAR -> when (button) {
                    RetroPadButton.B -> "1"
                    RetroPadButton.A -> "2"
                    else -> button.label
                }
                SystemId.NEOGEO -> when (button) {
                    RetroPadButton.B -> "A"
                    RetroPadButton.A -> "B"
                    RetroPadButton.Y -> "C"
                    RetroPadButton.X -> "D"
                    RetroPadButton.SELECT -> "Moneda"
                    else -> button.label
                }
                SystemId.FBNEO, SystemId.MAME -> if (button == RetroPadButton.SELECT) "Moneda" else button.label
                else -> button.label
            }
        }

        /** Nombre corto de una tecla física para mostrar («BUTTON_L1» → «L1»). */
        fun keyName(keyCode: Int): String = KeyEvent.keyCodeToString(keyCode)
            .removePrefix("KEYCODE_").removePrefix("BUTTON_").replace('_', ' ')
    }
}
