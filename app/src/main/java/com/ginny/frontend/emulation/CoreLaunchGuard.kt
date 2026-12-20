package com.ginny.frontend.emulation

import android.content.Context
import java.io.File
import java.io.FileOutputStream

/**
 * Detecta un core que no llega a arrancar (plan 5.3.1, «Seguridad ante un core roto»). Antes de cargar un juego se
 * anota «arrancando con X» y se borra cuando el primer frame se dibuja; si al volver a Ginny la marca sigue ahí, el
 * core falló o cerró el proceso.
 *
 * Es un archivo (con `fsync`) y no SharedPreferences ni DataStore: el juego corre en otro proceso (`:emu`) que puede
 * morir de golpe, y SharedPreferences no se comparte bien entre procesos (cada uno guarda su copia en memoria).
 */
class CoreLaunchGuard(context: Context) {
    private val file = File(context.applicationContext.filesDir, "core_launch_guard.txt")

    /** Se va a cargar un juego con el core [coreId]. */
    fun markStarting(coreId: String) {
        runCatching { FileOutputStream(file).use { it.write(coreId.toByteArray()); it.fd.sync() } }
    }

    /** El core arrancó bien (primer frame) o el juego se cerró sin fallo: ya no hay nada pendiente. */
    fun clear() {
        file.delete()
    }

    /** Id del core que dejó la marca sin borrar, o null. */
    fun pendingFailure(): String? =
        runCatching { file.takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() } }.getOrNull()
}
