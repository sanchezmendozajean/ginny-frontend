package com.ginny.frontend.emulation.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginny.frontend.emulation.EmulationViewModel
import com.ginny.frontend.emulation.SaveDates
import com.ginny.frontend.emulation.SavedGame
import com.ginny.frontend.emulation.SaveStateRepository
import com.ginny.frontend.ui.components.ButtonLegend
import com.ginny.frontend.ui.components.FaceButton
import com.ginny.frontend.ui.theme.GinnyFont
import com.ginny.frontend.ui.theme.GinnyThemes

private val CardWidth = 108.dp

/**
 * Las partidas guardadas del juego, de la más reciente a la más antigua (cuadrícula de [EmulationViewModel.SaveColumns]
 * columnas; con el máximo de 10 son dos filas): miniatura y fecha. La cruceta mueve, A carga, B vuelve al menú. Guardar
 * no pasa por aquí: siempre añade una partida nueva.
 */
@Composable
fun LoadStateModal(vm: EmulationViewModel) {
    val palette = GinnyThemes.current
    val columns = EmulationViewModel.SaveColumns
    PausePanel(width = (CardWidth * columns) + 8.dp * (columns - 1) + 48.dp) {
        PanelTitle("Cargar partida")
        if (vm.saves.isEmpty()) {
            Text(
                text = "Todavía no hay partidas guardadas de este juego.",
                fontFamily = GinnyFont,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                color = palette.muted,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        }
        vm.saves.chunked(columns).forEachIndexed { row, rowSaves ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowSaves.forEachIndexed { col, save ->
                    val index = row * columns + col
                    SaveCard(save = save, selected = index == vm.saveIndex, onClick = { vm.tapSave(index) })
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 4.dp)) {
            if (vm.saves.isNotEmpty()) ButtonLegend(FaceButton.A, "Cargar")
            ButtonLegend(FaceButton.B, "Volver")
        }
    }
}

@Composable
private fun SaveCard(save: SavedGame, selected: Boolean, onClick: () -> Unit) {
    val palette = GinnyThemes.current
    val shape = RoundedCornerShape(12.dp)
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .width(CardWidth)
            .pointerInput(onClick) { detectTapGestures { onClick() } },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 2f)
                .clip(shape)
                .background(palette.background, shape)
                .border(if (selected) 3.dp else 1.dp, if (selected) palette.accent else palette.muted.copy(alpha = 0.3f), shape),
        ) {
            val thumbnail = save.thumbnail
            if (thumbnail != null) {
                Image(
                    bitmap = thumbnail.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text("Sin miniatura", fontFamily = GinnyFont, fontWeight = FontWeight.Medium, fontSize = 11.sp, color = palette.muted)
            }
        }
        Text(
            text = SaveDates.format(save.savedAtMillis),
            fontFamily = GinnyFont,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            color = palette.ink,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
