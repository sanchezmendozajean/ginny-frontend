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
import com.ginny.frontend.emulation.SaveSlot
import com.ginny.frontend.emulation.SaveStateRepository
import com.ginny.frontend.ui.components.ButtonLegend
import com.ginny.frontend.ui.components.FaceButton
import com.ginny.frontend.ui.theme.GinnyFont
import com.ginny.frontend.ui.theme.GinnyThemes
import java.text.DateFormat
import java.util.Date

private val CardWidth = 132.dp

/**
 * Cuadrícula de slots (4 columnas: el automático de salida y los 6 normales): miniatura, número y fecha. Con
 * [saving] = true es «Guardar en…» (todos los slots están ocupados y hay que elegir cuál sobrescribir): no incluye el
 * automático. La cruceta mueve, A elige, B vuelve al menú.
 */
@Composable
fun LoadStateModal(vm: EmulationViewModel, saving: Boolean) {
    val palette = GinnyThemes.current
    val total = SaveStateRepository.SLOT_COUNT + 1
    PausePanel(width = (CardWidth * EmulationViewModel.SlotColumns) + 8.dp * (EmulationViewModel.SlotColumns - 1) + 48.dp) {
        PanelTitle(if (saving) "Guardar en..." else "Cargar")
        for (rowStart in 0 until total step EmulationViewModel.SlotColumns) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (index in rowStart until minOf(rowStart + EmulationViewModel.SlotColumns, total)) {
                    if (saving && index == 0) {
                        Box(Modifier.width(CardWidth)) // el automático no se sobrescribe a mano
                    } else {
                        SlotCard(
                            index = index,
                            slot = vm.slots.getOrNull(index),
                            selected = index == vm.slotIndex,
                            onClick = { vm.tapSlot(index) },
                        )
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 4.dp)) {
            ButtonLegend(FaceButton.A, if (saving) "Sobrescribir" else "Cargar")
            ButtonLegend(FaceButton.B, "Volver")
        }
        if (saving) {
            Text(
                text = "Todos los slots están ocupados: elige cuál reemplazar.",
                fontFamily = GinnyFont,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                color = palette.muted,
            )
        }
    }
}

@Composable
private fun SlotCard(index: Int, slot: SaveSlot?, selected: Boolean, onClick: () -> Unit) {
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
            val thumbnail = slot?.thumbnail
            when {
                thumbnail != null -> Image(
                    bitmap = thumbnail.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                slot != null -> Text("Sin miniatura", fontFamily = GinnyFont, fontWeight = FontWeight.Medium, fontSize = 11.sp, color = palette.muted)
                else -> Text("Vacío", fontFamily = GinnyFont, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.muted)
            }
        }
        Text(
            text = if (index == 0) "Automático" else "Slot $index",
            fontFamily = GinnyFont,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 13.sp,
            color = palette.ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = slot?.let { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it.savedAtMillis)) } ?: " ",
            fontFamily = GinnyFont,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            color = palette.muted,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
