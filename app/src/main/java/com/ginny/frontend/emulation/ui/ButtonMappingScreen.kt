package com.ginny.frontend.emulation.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginny.frontend.R
import com.ginny.frontend.data.model.SystemId
import com.ginny.frontend.emulation.EmulationViewModel
import com.ginny.frontend.emulation.PhysicalControl
import com.ginny.frontend.emulation.RetroPadButton
import com.ginny.frontend.emulation.RetroPadMapping
import com.ginny.frontend.ui.components.ButtonLegend
import com.ginny.frontend.ui.components.ControllerDiagram
import com.ginny.frontend.ui.components.FaceButton
import com.ginny.frontend.ui.components.arrowDegreesFor
import com.ginny.frontend.ui.components.padIconFor
import com.ginny.frontend.ui.theme.GinnyFont
import com.ginny.frontend.ui.theme.GinnyThemes
import com.ginny.frontend.ui.theme.adjust
import kotlin.math.roundToInt

private val PickerRowHeight = 36.dp

/**
 * «Definir botones»: el dibujo del mando de Configuración > Controles con lo que activa cada control en este sistema. La
 * cruceta mueve el cursor por los controles; A (o tocar un control) abre la lista de botones del sistema y el que se elige
 * queda asignado a ese control. «Restablecer» (debajo del dibujo) vuelve a los valores por defecto. B vuelve.
 */
@Composable
fun ButtonMappingScreen(vm: EmulationViewModel) {
    val systemId = vm.mappingSystem ?: return
    val picking = vm.pickingControl
    if (picking != null) {
        PickerPanel(vm, systemId, picking)
        return
    }
    PausePanel(width = 480.dp) {
        PanelTitle("Definir botones")
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ControllerDiagram(
                systemId = systemId,
                buttons = vm.mappingButtons,
                mapping = vm.retroMapping,
                onTap = { vm.tapControl(it) },
                cursor = if (vm.resetFocused) null else vm.mappingCursor,
                modifier = Modifier.fillMaxWidth(0.9f), // 90 % del ancho del panel
            )
        }
        PauseRow(
            label = "Restablecer valores por defecto",
            highlighted = vm.resetFocused,
            onClick = { vm.tapReset() },
            rowHeight = 32.dp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ButtonLegend(FaceButton.A, "Elegir")
            ButtonLegend(FaceButton.B, "Volver")
        }
    }
}

/** La lista de botones del sistema (más «Stick izquierdo/derecho» en un stick y «Ninguno») para el control [control]. */
@Composable
private fun PickerPanel(vm: EmulationViewModel, systemId: SystemId, control: PhysicalControl) {
    val options = vm.pickerOptions
    val current = vm.retroMapping.buttonFor(control)
    PausePanel(width = 340.dp) {
        PanelTitle(control.label)
        // Hasta unas veinte opciones: no caben en una pantalla de ~470 dp, así que la lista se desplaza siguiendo el cursor.
        val scroll = rememberScrollState()
        val rowPx = with(LocalDensity.current) { PickerRowHeight.toPx() }
        LaunchedEffect(vm.pickerIndex) {
            scroll.animateScrollTo((vm.pickerIndex * rowPx - rowPx * 2).coerceAtLeast(0f).roundToInt())
        }
        Column(Modifier.heightIn(max = 250.dp).verticalScroll(scroll)) {
            options.forEachIndexed { index, button ->
                PickerRow(
                    button = button,
                    systemId = systemId,
                    control = control,
                    highlighted = index == vm.pickerIndex,
                    chosen = button == current,
                    onClick = { vm.tapPick(index) },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 4.dp)) {
            ButtonLegend(FaceButton.A, "Asignar")
            ButtonLegend(FaceButton.B, "Cancelar")
        }
    }
}

/** Una opción de la lista: el ícono del botón (o su nombre, si no tiene) y ✓ si es el que activa el control ahora. */
@Composable
private fun PickerRow(button: RetroPadButton?, systemId: SystemId, control: PhysicalControl, highlighted: Boolean, chosen: Boolean, onClick: () -> Unit) {
    val palette = GinnyThemes.current
    val accentText = palette.accent.adjust(lightness = 0.45f)
    val label = if (button == null) "Ninguno" else RetroPadMapping.pickerLabel(systemId, button, control)
    val icon = if (button == null) null else padIconFor(label)
    val arrow = arrowDegreesFor(label)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(PickerRowHeight)
            .then(if (highlighted) Modifier.background(palette.accent.copy(alpha = 0.15f), RoundedCornerShape(12.dp)) else Modifier)
            .pointerInput(onClick) { detectTapGestures { onClick() } }
            .padding(horizontal = 12.dp),
    ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            when {
                arrow != null -> Icon(painterResource(R.drawable.ic_play), label, tint = palette.ink, modifier = Modifier.size(22.dp).rotate(arrow))
                icon != null -> Icon(painterResource(icon), label, tint = palette.ink, modifier = Modifier.size(22.dp))
                else -> Text(
                    text = label,
                    fontFamily = GinnyFont,
                    fontWeight = if (chosen) FontWeight.ExtraBold else FontWeight.Bold,
                    fontSize = 15.sp,
                    color = if (chosen) accentText else palette.ink,
                    maxLines = 1,
                )
            }
        }
        if (chosen) Text("✓", fontWeight = FontWeight.ExtraBold, color = accentText)
    }
}
