package fr.theworms.infusion.ui.anim

import android.provider.Settings
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import fr.theworms.infusion.ui.brew.SteepFamily
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pendant l'infusion, dans la chambre vue de côté (proposition C, « feuilles qui dansent ») : roulées au fond, les feuilles
 * s'ouvrent et montent avec l'eau chaude, puis redescendent, pendant que l'eau prend la couleur du thé. Dessin à
 * l'instant (temps réel pour le mouvement, avancée de l'infusion `progress` pour la couleur et l'ouverture des feuilles).
 */
@Composable
fun SteepDance(family: SteepFamily, progress: Float, modifier: Modifier = Modifier) {
    val scene = remember(family) { SteepScene(family) }
    val time = rememberFrameTime(running = !rememberReducedMotion())
    Canvas(modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
        drawSteepDance(scene, time.value, progress.coerceIn(0f, 1f))
    }
}

/** « Supprimer les animations » d'Android : tout reste immobile. */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** Secondes écoulées, une valeur par image tant que `running` ; lue au dessin, elle ne recompose rien. */
@Composable
fun rememberFrameTime(running: Boolean): State<Float> {
    val t = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val start = withInfiniteAnimationFrameNanos { it }
        while (true) withInfiniteAnimationFrameNanos { t.floatValue = ((it - start) / 1_000_000_000.0 % 100_000).toFloat() }
    }
    return t
}

internal enum class Shape { LEAF, BROKEN, NEEDLE, BUD, STICK }

/** Une famille : couleur de la liqueur, feuilles sèches et infusées, forme et nombre de morceaux. */
internal class Style(
    val liquor: Color, val dry: Color, val wet: Color, val vein: Color, val edge: Color,
    val shape: Shape, val size: Float, val count: Int, val nibs: Boolean = false,
)

private fun style(f: SteepFamily): Style = when (f) {
    SteepFamily.NOIR -> Style(Color(0xFF7A2E10), Color(0xFF2A1A12), Color(0xFF4A2A1A), Color(0xFF7A5236), Color(0xFF1C110B), Shape.BROKEN, 0.7f, 16, nibs = true)
    SteepFamily.BLANC -> Style(Color(0xFFE3CC84), Color(0xFF9AA588), Color(0xFFB9C29C), Color(0xFFE8ECDD), Color(0xFF6E7A5E), Shape.BUD, 1.15f, 10)
    SteepFamily.VERT -> Style(Color(0xFFC2BC52), Color(0xFF2E4A1C), Color(0xFF5E8E2A), Color(0xFFA9C866), Color(0xFF22381A), Shape.NEEDLE, 0.85f, 16)
    SteepFamily.ROOIBOS -> Style(Color(0xFFB4441C), Color(0xFF7A2C12), Color(0xFFA4461F), Color(0xFFD9875A), Color(0xFF4E1A0A), Shape.STICK, 0.6f, 30)
    SteepFamily.AUTRES -> Style(Color(0xFFC98A34), Color(0xFF3F5A22), Color(0xFF6E8E3A), Color(0xFFB9C77A), Color(0xFF2C4318), Shape.LEAF, 1f, 9)
}

/** Un morceau (feuille, brisure, aiguille, bourgeon, brindille, éclat de cacao), en fractions de la taille du dessin. */
internal class Piece(
    val nib: Boolean, val seed: Long, val size: Float, val x: Float, val y: Float, val rot: Float, val ph: Float,
    val sp: Float, val depth: Float, val ax: Float, val ay: Float, val flip: Float, val delay: Float,
)

internal class Bubble(val x: Float, val r: Float, val sp: Float, val ph: Float)

/** La scène d'une famille : morceaux et bulles tirés une fois (toujours les mêmes pour une famille). */
class SteepScene(family: SteepFamily) {
    internal val st = style(family)
    internal val pieces: List<Piece>
    internal val bubbles: List<Bubble>

    init {
        val r = Random(7L + family.ordinal * 101L)
        val n = st.count + if (st.nibs) 6 else 0
        pieces = (0 until n).map { i ->
            val nib = st.nibs && i >= st.count
            Piece(
                nib, seed = 1000L + i * 31L, size = (0.16f + 0.07f * r.nextFloat()) * st.size * (if (nib) 1.4f else 1f),
                x = 0.24f + 0.52f * r.nextFloat(), y = 0.76f + 0.08f * r.nextFloat(), rot = (r.nextFloat() - 0.5f) * 2.6f,
                ph = r.nextFloat() * TAU, sp = 0.18f + 0.22f * r.nextFloat(), depth = r.nextFloat(),
                ax = 0.06f + 0.12f * r.nextFloat(), ay = 0.18f + 0.28f * r.nextFloat(), flip = r.nextFloat() * TAU, delay = r.nextFloat() * 0.35f,
            )
        }.sortedBy { it.depth }
        bubbles = (0 until 7).map { Bubble(0.2f + 0.6f * r.nextFloat(), 1.5f + 2f * r.nextFloat(), 0.12f + 0.12f * r.nextFloat(), r.nextFloat()) }
    }
}

private const val TAU = (2 * PI).toFloat()
private fun ease(x: Float) = x * x * (3 - 2 * x)
private fun clamp01(x: Float) = x.coerceIn(0f, 1f)

private fun DrawScope.drawSteepDance(scene: SteepScene, t: Float, k: Float) {
    val s = size.minDimension
    val st = scene.st
    val surfaceY = s * 0.14f
    clipPath(Path().apply { addOval(androidx.compose.ui.geometry.Rect(0f, 0f, s, s)) }) {
        // Eau claire rétroéclairée, l'air au-dessus, puis la liqueur de plus en plus colorée (plus dense en bas).
        drawRect(Brush.radialGradient(0f to Color(0xFFF4F7F5), 0.55f to Color(0xFFDCE3E1), 1f to Color(0xFF93A09D), center = Offset(s * 0.47f, s * 0.42f), radius = s * 0.8f))
        drawRect(Color(0x2E28241E), size = Size(s, surfaceY))
        val a = 0.05f + 0.85f * k.pow(1.05f)
        drawRect(
            Brush.verticalGradient(0f to st.liquor.copy(alpha = a * 0.85f), 1f to st.liquor.copy(alpha = min(1f, a * 1.15f + 0.08f)), startY = surfaceY, endY = s),
            topLeft = Offset(0f, surfaceY), size = Size(s, s - surfaceY), blendMode = BlendMode.Multiply,
        )
        caustics(s, t, 0.14f * (1 - 0.6f * k), s * 0.5f, s * 0.95f)
        bubbles(scene, s, t, surfaceY)
        for (p in scene.pieces) {
            val open = ease(clamp01((k - p.delay * 0.4f) * 1.4f))
            val lift = ease(clamp01(k * 2.2f - p.delay))
            val w = t * p.sp + p.ph
            val x = s * (p.x + sin(w) * p.ax * lift)
            val y = s * p.y - lift * s * (p.ay * (0.55f + 0.45f * sin(w * 0.7f + 1.3f)) + 0.08f)
            val far = p.depth < 0.35f
            val turn = max(0.25f, abs(cos(p.flip + w * 0.5f * lift)))
            withTransform({
                translate(x, y)
                rotate(Math.toDegrees((p.rot + sin(w * 0.8f) * 0.6f * lift + t * 0.15f * lift).toDouble()).toFloat(), pivot = Offset.Zero)
                scale(turn * (if (far) 0.78f else 1f), if (far) 0.78f else 1f, pivot = Offset.Zero)
            }) { drawPiece(st, p, s * p.size, open, if (far) 0.7f else 0.97f) }
        }
        // La liqueur passe aussi devant les morceaux du fond.
        drawRect(st.liquor.copy(alpha = 0.18f * k), topLeft = Offset(0f, surfaceY), size = Size(s, s - surfaceY), blendMode = BlendMode.Multiply)
        glass(st, s, t, surfaceY, k)
        drawRect(Brush.radialGradient(0.577f to Color.Transparent, 1f to Color(0x80000000), center = Offset(s / 2, s / 2), radius = s * 0.52f))
    }
}

/** Reflets de lumière au fond de l'eau (caustiques), qui ondulent. */
private fun DrawScope.caustics(s: Float, t: Float, a: Float, y0: Float, y1: Float) {
    if (a <= 0.01f) return
    for (j in 0 until 9) {
        val c = Color(1f, 1f, 0.98f, a * (0.6f + 0.4f * sin(t * 0.9f + j)))
        val h = Path()
        var x = -10f
        while (x <= s + 10) {
            val y = y0 + (j / 8f) * (y1 - y0) + sin(x * 0.075f * 260f / s + t * 1.2f + j * 1.7f) * 7f * s / 260f + sin(x * 0.021f * 260f / s - t * 0.6f + j) * 10f * s / 260f
            if (x == -10f) h.moveTo(x, y) else h.lineTo(x, y)
            x += 5f
        }
        drawPath(h, c, style = Stroke(1.3f * s / 260f), blendMode = BlendMode.Screen)
        val v = Path()
        var y = y0
        while (y <= y1) {
            val xx = (j / 8f) * s + sin(y * 0.08f * 260f / s - t * 1.1f + j * 2.3f) * 8f * s / 260f + sin(y * 0.025f * 260f / s + t * 0.5f) * 12f * s / 260f
            if (y == y0) v.moveTo(xx, y) else v.lineTo(xx, y)
            y += 5f
        }
        drawPath(v, c, style = Stroke(1.3f * s / 260f), blendMode = BlendMode.Screen)
    }
}

private fun DrawScope.bubbles(scene: SteepScene, s: Float, t: Float, surfaceY: Float) {
    val unit = s / 260f
    for (b in scene.bubbles) {
        val life = ((t * b.sp + b.ph) % 1f)
        val y = s * 0.9f - life * (s * 0.9f - surfaceY)
        val x = s * b.x + sin(t * 2 + b.ph * 9) * 2 * unit
        val r = b.r * unit * (0.7f + 0.5f * life)
        drawCircle(Color(0x2EFFFFFF), r, Offset(x, y))
        drawCircle(Color(0xBFFFFFFF), r, Offset(x, y), style = Stroke(0.8f * unit))
        drawCircle(Color(0xE6FFFFFF), r * 0.28f, Offset(x - r * 0.35f, y - r * 0.35f))
    }
}

/** Surface qui ondule, ombres du cylindre de verre et reflets verticaux. */
private fun DrawScope.glass(st: Style, s: Float, t: Float, surfaceY: Float, k: Float) {
    val unit = s / 260f
    val surf = Path()
    var x = 0f
    while (x <= s) {
        val y = surfaceY + sin(x / unit * 0.05f + t * 1.6f) * 1.2f * unit + sin(x / unit * 0.11f - t * 2.3f) * 0.6f * unit
        if (x == 0f) surf.moveTo(x, y) else surf.lineTo(x, y)
        x += 4f
    }
    drawPath(surf, Color(0xBFFFFFFF), style = Stroke(2f * unit))
    withTransform({ translate(0f, 2.5f * unit) }) { drawPath(surf, st.liquor.copy(alpha = 0.35f + 0.4f * k), style = Stroke(1.2f * unit)) }
    drawRect(Brush.horizontalGradient(0f to Color(0x6B14100A), 0.16f to Color.Transparent, 0.84f to Color.Transparent, 1f to Color(0x7514100A), startX = 0f, endX = s))
    fun highlight(cx: Float, w: Float, a: Float) = drawRect(
        Brush.horizontalGradient(0f to Color.Transparent, 0.5f to Color.White.copy(alpha = a), 1f to Color.Transparent, startX = cx - w, endX = cx + w),
        topLeft = Offset(cx - w, 0f), size = Size(w * 2, s), blendMode = BlendMode.Screen,
    )
    highlight(s * 0.2f, s * 0.035f, 0.55f); highlight(s * 0.27f, s * 0.012f, 0.35f); highlight(s * 0.83f, s * 0.02f, 0.3f)
}

private fun DrawScope.drawPiece(st: Style, p: Piece, len: Float, open: Float, alpha: Float) {
    val rnd = Random(p.seed)
    when {
        p.nib -> nib(len * 0.18f, rnd, alpha)
        st.shape == Shape.BROKEN -> broken(st, len, open, alpha)
        st.shape == Shape.NEEDLE -> if (open > 0.45f) leaf(st, len * 0.8f, (open - 0.45f) / 0.55f * 0.8f, alpha, teeth = false) else needle(st, len, open, alpha)
        st.shape == Shape.BUD -> bud(st, len, open, rnd, alpha)
        st.shape == Shape.STICK -> stick(st, len, open, rnd, alpha)
        else -> leaf(st, len, open, alpha, teeth = true)
    }
}

/** Feuille, pointe vers le haut depuis sa base ; bord dentelé pour les oolongs et autres. */
private fun DrawScope.leaf(st: Style, len: Float, open: Float, alpha: Float, teeth: Boolean) {
    val w = len * (0.12f + 0.26f * open)
    val l = len * (0.55f + 0.45f * open)
    val col = lerp(st.dry, st.wet, open)
    val pts = 18
    fun edge(dir: Int, i: Int): Offset {
        val u = i / pts.toFloat()
        val x = dir * w * sin(PI.toFloat() * u.pow(0.8f)) * (1 - 0.15f * u)
        val tooth = if (teeth && i % 2 == 0 && u > 0.15f && u < 0.92f) dir * w * 0.07f else 0f
        return Offset(x + tooth, -l * u)
    }
    val path = Path().apply {
        moveTo(0f, 0f)
        for (i in 1..pts) edge(1, i).let { lineTo(it.x, it.y) }
        for (i in pts - 1 downTo 1) edge(-1, i).let { lineTo(it.x, it.y) }
        close()
    }
    drawPath(path, Brush.horizontalGradient(0f to lerp(col, st.edge, 0.5f), 0.45f to lerp(col, Color.White, 0.12f), 1f to lerp(col, st.edge, 0.65f), startX = -w, endX = w), alpha = alpha)
    drawPath(path, st.edge.copy(alpha = 0.55f * alpha), style = Stroke(max(0.6f, len * 0.012f)))
    val vein = st.vein.copy(alpha = (0.55f * open + 0.15f) * alpha)
    drawPath(Path().apply { moveTo(0f, 0f); quadraticTo(w * 0.08f, -l * 0.5f, 0f, -l * 0.96f) }, vein, style = Stroke(max(0.5f, len * 0.014f)))
    for (i in 1..4) {
        val y = -l * (0.18f + i * 0.16f)
        val reach = w * 0.75f * (1 - i * 0.12f)
        drawPath(Path().apply { moveTo(0f, y); quadraticTo(w * 0.4f, y - l * 0.04f, reach, y - l * 0.1f); moveTo(0f, y); quadraticTo(-w * 0.4f, y - l * 0.04f, -reach, y - l * 0.1f) }, vein, style = Stroke(max(0.4f, len * 0.007f)))
    }
    drawOval(Color.White.copy(alpha = 0.10f * alpha), topLeft = Offset(-w * 0.25f - w * 0.18f, -l * 0.45f - l * 0.28f), size = Size(w * 0.36f, l * 0.56f))
}

/** Brisure de thé noir : feuille roulée et cassée. */
private fun DrawScope.broken(st: Style, len: Float, open: Float, alpha: Float) {
    val l = len * (0.5f + 0.35f * open)
    val w = len * (0.1f + 0.16f * open)
    val col = lerp(st.dry, st.wet, open)
    val path = Path().apply {
        moveTo(-w * 0.6f, 0f)
        cubicTo(-w * 1.1f, -l * 0.35f, -w * 0.4f, -l * 0.8f, w * 0.1f, -l)
        lineTo(w * 0.5f, -l * 0.82f); lineTo(w * 0.35f, -l * 0.7f)
        cubicTo(w * 1.0f, -l * 0.5f, w * 0.9f, -l * 0.15f, w * 0.5f, 0f)
        close()
    }
    drawPath(path, Brush.horizontalGradient(0f to lerp(col, st.edge, 0.6f), 0.5f to lerp(col, Color.White, 0.08f), 1f to lerp(col, st.edge, 0.7f), startX = -w, endX = w), alpha = alpha)
    drawPath(Path().apply { moveTo(0f, -l * 0.05f); quadraticTo(w * 0.15f, -l * 0.5f, w * 0.05f, -l * 0.9f) }, st.vein.copy(alpha = 0.35f * alpha), style = Stroke(max(0.5f, len * 0.012f)))
}

/** Éclat de cacao (thé noir au chocolat et autres thés noirs aromatisés). */
private fun DrawScope.nib(size: Float, rnd: Random, alpha: Float) {
    val path = Path()
    for (i in 0 until 6) {
        val ang = i / 6f * TAU
        val r = size * (0.6f + 0.4f * rnd.nextFloat())
        if (i == 0) path.moveTo(cos(ang) * r, sin(ang) * r * 0.7f) else path.lineTo(cos(ang) * r, sin(ang) * r * 0.7f)
    }
    path.close()
    drawPath(path, Color(0xFF2A170E), alpha = alpha)
    drawOval(Color(0x1FFFDCBE), topLeft = Offset(-size * 0.5f, -size * 0.38f), size = Size(size * 0.6f, size * 0.36f))
}

/** Aiguille de thé vert, roulée ; elle s'ouvre en petite feuille (voir drawPiece). */
private fun DrawScope.needle(st: Style, len: Float, open: Float, alpha: Float) {
    val l = len * 0.9f
    val w = len * 0.05f * (1 + open)
    val path = Path().apply { moveTo(0f, 0f); quadraticTo(w * 2, -l * 0.5f, 0f, -l); quadraticTo(-w * 0.5f, -l * 0.5f, 0f, 0f) }
    drawPath(path, lerp(st.dry, st.wet, open).copy(alpha = alpha), style = Stroke(w * 1.6f, cap = StrokeCap.Round))
    drawPath(path, Color(0xFFB8D27A).copy(alpha = 0.35f * alpha), style = Stroke(w * 0.5f, cap = StrokeCap.Round))
}

/** Bourgeon de thé blanc : fuseau argenté couvert de duvet ; il gonfle et verdit un peu en infusant. */
private fun DrawScope.bud(st: Style, len: Float, open: Float, rnd: Random, alpha: Float) {
    val l = len * (0.72f + 0.18f * open)
    val w = len * (0.1f + 0.05f * open)
    val col = lerp(st.dry, st.wet, open)
    val path = Path().apply {
        moveTo(0f, 0f)
        cubicTo(w * 1.3f, -l * 0.25f, w * 0.7f, -l * 0.78f, 0f, -l)
        cubicTo(-w * 0.7f, -l * 0.78f, -w * 1.3f, -l * 0.25f, 0f, 0f)
    }
    drawPath(path, Color(0xFFFAFCF5).copy(alpha = 0.45f * alpha), style = Stroke(w * 0.55f))
    drawPath(path, Brush.horizontalGradient(0f to lerp(col, st.edge, 0.45f), 0.45f to lerp(col, Color(0xFFF4F6EC), 0.55f), 1f to lerp(col, st.edge, 0.55f), startX = -w, endX = w), alpha = alpha)
    val hair = Color.White.copy(alpha = 0.55f * alpha)
    repeat(22) {
        val u = 0.08f + 0.86f * rnd.nextFloat()
        val side = if (rnd.nextFloat() < 0.5f) -1 else 1
        val x = side * w * sin(PI.toFloat() * u.pow(0.8f)) * 0.9f
        val y = -l * u
        drawLine(hair, Offset(x, y), Offset(x + side * w * 0.35f, y - w * 0.15f), strokeWidth = 0.6f)
    }
    drawOval(Color(0xCC6F7F4E).copy(alpha = 0.8f * alpha), topLeft = Offset(-w * 0.55f, -l * 0.06f - l * 0.08f), size = Size(w * 1.1f, l * 0.16f))
}

/** Brindille de rooibos : courte aiguille rouge, un peu courbée, plus claire au bout. */
private fun DrawScope.stick(st: Style, len: Float, open: Float, rnd: Random, alpha: Float) {
    val l = len * (0.5f + 0.25f * rnd.nextFloat())
    val w = len * 0.06f
    val bend = (rnd.nextFloat() - 0.5f) * l * 0.5f
    val col = lerp(st.dry, st.wet, open)
    val path = Path().apply { moveTo(0f, 0f); quadraticTo(bend, -l * 0.5f, 0f, -l) }
    drawPath(path, col.copy(alpha = alpha), style = Stroke(w * 2, cap = StrokeCap.Round))
    drawPath(path, st.vein.copy(alpha = 0.4f * alpha), style = Stroke(w * 0.6f, cap = StrokeCap.Round))
    drawCircle(lerp(col, Color(0xFFE0A070), 0.35f).copy(alpha = alpha), w * 0.9f, Offset(0f, -l))
}
