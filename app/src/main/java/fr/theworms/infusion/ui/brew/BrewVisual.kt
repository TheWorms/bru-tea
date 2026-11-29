package fr.theworms.infusion.ui.brew

import androidx.compose.runtime.remember
import androidx.compose.runtime.Composable
import fr.theworms.infusion.ble.BrewPhase
import fr.theworms.infusion.ble.BrewSession
import fr.theworms.infusion.ble.AlertMotion
import fr.theworms.infusion.ble.MachineAlert
import fr.theworms.infusion.domain.TeaType
import fr.theworms.infusion.ui.anim.Display
import fr.theworms.infusion.ui.anim.MachineLook
import fr.theworms.infusion.ui.anim.MachinePart
import fr.theworms.infusion.ui.anim.tankDropFor
import kotlin.math.ceil

/** Familles dessinées pendant l'infusion (choix de Thib, 29/11) : tout ce qui n'est ni noir, ni blanc, ni vert, ni rooibos va dans AUTRES. */
enum class SteepFamily {
    NOIR, BLANC, VERT, ROOIBOS, AUTRES;

    companion object {
        /** Le rooibos est une tisane pour l'app comme pour la théothèque : reconnu à sa fiche ou à son nom. */
        fun of(type: TeaType?, name: String, catalogId: String?): SteepFamily = when {
            catalogId?.startsWith("herbal-rooibos") == true || name.contains("rooibos", ignoreCase = true) -> ROOIBOS
            type == TeaType.BLACK -> NOIR
            type == TeaType.WHITE -> BLANC
            type == TeaType.GREEN -> VERT
            else -> AUTRES
        }
    }
}

/** Étape montrée par l'animation. */
enum class BrewStage(val phase: BrewPhase) { SEND(BrewPhase.SENDING), FILL(BrewPhase.FILLING), STEEP(BrewPhase.STEEPING), SERVE(BrewPhase.SERVING), DONE(BrewPhase.DONE) }

/**
 * Ce que montre l'animation à un instant : l'étape, et l'avancée (0 → 1) du remplissage, de l'infusion et du service.
 * `readyAt` : heure estimée du thé prêt (0 si inconnue).
 */
data class BrewVisual(val stage: BrewStage, val fill: Float, val steep: Float, val serve: Float, val readyAt: Long)

object BrewTimeline {
    /** Remplissage estimé quand la machine se tait (elle ne dit pas toujours quand l'infusion commence). */
    const val FILL_GUESS_MS = 25_000L
    /** Service estimé (de la fin de l'infusion au thé prêt). */
    const val SERVE_MS = 25_000L

    /**
     * L'étape suit ce que la machine a dit. Quand elle se tait, le décompte (lancé à l'acceptation) fait foi : un temps
     * de remplissage estimé, puis l'infusion jusqu'à la fin du décompte, puis le service.
     */
    fun of(s: BrewSession, now: Long): BrewVisual {
        // Arrêtée, refusée ou coupée : l'image reste à l'étape où elle en était.
        if (s.finished && s.phase != BrewPhase.DONE) {
            val stage = when (s.phase) {
                BrewPhase.SENDING, BrewPhase.CUP -> BrewStage.SEND
                BrewPhase.FILLING -> BrewStage.FILL
                BrewPhase.STEEPING -> BrewStage.STEEP
                else -> BrewStage.SERVE
            }
            return BrewVisual(stage, if (stage == BrewStage.SEND) 0f else 1f, 0f, 0f, 0L)
        }
        if (!s.accepted) {
            return BrewVisual(if (s.phase == BrewPhase.DONE) BrewStage.DONE else BrewStage.SEND, 0f, 0f, 0f, 0L)
        }
        val steepMs = s.steepSeconds * 1000L
        val end = s.steepStartedAt + steepMs
        val readyAt = end + SERVE_MS
        fun serving(): BrewVisual = BrewVisual(BrewStage.SERVE, 1f, 1f, frac(now - end, SERVE_MS), readyAt)
        return when (s.phase) {
            BrewPhase.DONE -> BrewVisual(BrewStage.DONE, 1f, 1f, 1f, 0L)
            BrewPhase.SERVING -> serving()
            BrewPhase.STEEPING -> if (now >= end) serving() else BrewVisual(BrewStage.STEEP, 1f, frac(now - s.steepStartedAt, steepMs), 0f, readyAt)
            else -> {
                // Remplissage : la machine n'a pas (encore) dit que l'infusion commence.
                val guess = minOf(FILL_GUESS_MS, steepMs * 3 / 10)
                val elapsed = now - s.steepStartedAt
                when {
                    // Le service ne se devine pas : la machine qui se tait infuse peut-être encore (son remplissage
                    // a pu durer plus que l'estimation). L'image reste en fin d'infusion jusqu'à ce qu'elle parle.
                    now >= end -> BrewVisual(BrewStage.STEEP, 1f, 1f, 0f, readyAt)
                    elapsed < guess -> BrewVisual(BrewStage.FILL, frac(elapsed, guess), 0f, 0f, readyAt)
                    else -> BrewVisual(BrewStage.STEEP, 1f, frac(elapsed - guess, steepMs - guess), 0f, readyAt)
                }
            }
        }
    }

    /**
     * L'image ne recule jamais pendant une session : quand la machine annonce le vrai début de l'infusion après
     * l'estimation, ou s'arrête en route, la dernière image montrée reste jusqu'à ce que la nouvelle la dépasse.
     */
    fun hold(shown: BrewVisual?, next: BrewVisual): BrewVisual = if (shown != null && ring(next) < ring(shown)) shown else next

    /** Anneau de progression : 5 % à l'envoi, 25 % au remplissage, 85 % à la fin de l'infusion, plein au thé prêt. */
    fun ring(v: BrewVisual): Float = when (v.stage) {
        BrewStage.SEND -> 0.05f
        BrewStage.FILL -> 0.05f + 0.2f * v.fill
        BrewStage.STEEP -> 0.25f + 0.6f * v.steep
        BrewStage.SERVE -> 0.85f + 0.15f * v.serve
        BrewStage.DONE -> 1f
    }

    /** Secondes restantes du décompte (comme avant : depuis l'acceptation, recalé au début réel de l'infusion), ou null. */
    fun remaining(s: BrewSession, now: Long): Int? =
        if (s.accepted && !s.finished && s.phase < BrewPhase.SERVING && s.steepStartedAt > 0) {
            ceil((s.steepStartedAt + s.steepSeconds * 1000L - now) / 1000.0).toInt().coerceAtLeast(0)
        } else null

    private fun frac(part: Long, whole: Long): Float = if (whole <= 0) 1f else (part.toFloat() / whole).coerceIn(0f, 1f)
}

/** L'image de l'infusion à cet instant, sans jamais reculer (voir BrewTimeline.hold), retenue le temps de la session. */
@Composable
fun rememberBrewVisual(s: BrewSession, now: Long): BrewVisual {
    val shown = remember(s.id) { arrayOfNulls<BrewVisual>(1) }
    return BrewTimeline.hold(shown[0], BrewTimeline.of(s, now)).also { shown[0] = it }
}

/** Lignes de la fiche du thé qui défilent pendant l'attente : ses phrases, ni trop courtes ni trop longues, quatre au plus. */
fun teaTips(notes: String): List<String> =
    notes.split(Regex("(?<=[.!?…])\\s+")).map { it.trim() }.filter { it.length in 12..170 }.take(4)

/**
 * La machine à l'étape montrée : l'écran pulse à l'envoi ; au remplissage, le réservoir baisse de l'eau demandée et des bulles y
 * remontent ; au service, le thé coule et la tasse se remplit ; prêt, la vapeur monte. Une demande colore sa pièce et
 * arrête bulles et filet (la machine attend) ; `live` : l'infusion n'est pas finie ; `offline` : liaison perdue (grisée).
 */
fun machineLook(v: BrewVisual, waterMl: Int, alert: MachineAlert?, live: Boolean, offline: Boolean): MachineLook {
    val drop = tankDropFor(waterMl)
    val waiting = alert != null && alert.motion != AlertMotion.FADE
    val part = alert?.let { MachinePart.of(it.motion) }
    val moving = live && !waiting
    return when (v.stage) {
        BrewStage.SEND -> MachineLook(display = if (moving) Display.PULSE else Display.ON, part = part, offline = offline)
        BrewStage.FILL -> MachineLook(tankDrop = drop * v.fill, display = Display.ON, bubbles = moving, part = part, offline = offline)
        BrewStage.STEEP -> MachineLook(tankDrop = drop, display = Display.ON, part = part, offline = offline)
        BrewStage.SERVE -> MachineLook(tankDrop = drop, cup = v.serve, pour = moving, display = Display.ON, part = part, offline = offline)
        BrewStage.DONE -> MachineLook(tankDrop = drop, cup = 1f, steam = !offline, part = part, offline = offline)
    }
}
