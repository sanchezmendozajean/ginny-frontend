package com.ginny.frontend

import android.app.Application
import com.ginny.frontend.di.AppContainer
import com.ginny.frontend.emulation.EmulationEnv
import com.ginny.frontend.emulation.EmulationProcess

class GinnyApplication : Application() {
    private var mainContainer: AppContainer? = null

    /** El contenedor de la app. Solo existe en el proceso principal: el de la emulación (`:emu`) usa [emulationEnv]. */
    val container: AppContainer
        get() = mainContainer ?: error("AppContainer solo existe en el proceso principal")

    /** Lo mínimo para el proceso de la emulación (ajustes de solo lectura, cores, marca de arranque). */
    val emulationEnv: EmulationEnv by lazy { EmulationEnv(this) }

    override fun onCreate() {
        super.onCreate()
        if (!EmulationProcess.isEmulationProcess(this)) mainContainer = AppContainer(this)
    }
}
