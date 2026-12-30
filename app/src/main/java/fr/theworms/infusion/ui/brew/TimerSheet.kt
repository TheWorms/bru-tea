package fr.theworms.infusion.ui.brew

import fr.theworms.infusion.ui.components.waterLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.theworms.infusion.R
import fr.theworms.infusion.ble.TimerPlan
import fr.theworms.infusion.domain.MachineLimits
import fr.theworms.infusion.ui.components.specLine
import fr.theworms.infusion.ui.theme.Infusion
import fr.theworms.infusion.ui.uiClock
import fr.theworms.infusion.ui.uiTime
import kotlinx.coroutines.delay

/** « 7:05 » : heure du minuteur (24 h, comme l'écran de la machine). */
fun clockLabel(hour: Int, minute: Int): String = String.format(java.util.Locale.ROOT, "%d:%02d", hour, minute)

/** « 7:05 » pour une heure en millisecondes, sur le fuseau du téléphone. */
fun clockLabel(millis: Long): String {
    val t = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault())
    return clockLabel(t.hour, t.minute)
}

/** « 8 h 12 » ou « 25 min » (temps restant avant le départ). */
@Composable
fun leftLabel(millis: Long): String {
    val min = ((millis + 59_999) / 60_000).coerceAtLeast(0)
    return if (min >= 60) stringResource(R.string.timer_left_hours, (min / 60).toInt(), (min % 60).toInt()) else stringResource(R.string.timer_left_minutes, min.toInt())
}

/**
 * « Programmer l'infusion » : l'heure et la minute de départ (flèches, raccourcis), aujourd'hui ou demain selon l'heure
 * qu'il est, l'heure où le thé sera prêt, et le rappel de ce qu'il faut préparer avant de partir.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimerSheet(
    name: String, temperature: Int, waterMl: Int, steepSeconds: Int,
    /** « 4,5 g de thé » quand la fiche donne la dose. */
    dose: String?,
    onDismiss: () -> Unit, onConfirm: (hour: Int, minute: Int) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Infusion.colors.card) {
        TimerSheetContent(name, temperature, waterMl, steepSeconds, dose, onConfirm)
    }
}

/** Le contenu de la feuille « Programmer l'infusion » (à part : capturé dans les tests d'écrans). */
@Composable
fun TimerSheetContent(
    name: String, temperature: Int, waterMl: Int, steepSeconds: Int, dose: String?,
    onConfirm: (hour: Int, minute: Int) -> Unit,
) {
    val c = Infusion.colors
    var hour by rememberSaveable { mutableIntStateOf(7) }
    var minute by rememberSaveable { mutableIntStateOf(0) }
    var quick by rememberSaveable { mutableStateOf("demain") }
    var now by remember { mutableLongStateOf(uiClock()) }
    LaunchedEffect(Unit) { while (true) { delay(20_000); now = uiClock() } }
    val startAt = TimerPlan.startAt(now, hour, minute)
    val readyAt = startAt + TimerPlan.FILL_SERVE_MS + steepSeconds * 1000L
    val tomorrow = TimerPlan.isTomorrow(now, startAt)
    val at = clockLabel(hour, minute)
    val tooSoon = TimerPlan.tooSoon(now, hour, minute)
    fun set(h: Int, m: Int, q: String = "") { hour = (h + 24) % 24; minute = (m + 60) % 60; quick = q }

    // « Programmer » reste en bas, hors du défilement : sur un petit écran ou en grande police, rien ne disait de descendre.
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 18.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column {
                Text(stringResource(R.string.timer_title), style = MaterialTheme.typography.titleLarge, color = c.ink)
                Text("$name · ${specLine(temperature, waterMl, steepSeconds)}", style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Wheel(String.format(java.util.Locale.ROOT, "%02d", hour), stringResource(R.string.timer_hour_up), stringResource(R.string.timer_hour_down), { set(hour + 1, minute) }, { set(hour - 1, minute) })
                Text(":", fontSize = 48.sp, color = c.muted, modifier = Modifier.padding(horizontal = 10.dp))
                Wheel(String.format(java.util.Locale.ROOT, "%02d", minute), stringResource(R.string.timer_minute_up), stringResource(R.string.timer_minute_down), { TimerPlan.stepMinutes(hour, minute, up = true).let { (h, m) -> set(h, m) } }, { TimerPlan.stepMinutes(hour, minute, up = false).let { (h, m) -> set(h, m) } })
            }
            FlowRow(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                fun inMinutes(d: Int) { val t = uiTime().plusMinutes(d.toLong()); set(t.hour, t.minute, d.toString()) }
                QuickChip(stringResource(R.string.timer_in_30), quick == "30") { inMinutes(30) }
                QuickChip(stringResource(R.string.timer_in_60), quick == "60") { inMinutes(60) }
                // 7:00 encore à venir aujourd'hui : la machine partirait aujourd'hui (elle prend la prochaine 7:00), pas « demain ».
                val sevenTomorrow = TimerPlan.isTomorrow(now, TimerPlan.startAt(now, 7, 0))
                QuickChip(if (sevenTomorrow) stringResource(R.string.timer_tomorrow_7) else clockLabel(7, 0), quick == "demain") { set(7, 0, "demain") }
            }
            // Lu à voix haute quand il change : sinon les flèches ne disent pas l'heure atteinte.
            val box = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (tooSoon) c.heatSoft else c.accentSoft)
                .semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 14.dp, vertical = 12.dp)
            if (tooSoon) Text(stringResource(R.string.timer_too_soon), style = MaterialTheme.typography.bodyMedium, color = c.heatInk, modifier = box)
            else Column(box) {
                Text(stringResource(if (tomorrow) R.string.timer_start_tomorrow else R.string.timer_start_today, at), style = MaterialTheme.typography.titleMedium, color = c.ink)
                Text(stringResource(R.string.timer_ready, clockLabel(readyAt), leftLabel(startAt - now)), style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.timer_before).uppercase(), style = MaterialTheme.typography.labelSmall, color = c.muted)
                CheckLine(R.drawable.ic_leaf, if (dose != null) stringResource(R.string.timer_check_dose, dose) else stringResource(R.string.timer_check_tea))
                CheckLine(R.drawable.ic_drop, stringResource(R.string.timer_check_water, waterLabel(waterMl)))
                CheckLine(R.drawable.ic_cup, stringResource(R.string.timer_check_cup))
            }
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 58.dp).alpha(if (tooSoon) 0.45f else 1f).clip(RoundedCornerShape(20.dp)).background(c.accent)
                .clickable(enabled = !tooSoon, role = Role.Button) { onConfirm(hour, minute) },
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_clock), contentDescription = null, tint = c.onAccent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.timer_confirm, at), style = MaterialTheme.typography.titleMedium, color = c.onAccent)
        }
    }
}

@Composable
private fun Wheel(value: String, up: String, down: String, onUp: () -> Unit, onDown: () -> Unit) {
    val c = Infusion.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Step(up, rotated = true, onClick = onUp)
        Text(value, fontSize = 56.sp, fontWeight = FontWeight.SemiBold, color = c.ink, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 92.dp), style = MaterialTheme.typography.displayMedium.copy(fontSize = 56.sp, lineHeight = 60.sp))
        Step(down, rotated = false, onClick = onDown)
    }
}

@Composable
private fun Step(label: String, rotated: Boolean, onClick: () -> Unit) {
    val c = Infusion.colors
    Box(
        Modifier.size(width = 64.dp, height = 48.dp).clip(RoundedCornerShape(12.dp)).background(c.ink.copy(alpha = 0.08f))
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_chevron_down), contentDescription = label, tint = c.ink, modifier = Modifier.size(22.dp).rotate(if (rotated) 180f else 0f))
    }
}

@Composable
private fun QuickChip(label: String, on: Boolean, onClick: () -> Unit) {
    val c = Infusion.colors
    val shape = RoundedCornerShape(99.dp)
    Text(
        label, style = MaterialTheme.typography.labelMedium, color = if (on) c.accentInk else c.ink,
        modifier = Modifier.heightIn(min = 48.dp).clip(shape)
            .then(if (on) Modifier.background(c.accentSoft) else Modifier)
            .border(1.dp, if (on) c.accent else c.line, shape)
            .selectable(selected = on, role = Role.RadioButton, onClick = onClick).padding(horizontal = 12.dp, vertical = 14.dp),
    )
}

@Composable
private fun CheckLine(icon: Int, text: String) {
    val c = Infusion.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).background(c.heatSoft), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, tint = c.heatInk, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.ink)
    }
}
