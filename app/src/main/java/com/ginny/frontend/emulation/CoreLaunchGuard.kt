package com.ginny.frontend.emulation

import android.content.Context

/**
 * Detecta un core importado que no llega a arrancar (plan 5.3.1, «Seguridad ante un core roto»). Antes de cargar un
 * juego con un core importado se anota «arrancando con X» y se borra cuando el primer frame se dibuja; si al abrir
 * Ginny la marca sigue ahí, el core falló o cerró el proceso.
 *
 * Usa `SharedPreferences.commit()` (síncrono) y no DataStore: si el core mata el proceso, una escritura asíncrona se
 * perdería justo cuando hace falta.
 */
class CoreLaunchGuard(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("core_launch_guard", Context.MODE_PRIVATE)

    /** Se va a cargar un juego con el core importado [coreId]. */
    fun markStarting(coreId: String) {
        prefs.edit().putString(KEY_STARTING, coreId).commit()
    }

    /** El core arrancó bien (primer frame) o el juego se cerró sin fallo: ya no hay nada pendiente. */
    fun clear() {
        prefs.edit().remove(KEY_STARTING).commit()
    }

    /** Id del core importado que dejó la marca sin borrar, o null. */
    fun pendingFailure(): String? = prefs.getString(KEY_STARTING, null)

    private companion object {
        const val KEY_STARTING = "starting_imported_core"
    }
}
