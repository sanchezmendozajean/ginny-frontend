package com.ginny.frontend.launch

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import com.ginny.frontend.data.model.EmulatorTarget
import com.ginny.frontend.data.model.GameEntry

/** La Activity que hay detrás de un Context (la interfaz usa el de Compose, que puede venir envuelto). */
private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/** What to launch a game with: the game itself, and the RetroArch core (if applicable). */
data class LaunchRequest(
    val game: GameEntry,
    val retroArchCoreSoFileName: String? = null,
    /** Id del core integrado ([com.ginny.frontend.emulation.InternalCore.id]), solo para [EmulatorTarget.GINNY]. */
    val internalCoreId: String? = null,
)

sealed interface LaunchResult {
    data object Launched : LaunchResult
    data class EmulatorNotInstalled(val emulator: EmulatorTarget, val storeUrl: String?) : LaunchResult
    /** El core integrado que necesita el juego no está instalado: hay que descargarlo o importarlo. */
    data class CoreMissing(val core: com.ginny.frontend.emulation.InternalCore) : LaunchResult
    /** Un juego de CD del emulador integrado necesita el permiso «Acceso a todos los archivos» y aún no se concedió. */
    data object NeedsAllFilesAccess : LaunchResult
    data class Failed(val message: String) : LaunchResult
}

/**
 * One implementation per emulator. Casi todos son apps externas a las que se delega con un Intent
 * explícito; la excepción es [InternalLauncher], que abre la `EmulationActivity` de la propia Ginny
 * (emulación integrada, LibretroDroid).
 */
interface LauncherStrategy {
    val emulator: EmulatorTarget

    fun isInstalled(context: Context, packageNameOverride: String? = null): Boolean {
        val packageName = packageNameOverride ?: emulator.packageName
        return runCatching { context.packageManager.getPackageInfo(packageName, 0) }.isSuccess
    }

    fun buildIntent(context: Context, request: LaunchRequest, packageNameOverride: String? = null): Intent

    fun launch(context: Context, request: LaunchRequest, packageNameOverride: String? = null): LaunchResult {
        if (!isInstalled(context, packageNameOverride)) {
            return LaunchResult.EmulatorNotInstalled(emulator, storeUrl())
        }
        return runCatching {
            // Sin la animación de transición del sistema (la ventana deslizándose): la pantalla ya está en
            // negro y el emulador debe aparecer de golpe. Se pide de dos maneras porque Android no siempre
            // respeta una sola, sobre todo al cambiar de aplicación.
            val noAnimation = ActivityOptions.makeCustomAnimation(context, 0, 0).toBundle()
            context.startActivity(buildIntent(context, request, packageNameOverride), noAnimation)
            @Suppress("DEPRECATION") // sigue funcionando en Android 14+; la alternativa nueva no cubre este caso
            context.findActivity()?.overridePendingTransition(0, 0)
            LaunchResult.Launched
        }.getOrElse { e ->
            LaunchResult.Failed(e.message ?: "No se pudo iniciar ${emulator.displayName}")
        }
    }

    /** Google Play Store deep link is intentionally not used (no Play Services dependency) — this
     * points to the emulator's own download page when known, so the "missing emulator" dialog can
     * offer a link. Null when there's no stable canonical page to point to. */
    fun storeUrl(): String?
}
