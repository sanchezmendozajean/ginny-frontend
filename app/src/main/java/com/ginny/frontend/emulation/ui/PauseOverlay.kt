package com.ginny.frontend.emulation.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import com.ginny.frontend.R
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginny.frontend.emulation.EmulationViewModel
import com.ginny.frontend.emulation.PauseAnimation
import com.ginny.frontend.emulation.PauseScreen
import com.ginny.frontend.ui.components.ButtonLegend
import com.ginny.frontend.ui.components.FaceButton
import com.ginny.frontend.ui.screens.settings.SettingsModalCornerRadius
import com.ginny.frontend.ui.theme.GinnyFont
import com.ginny.frontend.ui.theme.GinnyThemes
import com.ginny.frontend.ui.theme.adjust
import kotlinx.coroutines.delay

/**
 * Capa de pausa sobre el juego: fundido a negro ([PauseAnimation.PAUSE_DIM_ALPHA]) + el menú con el estilo de Ginny.
 *
 * Es una capa de Compose negra semitransparente sobre la `GLRetroView` (el blur en vivo no funciona sobre una
 * superficie OpenGL). Al pausar: el negro sube y, cuando va por la mitad, aparece el menú. Al continuar: se va primero
 * el menú, luego se aclara el juego y, **solo entonces**, se llama a [onHidden] para que la Activity reanude la
 * emulación (con el juego ya visible).
 */
@Composable
fun PauseOverlay(vm: EmulationViewModel, onHidden: () -> Unit) {
    val dim = remember { Animatable(0f) }
    val menuAlpha = remember { Animatable(0f) }
    val currentOnHidden by rememberUpdatedState(onHidden)

    // Con los shaders el juego tiene que verse (vista previa en vivo): el negro baja mientras esa pantalla está abierta.
    val dimTarget = if (vm.screen == PauseScreen.Shaders) PauseAnimation.PREVIEW_DIM_ALPHA else PauseAnimation.PAUSE_DIM_ALPHA

    LaunchedEffect(vm.shown) {
        if (vm.shown) {
            delay(PauseAnimation.MENU_IN_DELAY_MS.toLong())
            menuAlpha.animateTo(1f, tween(PauseAnimation.MENU_IN_MS))
        } else {
            menuAlpha.animateTo(0f, tween(PauseAnimation.MENU_OUT_MS))
            dim.animateTo(0f, tween(PauseAnimation.DIM_OUT_MS))
            currentOnHidden() // también al abrir la app, sin haber pausado: la Activity lo ignora
        }
    }
    LaunchedEffect(vm.shown, dimTarget) {
        if (vm.shown) {
            val duration = if (dim.value < 0.01f) PauseAnimation.DIM_IN_MS else PauseAnimation.DIM_CHANGE_MS
            dim.animateTo(dimTarget, tween(duration))
        }
    }

    LaunchedEffect(vm.message) {
        if (vm.message != null) {
            delay(PauseAnimation.MESSAGE_MS)
            vm.clearMessage()
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (dim.value > 0f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = dim.value))
                    .pointerInput(Unit) { detectTapGestures { } }, // el juego no recibe toques mientras está en pausa
            )
        }
        if (menuAlpha.value > 0f) {
            Box(
                // En shaders el menú se hace a un lado para dejar ver el juego.
                contentAlignment = if (vm.screen == PauseScreen.Shaders) Alignment.CenterStart else Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = menuAlpha.value }
                    .then(if (vm.screen == PauseScreen.Shaders) Modifier.padding(start = 48.dp) else Modifier),
            ) {
                when (vm.screen) {
                    PauseScreen.Main -> MainMenu(vm)
                    PauseScreen.Load -> LoadStateModal(vm)
                    PauseScreen.Exit -> ExitGameModal(vm)
                    PauseScreen.Shaders -> ShaderPicker(vm)
                    PauseScreen.Mapping -> ButtonMappingScreen(vm)
                }
            }
            vm.message?.let { text ->
                Box(contentAlignment = Alignment.BottomCenter, modifier = Modifier.fillMaxSize().padding(bottom = 28.dp)) {
                    MessagePill(text)
                }
            }
        }
    }
}

/** Tarjeta de vidrio claro de los modales de Ginny (igual que `ExitConfirmModal`). */
@Composable
internal fun PausePanel(width: Dp, content: @Composable () -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .width(width)
            .background(Color.White.copy(alpha = 0.9f), RoundedCornerShape(SettingsModalCornerRadius))
            .pointerInput(Unit) { detectTapGestures { } } // tocar la tarjeta no la cierra
            .padding(24.dp),
    ) { content() }
}

@Composable
internal fun PanelTitle(text: String) {
    Text(
        text = text,
        fontFamily = GinnyFont,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 18.sp,
        color = GinnyThemes.current.ink,
    )
}

/** Fila de una lista del menú: resaltada con el acento al 15 %; [trailing] va a la derecha (✓, nombre de la tecla…). */
@Composable
internal fun PauseRow(
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit,
    trailing: String? = null,
    trailingMuted: Boolean = true,
    /** La pantalla de una consola portátil mide unos 470 dp de alto: las filas son bajas para que quepan 6 + título. */
    rowHeight: Dp = 40.dp,
    /** Ícono (de `res/drawable`) que va antes del texto, del mismo color que él. */
    icon: Int? = null,
) {
    val palette = GinnyThemes.current
    val accentText = palette.accent.adjust(lightness = 0.45f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight)
            .then(if (highlighted) Modifier.background(palette.accent.copy(alpha = 0.15f), RoundedCornerShape(12.dp)) else Modifier)
            .pointerInput(onClick) { detectTapGestures { onClick() } }
            .padding(horizontal = 12.dp),
    ) {
        if (icon != null) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = if (highlighted) accentText else palette.ink,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
        }
        Text(
            text = label,
            fontFamily = GinnyFont,
            fontWeight = if (highlighted) FontWeight.ExtraBold else FontWeight.Bold,
            fontSize = 15.sp,
            color = if (highlighted) accentText else palette.ink,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Text(
                text = trailing,
                fontFamily = GinnyFont,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = if (trailingMuted) palette.muted else accentText,
            )
        }
    }
}

/** El ícono de cada opción del menú de pausa (los textos son los de [EmulationViewModel.MainItems]). */
private fun mainIcon(label: String): Int? = when (label) {
    "Continuar" -> R.drawable.ic_play
    "Definir botones" -> R.drawable.ic_gamepad
    "Shaders" -> R.drawable.ic_pencil
    "Guardar" -> R.drawable.ic_save
    "Cargar" -> R.drawable.ic_load
    "Salir" -> R.drawable.ic_back
    else -> null
}

@Composable
private fun MainMenu(vm: EmulationViewModel) {
    val palette = GinnyThemes.current
    PausePanel(width = 320.dp) {
        PanelTitle("En pausa")
        if (vm.gameTitle.isNotBlank()) {
            Text(
                text = vm.gameTitle,
                fontFamily = GinnyFont,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                color = palette.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column {
            EmulationViewModel.MainItems.forEachIndexed { index, label ->
                PauseRow(label = label, highlighted = index == vm.mainIndex, onClick = { vm.tapMain(index) }, icon = mainIcon(label))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 4.dp)) {
            ButtonLegend(FaceButton.A, "Elegir")
            ButtonLegend(FaceButton.B, "Continuar")
        }
    }
}

/** Botón píldora de los modales; [selected] = el que tiene el cursor del mando. */
@Composable
internal fun PausePill(text: String, selected: Boolean, onClick: () -> Unit) {
    val palette = GinnyThemes.current
    val background = if (selected) {
        Brush.horizontalGradient(listOf(palette.accent.adjust(lightness = 0.75f), palette.accent))
    } else {
        Brush.horizontalGradient(listOf(palette.background, palette.background))
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(40.dp)
            .background(background, CircleShape)
            .then(if (!selected) Modifier.border(1.dp, palette.muted.copy(alpha = 0.4f), CircleShape) else Modifier)
            .pointerInput(onClick) { detectTapGestures { onClick() } }
            .padding(horizontal = 22.dp),
    ) {
        Text(
            text = text,
            fontFamily = GinnyFont,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 14.sp,
            color = if (selected) Color.White else palette.accent.adjust(lightness = 0.45f),
            maxLines = 1,
        )
    }
}

@Composable
private fun MessagePill(text: String) {
    Text(
        text = text,
        fontFamily = GinnyFont,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        color = GinnyThemes.current.ink,
        modifier = Modifier
            .background(Color.White.copy(alpha = 0.92f), CircleShape)
            .padding(horizontal = 20.dp, vertical = 10.dp),
    )
}
