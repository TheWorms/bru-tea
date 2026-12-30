package fr.theworms.infusion.ui.brew

import androidx.compose.ui.semantics.Role
import android.text.format.DateFormat
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import fr.theworms.infusion.ble.AlertMotion
import fr.theworms.infusion.data.Tea
import fr.theworms.infusion.domain.TeaType
import fr.theworms.infusion.ui.anim.AnimatedMachine
import fr.theworms.infusion.ui.anim.SteepDance
import fr.theworms.infusion.ui.components.AlertUnderName
import java.util.Date
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.activity.compose.LocalActivity
import fr.theworms.infusion.text.text
import fr.theworms.infusion.text.asString
import fr.theworms.infusion.R
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.theworms.infusion.ble.AlertKind
import fr.theworms.infusion.ble.BrewPhase
import fr.theworms.infusion.ble.BrewProblem
import fr.theworms.infusion.ble.BrewSession
import fr.theworms.infusion.ble.MachineAlert
import fr.theworms.infusion.ble.MachineState
import fr.theworms.infusion.ble.MachineTexts
import fr.theworms.infusion.domain.MachineLimits
import fr.theworms.infusion.ui.components.MachineAlertPanel
import fr.theworms.infusion.ui.components.specLine
import fr.theworms.infusion.ui.theme.AlertError
import fr.theworms.infusion.ui.theme.AlertWarn
import fr.theworms.infusion.ui.theme.Infusion
import fr.theworms.infusion.ui.uiClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Infusion en cours. L'app relève l'état de la machine toutes les 3 secondes, mais la machine se tait en
 * infusant : le décompte est local, depuis l'acceptation, recalé sur le début réel de l'infusion
 * (sous-état 26) quand il arrive. Ce que la machine demande (eau, couvercle…) et les échecs clignotent comme
 * sur l'accueil ; l'app ne relance jamais d'elle-même : c'est « Relancer » ou « Réessayer » qui le fait.
 */
@Composable
fun BrewOverlay(
    session: BrewSession,
    machine: MachineState,
    onStop: suspend () -> Unit,
    onRetry: suspend () -> Unit,
    onEdit: ((Long) -> Unit)?,
    onClose: () -> Unit,
    /** Le thé infusé (null en mode manuel) : sa famille pour le dessin, ses notes pour les lignes qui défilent. */
    tea: Tea? = null,
    /** « Réduire » : retour à l'accueil sans arrêter l'infusion (null : pas de bouton). */
    onMinimize: (() -> Unit)? = null,
) {
    val c = Infusion.colors
    val scope = rememberCoroutineScope()
    var now by remember { mutableLongStateOf(uiClock()) }
    var retrying by remember { mutableStateOf(false) }
    LaunchedEffect(session.finished) { while (!session.finished) { now = uiClock(); delay(500) } }
    // Retour pendant l'infusion : l'app passe en arrière-plan, l'infusion continue (suivie en notification).
    // Pendant un réessai, Retour ne ferme pas plus que « Fermer » (inactif) : la relance a besoin de sa fenêtre.
    val activity = LocalActivity.current
    BackHandler { if (!session.finished) activity?.moveTaskToBack(true) else if (!retrying) onClose() }

    val live = if (machine.connected) MachineTexts.alert(machine.status, machine.subStatus) else null
    val error = session.error
    val problem = session.problem
    val stopped = problem == BrewProblem.STOPPED
    // Machine pas prête au départ : on montre ce qu'elle demande ; « Relancer » s'active quand elle est relue prête
    // (liaison tenue, état connu, ni demande ni infusion en cours). L'échec d'une relance (injoignable, pas de
    // réponse, déjà en infusion) remplace le refus du départ : il est montré, et « Relancer » reste possible.
    val notReady = problem == BrewProblem.NOT_READY
    val relaunchFailed = notReady && error != null && error != MachineTexts.brewResult(16)
    val ready = notReady && !relaunchFailed && machine.connected && machine.status != null &&
        machine.status != MachineTexts.BREWING && live == null
    val alert: MachineAlert? = when {
        // Liaison perdue pendant l'infusion : la session reste ouverte, la liaison est retentée.
        session.linkDown && !session.finished -> MachineAlert(AlertKind.OFFLINE, text(R.string.overlay_unreachable, machine.name), text(R.string.notif_reconnecting))
        error == null -> if (!session.finished) live else null
        notReady -> live ?: if (!machine.connected)
            MachineAlert(AlertKind.OFFLINE, text(R.string.overlay_unreachable, machine.name), if (relaunchFailed) error else text(R.string.machine_unreachable))
        else null
        problem == BrewProblem.OFFLINE || problem == BrewProblem.NO_ANSWER -> MachineAlert(AlertKind.OFFLINE, text(R.string.overlay_unreachable, machine.name), error)
        problem == BrewProblem.REFUSED -> MachineAlert(AlertKind.ERROR, text(R.string.overlay_refused), error)
        else -> MachineAlert(AlertKind.ERROR, text(R.string.alert_error_title), error)
    }
    val alertColor = when {
        alert?.error == true -> AlertError
        alert != null || (error != null && !ready) -> AlertWarn
        else -> null
    }

    val phases = listOf(BrewPhase.SENDING, BrewPhase.FILLING, BrewPhase.STEEPING, BrewPhase.SERVING, BrewPhase.DONE)
    // Ce que montre l'animation : l'étape dite par la machine, ou estimée au décompte quand elle se tait.
    val vis = rememberBrewVisual(session, now)
    // Arrêtée ou en erreur : les étapes restent sur celle que montrait l'image (et pas sur la dernière dite par la machine).
    val current = vis.stage.phase
    // La machine se tait en infusant : décompte local depuis l'acceptation, recalé quand l'infusion commence.
    val remaining = BrewTimeline.remaining(session, now)
    val progress = BrewTimeline.ring(vis)
    val family = SteepFamily.of(tea?.type, session.name, tea?.catalogId)
    val tips = remember(tea?.notes) { tea?.notes?.let(::teaTips).orEmpty() }
    // Une demande de la machine pendant l'infusion : elle attend (pas une liaison perdue, où elle continue d'infuser).
    val waiting = alert != null && alert.motion != AlertMotion.FADE && !session.finished
    val look = machineLook(vis, session.waterMl, alert, live = !session.finished, offline = session.linkDown || problem == BrewProblem.OFFLINE)
    val inChamber = vis.stage == BrewStage.STEEP && alert == null && error == null && !session.finished
    val zoom by animateFloatAsState(if (inChamber) 1f else 0f, tween(900, easing = FastOutSlowInEasing), label = "plongée")
    val timeFormat = DateFormat.getTimeFormat(LocalContext.current)

    Column(
        // Les appuis s'arrêtent ici : rien ne passe à l'écran caché dessous.
        Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }
            .background(c.deep).windowInsetsPadding(WindowInsets.safeDrawing).padding(24.dp),
    ) {
        // En haut, ce qui peut défiler (paysage, grande police) ; en bas, les étapes et les boutons, toujours à l'écran :
        // « Arrêter », « Fermer » ou « Réessayer » ne sont plus écrasés à 0 dp. Quand tout tient, l'anneau reste
        // centré entre l'en-tête et les étapes, comme avant.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight), verticalArrangement = Arrangement.SpaceBetween) {
                Row(Modifier.padding(bottom = 16.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.overlay_header, machine.name.uppercase()), style = MaterialTheme.typography.labelSmall, color = c.onDeepMuted)
                        Text(session.name, style = MaterialTheme.typography.headlineMedium, color = c.onDeep)
                        // Une demande pendant l'infusion : son icône animée sous le nom du thé, à la place des réglages.
                        if (waiting && alert != null) AlertUnderName(alert, stringResource(R.string.overlay_waiting))
                        else Text(specLine(session.temperature, session.waterMl, session.steepSeconds), style = MaterialTheme.typography.bodyMedium, color = c.onDeepMuted)
                    }
                    if (onMinimize != null && !session.finished) {
                        Spacer(Modifier.width(12.dp))
                        val label = stringResource(R.string.overlay_minimize)
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).border(1.5.dp, c.onDeep.copy(alpha = 0.28f), CircleShape)
                                .clickable(role = Role.Button, onClick = onMinimize).semantics { contentDescription = label },
                            contentAlignment = Alignment.Center,
                        ) { Icon(painterResource(R.drawable.ic_chevron_down), contentDescription = null, tint = c.onDeep, modifier = Modifier.size(22.dp)) }
                    }
                }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // La machine dans l'anneau ; pendant l'infusion, plongée dans la chambre où les feuilles dansent.
                    Box(Modifier.size(272.dp), contentAlignment = Alignment.Center) {
                        AnimatedMachine(
                            look, family, accent = c.accent, alertColor = alertColor ?: AlertWarn,
                            contentDescription = stringResource(R.string.machine_image),
                            modifier = Modifier.size(width = 165.dp, height = 198.dp).graphicsLayer {
                                val k = 1f + 1.8f * zoom
                                scaleX = k; scaleY = k; alpha = 1f - zoom
                                transformOrigin = TransformOrigin(0.63f, 0.44f)
                            },
                        )
                        if (zoom > 0.01f) SteepDance(
                            family, vis.steep,
                            Modifier.fillMaxSize().padding(14.dp).graphicsLayer {
                                val k = 0.55f + 0.45f * zoom
                                scaleX = k; scaleY = k; alpha = zoom
                            }.clip(CircleShape),
                        )
                        val track = c.onDeep.copy(alpha = 0.12f)
                        val bar = alertColor ?: if (current == BrewPhase.FILLING) c.heat else c.accent
                        Canvas(Modifier.fillMaxSize()) {
                            val stroke = 12.dp.toPx()
                            val d = size.minDimension - stroke
                            val tl = Offset((size.width - d) / 2, (size.height - d) / 2)
                            drawArc(track, 0f, 360f, false, tl, Size(d, d), style = Stroke(stroke))
                            drawArc(bar, -90f, 360f * progress, false, tl, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Round))
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                when {
                                    stopped -> stringResource(R.string.overlay_stopped)
                                    waiting -> stringResource(R.string.overlay_waiting)
                                    error == null -> stringResource(current.label)
                                    ready -> stringResource(R.string.overlay_ready_machine, machine.name)
                                    problem == BrewProblem.NOT_READY -> stringResource(R.string.overlay_not_started)
                                    problem == BrewProblem.REFUSED -> stringResource(R.string.overlay_refused_short)
                                    problem == BrewProblem.OFFLINE -> stringResource(R.string.overlay_nothing_sent)
                                    problem == BrewProblem.NO_ANSWER -> stringResource(R.string.overlay_no_answer)
                                    else -> stringResource(R.string.overlay_stopped)
                                },
                                style = MaterialTheme.typography.bodyMedium, color = c.onDeepMuted, textAlign = TextAlign.Center,
                                // L'étape (« Infusion », « Prêt »…) est dite au lecteur d'écran quand elle change ; pas le décompte,
                                // qui parlerait à chaque seconde.
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                            Text(
                                when {
                                    ready -> "✓"
                                    error != null -> "!"
                                    stopped -> "—"
                                    // « Prêt » est déjà écrit au-dessus : pas une seconde fois en grand.
                                    current == BrewPhase.DONE -> "✓"
                                    // La machine attend avant d'infuser : le décompte n'a pas encore de sens.
                                    waiting && vis.stage <= BrewStage.FILL -> stringResource(R.string.overlay_paused)
                                    remaining != null -> MachineLimits.steepLabel(remaining)
                                    else -> "…"
                                },
                                style = MaterialTheme.typography.displayMedium, color = c.onDeep,
                            )
                            val under = when {
                                current == BrewPhase.DONE && error == null && !stopped -> stringResource(R.string.overlay_enjoy)
                                waiting -> stringResource(R.string.overlay_resumes)
                                !session.finished && error == null && vis.readyAt > 0 -> stringResource(R.string.overlay_ready_at, timeFormat.format(Date(vis.readyAt)))
                                else -> null
                            }
                            if (under != null) Text(under, style = MaterialTheme.typography.bodyMedium, color = c.onDeepMuted)
                    }
                    val message = session.message
                    when {
                        // L'icône animée est sous le nom pendant une demande ; une erreur ou la liaison perdue garde la sienne ici.
                        alert != null -> MachineAlertPanel(alert, showIcon = !waiting)
                        ready -> Note(stringResource(R.string.overlay_relaunch_hint))
                        relaunchFailed -> Note(error.asString())
                        message != null -> Note(message.asString())
                        // Pendant l'attente, les lignes de la fiche du thé défilent.
                        tips.isNotEmpty() && !session.finished && (vis.stage == BrewStage.FILL || vis.stage == BrewStage.STEEP) ->
                            Tips(stringResource(R.string.overlay_tips_label, stringResource((tea?.type ?: TeaType.GREEN).label)), tips)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                phases.forEach { p ->
                    val done = p.ordinal < current.ordinal || (current == BrewPhase.DONE && error == null && !stopped)
                    // Arrêtée : plus d'étape en cours.
                    val on = p == current && current != BrewPhase.DONE && !stopped
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val color = when {
                            done -> c.accent
                            on -> alertColor ?: c.heat
                            else -> c.onDeep.copy(alpha = 0.14f)
                        }
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(9.dp)).background(color))
                        // Sans espacement entre les lettres et réduit au besoin : « Remplissage » tient sur sa ligne,
                        // même à 360 dp de large, au lieu d'être coupé en « Remplissa / ge ».
                        Text(
                            stringResource(p.label), color = if (on) c.onDeep else c.onDeepMuted, maxLines = 1,
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp),
                            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.sp, stepSize = 0.5.sp),
                        )
                    }
                }
            }
            val retry: () -> Unit = { scope.launch { retrying = true; try { onRetry() } finally { retrying = false } } }
            val teaId = session.teaId
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val m = Modifier.weight(1f)
                when {
                    // Liaison perdue : « Arrêter » ne pourrait pas partir ; on peut seulement cesser de suivre.
                    !session.finished && session.linkDown -> OverlayButton(stringResource(R.string.action_close), filled = false, modifier = m, onClick = onClose)
                    // « Arrêter » prend la place de « Infuser » : inactif 1 s, contre un double appui qui arrêterait tout.
                    !session.finished -> OverlayButton(
                        stringResource(R.string.action_stop), filled = false, modifier = m, enabled = now - session.createdAt > 1_000,
                    ) { scope.launch { onStop() } }
                    // Arrêtée par l'utilisateur : pas une réussite, « Fermer » n'est pas mis en avant.
                    stopped -> OverlayButton(stringResource(R.string.action_close), filled = false, modifier = m, onClick = onClose)
                    error == null -> OverlayButton(stringResource(R.string.action_close), filled = true, modifier = m, onClick = onClose)
                    problem == BrewProblem.NOT_READY -> {
                        OverlayButton(stringResource(R.string.action_cancel), filled = false, enabled = !retrying, modifier = m, onClick = onClose)
                        // Hors liaison ou après un échec, la relance se reconnecte et relit l'état avant tout renvoi.
                        val canRelaunch = ready || (live == null && (relaunchFailed || !machine.connected))
                        OverlayButton(stringResource(R.string.action_relaunch), filled = true, enabled = canRelaunch && !retrying, modifier = m, onClick = retry)
                    }
                    problem == BrewProblem.REFUSED && teaId != null && onEdit != null -> {
                        OverlayButton(stringResource(R.string.action_close), filled = false, modifier = m, onClick = onClose)
                        OverlayButton(stringResource(R.string.action_edit_tea), filled = true, modifier = m) { onEdit(teaId) }
                    }
                    problem == BrewProblem.OFFLINE || problem == BrewProblem.NO_ANSWER || problem == BrewProblem.MACHINE_ERROR -> {
                        // Pas de fermeture pendant le réessai : la relance partirait sans fenêtre pour la suivre.
                        OverlayButton(stringResource(R.string.action_close), filled = false, enabled = !retrying, modifier = m, onClick = onClose)
                        OverlayButton(stringResource(R.string.action_retry), filled = true, enabled = !retrying, modifier = m, onClick = retry)
                    }
                    else -> OverlayButton(stringResource(R.string.action_close), filled = true, modifier = m, onClick = onClose)
                }
            }
        }
    }
}

/** Lignes de la fiche du thé, une à la fois, qui changent toutes les 6 secondes en fondu. */
@Composable
private fun Tips(label: String, lines: List<String>) {
    val c = Infusion.colors
    var i by remember(lines) { mutableIntStateOf(0) }
    LaunchedEffect(lines) { while (lines.size > 1) { delay(6_000); i = (i + 1) % lines.size } }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.onDeep.copy(alpha = 0.09f)).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = c.onDeepMuted)
        Crossfade(lines[i.coerceIn(0, lines.lastIndex)], animationSpec = tween(450), label = "fiche") { line ->
            Text(line, style = MaterialTheme.typography.bodyLarge, color = c.onDeep)
        }
    }
}

/** Message sous l'anneau (« Arrêt envoyé à la machine. »…), dit au lecteur d'écran quand il paraît ou change. */
@Composable
private fun Note(text: String) {
    val c = Infusion.colors
    Text(
        text, style = MaterialTheme.typography.bodyLarge, color = c.onDeep, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.onDeep.copy(alpha = 0.10f))
            .semantics { liveRegion = LiveRegionMode.Polite }.padding(12.dp),
    )
}

@Composable
private fun OverlayButton(label: String, filled: Boolean, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Infusion.colors
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier.heightIn(min = 56.dp).alpha(if (enabled) 1f else 0.4f).clip(shape)
            .then(if (filled) Modifier.background(c.accent) else Modifier.border(1.5.dp, c.onDeep.copy(alpha = 0.28f), shape))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (filled) c.onAccent else c.onDeep, textAlign = TextAlign.Center)
    }
}
