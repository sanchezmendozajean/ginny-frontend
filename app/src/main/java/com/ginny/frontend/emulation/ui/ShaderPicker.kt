package com.ginny.frontend.emulation.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ginny.frontend.emulation.EmulationViewModel
import com.ginny.frontend.emulation.GameShader
import com.ginny.frontend.ui.components.ButtonLegend
import com.ginny.frontend.ui.components.FaceButton

/**
 * Lista de shaders con **vista previa en vivo**: al mover el cursor el shader se aplica al juego que se ve detrás (el
 * negro baja mientras esta pantalla está abierta). A confirma y guarda para el sistema; B restaura el anterior.
 */
@Composable
fun ShaderPicker(vm: EmulationViewModel) {
    PausePanel(width = 300.dp) {
        PanelTitle("Shaders")
        Column {
            GameShader.entries.forEachIndexed { index, shader ->
                PauseRow(
                    label = shader.label,
                    highlighted = index == vm.shaderIndex,
                    onClick = { vm.tapShader(index) },
                    trailing = if (shader == vm.activeShader) "✓" else null,
                    trailingMuted = false,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 4.dp)) {
            ButtonLegend(FaceButton.A, "Elegir")
            ButtonLegend(FaceButton.B, "Cancelar")
        }
    }
}
