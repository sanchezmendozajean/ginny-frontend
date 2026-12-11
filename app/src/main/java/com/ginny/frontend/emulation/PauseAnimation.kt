package com.ginny.frontend.emulation

/**
 * Tiempos y opacidad de la animación de pausa (plan, sección 6.3). Todo en un solo lugar para ajustarlo probando en
 * el dispositivo.
 */
object PauseAnimation {
    /** Opacidad final del negro sobre el juego al pausar (probar valores entre 0.8 y 1.0). */
    const val PAUSE_DIM_ALPHA = 0.82f

    /** Al pausar: fundido del juego hacia negro. */
    const val DIM_IN_MS = 200

    /** Al pausar: el menú empieza cuando el fundido va por la mitad, y aparece con fade de [MENU_IN_MS]. */
    const val MENU_IN_DELAY_MS = DIM_IN_MS / 2
    const val MENU_IN_MS = 150

    /** Al continuar (más rápido): el menú se va primero y luego el juego se aclara. */
    const val MENU_OUT_MS = 100
    const val DIM_OUT_MS = 150

    /** Cuánto se queda visible un aviso breve («Guardado en slot 3»). */
    const val MESSAGE_MS = 1800L
}
