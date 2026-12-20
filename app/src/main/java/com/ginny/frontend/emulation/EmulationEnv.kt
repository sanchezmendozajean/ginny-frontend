package com.ginny.frontend.emulation

import android.content.Context
import com.ginny.frontend.data.MusicRepository
import com.ginny.frontend.data.SettingsRepository

/**
 * Lo mínimo que necesita [EmulationActivity], que corre en su propio proceso (`:emu`). **No** se crea el `AppContainer`
 * completo allí: arrancaría la sincronización de `ginny.cfg`, que con un DataStore desactualizado podría pisar los
 * ajustes que escribe el proceso principal.
 *
 * Importante: el proceso `:emu` solo **lee** ajustes (el DataStore no admite dos procesos escribiendo el mismo
 * archivo). Lo que el juego quiere guardar (shader, controles) va al proceso principal por
 * [EmulationPrefsBridge].
 */
class EmulationEnv(context: Context) {
    val settingsRepository = SettingsRepository(context)
    val musicRepository = MusicRepository(context)
    val coreRepository = CoreRepository(context)
    val coreLaunchGuard = CoreLaunchGuard(context)
}
