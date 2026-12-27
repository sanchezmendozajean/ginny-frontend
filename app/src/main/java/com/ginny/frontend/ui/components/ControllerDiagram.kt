package com.ginny.frontend.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginny.frontend.R
import com.ginny.frontend.data.model.SystemId
import com.ginny.frontend.emulation.PhysicalControl
import com.ginny.frontend.emulation.RetroPadButton
import com.ginny.frontend.emulation.RetroPadMapping
import com.ginny.frontend.ui.theme.GinnyFont
import com.ginny.frontend.ui.theme.GinnyThemes
import kotlin.math.abs

/*
 * El dibujo del mando (`arte/controles.svg`, 550 × 330) con lo que activa cada control en un sistema. Lo usan
 * Configuración > Controles y «Definir botones» dentro del juego.
 *
 * Los controles que activan un botón del sistema se pintan de blanco con su ícono o nombre; los demás quedan negros.
 * Las flechas de la cruceta son el ícono `ic_play` girado; las direcciones de los sticks usan `ic_pad_ls_*`/`ic_pad_rs_*`. Todo lo de abajo está en las unidades de ese
 * archivo.
 */

private const val DrawingWidth = 550f
private const val DrawingHeight = 330f

/** Lado del ícono dentro de un control, en unidades del dibujo: el 62 % del diámetro (50) de un botón, igual en todos. */
private const val IconSize = 31f

/** Lado del ícono de las flechas, en unidades del dibujo (el triángulo ocupa ~85 % de él). */
private const val ArrowSize = 36f

private val Ink = Color(0xFF111111)
private val Pending = Color(0xFF666666)

/** Zona (y para el cursor) de cada control, en unidades del dibujo. */
class ControllerSpot(val control: PhysicalControl, val x: Float, val y: Float, val w: Float, val h: Float) {
    val centerX: Float get() = x + w / 2f
    val centerY: Float get() = y + h / 2f
}

val ControllerSpots: List<ControllerSpot> = listOf(
    ControllerSpot(PhysicalControl.FACE_TOP, 450f, 95f, 50f, 50f),
    ControllerSpot(PhysicalControl.FACE_LEFT, 400f, 145f, 50f, 50f),
    ControllerSpot(PhysicalControl.FACE_RIGHT, 500f, 145f, 50f, 50f),
    ControllerSpot(PhysicalControl.FACE_BOTTOM, 450f, 195f, 50f, 50f),
    ControllerSpot(PhysicalControl.L1, 35f, 25f, 80f, 50f),
    ControllerSpot(PhysicalControl.L2, 115f, 0f, 80f, 50f),
    ControllerSpot(PhysicalControl.R1, 435f, 25f, 80f, 50f),
    ControllerSpot(PhysicalControl.R2, 355f, 0f, 80f, 50f),
    ControllerSpot(PhysicalControl.SELECT, 150f, 95f, 80f, 50f),
    ControllerSpot(PhysicalControl.START, 320f, 95f, 80f, 50f),
    ControllerSpot(PhysicalControl.DPAD_UP, 50f, 95f, 50f, 50f),
    ControllerSpot(PhysicalControl.DPAD_DOWN, 50f, 195f, 50f, 50f),
    ControllerSpot(PhysicalControl.DPAD_LEFT, 0f, 145f, 50f, 50f),
    ControllerSpot(PhysicalControl.DPAD_RIGHT, 100f, 145f, 50f, 50f),
    ControllerSpot(PhysicalControl.L3, 165f, 230f, 50f, 50f),
    ControllerSpot(PhysicalControl.LS_UP, 165f, 180f, 50f, 50f),
    ControllerSpot(PhysicalControl.LS_DOWN, 165f, 280f, 50f, 50f),
    ControllerSpot(PhysicalControl.LS_LEFT, 115f, 230f, 50f, 50f),
    ControllerSpot(PhysicalControl.LS_RIGHT, 215f, 230f, 50f, 50f),
    ControllerSpot(PhysicalControl.R3, 335f, 230f, 50f, 50f),
    ControllerSpot(PhysicalControl.RS_UP, 335f, 180f, 50f, 50f),
    ControllerSpot(PhysicalControl.RS_DOWN, 335f, 280f, 50f, 50f),
    ControllerSpot(PhysicalControl.RS_LEFT, 285f, 230f, 50f, 50f),
    ControllerSpot(PhysicalControl.RS_RIGHT, 385f, 230f, 50f, 50f),
)

/**
 * El control más cercano a [from] en la dirección ([dx], [dy]) (una de las cuatro: −1, 0 o 1), para mover el cursor con la
 * cruceta. Se prefiere el que queda más alineado con el eje del movimiento. Devuelve null si no hay ninguno en esa dirección.
 */
fun nextControllerControl(from: PhysicalControl, dx: Int, dy: Int): PhysicalControl? {
    val origin = ControllerSpots.firstOrNull { it.control == from } ?: return null
    return ControllerSpots
        .filter { it.control != from }
        .mapNotNull { spot ->
            val deltaX = spot.centerX - origin.centerX
            val deltaY = spot.centerY - origin.centerY
            val along = if (dx != 0) deltaX * dx else deltaY * dy
            val across = if (dx != 0) abs(deltaY) else abs(deltaX)
            // Hacia delante (con un margen) y no más «de lado» que «adelante».
            if (along > 10f && across <= along * 1.6f) spot.control to (along + across * 2f) else null
        }
        .minByOrNull { it.second }
        ?.first
}

/** El botón que cada dirección de la cruceta (o de un stick) activa «de fábrica»: basta dibujar su flecha, sin nombre. */
private fun PhysicalControl.arrowButton(): RetroPadButton? = when (this) {
    PhysicalControl.DPAD_UP -> RetroPadButton.UP
    PhysicalControl.DPAD_DOWN -> RetroPadButton.DOWN
    PhysicalControl.DPAD_LEFT -> RetroPadButton.LEFT
    PhysicalControl.DPAD_RIGHT -> RetroPadButton.RIGHT
    else -> if (stick != null) RetroPadButton.ANALOG else null
}

/** Ícono de una dirección de stick (anillo con «L» o «R» y un punto en la dirección); null si no es de un stick. */
private fun stickIconFor(control: PhysicalControl): Int? = when (control) {
    PhysicalControl.LS_UP -> R.drawable.ic_pad_ls_up
    PhysicalControl.LS_DOWN -> R.drawable.ic_pad_ls_down
    PhysicalControl.LS_LEFT -> R.drawable.ic_pad_ls_left
    PhysicalControl.LS_RIGHT -> R.drawable.ic_pad_ls_right
    PhysicalControl.RS_UP -> R.drawable.ic_pad_rs_up
    PhysicalControl.RS_DOWN -> R.drawable.ic_pad_rs_down
    PhysicalControl.RS_LEFT -> R.drawable.ic_pad_rs_left
    PhysicalControl.RS_RIGHT -> R.drawable.ic_pad_rs_right
    else -> null
}

/** Giro (grados, en el sentido del reloj) del ícono `ic_play`, que apunta a la derecha, para el nombre de una dirección. */
private fun arrowDegreesForLabel(label: String): Float? = when (label) {
    "→" -> 0f
    "↓" -> 90f
    "←" -> 180f
    "↑" -> 270f
    else -> null
}

/** Giro de la flecha propia de un control de cruceta o de stick. */
private fun PhysicalControl.arrowDegrees(): Float? = when (this) {
    PhysicalControl.DPAD_RIGHT, PhysicalControl.LS_RIGHT, PhysicalControl.RS_RIGHT -> 0f
    PhysicalControl.DPAD_DOWN, PhysicalControl.LS_DOWN, PhysicalControl.RS_DOWN -> 90f
    PhysicalControl.DPAD_LEFT, PhysicalControl.LS_LEFT, PhysicalControl.RS_LEFT -> 180f
    PhysicalControl.DPAD_UP, PhysicalControl.LS_UP, PhysicalControl.RS_UP -> 270f
    else -> null
}

/** El giro de la flecha de [label] (↑ ↓ ← →), o null si no es una flecha. */
fun arrowDegreesFor(label: String): Float? = arrowDegreesForLabel(label)

/**
 * El ícono de «Iconos del sistema» que corresponde a un nombre de botón de [RetroPadMapping.nativeLabel], o null si no
 * hay (entonces se escribe el texto: Select, Start, Run, Coin…).
 */
fun padIconFor(label: String): Int? = when (label) {
    "A" -> R.drawable.ic_pad_a
    "B" -> R.drawable.ic_pad_b
    "C" -> R.drawable.ic_pad_c
    "D" -> R.drawable.ic_pad_d
    "X" -> R.drawable.ic_pad_x
    "Y" -> R.drawable.ic_pad_y
    "Z" -> R.drawable.ic_pad_z
    "L" -> R.drawable.ic_pad_l
    "R" -> R.drawable.ic_pad_r
    "L1" -> R.drawable.ic_pad_l1
    "L2" -> R.drawable.ic_pad_l2
    "L3" -> R.drawable.ic_pad_l3
    "R1" -> R.drawable.ic_pad_r1
    "R2" -> R.drawable.ic_pad_r2
    "R3" -> R.drawable.ic_pad_r3
    "CU" -> R.drawable.ic_pad_cu
    "CD" -> R.drawable.ic_pad_cd
    "CL" -> R.drawable.ic_pad_cl
    "CR" -> R.drawable.ic_pad_cr
    RetroPadMapping.MODE_SWITCH_LABEL -> R.drawable.ic_pad_switch
    "1" -> R.drawable.ic_pad_n1
    "2" -> R.drawable.ic_pad_n2
    "3" -> R.drawable.ic_pad_n3
    "4" -> R.drawable.ic_pad_n4
    "5" -> R.drawable.ic_pad_n5
    "6" -> R.drawable.ic_pad_n6
    "7" -> R.drawable.ic_pad_n7
    "8" -> R.drawable.ic_pad_n8
    "✕" -> R.drawable.ic_pad_cross
    "○" -> R.drawable.ic_pad_circle
    "□" -> R.drawable.ic_pad_square
    "△" -> R.drawable.ic_pad_triangle
    else -> null
}

/**
 * El mando con lo que activa cada control en [systemId]. [onTap] se llama al tocar un control. [cursor] resalta un control
 * (el cursor del mando dentro del juego) y [spotModifier] añade a cada zona lo que necesite quien lo usa (en Configuración,
 * el foco del cursor de la pantalla).
 */
@Composable
fun ControllerDiagram(
    systemId: SystemId,
    buttons: List<RetroPadButton>,
    mapping: RetroPadMapping,
    onTap: (PhysicalControl) -> Unit,
    modifier: Modifier = Modifier,
    cursor: PhysicalControl? = null,
    spotModifier: @Composable (PhysicalControl) -> Modifier = { Modifier },
) {
    // Qué botón del sistema activa cada control (solo los botones que tiene el mando original de ese sistema; en un
    // stick también vale «Analógico», si el sistema usa ese stick).
    val assigned = mutableMapOf<PhysicalControl, RetroPadButton>()
    PhysicalControl.entries.forEach { control ->
        val button = mapping.buttonFor(control) ?: return@forEach
        val stick = control.stick
        val valid = if (stick != null) {
            button in buttons || (button == RetroPadButton.ANALOG && RetroPadMapping.usesAnalog(systemId, stick))
        } else {
            button in buttons
        }
        if (valid) assigned[control] = button
    }
    val accent = GinnyThemes.current.accent

    BoxWithConstraints(modifier = modifier.fillMaxWidth().aspectRatio(DrawingWidth / DrawingHeight)) {
        val scale = maxWidth.value / DrawingWidth // dp por unidad del dibujo

        Canvas(modifier = Modifier.matchParentSize()) {
            val k = size.width / DrawingWidth
            drawController(k, assigned)
            if (cursor != null) {
                ControllerSpots.firstOrNull { it.control == cursor }?.let { spot ->
                    val grow = 5f
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset((spot.x - grow) * k, (spot.y - grow) * k),
                        size = Size((spot.w + 2 * grow) * k, (spot.h + 2 * grow) * k),
                        cornerRadius = CornerRadius(minOf(spot.w, spot.h) / 2f * k + grow * k),
                        style = Stroke(width = 4f * k),
                    )
                }
            }
        }

        ControllerSpots.forEach { spot ->
            val button = assigned[spot.control]
            // La flecha ya dice qué hace; un nombre solo se escribe si el control activa otro botón.
            val text = when {
                button == null -> ""
                button == spot.control.arrowButton() -> ""
                else -> RetroPadMapping.nativeLabel(systemId, button)
            }
            val icon = padIconFor(text)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .offset(x = (spot.x * scale).dp, y = (spot.y * scale).dp)
                    .size((spot.w * scale).dp, (spot.h * scale).dp)
                    .then(spotModifier(spot.control))
                    .pointerInput(spot.control) { detectTapGestures { onTap(spot.control) } },
            ) {
                val arrowDirection = spot.control.arrowDegrees()
                val labelArrow = arrowDegreesForLabel(text)
                if (arrowDirection != null && (button == null || button == spot.control.arrowButton())) {
                    // Flecha propia de la cruceta (el ícono de «play» girado) o ícono del stick (anillo con L/R y el punto
                    // en su dirección); gris si no hace nada.
                    val stickIcon = stickIconFor(spot.control)
                    Icon(
                        painter = painterResource(stickIcon ?: R.drawable.ic_play),
                        contentDescription = null,
                        tint = if (button == null) Pending else Color.White,
                        modifier = if (stickIcon != null) Modifier.size((ArrowSize * scale).dp)
                        else Modifier.size((ArrowSize * scale).dp).rotate(arrowDirection),
                    )
                } else if (labelArrow != null) {
                    // Un control que activa una dirección distinta de la suya: la flecha de esa dirección.
                    Icon(
                        painter = painterResource(R.drawable.ic_play),
                        contentDescription = text,
                        tint = Ink,
                        modifier = Modifier.size((IconSize * scale).dp).rotate(labelArrow),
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
    cloud(475f, 50f, on(PhysicalControl.R1))
    cloud(395f, 25f, on(PhysicalControl.R2))
    cloud(190f, 120f, on(PhysicalControl.SELECT))
    cloud(360f, 120f, on(PhysicalControl.START))

    // Un botón redondo (de 50): blanco con contorno si activa algo.
    fun round(cx: Float, cy: Float, active: Boolean) {
        if (active) drawCircle(Ink, radius = 28f * k, center = Offset(cx * k, cy * k))
        drawCircle(if (active) Color.White else Ink, radius = 25f * k, center = Offset(cx * k, cy * k))
    }
    round(475f, 120f, on(PhysicalControl.FACE_TOP))
    round(425f, 170f, on(PhysicalControl.FACE_LEFT))
    round(525f, 170f, on(PhysicalControl.FACE_RIGHT))
    round(475f, 220f, on(PhysicalControl.FACE_BOTTOM))

    // Sticks: un anillo de 100 con, en su centro, el botón que se presiona (L3 / R3) y, en las cuatro puntas, sus
    // direcciones. Una dirección en «Analógico» (lo normal) queda negra con su flecha; si activa un botón, se pinta blanca.
    fun stick(cx: Float, cy: Float, center: PhysicalControl, up: PhysicalControl, down: PhysicalControl, left: PhysicalControl, right: PhysicalControl) {
        drawCircle(Ink, radius = 50f * k, center = Offset(cx * k, cy * k), style = Stroke(width = 3f * k))
        fun direction(control: PhysicalControl, x: Float, y: Float) {
            val button = assigned[control]
            round(x, y, button != null && button != RetroPadButton.ANALOG)
        }
        direction(up, cx, cy - 50f)
        direction(down, cx, cy + 50f)
        direction(left, cx - 50f, cy)
        direction(right, cx + 50f, cy)
        round(cx, cy, on(center))
    }
    stick(190f, 255f, PhysicalControl.L3, PhysicalControl.LS_UP, PhysicalControl.LS_DOWN, PhysicalControl.LS_LEFT, PhysicalControl.LS_RIGHT)
    stick(360f, 255f, PhysicalControl.R3, PhysicalControl.RS_UP, PhysicalControl.RS_DOWN, PhysicalControl.RS_LEFT, PhysicalControl.RS_RIGHT)

    // Cruceta: la cruz y, sobre cada brazo, su flecha.
    drawRoundRect(Ink, Offset(50f * k, 95f * k), Size(50f * k, 150f * k), CornerRadius(25f * k))
    drawRoundRect(Ink, Offset(0f, 145f * k), Size(150f * k, 50f * k), CornerRadius(25f * k))
    // Las flechas son el ícono `ic_play` y las pone la interfaz encima (ver ControllerDiagram); aquí solo el disco blanco
    // de un brazo que activa un botón que no es su dirección (su nombre lo escribe el ícono o el texto de encima).
    fun armDisc(control: PhysicalControl, armX: Float, armY: Float) {
        val button = assigned[control]
        if (button != null && button != control.arrowButton()) {
            drawCircle(Ink, radius = 21f * k, center = Offset(armX * k, armY * k))
            drawCircle(Color.White, radius = 18f * k, center = Offset(armX * k, armY * k))
        }
    }
    armDisc(PhysicalControl.DPAD_UP, 75f, 120f)
    armDisc(PhysicalControl.DPAD_DOWN, 75f, 220f)
    armDisc(PhysicalControl.DPAD_LEFT, 25f, 170f)
    armDisc(PhysicalControl.DPAD_RIGHT, 125f, 170f)
}
