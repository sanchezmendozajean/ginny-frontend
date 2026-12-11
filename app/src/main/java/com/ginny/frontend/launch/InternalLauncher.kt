package com.ginny.frontend.launch

import android.content.Context
import android.content.Intent
import com.ginny.frontend.data.model.EmulatorTarget
import com.ginny.frontend.emulation.EmulationActivity

/**
 * Emulación integrada: en vez de delegar en otra app, abre la [EmulationActivity] de la propia Ginny. No hay nada
 * que instalar, así que [isInstalled] es siempre verdadero y no hay página de descarga.
 *
 * La transición sin animación la aplica [LauncherStrategy.launch], igual que con los emuladores externos.
 */
class InternalLauncher : LauncherStrategy {
    override val emulator: EmulatorTarget = EmulatorTarget.GINNY

    override fun isInstalled(context: Context, packageNameOverride: String?): Boolean = true

    override fun buildIntent(context: Context, request: LaunchRequest, packageNameOverride: String?): Intent {
        val coreId = request.internalCoreId
            ?: error("La emulación integrada requiere un core para ${request.game.systemId}")
        return EmulationActivity.intent(context, request.game, coreId)
    }

    override fun storeUrl(): String? = null
}
