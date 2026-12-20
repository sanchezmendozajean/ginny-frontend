package com.ginny.frontend.emulation.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginny.frontend.ui.components.ButtonLegend
import com.ginny.frontend.ui.components.FaceButton
import com.ginny.frontend.ui.theme.GinnyFont
import com.ginny.frontend.ui.theme.GinnyThemes

/**
 * Aviso al abrir Ginny cuando un core no llegó a arrancar el juego (falló o cerró el proceso): ofrece quitarlo para
 * volver a descargarlo la próxima vez que se juegue. A = «Quitar core», B = conservarlo. Las teclas las maneja
 * `MainActivity` (esta capa solo dibuja); los botones también se pueden tocar.
 */
@Composable
fun CoreFailureModal(coreName: String, onRemove: () -> Unit, onKeep: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f))
            .pointerInput(Unit) { detectTapGestures { } }, // bloquea los toques hacia lo de atrás
    ) {
        PausePanel(width = 460.dp) {
            PanelTitle("El core falló")
            Text(
                text = "$coreName no llegó a iniciar el juego. ¿Quitarlo? La próxima vez que juegues, Ginny ofrecerá descargarlo de nuevo.",
                fontFamily = GinnyFont,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                color = GinnyThemes.current.ink,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                PausePill(text = "Conservar", selected = false, onClick = onKeep)
                PausePill(text = "Quitar core", selected = true, onClick = onRemove)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ButtonLegend(FaceButton.A, "Quitar core")
                ButtonLegend(FaceButton.B, "Conservar")
            }
        }
    }
}
