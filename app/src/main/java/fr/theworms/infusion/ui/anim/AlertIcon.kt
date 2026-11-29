package fr.theworms.infusion.ui.anim

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.theworms.infusion.ble.AlertMotion
import fr.theworms.infusion.ui.theme.OnAlert

/**
 * Icône d'une demande de la machine, animée : la goutte tombe, le couvercle s'ouvre ou se ferme, la tasse arrive ou
 * part, la chambre se met en place, la buse descend, l'erreur tremble, le Bluetooth s'éteint et se rallume. Tracés des
 * icônes de l'app (24 × 24), sur le carré sombre des demandes.
 */
@Composable
fun AnimatedAlertIcon(motion: AlertMotion, color: Color, modifier: Modifier = Modifier, box: Dp = 46.dp) {
    val paths = remember(motion) { iconPaths(motion) }
    val reduced = rememberReducedMotion()
    val time = rememberFrameTime(running = !reduced)
    Box(
        modifier.size(box).clip(RoundedCornerShape(box * 0.3f)).background(OnAlert)
            .border(3.dp, color.copy(alpha = 0.35f), RoundedCornerShape(box * 0.3f)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(box * 0.6f)) {
            val k = size.minDimension / 24f
            val stroke = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            withTransform({ scale(k, k, pivot = Offset.Zero) }) { drawMotion(motion, paths, if (reduced) 0.5f else time.value, color, stroke) }
        }
    }
}

private class IconPaths(val parts: List<Path>)

private fun p(d: String): Path = PathParser().parsePathString(d).toPath()

private fun iconPaths(motion: AlertMotion): IconPaths = IconPaths(
    when (motion) {
        AlertMotion.WATER -> listOf(p("M12,3s6,6.5 6,11a6,6 0,0 1,-12 0c0,-4.5 6,-11 6,-11z"))
        AlertMotion.LID_OPEN, AlertMotion.LID_CLOSE -> listOf(
            p("M7,9h10a2,2 0,0 1,2 2v7a2,2 0,0 1,-2 2h-10a2,2 0,0 1,-2 -2v-7a2,2 0,0 1,2 -2z"), p("M4,6l7,-3 9,3"), p("M12,12v4M10,14l2,2 2,-2"),
        )
        AlertMotion.CUP_PLACE, AlertMotion.CUP_REMOVE -> listOf(
            p("M5,10h12v5a5,5 0,0 1,-5 5h-2a5,5 0,0 1,-5 -5z"), p("M17,11h1.5a2.5,2.5 0,0 1,0 5H17"), p("M9,3c-1,1.3 1,2.2 0,3.6M13,3c-1,1.3 1,2.2 0,3.6"),
        )
        AlertMotion.CHAMBER -> listOf(p("M5,6a7,2.5 0,1 0,14 0a7,2.5 0,1 0,-14 0z"), p("M5,6v9c0,1.4 3.1,2.5 7,2.5s7,-1.1 7,-2.5V6"), p("M12,20v2"))
        AlertMotion.NOZZLE -> listOf(p("M4,5h16v4h-16z"), p("M10,9v4h4v-4"), p("M12,13v2M11,19h2M12,17v0.5"))
        AlertMotion.SHAKE -> listOf(p("M3,12a9,9 0,1 0,18 0a9,9 0,1 0,-18 0"), p("M12,8v5M12,16.5v0.5"))
        AlertMotion.FADE -> listOf(p("M7,7l10,10 -5,5V2l5,5L7,17"))
    },
)

/** Valeur interpolée par paliers : `points` = (instant, valeur), instants de 0 à 1 dans l'ordre. */
private fun kf(x: Float, vararg points: Pair<Float, Float>): Float {
    if (x <= points.first().first) return points.first().second
    for (i in 1 until points.size) {
        val (t1, v1) = points[i]
        val (t0, v0) = points[i - 1]
        if (x <= t1) return if (t1 == t0) v1 else v0 + (v1 - v0) * (x - t0) / (t1 - t0)
    }
    return points.last().second
}

private fun DrawScope.drawMotion(motion: AlertMotion, icon: IconPaths, t: Float, color: Color, stroke: Stroke) {
    val parts = icon.parts
    fun cycle(period: Float) = (t % period) / period
    when (motion) {
        AlertMotion.WATER -> {
            val u = cycle(1.3f)
            val dy = kf(u, 0f to -9f, 0.7f to 1f, 1f to 3f)
            val sc = kf(u, 0f to 0.75f, 0.7f to 0.85f, 1f to 0.6f)
            val a = kf(u, 0f to 0f, 0.25f to 1f, 0.7f to 1f, 1f to 0f)
            withTransform({ translate(0f, dy); scale(sc, sc, pivot = Offset(12f, 14f)) }) { drawPath(parts[0], color.copy(alpha = a), style = stroke) }
            val r = kf(u, 0f to 0.2f, 0.6f to 0.2f, 1f to 1.4f)
            val ra = kf(u, 0f to 0f, 0.6f to 0f, 0.7f to 1f, 1f to 0f)
            drawOval(color.copy(alpha = ra), topLeft = Offset(12f - 6f * r, 22.6f - 1.2f * r), size = Size(12f * r, 2.4f * r), style = Stroke(1.6f))
        }
        AlertMotion.LID_OPEN, AlertMotion.LID_CLOSE -> {
            val u = cycle(1.6f)
            val open = if (motion == AlertMotion.LID_OPEN) kf(u, 0f to 0f, 0.15f to 0f, 0.55f to 1f, 0.85f to 1f, 1f to 0f) else kf(u, 0f to 1f, 0.15f to 1f, 0.55f to 0f, 0.85f to 0f, 1f to 1f)
            drawPath(parts[0], color, style = stroke)
            withTransform({ rotate(-28f * open, pivot = Offset(4f, 6f)) }) { drawPath(parts[1], color, style = stroke) }
            val bob = kf(u, 0f to -1.5f, 0.5f to 1.5f, 1f to -1.5f) * if (motion == AlertMotion.LID_OPEN) -1 else 1
            withTransform({ translate(0f, bob) }) { drawPath(parts[2], color, style = stroke) }
        }
        AlertMotion.CUP_PLACE, AlertMotion.CUP_REMOVE -> {
            val u = cycle(1.8f)
            val (dx, a) = if (motion == AlertMotion.CUP_PLACE) kf(u, 0f to 12f, 0.45f to 0f, 1f to 0f) to kf(u, 0f to 0f, 0.45f to 1f, 0.85f to 1f, 1f to 0f)
            else kf(u, 0f to 0f, 0.2f to 0f, 0.75f to 12f, 1f to 12f) to kf(u, 0f to 1f, 0.2f to 1f, 0.75f to 0f, 1f to 0f)
            withTransform({ translate(dx, 0f) }) { parts.forEach { drawPath(it, color.copy(alpha = a), style = stroke) } }
        }
        AlertMotion.CHAMBER -> {
            val u = cycle(1.5f)
            val dy = kf(u, 0f to -6f, 0.5f to 0f, 1f to 0f)
            val a = kf(u, 0f to 0.2f, 0.5f to 1f, 1f to 1f)
            withTransform({ translate(0f, dy) }) { parts.forEach { drawPath(it, color.copy(alpha = a), style = stroke) } }
        }
        AlertMotion.NOZZLE -> {
            val bob = kf(cycle(1.1f), 0f to -1.5f, 0.5f to 1.5f, 1f to -1.5f)
            drawPath(parts[0], color, style = stroke)
            withTransform({ translate(0f, bob) }) { drawPath(parts[1], color, style = stroke); drawPath(parts[2], color, style = stroke) }
        }
        AlertMotion.SHAKE -> {
            val deg = kf(cycle(1.4f), 0f to 0f, 0.6f to 0f, 0.66f to -12f, 0.74f to 10f, 0.82f to -7f, 0.9f to 4f, 1f to 0f)
            withTransform({ rotate(deg, pivot = Offset(12f, 12f)) }) { parts.forEach { drawPath(it, color, style = stroke) } }
        }
        AlertMotion.FADE -> {
            val a = kf(cycle(1.6f), 0f to 1f, 0.5f to 0.25f, 1f to 1f)
            parts.forEach { drawPath(it, color.copy(alpha = a), style = stroke) }
        }
    }
}
