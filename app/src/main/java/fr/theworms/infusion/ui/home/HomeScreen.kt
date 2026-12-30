package fr.theworms.infusion.ui.home

import fr.theworms.infusion.ui.brew.rememberBrewVisual
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import fr.theworms.infusion.text.UiText
import fr.theworms.infusion.ui.brew.leftLabel
import fr.theworms.infusion.ui.brew.clockLabel
import fr.theworms.infusion.ble.TimerPlan
import fr.theworms.infusion.ble.ScheduledBrew
import android.text.format.DateFormat
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import fr.theworms.infusion.ble.BrewSession
import fr.theworms.infusion.domain.MachineLimits
import fr.theworms.infusion.ui.anim.AnimatedMachine
import fr.theworms.infusion.ui.anim.Display
import fr.theworms.infusion.ui.anim.MachineLook
import fr.theworms.infusion.ui.anim.MachinePart
import fr.theworms.infusion.ui.anim.SteepDance
import fr.theworms.infusion.ui.brew.BrewStage
import fr.theworms.infusion.ui.brew.BrewTimeline
import fr.theworms.infusion.ui.brew.BrewVisual
import fr.theworms.infusion.ui.brew.SteepFamily
import fr.theworms.infusion.ui.brew.machineLook
import fr.theworms.infusion.ui.components.AlertUnderName
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import java.util.Date
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import fr.theworms.infusion.ui.ConnectionTexts
import androidx.compose.foundation.lazy.LazyRow
import fr.theworms.infusion.ui.components.specLine
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import fr.theworms.infusion.text.asString
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxHeight
import fr.theworms.infusion.ble.MachineAlert
import fr.theworms.infusion.ui.theme.AlertError
import fr.theworms.infusion.ui.theme.AlertWarn
import fr.theworms.infusion.ui.components.MachineAlertPanel
import fr.theworms.infusion.ui.update.rememberUpdateInstaller
import fr.theworms.infusion.update.UpdateStatus
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.theworms.infusion.AppContainer
import fr.theworms.infusion.R
import fr.theworms.infusion.ble.MachineState
import fr.theworms.infusion.ble.demo
import fr.theworms.infusion.ble.MachineTexts
import fr.theworms.infusion.data.Tea
import fr.theworms.infusion.ui.components.SectionTitle
import fr.theworms.infusion.ui.components.TeaCard
import fr.theworms.infusion.ui.theme.Infusion
import fr.theworms.infusion.ui.theme.NavDisplay

@Composable
fun HomeScreen(
    container: AppContainer, lastTeaId: Long, bluetoothOn: Boolean = true,
    onManual: () -> Unit, onManageFavorites: () -> Unit, onOpenTea: (Long) -> Unit, onRepeat: (Tea) -> Unit,
    /** Infusion en cours dont la fenêtre est réduite : le bloc de la machine la montre, un appui la rouvre. */
    brew: BrewSession? = null, onOpenBrew: () -> Unit = {},
    /** Une infusion de l'app existe, même affichée en grand (alors `brew` est null) : ce n'est pas une infusion de la machine. */
    appBrew: Boolean = brew != null,
) {
    // Paquet Google Play : pas de mise à jour par l'app, donc jamais de bouton.
    val updater = container.updater
    val update = updater?.status?.collectAsStateWithLifecycle()?.value ?: UpdateStatus()
    val install = updater?.let { rememberUpdateInstaller(it, container.appScope) } ?: {}
    val favorites by remember { container.database.teas().observeFavorites() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val machine by container.machine.state.collectAsStateWithLifecycle()
    val lastTea by remember(lastTeaId) { container.database.teas().observe(lastTeaId) }.collectAsStateWithLifecycle(initialValue = null)
    val alert = if (machine.connected) MachineTexts.alert(machine.status, machine.subStatus) else null
    var confirmRepeat by remember { mutableStateOf(false) }
    // Infusion en cours : son thé (famille pour le dessin), l'heure, et ce que montre la machine.
    val brewTea by remember(brew?.teaId) { brew?.teaId?.let { container.database.teas().observe(it) } ?: flowOf(null) }.collectAsStateWithLifecycle(initialValue = null)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(brew?.id, brew?.finished) { while (brew != null && !brew.finished) { now = System.currentTimeMillis(); delay(500) } }
    val vis = brew?.let { rememberBrewVisual(it, now) }
    // Thé prêt, fenêtre réduite : la vapeur monte une minute, puis l'accueil ne s'anime plus pour lui.
    var steamOver by remember(brew?.id) { mutableStateOf(false) }
    LaunchedEffect(brew?.id, brew?.finished) { if (brew?.finished == true) { delay(60_000); steamOver = true } }
    val family = brew?.let { SteepFamily.of(brewTea?.type, it.name, brewTea?.catalogId) } ?: SteepFamily.AUTRES
    // Lancée sur la machine (pas depuis l'app) : on la montre, sans décompte (l'app n'en connaît pas la durée).
    // Infusion lancée depuis la machine. L'écran « bonne dégustation » (5/30) n'en est pas une : c'est la fin d'une infusion.
    val onMachine = !appBrew && machine.connected &&
        ((machine.status == MachineTexts.BREWING && machine.subStatus != MachineTexts.SUB_ENJOY) || machine.status == MachineTexts.DISPENSING)
    val offline = machine.connection == MachineState.Connection.OFFLINE
    // Minuteur réglé : retenu par l'app (thé, heure), ou seulement vu sur la machine (état 7, réglé ailleurs).
    val scheduled by container.machine.scheduled.collectAsStateWithLifecycle()
    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(scheduled) { while (scheduled != null) { clock = System.currentTimeMillis(); delay(30_000) } }
    val timer = scheduled?.takeIf { brew == null && !onMachine && clock < it.startAt }
    // Machine connectée mais en veille : elle n'affiche plus ce minuteur (annulé sur elle ?). On le dit, et les boutons reviennent.
    val timerGone by container.machine.timerGone.collectAsStateWithLifecycle()
    val machineTimer = brew == null && timer == null && machine.connected && machine.status == MachineTexts.ALARM_TIMER
    // Résultat d'une annulation : une minute, puis il s'efface.
    val timerMessage by container.machine.timerMessage.collectAsStateWithLifecycle()
    LaunchedEffect(timerMessage) { if (timerMessage != null) { delay(60_000); container.machine.clearTimerMessage() } }
    var confirmCancel by remember { mutableStateOf(false) }
    val look = when {
        brew != null && vis != null -> machineLook(vis, brew.waterMl, alert, live = !brew.finished, offline = offline).let { if (steamOver) it.copy(steam = false) else it }
        onMachine -> MachineLook(display = Display.ON, part = alert?.let { MachinePart.of(it.motion) })
        else -> MachineLook(part = alert?.let { MachinePart.of(it.motion) }, offline = offline)
    }
    // Le bloc machine et le titre à leur hauteur, les favoris dans ce qui reste (deux rangées d'au moins 150 dp). Si
    // l'écran est trop bas (paysage, grande police), toute la page défile au lieu d'écraser « Refaire » et les favoris.
    // Grande police : le texte des favoris prend plus de place, la vignette garde la sienne et l'accueil défile.
    val minRow = MIN_ROW * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        TopThenRest(
            viewport = maxHeight - 18.dp, gap = 16.dp, minRest = minRow * 2 + 12.dp, stretch = favorites.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                MachineBlock(
                    machineName = machine.name,
                    stateLine = when (machine.connection) {
                        MachineState.Connection.NONE -> stringResource(R.string.home_no_machine)
                        // La cause quand elle est connue (Bluetooth coupé, appairage perdu), sinon « Hors de portée ».
                        MachineState.Connection.CONNECTING, MachineState.Connection.OFFLINE ->
                            stringResource(ConnectionTexts.pillLabel(machine.connection, bluetoothOn, machine.problem) ?: R.string.pill_offline)
                        MachineState.Connection.CONNECTED -> stringResource(
                            R.string.home_connected,
                            when {
                                alert?.error == true -> stringResource(R.string.home_state_error)
                                alert != null -> stringResource(R.string.home_state_waiting)
                                vis?.stage == BrewStage.DONE -> stringResource(R.string.home_state_ready)
                                else -> MachineTexts.status(machine.status).asString()
                            },
                        )
                    },
                    hint = if (machine.demo) stringResource(R.string.demo_note) else ConnectionTexts.homeHint(machine.connection, bluetoothOn, machine.problem)?.asString(),
                    connected = machine.connected, alert = alert, update = update, onUpdate = install,
                    lastTea = lastTea, onRepeat = { if (lastTea != null) confirmRepeat = true }, onManual = onManual,
                    look = look, family = family, brewing = brew != null || onMachine,
                    brew = brew, vis = vis, now = now, onOpenBrew = onOpenBrew, onMachine = onMachine,
                    timer = timer, timerGone = timerGone, machineTimer = machineTimer, clock = clock, timerMessage = timerMessage?.asString(),
                    onCancelTimer = { confirmCancel = true },
                    onDemo = if (machine.connection == MachineState.Connection.NONE) ({ container.machine.startDemo() }) else null,
                )
                SectionTitle(stringResource(R.string.home_favorites, favorites.size))
            }
            if (favorites.isEmpty()) {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Infusion.colors.card).clickable(onClick = onManageFavorites).padding(22.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(R.string.home_no_favorites), color = Infusion.colors.muted, style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                // Les deux rangées se partagent la hauteur donnée (jamais moins de 150 dp chacune, plus en grande police).
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val rowHeight = ((maxHeight - 12.dp) / 2).coerceAtLeast(minRow)
                    FavoritesTwoRows(favorites, rowHeight, onOpen = { onOpenTea(it.id) })
                }
            }
        }
    }
    // Annuler le minuteur : confirmé, puis la machine est jointe (bouton droit) ; le résultat reste affiché dans le bloc.
    if (confirmCancel) {
        val c = Infusion.colors
        val t = timer
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            title = { Text(stringResource(R.string.timer_cancel_title)) },
            text = {
                if (t != null) Text(stringResource(R.string.timer_cancel_body, t.name, stringResource(if (TimerPlan.isTomorrow(clock, t.startAt)) R.string.timer_day_tomorrow else R.string.timer_day_today), clockLabel(t.hour, t.minute)))
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmCancel = false
                    container.appScope.launch { container.machine.cancelSchedule() }
                }) { Text(stringResource(R.string.timer_cancel_button), color = Infusion.colors.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text(stringResource(R.string.action_keep), color = c.ink) } },
            containerColor = c.card, titleContentColor = c.ink, textContentColor = c.muted,
        )
    }
    val repeatTea = lastTea
    if (confirmRepeat && repeatTea != null) RepeatDialog(repeatTea, onConfirm = { confirmRepeat = false; onRepeat(repeatTea) }, onDismiss = { confirmRepeat = false })
}

/** « Refaire » demande confirmation, avec le nom du thé et ses réglages (accueil, raccourci de l'icône, widget). */
@Composable
internal fun RepeatDialog(tea: Tea, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val c = Infusion.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_repeat_confirm, tea.name)) },
        text = { Text(specLine(tea.temperature, tea.waterMl, tea.steepSeconds)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.action_validate), color = c.accentInk) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = c.ink) } },
        containerColor = c.card, titleContentColor = c.ink, textContentColor = c.muted,
    )
}

private val MIN_ROW = 150.dp

/**
 * Deux enfants l'un sous l'autre : le premier à sa hauteur, le second dans ce qui reste de `viewport`, sans descendre
 * sous `minRest` (la page, défilante, s'allonge alors) ; à sa propre hauteur si `stretch` est faux.
 */
@Composable
private fun TopThenRest(viewport: Dp, gap: Dp, minRest: Dp, stretch: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val width = constraints.maxWidth
        val free = Constraints(minWidth = width, maxWidth = width)
        val top = measurables[0].measure(free)
        val gapPx = gap.roundToPx()
        val rest = measurables[1].measure(
            if (stretch) Constraints.fixed(width, maxOf(viewport.roundToPx() - top.height - gapPx, minRest.roundToPx())) else free,
        )
        layout(width, top.height + gapPx + rest.height) {
            top.placeRelative(0, 0)
            rest.placeRelative(0, top.height + gapPx)
        }
    }
}

/**
 * Bloc 1 : la machine, le bouton de mise à jour sous son nom, puis « Refaire » et « À la main » — ou, à
 * leur place, ce que la machine demande (eau, couvercle…), qui clignote jusqu'à ce que ce soit réglé.
 */
@Composable
internal fun MachineBlock(
    machineName: String, stateLine: String,
    /** Ce qu'il faut faire quand la cause d'une absence de liaison est connue (« Active le Bluetooth du téléphone. »). */
    hint: String?,
    connected: Boolean, alert: MachineAlert?, update: UpdateStatus, onUpdate: () -> Unit,
    lastTea: Tea?, onRepeat: () -> Unit, onManual: () -> Unit,
    look: MachineLook = MachineLook(), family: SteepFamily = SteepFamily.AUTRES, brewing: Boolean = false,
    /** Pendant une infusion, à la place de « Refaire » et « À la main » : son bandeau (ou celui d'une infusion lancée sur la machine). */
    brew: BrewSession? = null, vis: BrewVisual? = null, now: Long = 0L, onOpenBrew: () -> Unit = {}, onMachine: Boolean = false,
    /** Minuteur réglé (retenu par l'app), ou seulement vu sur la machine ; message d'une annulation. */
    timer: ScheduledBrew? = null, timerGone: Boolean = false, machineTimer: Boolean = false, clock: Long = 0L, timerMessage: String? = null, onCancelTimer: () -> Unit = {},
    /** Aucune machine associée : « Essayer sans machine ». */
    onDemo: (() -> Unit)? = null,
) {
    val c = Infusion.colors
    val alertColor = if (alert?.error == true) AlertError else AlertWarn
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
            .background(c.deep)
            .background(Brush.radialGradient(listOf(c.accent.copy(alpha = 0.30f), Color.Transparent), radius = 520f, center = androidx.compose.ui.geometry.Offset(900f, 0f)))
            .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.home_my_machine), style = MaterialTheme.typography.labelSmall, color = c.onDeepMuted)
                Spacer(Modifier.height(4.dp))
                Text(machineName, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 30.sp, lineHeight = 32.sp), color = c.onDeep, maxLines = 2)
                Spacer(Modifier.height(8.dp))
                // Une demande : son icône animée sous le nom, avec l'état ; sinon le point d'état.
                if (alert != null) AlertUnderName(alert, stateLine, Modifier.padding(top = 2.dp))
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(if (connected) c.accent else c.heat))
                    Spacer(Modifier.width(8.dp))
                    Text(stateLine, style = MaterialTheme.typography.bodySmall, color = c.onDeepMuted)
                }
                if (hint != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(hint, style = MaterialTheme.typography.bodySmall, color = c.onDeep)
                }
                UpdatePill(update, onUpdate)
            }
            Box(Modifier.size(width = 104.dp, height = 124.dp), contentAlignment = Alignment.Center) {
                // Le halo derrière la machine disparaît pendant une infusion (demande de Thib, 28/11).
                if (!brewing) Box(Modifier.size(104.dp).clip(CircleShape).background(Brush.radialGradient(listOf(Color(0x57F3F6F1), Color(0x298CA674), Color.Transparent))))
                AnimatedMachine(
                    look, family, accent = c.accent, alertColor = alertColor, contentDescription = stringResource(R.string.machine_image),
                    modifier = Modifier.fillMaxSize(), steamBlur = 1.dp,
                )
                // Minuteur réglé : un petit réveil sur l'image de la machine.
                if (timer != null || machineTimer) Box(
                    Modifier.align(Alignment.BottomEnd).padding(bottom = 6.dp).size(30.dp).clip(CircleShape).background(c.deep).padding(3.dp).clip(CircleShape).background(c.accent),
                    contentAlignment = Alignment.Center,
                ) { Icon(painterResource(R.drawable.ic_clock), contentDescription = null, tint = c.onAccent, modifier = Modifier.size(16.dp)) }
            }
        }
        if (alert != null) MachineAlertPanel(alert, showIcon = false)
        // Infusion réduite : son bandeau reste, même sous une demande de la machine (c'est lui qui rouvre la fenêtre).
        if (brew != null && vis != null) {
            BrewStrip(brew, vis, family, now, onOpenBrew)
            // Thé prêt : « Refaire » et « À la main » reviennent sous le bandeau (la session se ferme au lancement suivant).
            if (brew.finished && alert == null) HomeButtons(connected, lastTea, onRepeat, onManual)
        } else if (alert == null) {
            when {
                onMachine -> MachineBrewStrip(machineName)
                timer != null || machineTimer -> {
                    TimerStrip(timer, clock, timerMessage ?: if (timer != null && timerGone) stringResource(R.string.home_timer_gone, machineName) else null, onCancelTimer)
                    if (timer != null && timerGone) HomeButtons(connected, lastTea, onRepeat, onManual)
                }
                else -> {
                    HomeButtons(connected, lastTea, onRepeat, onManual)
                    if (onDemo != null) DemoButton(onDemo)
                    // Minuteur annulé : le résultat reste un moment sous les boutons.
                    if (timerMessage != null) TimerNote(timerMessage, warn = false)
                }
            }
        }
    }
}

@Composable
private fun DemoButton(onClick: () -> Unit) {
    val c = Infusion.colors
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.demo_try), style = MaterialTheme.typography.titleMedium, color = c.onDeep)
    }
}

@Composable
private fun HomeButtons(connected: Boolean, lastTea: Tea?, onRepeat: () -> Unit, onManual: () -> Unit) {
    val display = Infusion.navDisplay
    // Même hauteur pour les deux, que leur texte tienne sur une ou deux lignes.
    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // Le nom du thé n'est plus sous la flèche : il est dans la confirmation (« Refaire « Sencha » ? »).
        BigButton(
            icon = R.drawable.ic_play, label = stringResource(R.string.home_repeat), sub = null,
            filled = true, enabled = connected && lastTea != null, onClick = onRepeat, display = display, modifier = Modifier.weight(1f).fillMaxHeight(),
        )
        BigButton(
            icon = R.drawable.ic_sliders, label = stringResource(R.string.home_manual), sub = stringResource(R.string.home_manual_sub),
            filled = false, enabled = true, onClick = onManual, display = display, modifier = Modifier.weight(1f).fillMaxHeight(),
        )
    }
}

/** Bouton « Mise à jour 0.1.7 » sous le nom de la machine : téléchargement, vérification, puis Android installe. */
@Composable
private fun UpdatePill(u: UpdateStatus, onClick: () -> Unit) {
    val v = u.available ?: return
    val c = Infusion.colors
    val busy = u.busy
    val failed = u.failure != null && !busy
    val shape = RoundedCornerShape(99.dp)
    // 48 dp de haut réservés au doigt (la pastille en fait 28, centrée : 10 dp au-dessus, comme l'ancien espace).
    Box(
        Modifier.minimumInteractiveComponentSize().clip(shape)
            .then(if (failed) Modifier.border(1.5.dp, c.onDeep.copy(alpha = 0.4f), shape) else Modifier.background(c.accent))
            .clickable(enabled = !busy, onClickLabel = stringResource(R.string.update_install_label, v), onClick = onClick),
    ) {
        if (busy) {
            val done = if (u.verifying || u.waitingBrew || u.installing) 1f else (u.progress ?: 0) / 100f
            Box(Modifier.matchParentSize()) { Box(Modifier.fillMaxHeight().fillMaxWidth(done).background(c.onAccent.copy(alpha = 0.24f))) }
        }
        Row(Modifier.padding(start = 9.dp, end = 13.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(if (failed) R.drawable.ic_warn else R.drawable.ic_download), contentDescription = null,
                tint = if (failed) AlertWarn else c.onAccent, modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                when {
                    u.progress != null -> stringResource(R.string.update_downloading, u.progress)
                    u.verifying -> stringResource(R.string.update_verifying)
                    u.waitingBrew -> stringResource(R.string.update_after_brew)
                    u.installing -> stringResource(R.string.update_installing)
                    failed -> stringResource(R.string.update_retry, u.failure?.asString().orEmpty())
                    else -> stringResource(R.string.update_pill, v)
                },
                style = MaterialTheme.typography.labelMedium, color = if (failed) c.onDeep else c.onAccent,
            )
        }
    }
}

@Composable
private fun BigButton(
    /** `sub` : petite ligne sous le libellé (affichages avec texte) ; null : pas de ligne. */
    icon: Int, label: String, sub: String?, filled: Boolean, enabled: Boolean, onClick: () -> Unit, display: NavDisplay, modifier: Modifier,
) {
    val c = Infusion.colors
    val shape = RoundedCornerShape(20.dp)
    val fg = if (filled) c.onAccent else c.onDeep
    Column(
        modifier.heightIn(min = 60.dp).clip(shape)
            .then(if (filled) Modifier.background(if (enabled) c.accent else c.accent.copy(alpha = 0.45f)) else Modifier.border(1.5.dp, c.onDeep.copy(alpha = 0.28f), shape))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (display != NavDisplay.TEXT) {
            Icon(painterResource(icon), contentDescription = label, tint = fg, modifier = Modifier.size(if (display == NavDisplay.ICONS) 26.dp else 20.dp))
        }
        if (display != NavDisplay.ICONS) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = fg)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Bloc 2 : les favoris sur deux lignes, qui défilent de gauche à droite (on voit le bord de la colonne suivante). */
@Composable
private fun FavoritesTwoRows(favorites: List<Tea>, rowHeight: Dp, onOpen: (Tea) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cardWidth: Dp = (maxWidth - 12.dp) / 2.2f
        // Colonnes composées à la demande : seules les photos visibles (et voisines) sont décodées.
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(favorites.chunked(2), key = { pair -> pair.first().id }) { pair ->
                Column(Modifier.width(cardWidth), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { tea -> TeaCard(tea, onClick = { onOpen(tea) }, modifier = Modifier.height(rowHeight), fillHeight = true) }
                }
            }
        }
    }
}

/**
 * Infusion en cours, fenêtre réduite : la petite infusion (feuilles qui dansent), le thé, l'étape et l'heure de fin, le
 * décompte ; dessous, les cinq étapes. Un appui rouvre la fenêtre d'infusion.
 */
@Composable
private fun BrewStrip(session: BrewSession, vis: BrewVisual, family: SteepFamily, now: Long, onOpen: () -> Unit) {
    val c = Infusion.colors
    val label = stringResource(R.string.home_brew_open)
    val timeFormat = DateFormat.getTimeFormat(LocalContext.current)
    val remaining = BrewTimeline.remaining(session, now)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClickLabel = label, role = Role.Button, onClick = onOpen),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(18.dp)).background(c.onDeep.copy(alpha = 0.09f))
                .padding(start = 10.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Les feuilles dansent pendant le remplissage et l'infusion ; ensuite (ou arrêtée), une tasse immobile.
            if (!session.finished && (vis.stage == BrewStage.FILL || vis.stage == BrewStage.STEEP)) {
                SteepDance(family, vis.steep, Modifier.size(46.dp).clip(CircleShape))
            } else {
                Box(Modifier.size(46.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_cup), contentDescription = null, tint = c.accent, modifier = Modifier.size(24.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(session.name, style = MaterialTheme.typography.titleMedium, color = c.onDeep, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        vis.stage == BrewStage.DONE -> stringResource(R.string.home_brew_done)
                        session.finished || vis.readyAt == 0L -> stringResource(vis.stage.phase.label)
                        else -> stringResource(R.string.home_brew_sub, stringResource(vis.stage.phase.label), timeFormat.format(Date(vis.readyAt)))
                    },
                    style = MaterialTheme.typography.bodySmall, color = c.onDeepMuted,
                )
            }
            Text(
                when {
                    vis.stage == BrewStage.DONE -> "✓"
                    remaining != null -> MachineLimits.steepLabel(remaining)
                    else -> "…"
                },
                style = MaterialTheme.typography.headlineMedium, color = c.onDeep,
            )
            Icon(painterResource(R.drawable.ic_chevron_down), contentDescription = null, tint = c.onDeepMuted, modifier = Modifier.padding(start = 4.dp).size(18.dp).rotate(-90f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            BrewStage.entries.forEach { st ->
                val fill = when {
                    vis.stage == BrewStage.DONE || st < vis.stage -> 1f
                    st == vis.stage -> when (st) { BrewStage.FILL -> vis.fill; BrewStage.STEEP -> vis.steep; BrewStage.SERVE -> vis.serve; else -> 0.5f }
                    else -> 0f
                }
                Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(9.dp)).background(c.onDeep.copy(alpha = 0.14f))) {
                    Box(Modifier.fillMaxWidth(fill).fillMaxHeight().background(if (st == vis.stage && vis.stage != BrewStage.DONE) c.heat else c.accent))
                }
            }
        }
    }
}

/** Infusion lancée depuis la machine : l'app la montre sans décompte, elle n'en connaît pas la durée. */
@Composable
private fun MachineBrewStrip(machineName: String) {
    val c = Infusion.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(18.dp)).background(c.onDeep.copy(alpha = 0.09f)).padding(horizontal = 14.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(stringResource(R.string.home_brew_machine_title), style = MaterialTheme.typography.titleMedium, color = c.onDeep)
            Text(stringResource(R.string.home_brew_machine_sub, machineName), style = MaterialTheme.typography.bodySmall, color = c.onDeepMuted)
        }
        LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(9.dp)), color = c.accent, trackColor = c.onDeep.copy(alpha = 0.14f))
    }
}

/**
 * Minuteur réglé : le thé, l'heure de départ (aujourd'hui ou demain) et celle où il sera prêt, le temps restant ;
 * dessous, « Annuler le minuteur ». Réglé ailleurs (seulement vu sur la machine) : sans détails.
 */
@Composable
private fun TimerStrip(t: ScheduledBrew?, now: Long, message: String?, onCancel: () -> Unit) {
    val c = Infusion.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(18.dp)).background(c.onDeep.copy(alpha = 0.09f))
                .padding(start = 10.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(46.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_clock), contentDescription = null, tint = c.accent, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t?.name ?: stringResource(R.string.home_timer_machine), style = MaterialTheme.typography.titleMedium, color = c.onDeep, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (t != null) Text(
                    stringResource(
                        R.string.home_timer_sub, stringResource(if (TimerPlan.isTomorrow(now, t.startAt)) R.string.timer_day_tomorrow else R.string.timer_day_today),
                        clockLabel(t.hour, t.minute), clockLabel(t.readyAt),
                    ),
                    style = MaterialTheme.typography.bodySmall, color = c.onDeepMuted,
                )
            }
            if (t != null) Column(horizontalAlignment = Alignment.End) {
                Text(leftLabel(t.startAt - now), style = MaterialTheme.typography.titleMedium, color = c.onDeep)
                Text(stringResource(R.string.timer_left_label), style = MaterialTheme.typography.bodySmall, color = c.onDeepMuted)
            }
        }
        if (message != null) TimerNote(message, warn = true)
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp)).border(1.5.dp, c.onDeep.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                .clickable(role = Role.Button, onClick = onCancel),
            contentAlignment = Alignment.Center,
        ) { Text(stringResource(R.string.timer_cancel_button), style = MaterialTheme.typography.labelLarge, color = c.onDeep) }
    }
}

/** Résultat d'une annulation de minuteur, sous le bandeau (orange s'il reste réglé, sinon discret). */
@Composable
private fun TimerNote(text: String, warn: Boolean) {
    val c = Infusion.colors
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = if (warn) c.heatInk else c.onDeep,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (warn) c.heatSoft else c.onDeep.copy(alpha = 0.09f))
            .semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 14.dp, vertical = 10.dp),
    )
}
