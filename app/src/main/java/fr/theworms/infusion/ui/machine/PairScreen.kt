package fr.theworms.infusion.ui.machine

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.material3.minimumInteractiveComponentSize
import kotlinx.coroutines.async
import fr.theworms.infusion.text.asString
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import fr.theworms.infusion.AppContainer
import fr.theworms.infusion.R
import fr.theworms.infusion.ble.FoundMachine
import fr.theworms.infusion.ble.MachineState
import fr.theworms.infusion.ui.components.infusionCard
import fr.theworms.infusion.ui.theme.Infusion
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Recherche et association de la machine. La première fois, Android demande de confirmer l'appairage. */
@Composable
fun PairScreen(container: AppContainer, permissionTick: Int, onRequestPermissions: () -> Unit, onDone: () -> Unit) {
    val c = Infusion.colors
    val machine = container.machine
    val state by machine.state.collectAsStateWithLifecycle()
    val found = remember { mutableStateListOf<FoundMachine>() }
    var scanning by remember { mutableStateOf(false) }
    var round by remember { mutableIntStateOf(0) }
    val pairing by machine.pairingWith.collectAsStateWithLifecycle()
    // Association demandée ici : à sa fin, l'écran se ferme si elle a réussi (même recréé entre-temps par une rotation).
    var asked by rememberSaveable { mutableStateOf(false) }
    // Association demandée ici et ratée : sa raison reste affichée pendant que l'ancienne machine est rejointe.
    var failed by rememberSaveable { mutableStateOf(false) }
    val failure by machine.pairingFailure.collectAsStateWithLifecycle()
    var leaving by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(asked, pairing) {
        if (asked && pairing == null) {
            failed = machine.pairingFailure.value != null
            if (!failed && machine.state.value.connected) {
                // App en arrière-plan à ce moment (applis récentes) : fermer l'écran n'aurait pas d'effet, il attend d'être vu.
                leaving = true
                lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
                onDone()
            }
            asked = false
        }
    }
    // Relue au retour dans l'app (autorisation donnée dans les réglages d'Android) et après chaque demande.
    var allowed by remember { mutableStateOf(machine.hasPermissions()) }
    LifecycleResumeEffect(permissionTick) {
        allowed = machine.hasPermissions()
        onPauseOrDispose { }
    }
    // Bluetooth suivi en direct : allumé depuis les réglages rapides, la recherche démarre aussitôt.
    val bluetoothOn by machine.bluetoothOn.collectAsStateWithLifecycle()

    // Recherche en cours, arrêtée au toucher d'une machine : comme l'app d'origine, on ne se connecte pas pendant
    // un balayage intensif (connexion, MTU et appairage s'y font mal sur certaines puces).
    var scanJob by remember { mutableStateOf<Job?>(null) }
    // Relancée après une association ratée ; l'écran recréé pendant une association attend sa fin.
    LaunchedEffect(round, allowed, bluetoothOn, pairing == null) {
        if (!allowed || !bluetoothOn || leaving || machine.pairingWith.value != null) return@LaunchedEffect
        scanJob = coroutineContext[Job]
        scanning = true
        try {
            withTimeoutOrNull(12_000) {
                machine.scan().collect { m -> if (found.none { it.address == m.address }) found += m }
            }
        } finally {
            scanning = false
        }
    }

    Column(Modifier.fillMaxSize().background(c.background)) {
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = stringResource(R.string.action_back), onClick = onDone), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.action_back), tint = c.ink)
            }
            Text(stringResource(R.string.pair_title), style = MaterialTheme.typography.titleLarge, color = c.ink)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.accentSoft).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.pair_step), style = MaterialTheme.typography.titleMedium, color = c.ink)
                Text(stringResource(R.string.pair_detail), style = MaterialTheme.typography.bodyMedium, color = c.muted)
            }
            when {
                !allowed -> Action(stringResource(R.string.pair_allow), onRequestPermissions)
                !bluetoothOn -> Text(stringResource(R.string.pair_bluetooth_off), color = c.heatInk, style = MaterialTheme.typography.bodyMedium)
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (scanning) stringResource(R.string.pair_searching) else if (pairing != null && found.isEmpty()) stringResource(R.string.pair_in_progress) else pluralStringResource(R.plurals.pair_found, found.size, found.size), style = MaterialTheme.typography.titleMedium, color = c.ink, modifier = Modifier.weight(1f))
                        if (scanning || (pairing != null && found.isEmpty())) CircularProgressIndicator(Modifier.size(20.dp), color = c.accent, strokeWidth = 2.dp)
                        else Text(
                            stringResource(R.string.pair_search_again), style = MaterialTheme.typography.labelLarge, color = c.accentInk,
                            // 48 dp de haut réservés au doigt, le texte reste à sa taille.
                            modifier = Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(8.dp)).clickable(enabled = pairing == null) { found.clear(); round++ }.padding(6.dp),
                        )
                    }
                    found.sortedByDescending { it.rssi }.forEach { m ->
                        Row(
                            Modifier.fillMaxWidth().infusionCard(RoundedCornerShape(16.dp)).background(c.card)
                                .clickable(enabled = pairing == null) {
                                    val scan = scanJob
                                    failed = false
                                    machine.startPairing(m) { scan?.cancelAndJoin() }
                                    asked = true
                                }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(c.accentSoft), contentAlignment = Alignment.Center) {
                                Icon(painterResource(R.drawable.ic_bluetooth), contentDescription = null, tint = c.accentInk, modifier = Modifier.size(20.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(m.name, style = MaterialTheme.typography.titleMedium, color = c.ink)
                                Text(stringResource(if (m.bonded) R.string.pair_bonded else R.string.pair_new, stringResource(signal(m.rssi))), style = MaterialTheme.typography.bodySmall, color = c.muted)
                            }
                            if (pairing == m.address) CircularProgressIndicator(Modifier.size(20.dp), color = c.accent, strokeWidth = 2.dp)
                            else Text(stringResource(R.string.pair_action), style = MaterialTheme.typography.labelLarge, color = c.accentInk)
                        }
                    }
                    if (!scanning && pairing == null && found.isEmpty()) {
                        Text(stringResource(R.string.pair_none), style = MaterialTheme.typography.bodyMedium, color = c.muted)
                    }
                }
            }
            (if (failed) failure else state.problem)?.let { Text(it.asString(), style = MaterialTheme.typography.bodyMedium, color = c.heatInk) }
            // Aucune machine associée : l'app se découvre aussi avec une machine simulée.
            if (state.connection == MachineState.Connection.NONE && pairing == null) {
                Column(Modifier.fillMaxWidth().infusionCard(RoundedCornerShape(16.dp)).background(c.card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.demo_try_detail), style = MaterialTheme.typography.bodyMedium, color = c.muted)
                    Action(stringResource(R.string.demo_try)) {
                        val scan = scanJob
                        failed = false
                        machine.startDemo { scan?.cancelAndJoin() }
                        asked = true
                    }
                }
            }
        }
    }
}

private fun signal(rssi: Int) = when { rssi > -60 -> R.string.signal_strong; rssi > -75 -> R.string.signal_medium; else -> R.string.signal_weak }

@Composable
private fun Action(label: String, onClick: () -> Unit) {
    val c = Infusion.colors
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.deep).clickable(onClick = onClick).padding(16.dp), contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = c.onDeep)
    }
}
