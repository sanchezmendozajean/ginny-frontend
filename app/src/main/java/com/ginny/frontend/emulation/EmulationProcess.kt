package com.ginny.frontend.emulation

import android.app.Application
import android.os.Process
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * La emulación corre en su propio proceso (`android:process=":emu"` en el manifiesto). Si un core nativo se cae, se
 * cae ese proceso y Ginny sigue viva; al cerrar un juego el proceso se termina, así cada partida empieza con el estado
 * nativo del core limpio.
 */
object EmulationProcess {
    private const val SUFFIX = ":emu"

    /** Se incrementa con cada juego que se abre: permite no matar el proceso si otro juego ya empezó en él. */
    @Volatile private var generation = 0

    fun isEmulationProcess(app: Application): Boolean = Application.getProcessName().endsWith(SUFFIX)

    fun onGameStarted() {
        generation++
    }

    /**
     * Termina el proceso `:emu` cuando acaba el juego, después de que las copias pendientes a la Carpeta de Usuario
     * terminen (hasta 10 s). Si mientras tanto se abrió otro juego en el mismo proceso, no lo toca.
     */
    fun retire(sync: UserSaveSync?) {
        val mine = generation
        Thread {
            runBlocking { withTimeoutOrNull(FLUSH_TIMEOUT_MS) { sync?.flush() } }
            if (generation == mine) Process.killProcess(Process.myPid())
        }.start()
    }

    private const val FLUSH_TIMEOUT_MS = 10_000L
}
