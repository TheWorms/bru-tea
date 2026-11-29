package fr.theworms.infusion.ui.anim

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import fr.theworms.infusion.R
import fr.theworms.infusion.ble.AlertMotion
import fr.theworms.infusion.ui.brew.SteepFamily
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Pièce de la machine colorée quand elle est en cause (masque sur l'image). */
enum class MachinePart(@DrawableRes val mask: Int) {
    RESERVOIR(R.drawable.machine_masque_reservoir), COUVERCLE(R.drawable.machine_masque_couvercle), CHAMBRE(R.drawable.machine_masque_chambre),
    BUSE(R.drawable.machine_masque_buse), TASSE(R.drawable.machine_masque_tasse), PLATEAU(R.drawable.machine_masque_plateau), ECRAN(R.drawable.machine_masque_ecran);

    companion object {
        /** La pièce en cause pour une demande de la machine (aucune pour une liaison perdue). */
        fun of(motion: AlertMotion): MachinePart? = when (motion) {
            AlertMotion.WATER -> RESERVOIR
            AlertMotion.LID_OPEN, AlertMotion.LID_CLOSE -> COUVERCLE
            AlertMotion.CUP_PLACE -> PLATEAU
            AlertMotion.CUP_REMOVE -> TASSE
            AlertMotion.CHAMBER -> CHAMBRE
            AlertMotion.NOZZLE -> BUSE
            AlertMotion.SHAKE -> ECRAN
            AlertMotion.FADE -> null
        }
    }
}

enum class Display { OFF, ON, PULSE }

/**
 * Ce que montre la machine : l'eau prise au réservoir (en pixels de l'image, 450 × 540), la tasse (0 → 1), le filet de
 * thé, la vapeur, l'écran, les bulles du réservoir, la pièce en cause, et la liaison perdue (machine grisée).
 */
data class MachineLook(
    val tankDrop: Float = 0f, val cup: Float = 0f, val pour: Boolean = false, val steam: Boolean = false,
    val display: Display = Display.OFF, val bubbles: Boolean = false, val part: MachinePart? = null, val offline: Boolean = false,
) {
    val animated: Boolean get() = pour || steam || bubbles || part != null || display == Display.PULSE
}

// Repères de l'image : surface de l'eau du réservoir plein, fond et haut du thé dans la tasse, bout de la buse.
private const val TANK_FULL = 182f
private const val TANK_BOTTOM = 404f
private const val CUP_BOTTOM = 454f
private const val CUP_TOP = 338f
private const val NOZZLE_X = 291f
private const val NOZZLE_Y = 268f

/** Eau prise au réservoir pour une infusion, en pixels de l'image (250 ml ≈ 40 px). */
fun tankDropFor(waterMl: Int): Float = (0.16f * waterMl).coerceIn(0f, 70f)

/** La machine BRU, la vraie image en calques : machine à tasse vide, réservoir vide, thé dans la tasse, pièce colorée, effets. */
@Composable
fun AnimatedMachine(
    look: MachineLook, family: SteepFamily, accent: Color, alertColor: Color, contentDescription: String?, modifier: Modifier = Modifier,
    /** Flou de la vapeur : moins sur la petite machine de l'accueil. */
    steamBlur: Dp = 2.dp,
) {
    val base = ImageBitmap.imageResource(R.drawable.machine_vide)
    val tankEmpty = ImageBitmap.imageResource(R.drawable.machine_reservoir_vide)
    val tea = ImageBitmap.imageResource(R.drawable.machine_the)
    val mask = look.part?.let { ImageBitmap.imageResource(it.mask) }
    val reduced = rememberReducedMotion()
    val time = rememberFrameTime(running = look.animated && !reduced)
    val teaFilter = ColorFilter.colorMatrix(teaMatrix(family))
    val stream = streamColor(family)
    Box(modifier.then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier)) {
        Canvas(Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
            val t = time.value
            val sx = size.width / 450f
            val sy = size.height / 540f
            val dst = IntSize(size.width.roundToInt(), size.height.roundToInt())
            val gray = if (look.offline) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null
            val a = if (look.offline) 0.45f else 1f
            drawImage(base, dstSize = dst, alpha = a, colorFilter = gray)
            val tankY = TANK_FULL + look.tankDrop
            if (look.tankDrop > 0.5f) clipRect(bottom = tankY * sy) { drawImage(tankEmpty, dstSize = dst, alpha = a, colorFilter = gray) }
            val top = CUP_BOTTOM - look.cup.coerceIn(0f, 1f) * (CUP_BOTTOM - CUP_TOP)
            if (look.cup > 0.005f) clipRect(top = top * sy) { drawImage(tea, dstSize = dst, alpha = a, colorFilter = gray ?: teaFilter) }
            if (mask != null) {
                // La pièce en cause, colorée et qui clignote (même rythme que le panneau de la demande).
                val blink = if (reduced) 0.85f else 0.62f + 0.33f * cos(t * PI.toFloat() / 0.55f)
                drawImage(mask, dstSize = dst, alpha = blink, colorFilter = ColorFilter.tint(alertColor, BlendMode.SrcIn), blendMode = BlendMode.Hardlight)
            }
            withTransform({ scale(sx, sy, pivot = Offset.Zero) }) { effects(look, t, tankY, top, accent, stream, reduced) }
        }
        if (look.steam) Canvas(Modifier.fillMaxSize().blur(steamBlur)) { steam(time.value, reduced) }
    }
}

/** Écran, réservoir, filet de thé, remous, surface du thé (dans le repère de l'image). */
private fun DrawScope.effects(look: MachineLook, t: Float, tankY: Float, top: Float, accent: Color, stream: Color, reduced: Boolean) {
    if (look.display != Display.OFF) {
        val alpha = if (look.display == Display.PULSE && !reduced) 0.55f + 0.4f * sin(t * PI.toFloat() / 0.55f) else 0.55f
        drawCircle(
            Brush.radialGradient(0f to accent.copy(alpha = 0.95f), 0.55f to accent.copy(alpha = 0.35f), 1f to Color.Transparent, center = Offset(348f, 92f), radius = 44f),
            radius = 44f, center = Offset(348f, 92f), alpha = alpha.coerceIn(0f, 1f),
        )
    }
    if (look.tankDrop > 0.5f) drawLine(Color(0xBFFFFFFF), Offset(36f, tankY), Offset(99f, tankY), strokeWidth = 2.4f, cap = StrokeCap.Round)
    if (look.bubbles && !reduced) clipRect(30f, tankY, 105f, TANK_BOTTOM) {
        val xs = floatArrayOf(52f, 68f, 84f, 60f)
        val rs = floatArrayOf(3f, 2.2f, 2.8f, 1.8f)
        for (i in 0 until 4) {
            val life = ((t / 1.7f + i * 0.27f) % 1f)
            val alpha = if (life < 0.15f) life / 0.15f * 0.9f else 0.9f * (1 - (life - 0.15f) / 0.85f)
            drawCircle(Color.White.copy(alpha = alpha), rs[i], Offset(xs[i], 398f - life * 170f))
        }
    }
    if (look.pour) {
        val wob = if (reduced) 0f else sin(t * 12f) * 0.8f
        drawLine(stream, Offset(NOZZLE_X, NOZZLE_Y), Offset(NOZZLE_X + wob, top), strokeWidth = 7f, cap = StrokeCap.Round)
        drawLine(
            Color(0x8CFFF0D7), Offset(NOZZLE_X - 1.5f, NOZZLE_Y), Offset(NOZZLE_X - 1.5f + wob, top), strokeWidth = 1.8f, cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 14f), if (reduced) 0f else -(t * 60f) % 24f),
        )
        if (!reduced) {
            val life = (t / 0.7f) % 1f
            val k = 0.3f + 1.3f * life
            drawOval(Color(0xFFFFF0D7).copy(alpha = 0.9f * (1 - life)), topLeft = Offset(NOZZLE_X + 2 - 11f * k, top - 2.8f * k), size = Size(22f * k, 5.6f * k), style = Stroke(1.6f))
        }
    }
    if (look.cup > 0.03f && look.cup < 0.995f) {
        val rx = 46f + 11f * min(1f, look.cup * 2.2f)
        drawOval(Color(0x12FFF5E1), topLeft = Offset(297f - rx, top - 4.5f), size = Size(rx * 2, 9f))
        drawOval(Color(0x8CFFECCD), topLeft = Offset(297f - rx, top - 4.5f), size = Size(rx * 2, 9f), style = Stroke(1.6f))
    }
}

/** Vapeur au-dessus de la tasse : trois volutes qui montent et s'effacent (calque flouté). */
private fun DrawScope.steam(t: Float, reduced: Boolean) {
    val sx = size.width / 450f
    val sy = size.height / 540f
    val paths = listOf(
        floatArrayOf(276f, 338f, 266f, 312f, 290f, 294f, 278f, 268f, 268f, 246f, 288f, 232f, 280f, 212f),
        floatArrayOf(300f, 340f, 290f, 314f, 314f, 296f, 302f, 270f, 292f, 248f, 312f, 234f, 304f, 214f),
        floatArrayOf(322f, 336f, 312f, 310f, 336f, 292f, 324f, 266f, 314f, 244f, 334f, 230f, 326f, 210f),
    )
    withTransform({ scale(sx, sy, pivot = Offset.Zero) }) {
        paths.forEachIndexed { i, p ->
            val life = if (reduced) 0.4f else ((t / 3.4f + i / 3f) % 1f)
            val alpha = if (life < 0.3f) life / 0.3f * 0.75f else 0.75f * (1 - (life - 0.3f) / 0.7f)
            val dy = 14f - 60f * life
            val sway = if (reduced) 0f else sin(t * 1.3f + i * 2f) * 4f
            val path = Path().apply {
                moveTo(p[0] + sway, p[1] + dy)
                cubicTo(p[2] + sway, p[3] + dy, p[4] - sway, p[5] + dy, p[6] + sway, p[7] + dy)
                cubicTo(p[8] - sway, p[9] + dy, p[10] + sway, p[11] + dy, p[12] - sway, p[13] + dy)
            }
            drawPath(path, Color.White.copy(alpha = alpha * 0.5f), style = Stroke(13f, cap = StrokeCap.Round))
        }
    }
}

/** Couleur du filet de thé, par famille. */
fun streamColor(f: SteepFamily): Color = when (f) {
    SteepFamily.NOIR -> Color(0xFF7A3012)
    SteepFamily.BLANC -> Color(0xFFD8C089)
    SteepFamily.VERT -> Color(0xFFB3A43F)
    SteepFamily.ROOIBOS -> Color(0xFFB8441C)
    SteepFamily.AUTRES -> Color(0xFFC47432)
}

/**
 * Le thé de l'image (ambré) recoloré selon la famille : rotation de teinte, saturation puis luminosité, comme les filtres
 * CSS hue-rotate, saturate et brightness (réglés sur la démo validée).
 */
fun teaMatrix(f: SteepFamily): ColorMatrix {
    val (hue, sat, bright) = when (f) {
        SteepFamily.NOIR -> Triple(-8f, 1.3f, 0.52f)
        SteepFamily.BLANC -> Triple(22f, 0.5f, 1.55f)
        SteepFamily.VERT -> Triple(30f, 0.62f, 1.25f)
        SteepFamily.ROOIBOS -> Triple(-14f, 1.35f, 0.8f)
        SteepFamily.AUTRES -> Triple(0f, 0.95f, 1.06f)
    }
    val a = Math.toRadians(hue.toDouble())
    val c = cos(a).toFloat()
    val s = sin(a).toFloat()
    val h = floatArrayOf(
        0.213f + c * 0.787f - s * 0.213f, 0.715f - c * 0.715f - s * 0.715f, 0.072f - c * 0.072f + s * 0.928f,
        0.213f - c * 0.213f + s * 0.143f, 0.715f + c * 0.285f + s * 0.140f, 0.072f - c * 0.072f - s * 0.283f,
        0.213f - c * 0.213f - s * 0.787f, 0.715f - c * 0.715f + s * 0.715f, 0.072f + c * 0.928f + s * 0.072f,
    )
    val v = sat
    val sm = floatArrayOf(
        0.213f + 0.787f * v, 0.715f - 0.715f * v, 0.072f - 0.072f * v,
        0.213f - 0.213f * v, 0.715f + 0.285f * v, 0.072f - 0.072f * v,
        0.213f - 0.213f * v, 0.715f - 0.715f * v, 0.072f + 0.928f * v,
    )
    // Appliqué dans l'ordre : teinte, saturation, luminosité.
    val m = times(sm, h).map { it * bright }
    return ColorMatrix(floatArrayOf(m[0], m[1], m[2], 0f, 0f, m[3], m[4], m[5], 0f, 0f, m[6], m[7], m[8], 0f, 0f, 0f, 0f, 0f, 1f, 0f))
}

private fun times(a: FloatArray, b: FloatArray): FloatArray = FloatArray(9) { i ->
    val r = i / 3
    val col = i % 3
    a[r * 3] * b[col] + a[r * 3 + 1] * b[3 + col] + a[r * 3 + 2] * b[6 + col]
}
