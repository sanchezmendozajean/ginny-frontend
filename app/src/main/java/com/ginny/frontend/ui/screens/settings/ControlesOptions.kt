package com.ginny.frontend.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginny.frontend.R
import com.ginny.frontend.data.model.ButtonLayout
import com.ginny.frontend.data.model.SystemCatalog
import com.ginny.frontend.data.model.SystemId
import com.ginny.frontend.emulation.InternalCores
import com.ginny.frontend.emulation.PhysicalControl
import com.ginny.frontend.emulation.RetroPadButton
import com.ginny.frontend.emulation.RetroPadMapping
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
    val layout by settings.buttonLayout.collectAsState(initial = ButtonLayout.YX_BA)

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
                    buttons = buttons,
                    current = mapping.buttonFor(shownPicking)?.takeIf { it in buttons },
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
        SettingsDivider()
        SettingsRow(
            title = "Distribución del mando",
            subtitle = "Elige la de tu mando (en la Odin, la que tengas en los ajustes del dispositivo). Es la misma de Interfaz.",
        ) {
            GinnyDropdown(
                selected = layout,
                options = listOf("Nintendo (A a la derecha)" to ButtonLayout.YX_BA, "Xbox (A abajo)" to ButtonLayout.XY_AB),
                onSelect = { viewModel.setButtonLayout(it) },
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

// ── Dibujo del mando ─────────────────────────────────────────────────────────────────────────────────────

/** Tamaño del dibujo (`arte/controles.svg`, 510 × 322,5), en las unidades de ese archivo. Todo lo de abajo está en ellas. */
private const val DrawingWidth = 510f
private const val DrawingHeight = 322.5f

/** Lado del ícono dentro de un control, en unidades del dibujo: el 62 % del diámetro (50) de un botón, igual en todos. */
private const val IconSize = 31f

/** Lado del ícono de las flechas de la cruceta, en unidades del dibujo (el triángulo ocupa ~85 % de él). */
private const val ArrowSize = 36f

private val Ink = Color(0xFF111111)
private val Pending = Color(0xFF666666)

/** Zona táctil (y para el cursor) de cada control, en unidades del dibujo. */
private class Spot(val control: PhysicalControl, val x: Float, val y: Float, val w: Float, val h: Float)

private val Spots = listOf(
    Spot(PhysicalControl.FACE_TOP, 410f, 95f, 50f, 50f),
    Spot(PhysicalControl.FACE_LEFT, 360f, 145f, 50f, 50f),
    Spot(PhysicalControl.FACE_RIGHT, 460f, 145f, 50f, 50f),
    Spot(PhysicalControl.FACE_BOTTOM, 410f, 195f, 50f, 50f),
    Spot(PhysicalControl.L1, 35f, 25f, 80f, 50f),
    Spot(PhysicalControl.L2, 115f, 0f, 80f, 50f),
    Spot(PhysicalControl.R1, 395f, 25f, 80f, 50f),
    Spot(PhysicalControl.R2, 315f, 0f, 80f, 50f),
    Spot(PhysicalControl.SELECT, 150f, 95f, 80f, 50f),
    Spot(PhysicalControl.START, 280f, 95f, 80f, 50f),
    Spot(PhysicalControl.DPAD_UP, 50f, 95f, 50f, 50f),
    Spot(PhysicalControl.DPAD_DOWN, 50f, 195f, 50f, 50f),
    Spot(PhysicalControl.DPAD_LEFT, 0f, 145f, 50f, 50f),
    Spot(PhysicalControl.DPAD_RIGHT, 100f, 145f, 50f, 50f),
    Spot(PhysicalControl.L3, 100f, 220f, 100f, 100f),
    Spot(PhysicalControl.R3, 310f, 220f, 100f, 100f),
)

/** El botón del sistema que cada dirección de la cruceta activa «de fábrica» (para saber si basta dibujar la flecha). */
private fun PhysicalControl.dpadButton(): RetroPadButton? = when (this) {
    PhysicalControl.DPAD_UP -> RetroPadButton.UP
    PhysicalControl.DPAD_DOWN -> RetroPadButton.DOWN
    PhysicalControl.DPAD_LEFT -> RetroPadButton.LEFT
    PhysicalControl.DPAD_RIGHT -> RetroPadButton.RIGHT
    else -> null
}

/** Giro (grados, en el sentido del reloj) del ícono `ic_play`, que apunta a la derecha, para cada dirección. */
private fun arrowDegreesFor(label: String): Float? = when (label) {
    "→" -> 0f
    "↓" -> 90f
    "←" -> 180f
    "↑" -> 270f
    else -> null
}

private fun PhysicalControl.arrowDegrees(): Float? = when (this) {
    PhysicalControl.DPAD_RIGHT -> 0f
    PhysicalControl.DPAD_DOWN -> 90f
    PhysicalControl.DPAD_LEFT -> 180f
    PhysicalControl.DPAD_UP -> 270f
    else -> null
}

@Composable
private fun ControllerDiagram(
    systemId: SystemId,
    buttons: List<RetroPadButton>,
    mapping: RetroPadMapping,
    onTap: (PhysicalControl) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Qué botón del sistema activa cada control (solo los botones que tiene el mando original de ese sistema).
    val assigned: Map<PhysicalControl, RetroPadButton> = PhysicalControl.entries
        .mapNotNull { control -> mapping.buttonFor(control)?.takeIf { it in buttons }?.let { control to it } }.toMap()

    BoxWithConstraints(modifier = modifier.fillMaxWidth().aspectRatio(DrawingWidth / DrawingHeight)) {
        val scale = maxWidth.value / DrawingWidth // dp por unidad del dibujo

        Canvas(modifier = Modifier.matchParentSize()) {
            val k = size.width / DrawingWidth
            drawController(k, assigned)
        }

        Spots.forEach { spot ->
            val button = assigned[spot.control]
            // La flecha de la cruceta ya dice qué hace; un nombre solo se escribe si el control activa otro botón.
            val text = when {
                button == null -> ""
                button == spot.control.dpadButton() -> ""
                else -> RetroPadMapping.nativeLabel(systemId, button)
            }
            val icon = padIconFor(text)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .offset(x = (spot.x * scale).dp, y = (spot.y * scale).dp)
                    .size((spot.w * scale).dp, (spot.h * scale).dp)
                    .settingsFocus(onActivate = { onTap(spot.control) })
                    .pointerInput(spot.control) { detectTapGestures { onTap(spot.control) } },
            ) {
                val arrowDirection = spot.control.arrowDegrees()
                if (arrowDirection != null && (button == null || button == spot.control.dpadButton())) {
                    // Flecha de la cruceta: el ícono de «play» girado hacia su dirección; gris si no activa nada.
                    Icon(
                        painter = painterResource(R.drawable.ic_play),
                        contentDescription = null,
                        tint = if (button == null) Pending else Color.White,
                        modifier = Modifier.size((ArrowSize * scale).dp).rotate(arrowDirection),
                    )
                } else if (arrowDegreesFor(text) != null) {
                    // Un control que activa una dirección distinta de la suya: la flecha de esa dirección.
                    Icon(
                        painter = painterResource(R.drawable.ic_play),
                        contentDescription = text,
                        tint = Ink,
                        modifier = Modifier.size((IconSize * scale).dp).rotate(arrowDegreesFor(text)!!),
                    )
                } else if (icon != null) {
                    Icon(
                        painter = painterResource(icon),
                        contentDescription = text,
                        tint = Ink,
                        modifier = Modifier.size((IconSize * scale).dp), // el mismo tamaño en todos los controles
                    )
                } else if (text.isNotEmpty()) {
                    Text(
                        text = text,
                        fontFamily = GinnyFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = if (text.length >= 5) 9.sp else if (text.length >= 3) 11.sp else 15.sp,
                        color = Ink,
                    )
                }
            }
        }
    }
}

/** Dibuja el mando: negro lo que no activa nada en este sistema; blanco (con contorno) lo que sí. */
private fun DrawScope.drawController(k: Float, assigned: Map<PhysicalControl, RetroPadButton>) {
    fun on(control: PhysicalControl) = control in assigned

    // «Nube» de los hombros y de Select / Start: un círculo de 50 y una píldora de 80 × 25, centrados.
    fun cloud(cx: Float, cy: Float, active: Boolean) {
        fun shape(color: Color, grow: Float) {
            drawCircle(color, radius = (25f + grow) * k, center = Offset(cx * k, cy * k))
            drawRoundRect(
                color = color,
                topLeft = Offset((cx - 40f - grow) * k, (cy - 12.5f - grow) * k),
                size = Size((80f + 2 * grow) * k, (25f + 2 * grow) * k),
                cornerRadius = CornerRadius((12.5f + grow) * k),
            )
        }
        if (active) { shape(Ink, 3f); shape(Color.White, 0f) } else shape(Ink, 0f)
    }
    cloud(75f, 50f, on(PhysicalControl.L1))
    cloud(155f, 25f, on(PhysicalControl.L2))
    cloud(435f, 50f, on(PhysicalControl.R1))
    cloud(355f, 25f, on(PhysicalControl.R2))
    cloud(190f, 120f, on(PhysicalControl.SELECT))
    cloud(320f, 120f, on(PhysicalControl.START))

    // Botones frontales.
    fun face(cx: Float, cy: Float, active: Boolean) {
        if (active) drawCircle(Ink, radius = 28f * k, center = Offset(cx * k, cy * k))
        drawCircle(if (active) Color.White else Ink, radius = 25f * k, center = Offset(cx * k, cy * k))
    }
    face(435f, 120f, on(PhysicalControl.FACE_TOP))
    face(385f, 170f, on(PhysicalControl.FACE_LEFT))
    face(485f, 170f, on(PhysicalControl.FACE_RIGHT))
    face(435f, 220f, on(PhysicalControl.FACE_BOTTOM))

    // Sticks: anillo y, dentro, el botón que se presiona (L3 / R3).
    fun stick(cx: Float, cy: Float, active: Boolean) {
        drawCircle(Ink, radius = 50f * k, center = Offset(cx * k, cy * k), style = Stroke(width = 5f * k))
        if (active) drawCircle(Ink, radius = 28f * k, center = Offset(cx * k, cy * k))
        drawCircle(if (active) Color.White else Ink, radius = 25f * k, center = Offset(cx * k, cy * k))
    }
    stick(150f, 270f, on(PhysicalControl.L3))
    stick(360f, 270f, on(PhysicalControl.R3))

    // Cruceta: la cruz y, sobre cada brazo, su flecha.
    drawRoundRect(Ink, Offset(50f * k, 95f * k), Size(50f * k, 150f * k), CornerRadius(25f * k))
    drawRoundRect(Ink, Offset(0f, 145f * k), Size(150f * k, 50f * k), CornerRadius(25f * k))
    // Las flechas son el ícono `ic_play` y las pone la interfaz encima (ver ControllerDiagram); aquí solo el disco blanco
    // de un brazo que activa un botón que no es su dirección (su nombre lo escribe el ícono o el texto de encima).
    fun armDisc(control: PhysicalControl, armX: Float, armY: Float) {
        val button = assigned[control]
        if (button != null && button != control.dpadButton()) {
            drawCircle(Ink, radius = 21f * k, center = Offset(armX * k, armY * k))
            drawCircle(Color.White, radius = 18f * k, center = Offset(armX * k, armY * k))
        }
    }
    armDisc(PhysicalControl.DPAD_UP, 75f, 120f)
    armDisc(PhysicalControl.DPAD_DOWN, 75f, 220f)
    armDisc(PhysicalControl.DPAD_LEFT, 25f, 170f)
    armDisc(PhysicalControl.DPAD_RIGHT, 125f, 170f)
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
                val label = RetroPadMapping.nativeLabel(systemId, button)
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

// ── Íconos de los botones ────────────────────────────────────────────────────────────────────────────────

/**
 * El ícono de «Iconos del sistema» que corresponde a un nombre de botón de [RetroPadMapping.nativeLabel], o null si no
 * hay (entonces se escribe el texto: Select, Start, Run, Moneda, R1, R2…). El SNES llama «L» y «R» a sus hombros: usan los de L1 y R1.
 */
private fun padIconFor(label: String): Int? = when (label) {
    "A" -> R.drawable.ic_pad_a
    "B" -> R.drawable.ic_pad_b
    "C" -> R.drawable.ic_pad_c
    "D" -> R.drawable.ic_pad_d
    "X" -> R.drawable.ic_pad_x
    "Y" -> R.drawable.ic_pad_y
    "Z" -> R.drawable.ic_pad_z
    "L", "L1" -> R.drawable.ic_pad_l1
    "L2" -> R.drawable.ic_pad_l2
    "L3" -> R.drawable.ic_pad_l3
    "R", "R1" -> R.drawable.ic_pad_r1
    "R2" -> R.drawable.ic_pad_r2
    "R3" -> R.drawable.ic_pad_r3
    RetroPadMapping.MODE_SWITCH_LABEL -> R.drawable.ic_pad_switch
    "1" -> R.drawable.ic_pad_n1
    "2" -> R.drawable.ic_pad_n2
    "3" -> R.drawable.ic_pad_n3
    "4" -> R.drawable.ic_pad_n4
    "5" -> R.drawable.ic_pad_n5
    "6" -> R.drawable.ic_pad_n6
    "✕" -> R.drawable.ic_pad_cross
    "○" -> R.drawable.ic_pad_circle
    "□" -> R.drawable.ic_pad_square
    "△" -> R.drawable.ic_pad_triangle
    else -> null
}
