package com.ginny.frontend.emulation

import android.view.KeyEvent
import com.ginny.frontend.data.model.ButtonLayout
import com.ginny.frontend.data.model.FacePosition

/**
 * Un control físico del mando del dispositivo, por **posición** (no por letra): lo que se ve en la pantalla
 * Configuración > Controles. [keyCode] dice qué tecla de Android envía en cada [ButtonLayout]: los cuatro botones
 * frontales cambian de letra entre un mando tipo Xbox y uno tipo Nintendo; el resto no.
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
    R3("R3 (presionar el stick derecho)");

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
    }

    companion object {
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
