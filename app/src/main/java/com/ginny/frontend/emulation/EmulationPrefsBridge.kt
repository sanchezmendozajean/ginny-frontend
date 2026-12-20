package com.ginny.frontend.emulation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ginny.frontend.GinnyApplication
import com.ginny.frontend.data.model.SystemId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Puente para que el proceso `:emu` guarde ajustes: el DataStore de Ginny solo puede escribirlo un proceso, así que
 * el juego manda el cambio por un broadcast explícito (no exportado) y lo escribe el proceso principal.
 */
object EmulationPrefsBridge {
    private const val ACTION_SHADER = "com.ginny.frontend.emulation.SET_SHADER"
    private const val ACTION_MAPPING = "com.ginny.frontend.emulation.SET_MAPPING"
    private const val EXTRA_SYSTEM = "system"
    private const val EXTRA_VALUE = "value"

    fun sendShader(context: Context, system: SystemId, shader: GameShader) =
        send(context, ACTION_SHADER, system, shader.id)

    fun sendMapping(context: Context, system: SystemId, mapping: RetroPadMapping) =
        send(context, ACTION_MAPPING, system, mapping.encode())

    private fun send(context: Context, action: String, system: SystemId, value: String) {
        context.sendBroadcast(
            Intent(context, EmulationPrefsReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_SYSTEM, system.name)
                .putExtra(EXTRA_VALUE, value),
        )
    }

    /** Aplica un cambio recibido. Solo corre en el proceso principal. */
    internal suspend fun apply(context: Context, intent: Intent) {
        val system = intent.getStringExtra(EXTRA_SYSTEM)?.let { runCatching { SystemId.valueOf(it) }.getOrNull() } ?: return
        val value = intent.getStringExtra(EXTRA_VALUE) ?: return
        val settings = (context.applicationContext as GinnyApplication).container.settingsRepository
        when (intent.action) {
            ACTION_SHADER -> settings.setEmulationShaderFor(system, GameShader.byId(value))
            ACTION_MAPPING -> settings.setRetroPadMappingFor(system, RetroPadMapping.decode(value, settings.buttonLayout.first(), system))
        }
    }
}

/** Recibe en el proceso principal lo que manda [EmulationPrefsBridge]. */
class EmulationPrefsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                EmulationPrefsBridge.apply(context, intent)
            } finally {
                pending.finish()
            }
        }
    }
}
