package com.ginny.frontend.emulation.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginny.frontend.emulation.EmulationViewModel
import com.ginny.frontend.ui.theme.GinnyFont
import com.ginny.frontend.ui.theme.GinnyThemes

/**
 * «¿Guardar el estado antes de salir?»: Sí (guarda el slot automático de salida y sale), No (sale; las partidas del
 * propio juego siempre se guardan) y Cancelar (vuelve al menú). Izquierda / derecha mueven, A elige, B cancela.
 */
@Composable
fun ExitGameModal(vm: EmulationViewModel) {
    PausePanel(width = 420.dp) {
        PanelTitle("Salir del juego")
        Text(
            text = "¿Guardar el estado antes de salir?",
            fontFamily = GinnyFont,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            color = GinnyThemes.current.ink,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) {
            EmulationViewModel.ExitOptions.forEachIndexed { index, label ->
                PausePill(text = label, selected = index == vm.exitIndex, onClick = { vm.tapExit(index) })
            }
        }
    }
}
