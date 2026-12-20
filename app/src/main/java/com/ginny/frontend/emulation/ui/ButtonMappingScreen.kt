package com.ginny.frontend.emulation.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ginny.frontend.emulation.EmulationViewModel
import com.ginny.frontend.emulation.RetroPadMapping
import com.ginny.frontend.ui.components.ButtonLegend
import com.ginny.frontend.ui.components.FaceButton
import kotlin.math.roundToInt

private val MappingRowHeight = 36.dp

/**
 * «Definir botones»: los controles del juego del sistema actual. Elegir un botón con A muestra «Presiona el botón para
 * X…» con cuenta regresiva de 5 s; lo siguiente que se pulse se asigna. El último renglón restablece los valores por
 * defecto. Atrás del sistema cancela una asignación en curso.
 */
@Composable
fun ButtonMappingScreen(vm: EmulationViewModel) {
    PausePanel(width = 380.dp) {
        PanelTitle("Definir botones")
        // Hasta 14 filas: no caben en una pantalla de ~470 dp, así que la lista se desplaza siguiendo el cursor.
        val scroll = rememberScrollState()
        val rowPx = with(LocalDensity.current) { MappingRowHeight.toPx() }
        LaunchedEffect(vm.mappingIndex) {
            scroll.animateScrollTo((vm.mappingIndex * rowPx - rowPx * 2).coerceAtLeast(0f).roundToInt())
        }
        Column(Modifier.heightIn(max = 220.dp).verticalScroll(scroll)) {
            vm.mappingButtons.forEachIndexed { index, button ->
                val listening = vm.listeningIndex == index
                PauseRow(
                    label = button.label,
                    highlighted = index == vm.mappingIndex,
                    onClick = { vm.tapMapping(index) },
                    rowHeight = MappingRowHeight,
                    trailing = if (listening) {
                        "Presiona un botón... ${vm.listeningSeconds}"
                    } else {
                        RetroPadMapping.keyName(vm.retroMapping.keyCodeFor(button))
                    },
                    trailingMuted = !listening,
                )
            }
            PauseRow(
                label = "Restablecer valores por defecto",
                highlighted = vm.mappingIndex == vm.mappingButtons.size,
                onClick = { vm.tapMapping(vm.mappingButtons.size) },
                rowHeight = MappingRowHeight,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 4.dp)) {
            ButtonLegend(FaceButton.A, "Asignar")
            ButtonLegend(FaceButton.B, "Volver")
        }
    }
}
