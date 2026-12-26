package com.ginny.frontend.emulation

import android.view.KeyEvent
import com.ginny.frontend.data.model.ButtonLayout
import com.ginny.frontend.data.model.FacePosition

/** Cada uno de los dos sticks analógicos del mando. */
enum class Stick { LEFT, RIGHT }

/** Las cuatro direcciones en las que se puede empujar un stick. */
enum class StickDirection { UP, DOWN, LEFT, RIGHT }

/**
 * Un control físico del mando del dispositivo, por **posición** (no por letra): lo que se ve en la pantalla
 * Configuración > Controles. [keyCode] dice qué tecla de Android envía en cada [ButtonLayout]: los cuatro botones
 * frontales cambian de letra entre un mando tipo Xbox y uno tipo Nintendo; el resto no. Las cuatro direcciones de
 * cada stick también son controles (se pueden asignar a un botón del sistema).
 */
enum class PhysicalControl(val label: String) {
    FACE_BOTTOM("Botón de abajo"),
    FACE_RIGHT("Botón de la derecha"),
    FACE_LEFT("Botón de la izquierda"),
    FACE_TOP("Botón de arriba"),
    L1("L1"),
    R1("R1"),
    L2("L2"),
    R2("R2"),
    SELECT("Select"),
    START("Start"),
    DPAD_UP("Cruceta arriba"),
    DPAD_DOWN("Cruceta abajo"),
    DPAD_LEFT("Cruceta izquierda"),
    DPAD_RIGHT("Cruceta derecha"),
    L3("L3 (presionar el stick izquierdo)"),
    R3("R3 (presionar el stick derecho)"),
    LS_UP("Stick izquierdo arriba"),
    LS_DOWN("Stick izquierdo abajo"),
    LS_LEFT("Stick izquierdo a la izquierda"),
    LS_RIGHT("Stick izquierdo a la derecha"),
    RS_UP("Stick derecho arriba"),
    RS_DOWN("Stick derecho abajo"),
    RS_LEFT("Stick derecho a la izquierda"),
    RS_RIGHT("Stick derecho a la derecha");

    /** El stick al que pertenece esta dirección, o null si no es una dirección de stick. */
    val stick: Stick? get() = when (this) {
        LS_UP, LS_DOWN, LS_LEFT, LS_RIGHT -> Stick.LEFT
        RS_UP, RS_DOWN, RS_LEFT, RS_RIGHT -> Stick.RIGHT
        else -> null
    }

    /** La dirección (de un stick) que representa este control, o null si no es una dirección de stick. */
    val stickDirection: StickDirection? get() = when (this) {
        LS_UP, RS_UP -> StickDirection.UP
        LS_DOWN, RS_DOWN -> StickDirection.DOWN
        LS_LEFT, RS_LEFT -> StickDirection.LEFT
        LS_RIGHT, RS_RIGHT -> StickDirection.RIGHT
        else -> null
    }

    /** La tecla de Android que envía este control en un mando con la distribución [layout]. */
    fun keyCode(layout: ButtonLayout): Int = when (this) {
        FACE_BOTTOM -> faceKey(FacePosition.Bottom, layout)
        FACE_RIGHT -> faceKey(FacePosition.Right, layout)
        FACE_LEFT -> faceKey(FacePosition.Left, layout)
        FACE_TOP -> faceKey(FacePosition.Top, layout)
        L1 -> KeyEvent.KEYCODE_BUTTON_L1
        R1 -> KeyEvent.KEYCODE_BUTTON_R1
        L2 -> KeyEvent.KEYCODE_BUTTON_L2
        R2 -> KeyEvent.KEYCODE_BUTTON_R2
        SELECT -> KeyEvent.KEYCODE_BUTTON_SELECT
        START -> KeyEvent.KEYCODE_BUTTON_START
        DPAD_UP -> KeyEvent.KEYCODE_DPAD_UP
        DPAD_DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
        DPAD_LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
        DPAD_RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
        L3 -> KeyEvent.KEYCODE_BUTTON_THUMBL
        R3 -> KeyEvent.KEYCODE_BUTTON_THUMBR
        // Los sticks son ejes, no teclas: cada dirección usa un código propio (fuera del rango de las teclas de Android)
        // para guardarse igual que los demás controles.
        LS_UP -> STICK_KEY_BASE
        LS_DOWN -> STICK_KEY_BASE + 1
        LS_LEFT -> STICK_KEY_BASE + 2
        LS_RIGHT -> STICK_KEY_BASE + 3
        RS_UP -> STICK_KEY_BASE + 4
        RS_DOWN -> STICK_KEY_BASE + 5
        RS_LEFT -> STICK_KEY_BASE + 6
        RS_RIGHT -> STICK_KEY_BASE + 7
    }

    companion object {
        /** Primer código «virtual» de las direcciones de los sticks (las teclas de Android no pasan de unos 330). */
        const val STICK_KEY_BASE = 0x40000

        /** El control de dirección [direction] del stick [stick]. */
        fun stickControl(stick: Stick, direction: StickDirection): PhysicalControl = when (stick) {
            Stick.LEFT -> when (direction) {
                StickDirection.UP -> LS_UP
                StickDirection.DOWN -> LS_DOWN
                StickDirection.LEFT -> LS_LEFT
                StickDirection.RIGHT -> LS_RIGHT
            }
            Stick.RIGHT -> when (direction) {
                StickDirection.UP -> RS_UP
                StickDirection.DOWN -> RS_DOWN
                StickDirection.LEFT -> RS_LEFT
                StickDirection.RIGHT -> RS_RIGHT
            }
        }

        /** El control que envía [keyCode] con la distribución [layout], o null si no es uno de los del dibujo. */
        fun fromKeyCode(keyCode: Int, layout: ButtonLayout): PhysicalControl? =
            entries.firstOrNull { it.keyCode(layout) == keyCode }

        /** La letra (tecla de Android) que lleva el botón frontal en la posición [position] de [layout]. */
        private fun faceKey(position: FacePosition, layout: ButtonLayout): Int = when (position) {
            layout.a -> KeyEvent.KEYCODE_BUTTON_A
            layout.b -> KeyEvent.KEYCODE_BUTTON_B
            layout.x -> KeyEvent.KEYCODE_BUTTON_X
            else -> KeyEvent.KEYCODE_BUTTON_Y
        }
    }
}
