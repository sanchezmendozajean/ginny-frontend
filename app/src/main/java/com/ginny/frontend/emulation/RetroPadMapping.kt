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
 * Qué botón del RetroPad activa cada tecla física de un sistema. Es el mapeo de los **controles del juego**; no tiene
 * nada que ver con [com.ginny.frontend.data.ButtonMapping], que es para navegar la interfaz de Ginny.
 *
 * Una tecla activa **un solo** botón, pero un botón puede activarse con **varias** teclas (en Configuración > Controles se
 * puede asignar el mismo botón a otro control sin quitárselo al que ya lo tenía). Solo se guarda lo que el usuario cambió
 * ([changes], tecla de Android → botón, o null si la dejó sin botón); el resto sale de la posición de cada botón en la
 * distribución del mando ([layout]: Xbox o Nintendo, la misma de Configuración > Interfaz > Distribución).
 */
data class RetroPadMapping(
    val changes: Map<Int, RetroPadButton?> = emptyMap(),
    val layout: ButtonLayout = ButtonLayout.YX_BA,
    /** El sistema: algunos traen una distribución de fábrica distinta de la del mando original ([factoryChanges]). */
    val systemId: SystemId? = null,
) {
    /** true si el usuario cambió algo respecto al mando original. */
    val isCustom: Boolean get() = changes.isNotEmpty()

    /** El mapeo efectivo: tecla → botón (los valores por defecto con los cambios encima). */
    val table: Map<Int, RetroPadButton> by lazy {
        val result = defaultTable(layout, systemId).toMutableMap()
        changes.forEach { (code, button) -> if (button == null) result.remove(code) else result[code] = button }
        result
    }

    fun buttonForKeyCode(keyCode: Int): RetroPadButton? = table[keyCode]

    /** El botón que activa [control] (null si no activa ninguno). */
    fun buttonFor(control: PhysicalControl): RetroPadButton? = table[control.keyCode(layout)]

    /** Las teclas que activan [button]. */
    fun keyCodesFor(button: RetroPadButton): List<Int> = table.filterValues { it == button }.keys.toList()

    /** La tecla principal de [button] (la suya por defecto si la conserva), o [NO_KEY] si ninguna lo activa. */
    fun keyCodeFor(button: RetroPadButton): Int {
        val codes = keyCodesFor(button)
        val default = defaultTable(layout, systemId)
        return codes.firstOrNull { default[it] == button } ?: codes.firstOrNull() ?: NO_KEY
    }

    /** Hace que [keyCode] active [button] (o ninguno, con null). El botón conserva las demás teclas que ya tenía. */
    fun assign(keyCode: Int, button: RetroPadButton?): RetroPadMapping {
        val result = table.toMutableMap()
        if (button == null) result.remove(keyCode) else result[keyCode] = button
        return fromTable(result, layout, systemId)
    }

    /**
     * «Definir botones» dentro del juego: la tecla pasa a ser la de [button]. Si otro botón la tenía, recibe la tecla que
     * [button] tenía antes (así no se pierde un botón); si no, esa tecla queda libre.
     */
    fun with(button: RetroPadButton, keyCode: Int): RetroPadMapping {
        val previous = keyCodeFor(button)
        val result = table.toMutableMap()
        val displaced = result[keyCode]
        result[keyCode] = button
        if (previous != NO_KEY && previous != keyCode) {
            if (displaced != null && displaced != button) result[previous] = displaced else result.remove(previous)
        }
        return fromTable(result, layout, systemId)
    }

    /** Los controles por defecto (posición del mando original) con la misma distribución. */
    fun reset(): RetroPadMapping = RetroPadMapping(emptyMap(), layout, systemId)

    /**
     * Pasa lo que el usuario cambió a otra distribución **conservando la posición** de cada control: si el mando pasó de
     * Xbox a Nintendo, el botón de la derecha cambia de B a A, y una asignación al botón de la derecha sigue en él.
     */
    fun rebased(to: ButtonLayout): RetroPadMapping {
        if (to == layout) return this
        val moved = changes.mapKeys { (code, _) -> PhysicalControl.fromKeyCode(code, layout)?.keyCode(to) ?: code }
        return normalized(moved, to, systemId)
    }

    /** `97=A,96=NONE,…` (tecla=botón; NONE = sin botón). Solo lo que difiere del valor por defecto. Para DataStore. */
    fun encode(): String = changes.entries
        .sortedBy { it.key }
        .joinToString(",") { "${it.key}=${it.value?.name ?: "NONE"}" }

    companion object {
        val DEFAULT = RetroPadMapping()

        /** Nombre del botón que cambia el mando de PC Engine entre 2 y 6 botones. */
        const val MODE_SWITCH_LABEL = "Modo 2/6"

        /** Sin tecla (ningún control activa ese botón). */
        const val NO_KEY = KeyEvent.KEYCODE_UNKNOWN

        /** Tecla → botón del mando original, según la distribución. */
        private fun defaultTable(layout: ButtonLayout, systemId: SystemId?): Map<Int, RetroPadButton> {
            val table = RetroPadButton.entries.associateBy { it.defaultControl.keyCode(layout) }.toMutableMap()
            factoryChanges(systemId).forEach { (control, button) ->
                val code = control.keyCode(layout)
                if (button == null) table.remove(code) else table[code] = button
            }
            return table
        }

        /**
         * Distribución de fábrica de cada sistema, distinta de la posición del mando original: control → botón (null = sin
         * botón). Va por **posición**, así que vale igual con la distribución Xbox o Nintendo.
         * NES, Game Boy, Game Boy Color y GBA: A abajo y B a la izquierda; el control de la derecha queda libre.
         */
        private fun factoryChanges(systemId: SystemId?): Map<PhysicalControl, RetroPadButton?> = when (systemId) {
            SystemId.NES, SystemId.GB, SystemId.GBC, SystemId.GBA -> mapOf(
                PhysicalControl.FACE_BOTTOM to RetroPadButton.A,
                PhysicalControl.FACE_LEFT to RetroPadButton.B,
                PhysicalControl.FACE_RIGHT to null,
            )
            // SNES: la misma idea girada un cuarto de vuelta (A abajo, B a la izquierda, Y arriba, X a la derecha).
            SystemId.SNES -> mapOf(
                PhysicalControl.FACE_BOTTOM to RetroPadButton.A,
                PhysicalControl.FACE_LEFT to RetroPadButton.B,
                PhysicalControl.FACE_TOP to RetroPadButton.Y,
                PhysicalControl.FACE_RIGHT to RetroPadButton.X,
            )
            else -> emptyMap()
        }

        /** El mapeo de fábrica de [systemId] con la [layout] dada (sin cambios del usuario). */
        fun forSystem(systemId: SystemId, layout: ButtonLayout = ButtonLayout.YX_BA) = RetroPadMapping(emptyMap(), layout, systemId)

        private fun normalized(changes: Map<Int, RetroPadButton?>, layout: ButtonLayout, systemId: SystemId?): RetroPadMapping {
            val default = defaultTable(layout, systemId)
            return RetroPadMapping(changes.filter { (code, button) -> button != default[code] }, layout, systemId)
        }

        /** Convierte una tabla completa en «solo lo que cambió». */
        private fun fromTable(table: Map<Int, RetroPadButton>, layout: ButtonLayout, systemId: SystemId?): RetroPadMapping {
            val default = defaultTable(layout, systemId)
            val changes = HashMap<Int, RetroPadButton?>()
            (table.keys + default.keys).forEach { code -> if (table[code] != default[code]) changes[code] = table[code] }
            return RetroPadMapping(changes, layout, systemId)
        }

        /** Lee lo guardado. Acepta el formato nuevo (`tecla=BOTÓN`) y el antiguo (`BOTÓN=tecla`, un botón → una tecla). */
        fun decode(text: String?, layout: ButtonLayout, systemId: SystemId? = null): RetroPadMapping {
            var mapping = RetroPadMapping(emptyMap(), layout, systemId)
            if (text.isNullOrBlank()) return mapping
            text.split(',').forEach { part ->
                val (key, value) = part.split('=', limit = 2).takeIf { it.size == 2 } ?: return@forEach
                val code = key.toIntOrNull()
                if (code != null) {
                    val button = if (value == "NONE") null else RetroPadButton.entries.firstOrNull { it.name == value } ?: return@forEach
                    mapping = mapping.assign(code, button)
                } else {
                    val button = RetroPadButton.entries.firstOrNull { it.name == key } ?: return@forEach
                    mapping = mapping.with(button, value.toIntOrNull() ?: return@forEach)
                }
            }
            return mapping
        }

        /** Los botones que tiene el mando original de cada sistema (lo que se ve en «Definir botones»). */
        fun buttonsFor(systemId: SystemId): List<RetroPadButton> {
            val dpad = listOf(RetroPadButton.UP, RetroPadButton.DOWN, RetroPadButton.LEFT, RetroPadButton.RIGHT)
            val common = listOf(RetroPadButton.SELECT, RetroPadButton.START) + dpad
            return when (systemId) {
                SystemId.GB, SystemId.GBC, SystemId.NES -> listOf(RetroPadButton.B, RetroPadButton.A) + common
                // PC Engine: I (RetroPad A) y II (B); III a VI (Y, X, L y R) del mando de 6 botones; L2 es «Mode Switch», que
                // cambia el mando entre 2 y 6 botones; Select y Run (Start). Ids verificados en las descripciones de entrada del core.
                SystemId.PCENGINE -> listOf(
                    RetroPadButton.A, RetroPadButton.B, RetroPadButton.Y, RetroPadButton.X,
                    RetroPadButton.L, RetroPadButton.R, RetroPadButton.L2,
                ) + common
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
                // PICO-8: O (RetroPad A) y X (RetroPad B), la cruceta y Start (menú de pausa del cart). Ids leídos del core.
                SystemId.PICO8 -> listOf(RetroPadButton.A, RetroPadButton.B, RetroPadButton.START) + dpad
                // Dreamcast / Naomi / Atomiswave (Flycast): A, B, X, Y por posición (B, A, Y, X del RetroPad), gatillos L2/R2,
                // Start y cruceta; el stick izquierdo es analógico. Los arcade añaden Select (moneda). Convención de Flycast, no
                // verificada en el binario.
                SystemId.DREAMCAST -> listOf(
                    RetroPadButton.B, RetroPadButton.A, RetroPadButton.Y, RetroPadButton.X,
                    RetroPadButton.L2, RetroPadButton.R2, RetroPadButton.START,
                ) + dpad
                SystemId.NAOMI, SystemId.ATOMISWAVE -> listOf(
                    RetroPadButton.B, RetroPadButton.A, RetroPadButton.Y, RetroPadButton.X,
                    RetroPadButton.L2, RetroPadButton.R2, RetroPadButton.SELECT, RetroPadButton.START,
                ) + dpad
                SystemId.GBA -> listOf(RetroPadButton.B, RetroPadButton.A, RetroPadButton.L, RetroPadButton.R) + common
                // Nintendo 64: A (RetroPad B), B (Y), Z (L2), L, R y Start. Los botones C van al stick derecho (analógico).
                SystemId.N64 -> listOf(
                    RetroPadButton.B, RetroPadButton.Y, RetroPadButton.L2, RetroPadButton.L, RetroPadButton.R, RetroPadButton.START,
                ) + dpad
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
                // Números romanos del mando: I = RetroPad A (derecha), II = B (abajo), III = Y, IV = X, V = L, VI = R.
                SystemId.PCENGINE -> when (button) {
                    RetroPadButton.A -> "1"
                    RetroPadButton.B -> "2"
                    RetroPadButton.Y -> "3"
                    RetroPadButton.X -> "4"
                    RetroPadButton.L -> "5"
                    RetroPadButton.R -> "6"
                    RetroPadButton.L2 -> MODE_SWITCH_LABEL
                    RetroPadButton.START -> "Run"
                    else -> button.label
                }
                SystemId.NGP, SystemId.NGPC -> if (button == RetroPadButton.START) "Option" else button.label
                SystemId.DREAMCAST, SystemId.NAOMI, SystemId.ATOMISWAVE -> when (button) {
                    RetroPadButton.B -> "A"
                    RetroPadButton.A -> "B"
                    RetroPadButton.Y -> "X"
                    RetroPadButton.X -> "Y"
                    else -> button.label
                }
                SystemId.PICO8 -> when (button) {
                    RetroPadButton.A -> "○"
                    RetroPadButton.B -> "✕"
                    else -> button.label
                }
                SystemId.N64 -> when (button) {
                    RetroPadButton.B -> "A"
                    RetroPadButton.Y -> "B"
                    RetroPadButton.L2 -> "Z"
                    else -> button.label
                }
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
        fun keyName(keyCode: Int): String = if (keyCode == NO_KEY) "Sin asignar" else KeyEvent.keyCodeToString(keyCode)
            .removePrefix("KEYCODE_").removePrefix("BUTTON_").replace('_', ' ')
    }
}
