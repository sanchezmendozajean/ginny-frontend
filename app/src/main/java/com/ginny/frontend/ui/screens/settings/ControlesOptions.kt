package com.ginny.frontend.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginny.frontend.R
import com.ginny.frontend.data.model.SystemCatalog
import com.ginny.frontend.data.model.SystemId
import com.ginny.frontend.emulation.InternalCores
import com.ginny.frontend.emulation.PhysicalControl
import com.ginny.frontend.emulation.RetroPadButton
import com.ginny.frontend.emulation.RetroPadMapping
import com.ginny.frontend.ui.components.ControllerDiagram
import com.ginny.frontend.ui.components.arrowDegreesFor
import com.ginny.frontend.ui.components.padIconFor
import com.ginny.frontend.ui.components.settings.GinnyButton
import com.ginny.frontend.ui.components.settings.GinnyDropdown
import com.ginny.frontend.ui.components.settings.SettingsDivider
import com.ginny.frontend.ui.components.settings.SettingsGroup
import com.ginny.frontend.ui.components.settings.SettingsRow
import com.ginny.frontend.ui.components.settings.settingsFocus
import com.ginny.frontend.ui.screens.games.DialogCard
import com.ginny.frontend.ui.screens.games.DialogTitle
import com.ginny.frontend.ui.theme.GinnyFont
import com.ginny.frontend.ui.theme.GinnyThemes
import kotlinx.coroutines.launch

/**
 * Configuración > Controles: qué botón del sistema activa cada control del mando.
 *
 * Se elige un sistema del emulador integrado y se ve el dibujo del mando del dispositivo: los controles que activan un
 * botón de ese sistema se pintan de blanco con el nombre del botón; los demás quedan negros. Tocar un control (o
 * pulsar A sobre él con el mando) lista los botones del sistema, y el que se elige queda asignado a ese control.
 *
 * La distribución (Xbox o Nintendo) es la misma de Interfaz > Botones > Distribución; decide qué letra lleva cada botón
 * frontal, así que los controles se guardan por **posición** y no cambian al alternar entre una y otra.
 */
@Composable
fun ControlesOptions(viewModel: SettingsViewModel) {
    val settings = viewModel.settings
    val scope = rememberCoroutineScope()
    val systems = remember { SystemCatalog.allSortedByName.filter { InternalCores.forSystem(it.id).isNotEmpty() } }
    var systemId by rememberSaveable { mutableStateOf(SystemId.NES) }
    val system = SystemCatalog.byId.getValue(systemId)
    val buttons = remember(systemId) { RetroPadMapping.buttonsFor(systemId) }

    val mappingFlow = remember(systemId) { settings.retroPadMappingFor(systemId) }
    val mapping by mappingFlow.collectAsState(initial = RetroPadMapping.forSystem(systemId))

    // El control que se está reasignando: el diálogo con la lista de botones sale encima de toda la Configuración.
    var picking by remember { mutableStateOf<PhysicalControl?>(null) }
    val overlayHost = LocalSettingsOverlay.current
    val shownPicking = picking
    DisposableEffect(shownPicking, overlayHost, systemId, mapping) {
        if (shownPicking != null && overlayHost != null) {
            overlayHost.show {
                ControlPickerDialog(
                    control = shownPicking,
                    systemId = systemId,
                    systemName = system.displayName,
                    buttons = if (shownPicking.stick != null) buttons + RetroPadButton.ANALOG else buttons,
                    current = mapping.buttonFor(shownPicking)?.takeIf { it in buttons || (shownPicking.stick != null && it == RetroPadButton.ANALOG) },
                    onPick = { button ->
                        picking = null
                        scope.launch { settings.setRetroPadMappingFor(systemId, mapping.assign(shownPicking.keyCode(mapping.layout), button)) }
                    },
                    onCancel = { picking = null },
                )
            }
        }
        onDispose { overlayHost?.hide() }
    }

    SettingsGroup("Mando") {
        SettingsRow(title = "Sistema", subtitle = "Solo los que se juegan con Ginny (integrado).") {
            GinnyDropdown(
                selected = systemId,
                options = systems.map { it.displayName to it.id },
                onSelect = { systemId = it },
                width = 260.dp,
            )
        }
    }

    SettingsGroup(system.displayName) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            Text(
                text = "Toca un control para elegir qué botón de ${system.displayName} activa. En blanco, los que ya activan " +
                    "un botón de este sistema.",
                fontFamily = GinnyFont, fontWeight = FontWeight.Medium, fontSize = 13.sp,
                color = GinnyThemes.current.muted,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            ControllerDiagram(
                systemId = systemId,
                buttons = buttons,
                mapping = mapping,
                onTap = { picking = it },
                spotModifier = { control -> Modifier.settingsFocus(onActivate = { picking = control }) },
                modifier = Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(0.9f), // 90 % del ancho
            )
        }
        SettingsDivider()
        SettingsRow(
            title = "Restablecer controles",
            subtitle = "Vuelve a la posición del mando original de ${system.displayName}.",
        ) {
            GinnyButton("Restablecer", enabled = mapping.isCustom, onClick = {
                scope.launch { settings.setRetroPadMappingFor(systemId, mapping.reset()) }
            })
        }
    }
}

// ── Lista de botones del sistema ─────────────────────────────────────────────────────────────────────────────

/** Los botones del sistema, para elegir cuál activa [control]. El que lo activa ahora sale resaltado. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ControlPickerDialog(
    control: PhysicalControl,
    systemId: SystemId,
    systemName: String,
    buttons: List<RetroPadButton>,
    current: RetroPadButton?,
    onPick: (RetroPadButton?) -> Unit,
    onCancel: () -> Unit,
) {
    BackHandler(onBack = onCancel) // B cancela
    DialogCard(onDismiss = onCancel, contentWidth = 420.dp, focusLast = false) {
        DialogTitle(control.label)
        Text(
            text = "¿Qué botón de $systemName debe activar este control?",
            fontFamily = GinnyFont, fontWeight = FontWeight.Medium, fontSize = 14.sp,
            color = GinnyThemes.current.muted,
        )
        // Los botones se acomodan en las filas que hagan falta; los de solo ícono son estrechos para no dejar huecos.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons.forEach { button ->
                val label = RetroPadMapping.pickerLabel(systemId, button, control)
                val icon = padIconFor(label)
                val arrow = arrowDegreesFor(label)
                val slot: (@Composable (Color) -> Unit)? = when {
                    arrow != null -> { tint -> Icon(painterResource(R.drawable.ic_play), null, tint = tint, modifier = Modifier.size(16.dp).rotate(arrow)) }
                    icon != null -> { tint -> Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(16.dp)) }
                    else -> null
                }
                GinnyButton(
                    text = if (slot != null) "" else label,
                    leadingIcon = slot,
                    primary = button == current,
                    onClick = { onPick(button) },
                    modifier = if (slot != null) Modifier.width(60.dp) else Modifier,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), modifier = Modifier.fillMaxWidth()) {
            GinnyButton("Ninguno", primary = current == null, onClick = { onPick(null) })
            GinnyButton("Cancelar", onClick = onCancel)
        }
    }
}
