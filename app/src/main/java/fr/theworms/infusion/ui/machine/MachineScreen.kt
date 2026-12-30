package fr.theworms.infusion.ui.machine

import fr.theworms.infusion.text.displayedLanguage
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import fr.theworms.infusion.ble.MachineOp
import fr.theworms.infusion.text.text
import fr.theworms.infusion.text.asString
import fr.theworms.infusion.text.UiText
import fr.theworms.infusion.text.AppLanguage
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextButton
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.theworms.infusion.BuildConfig
import fr.theworms.infusion.ble.MachineLanguage
import androidx.compose.ui.text.style.TextAlign
import fr.theworms.infusion.ble.MachineState.Connection
import fr.theworms.infusion.ble.MachineTexts
import fr.theworms.infusion.ble.demo
import fr.theworms.infusion.data.Backup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import fr.theworms.infusion.AppContainer
import fr.theworms.infusion.R
import fr.theworms.infusion.data.AppSettings
import fr.theworms.infusion.data.Tea
import fr.theworms.infusion.domain.MachineLimits
import fr.theworms.infusion.ui.components.SectionTitle
import fr.theworms.infusion.ui.components.Segmented
import fr.theworms.infusion.ui.components.SyncBadge
import fr.theworms.infusion.ui.components.TeaPhoto
import fr.theworms.infusion.ui.components.infusionCard
import fr.theworms.infusion.ui.components.specLine
import fr.theworms.infusion.ui.update.rememberUpdateInstaller
import fr.theworms.infusion.update.Updater
import fr.theworms.infusion.ui.theme.Accent
import fr.theworms.infusion.ui.theme.Infusion
import fr.theworms.infusion.ui.theme.NavDisplay
import fr.theworms.infusion.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Carte où s'affichent « Envoi à la machine… » et le résultat d'une action : celle du bouton touché, pas le haut de
 * la page, hors de vue quand on a fait défiler jusqu'aux préréglages ou à l'heure.
 */
private enum class Spot { STATUS, NAME, PRESETS, CLOCK }

private data class Info(val spot: Spot, val text: UiText)

@Composable
fun MachineScreen(container: AppContainer, settings: AppSettings, onPair: () -> Unit, onRequestPermissions: () -> Unit, onAbout: () -> Unit = {}) {
    val c = Infusion.colors
    val scope = rememberCoroutineScope()
    val machine = container.machine
    val dao = container.database.teas()
    val state by machine.state.collectAsStateWithLifecycle()
    val all by remember(dao) { dao.observeAll() }.collectAsStateWithLifecycle(initialValue = emptyList())
    // Même ordre que la synchronisation (TeaDao.onMachine) : positions, puis les thés sans position, par nom (tri stable
    // sur la liste déjà rangée par nom).
    val onMachine = all.filter { it.onMachine }.sortedBy { it.machineSlot ?: Int.MAX_VALUE }
    var info by remember { mutableStateOf<Info?>(null) }
    /** Action courte en cours (connexion, nom, heure), et où elle a été lancée. */
    var busySpot by remember { mutableStateOf<Spot?>(null) }
    // Synchronisation, lecture des préréglages, langue ou unités : suivies par la machine, pas par l'écran. Après un
    // changement d'onglet ou une rotation, les boutons restent inactifs tant que l'envoi lancé avant tourne encore.
    val operation by machine.operation.collectAsStateWithLifecycle()
    // Association en cours, son écran quitté : la démonstration se quitte toute seule si elle réussit.
    val pairing by machine.pairingWith.collectAsStateWithLifecycle()
    val presetsBusy = busySpot == Spot.PRESETS || operation == MachineOp.SYNC || operation == MachineOp.READ
    val busy = busySpot != null || operation != null
    var picking by remember { mutableStateOf(false) }
    var confirmSync by remember { mutableStateOf(false) }
    var unknownReply by remember { mutableStateOf<String?>(null) }
    val setupInfo by machine.setupMessage.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf<Tea?>(null) }
    var setupLocal by remember { mutableStateOf(false) }
    val setupBusy = setupLocal || operation == MachineOp.SETUP
    // Envois à la machine dans le scope de l'app : changer d'onglet ou tourner le téléphone ne les coupe pas
    // en route (une synchronisation interrompue laissait des préréglages mélangés). Le résultat s'affiche si
    // l'écran est encore là.
    val changeSetup: (suspend () -> UiText) -> Unit = { block ->
        setupLocal = true
        scope.launch { container.appScope.async { block() }.await(); setupLocal = false }
    }
    val run: (Spot, suspend () -> UiText?) -> Unit = { spot, block ->
        busySpot = spot
        scope.launch { info = container.appScope.async { block() }.await()?.let { Info(spot, it) }; busySpot = null }
    }
    val context = LocalContext.current
    val appLanguage = AppLanguage.current(context)
    val clipLabel = stringResource(R.string.clip_machine_reply)

    Column(
        // Clavier ouvert (nom de la machine) : la page défile au-dessus de lui.
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val dot = when (state.connection) { Connection.CONNECTED -> c.sync; Connection.CONNECTING -> c.accent; else -> c.heat }
                Box(Modifier.size(12.dp).clip(CircleShape).background(dot))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        when (state.connection) {
                            Connection.NONE -> stringResource(R.string.home_no_machine)
                            Connection.CONNECTED -> stringResource(R.string.machine_card_status, state.name, MachineTexts.status(state.status).asString())
                            Connection.CONNECTING -> stringResource(R.string.machine_card_connecting, state.name)
                            Connection.OFFLINE -> stringResource(R.string.machine_card_offline, state.name)
                        },
                        style = MaterialTheme.typography.titleMedium, color = c.ink,
                    )
                    Text(
                        if (state.demo) stringResource(R.string.demo_note)
                        else if (state.connection == Connection.NONE) stringResource(R.string.machine_pair_hint)
                        else stringResource(R.string.machine_firmware, state.firmware ?: stringResource(R.string.machine_firmware_unknown)),
                        style = MaterialTheme.typography.bodySmall, color = c.muted,
                    )
                }
            }
            state.problem?.let {
                Text(it.asString(), style = MaterialTheme.typography.bodyMedium, color = c.heatInk, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    state.demo -> {
                        SmallAction(stringResource(R.string.machine_pair), filled = true, onClick = onPair)
                        SmallAction(stringResource(R.string.demo_leave), filled = false, enabled = !busy && pairing == null) { run(Spot.STATUS) { machine.leaveDemo() } }
                    }
                    !machine.hasPermissions() -> SmallAction(stringResource(R.string.machine_allow_bluetooth), filled = true, onClick = onRequestPermissions)
                    state.connection == Connection.NONE -> SmallAction(stringResource(R.string.machine_pair), filled = true, onClick = onPair)
                    state.connection == Connection.OFFLINE -> {
                        SmallAction(stringResource(R.string.machine_connect), filled = true, enabled = busySpot != Spot.STATUS) {
                            run(Spot.STATUS) { if (machine.ensureConnected(userInitiated = true)) text(R.string.connected_ok) else null }
                        }
                        SmallAction(stringResource(R.string.machine_change), filled = false, onClick = onPair)
                    }
                    else -> SmallAction(stringResource(R.string.machine_change), filled = false, onClick = onPair)
                }
            }
            Feedback(busySpot == Spot.STATUS, info.at(Spot.STATUS))
        }

        if (state.connection != Connection.NONE && !state.demo) {
            Card {
                NameField(
                    saved = state.name,
                    enabled = true,
                ) { n -> run(Spot.NAME) { machine.rename(n) } }
                if (state.firmware != null && !state.supportsNickname) {
                    Text(stringResource(R.string.machine_old_firmware_name), style = MaterialTheme.typography.bodySmall, color = c.muted)
                }
                Feedback(busySpot == Spot.NAME, info.at(Spot.NAME))
            }
        }

        SectionTitle(stringResource(R.string.machine_section_presets), trailing = { Text(stringResource(R.string.count_of, onMachine.size, MachineLimits.PRESETS), style = MaterialTheme.typography.bodySmall, color = c.muted) })
        Card {
            if (onMachine.isEmpty()) {
                Text(stringResource(R.string.machine_no_presets), style = MaterialTheme.typography.bodyMedium, color = c.muted)
            } else {
                onMachine.forEach { tea ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SyncBadge(tea.synced)
                        TeaPhoto(tea, Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)), maxPx = 160)
                        Column(Modifier.weight(1f)) {
                            Text(tea.name, style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = 1)
                            Text(stringResource(if (tea.synced) R.string.machine_preset_received else R.string.machine_preset_pending, tea.specLine()), style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 1)
                        }
                        Box(
                            Modifier.size(48.dp).padding(8.dp).clip(RoundedCornerShape(10.dp)).background(c.background)
                                .clickable(onClickLabel = stringResource(R.string.machine_delete_label, tea.name)) { removing = tea },
                            contentAlignment = Alignment.Center,
                        ) { Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_delete), tint = c.muted, modifier = Modifier.size(14.dp)) }
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallAction(stringResource(R.string.machine_add_tea), filled = false, enabled = onMachine.size < MachineLimits.PRESETS && all.any { !it.onMachine }) { picking = true }
                SmallAction(stringResource(R.string.machine_sync), filled = true, enabled = !busy && state.connected) { confirmSync = true }
            }
            Text(
                stringResource(R.string.machine_sync_hint),
                style = MaterialTheme.typography.bodySmall, color = c.muted,
            )
            // La machine de démonstration n'a pas de préréglages à elle.
            if (!state.demo) {
                HorizontalDivider(color = c.line)
                Text(stringResource(R.string.machine_read_title), style = MaterialTheme.typography.titleMedium, color = c.ink)
                Text(
                    stringResource(R.string.machine_read_hint),
                    style = MaterialTheme.typography.bodySmall, color = c.muted,
                )
                SmallAction(stringResource(R.string.machine_read_action), filled = false, enabled = !busy && state.connected) {
                    busySpot = Spot.PRESETS
                    scope.launch {
                        val r = container.appScope.async { machine.readMachinePresets() }.await()
                        info = Info(Spot.PRESETS, r.message); unknownReply = r.unknownReply
                        busySpot = null
                    }
                }
            }
            Feedback(presetsBusy, info.at(Spot.PRESETS))
            unknownReply?.let { raw ->
                val clipboard = androidx.compose.ui.platform.LocalClipboard.current
                Text(raw, style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace), color = c.ink)
                SmallAction(stringResource(R.string.machine_copy_reply), filled = false) {
                    scope.launch { clipboard.setClipEntry(androidx.compose.ui.platform.ClipEntry(android.content.ClipData.newPlainText(clipLabel, raw))) }
                }
            }
        }

        SectionTitle(stringResource(R.string.machine_section_settings))
        Card {
            // Langue : l'app suit le téléphone (ou le choix fait dans les paramètres d'Android), sans menu ici. Seul l'écran de la
            // machine se règle, d'un bouton, et seulement quand il n'est pas (ou ne se dit pas) dans la langue de l'app.
            // Unités : lues sur la machine à la connexion, changées seulement connectée (puis relues).
            val canChange = state.connected && !setupBusy && operation == null
            // Écrite par l'app sans que la machine confirme : le bouton reste, pour recommencer.
            val machineLanguage = state.setup?.languageCode?.takeUnless { state.setupUnconfirmed }
            // Rien tant que les réglages ne sont pas lus : la machine n'a pas encore eu le temps de répondre.
            if (state.connected && machineLanguage != appLanguage.code && (machineLanguage != null || state.setupAsked)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (val shown = machineLanguage?.let(MachineLanguage::of)) {
                            null -> stringResource(if (machineLanguage == null) R.string.machine_language_unknown else R.string.machine_language_differs_other)
                            else -> stringResource(R.string.machine_language_differs, stringResource(shown.nameRes))
                        },
                        style = MaterialTheme.typography.bodySmall, color = if (machineLanguage == null) c.muted else c.heatInk, modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    SmallAction(stringResource(R.string.machine_language_apply, stringResource(appLanguage.nameRes)), filled = false, enabled = canChange && !busy) {
                        changeSetup { machine.changeSetup(language = appLanguage) }
                    }
                }
            }
            Label(stringResource(R.string.machine_units))
            Segmented(listOf(true to "°C · ml", false to "°F · oz"), settings.metric, { metric ->
                // Sans machine connectée, le choix vaut pour l'app ; à la connexion, celui de la machine reprend la main.
                if (state.connected) changeSetup { machine.changeSetup(metric = metric) }
                else container.appScope.launch { container.settings.setMetric(metric) }
            }, enabled = canChange || state.connection == Connection.NONE || state.connection == Connection.OFFLINE)
            Text(
                when {
                    setupBusy -> stringResource(R.string.machine_sending)
                    setupInfo != null -> setupInfo!!.asString()
                    // La même trame porte langue et unités : machine muette, changer l'une écrit aussi l'autre.
                    state.connected && state.setup == null && state.setupAsked ->
                        stringResource(R.string.sync_confirm_setup, stringResource(appLanguage.nameRes), if (settings.metric) "°C · ml" else "°F · oz") + " " +
                            stringResource(R.string.machine_settings_hint)
                    state.connected -> stringResource(R.string.machine_settings_hint)
                    else -> stringResource(R.string.machine_settings_offline)
                },
                style = MaterialTheme.typography.bodySmall, color = if (setupInfo != null && !setupBusy) c.ink else c.muted,
            )
            SettingRow(R.drawable.ic_clock, stringResource(R.string.machine_clock), stringResource(R.string.machine_clock_detail)) {
                SmallAction(stringResource(R.string.machine_clock_set), filled = false, enabled = state.connected && !busy) {
                    run(Spot.CLOCK) { machine.syncClock() }
                }
            }
            Feedback(busySpot == Spot.CLOCK, info.at(Spot.CLOCK))
        }

        if (!state.demo) SectionTitle(stringResource(R.string.machine_section_care))
        if (!state.demo) Card {
            // Firmware ancien : signalé en orange (la mise à jour se fait avec l'app BRU, jamais avec Infusion).
            if (state.firmwareOutdated) SettingRow(R.drawable.ic_download, stringResource(R.string.machine_firmware_title), stringResource(R.string.machine_firmware_old, state.firmware.orEmpty()), detailColor = c.heatInk)
            else SettingRow(R.drawable.ic_download, stringResource(R.string.machine_firmware_title), stringResource(R.string.machine_firmware_detail, state.firmware ?: stringResource(R.string.machine_version_unknown)))
        }

        if (confirmSync) {
            val n = onMachine.size
            AlertDialog(
                onDismissRequest = { confirmSync = false },
                title = { Text(stringResource(R.string.sync_confirm_title)) },
                text = {
                    // Machine muette sur ses réglages : l'envoi les écrit avec le nombre de préréglages, donc il les change peut-être.
                    val setup = if (state.setup == null) stringResource(R.string.sync_confirm_setup, stringResource(appLanguage.nameRes), if (settings.metric) "°C · ml" else "°F · oz") else null
                    Text(
                        listOfNotNull(
                            if (n == 0) stringResource(R.string.sync_confirm_none) else pluralStringResource(R.plurals.sync_confirm, n, n), setup,
                        ).joinToString("\n\n")
                    )
                },
                confirmButton = { TextButton(onClick = { confirmSync = false; run(Spot.PRESETS) { machine.syncPresets() } }) { Text(stringResource(R.string.action_replace), color = c.danger) } },
                dismissButton = { TextButton(onClick = { confirmSync = false }) { Text(stringResource(R.string.action_cancel), color = c.ink) } },
                containerColor = c.card, titleContentColor = c.ink, textContentColor = c.muted,
            )
        }

        // Croix d'un thé « sur la machine » : il est supprimé partout (thés, favoris, cette liste), après confirmation.
        removing?.let { tea ->
            AlertDialog(
                onDismissRequest = { removing = null },
                title = { Text(stringResource(R.string.delete_title, tea.name)) },
                text = { Text(stringResource(R.string.machine_delete_detail)) },
                confirmButton = {
                    TextButton(onClick = {
                        removing = null
                        container.appScope.launch { dao.delete(tea); container.photos.delete(tea.photoPath) }
                        info = Info(Spot.PRESETS, text(R.string.machine_deleted, tea.name))
                    }) { Text(stringResource(R.string.action_delete), color = c.danger) }
                },
                dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.action_keep), color = c.ink) } },
                containerColor = c.card, titleContentColor = c.ink, textContentColor = c.muted,
            )
        }

        if (picking) {
            AlertDialog(
                onDismissRequest = { picking = false },
                title = { Text(stringResource(R.string.machine_add_title)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        all.filter { !it.onMachine }.forEach { tea ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                                    picking = false
                                    container.appScope.launch { dao.update(tea.copy(onMachine = true, synced = false)) }
                                }.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TeaPhoto(tea, Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)), maxPx = 140)
                                Spacer(Modifier.width(10.dp))
                                Column { Text(tea.name, color = c.ink, style = MaterialTheme.typography.titleMedium); Text(tea.specLine(), color = c.muted, style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.action_close), color = c.ink) } },
                containerColor = c.card, titleContentColor = c.ink,
            )
        }

        SectionTitle(stringResource(R.string.options_title))
        Card {
            Label(stringResource(R.string.options_theme))
            Segmented(ThemeMode.entries.map { it to stringResource(it.label) }, settings.theme, { container.appScope.launch { container.settings.setTheme(it) } })
            Label(stringResource(R.string.options_color, stringResource(settings.accent.label)))
            // Couleurs lues comme un groupe de boutons radio : chacune par son nom, la choisie « sélectionnée ».
            Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Accent.entries.forEach { a ->
                    val on = a == settings.accent
                    val accentName = stringResource(a.label)
                    Box(
                        Modifier.size(40.dp)
                            .then(if (on) Modifier.border(2.dp, c.ink, CircleShape).padding(4.dp) else Modifier)
                            .clip(CircleShape).background(a.color)
                            .selectable(selected = on, role = Role.RadioButton) { container.appScope.launch { container.settings.setAccent(a) } }
                            .semantics { contentDescription = accentName },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (on) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = c.onAccent, modifier = Modifier.size(18.dp))
                    }
                }
            }
            Label(stringResource(R.string.options_alerts))
            ToggleRow(stringResource(R.string.options_beep), stringResource(R.string.options_beep_detail), settings.alertSound) { on -> container.appScope.launch { container.settings.setAlertSound(on) } }
            ToggleRow(stringResource(R.string.options_vibration), stringResource(R.string.options_vibration_detail), settings.alertVibration) { on -> container.appScope.launch { container.settings.setAlertVibration(on) } }
            Label(stringResource(R.string.options_display))
            Segmented(NavDisplay.entries.map { it to stringResource(it.label) }, settings.navDisplay, { container.appScope.launch { container.settings.setNavDisplay(it) } })
            HorizontalDivider(color = c.line)
            Label(stringResource(R.string.options_base))
            val status by container.catalog.status.collectAsStateWithLifecycle()
            val teaDao = container.database.teas()
            var askUnknown by rememberSaveable { mutableStateOf(false) }
            // Langue affichée, pas celle du téléphone : un téléphone italien montre l'app en anglais.
            val locale = java.util.Locale.forLanguageTag(displayedLanguage().tag)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        status.busy -> stringResource(R.string.base_checking)
                        status.error != null -> status.error!!.asString()
                        status.count > 0 -> stringResource(R.string.base_ok, status.count, status.version, formatCheck(status.checkedAt, stringResource(R.string.date_pattern), locale))
                        else -> stringResource(R.string.base_never)
                    },
                    style = MaterialTheme.typography.bodySmall, color = if (status.error != null) c.heatInk else c.muted, modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                SmallAction(stringResource(R.string.action_check), filled = false, enabled = !status.busy) {
                    container.appScope.launch {
                        container.catalog.refresh()
                        container.catalog.refreshPhotos(teaDao)
                        askUnknown = teaDao.observeUnknownPhotos().first() > 0
                    }
                }
            }
            if (!status.busy && status.photosUpdated > 0) {
                Text(
                    pluralStringResource(R.plurals.base_photos_updated, status.photosUpdated, status.photosUpdated),
                    style = MaterialTheme.typography.bodySmall, color = c.muted,
                )
            }
            // Thés d'avant la 0.1.22 : on ne sait pas si leur photo vient de la base ou de la galerie. Une seule question.
            val unknown by remember(teaDao) { teaDao.observeUnknownPhotos() }.collectAsStateWithLifecycle(initialValue = 0)
            if (askUnknown && unknown > 0) {
                AlertDialog(
                    onDismissRequest = { askUnknown = false },
                    title = { Text(stringResource(R.string.unknown_photos_title)) },
                    text = { Text(pluralStringResource(R.plurals.unknown_photos_detail, unknown, unknown)) },
                    confirmButton = {
                        TextButton(onClick = {
                            askUnknown = false
                            container.appScope.launch { container.catalog.refreshPhotos(teaDao, replaceUnknown = true) }
                        }) { Text(stringResource(R.string.action_replace), color = c.ink) }
                    },
                    dismissButton = {
                        TextButton(onClick = { askUnknown = false; container.appScope.launch { teaDao.keepUnknownPhotos() } }) {
                            Text(stringResource(R.string.action_keep), color = c.ink)
                        }
                    },
                    containerColor = c.card, titleContentColor = c.ink, textContentColor = c.muted,
                )
            }
            // Paquet Google Play : c'est le Play Store qui met l'app à jour.
            container.updater?.let {
                HorizontalDivider(color = c.line)
                UpdateRow(it, container.appScope)
            }
        }
        SectionTitle(stringResource(R.string.backup_title))
        BackupCard(container.backup, container.appScope, canSave = all.isNotEmpty())
        Card {
            SettingRow(R.drawable.ic_leaf, stringResource(R.string.about_row), stringResource(R.string.about_row_detail)) {
                Spacer(Modifier.width(10.dp))
                SmallAction(stringResource(R.string.about_open), filled = false, onClick = onAbout)
            }
        }
        // Pied de page : la version de l'app.
        Text(
            stringResource(R.string.app_version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.bodySmall, color = c.muted, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
}


/** Sauvegarder ses thés dans un fichier choisi avec Android, ou reprendre un tel fichier. */
@Composable
private fun BackupCard(backup: Backup, appScope: CoroutineScope, canSave: Boolean) {
    val c = Infusion.colors
    val status by backup.status.collectAsStateWithLifecycle()
    // Dans le scope de l'app : une sauvegarde lancée va au bout même si l'écran est quitté.
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Backup.MIME)) { uri -> if (uri != null) appScope.launch { backup.saveTo(uri) } }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) appScope.launch { backup.restoreFrom(uri) } }
    Card {
        Text(stringResource(R.string.backup_detail), style = MaterialTheme.typography.bodySmall, color = c.muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Téléphone sans sélecteur de fichiers : rien ne s'ouvre, l'app ne tombe pas.
            SmallAction(stringResource(R.string.backup_save), filled = true, enabled = canSave && !status.busy) { runCatching { save.launch(Backup.fileName()) } }
            SmallAction(stringResource(R.string.backup_restore), filled = false, enabled = !status.busy) { runCatching { restore.launch(Backup.READABLE) } }
        }
        Text(stringResource(R.string.backup_restore_detail), style = MaterialTheme.typography.bodySmall, color = c.muted)
        val message = if (status.busy) stringResource(R.string.backup_busy) else status.message?.asString()
        if (message != null) Text(
            message, style = MaterialTheme.typography.bodyMedium, color = if (status.failed) c.heatInk else c.ink,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@Composable
private fun NameField(saved: String, enabled: Boolean, onRename: (String) -> Unit) {
    val c = Infusion.colors
    var text by remember(saved) { mutableStateOf(saved) }
    val label = stringResource(R.string.machine_name_label)
    Label(label)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(c.background).padding(horizontal = 14.dp, vertical = 12.dp)) {
            BasicTextField(
                value = text, onValueChange = { text = it.take(MachineLimits.NAME_MAX) }, singleLine = true, enabled = enabled,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = if (enabled) c.ink else c.muted), cursorBrush = SolidColor(c.accentInk),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onRename(text) }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            )
        }
        SmallAction(stringResource(R.string.action_rename), filled = true, enabled = enabled && text.isNotBlank() && text != saved) { onRename(text) }
    }
    Text(
        stringResource(R.string.machine_name_hint, text.length, MachineLimits.NAME_MAX),
        style = MaterialTheme.typography.bodySmall, color = if (text.length >= MachineLimits.NAME_MAX) c.heatInk else c.muted,
    )
}

@Composable
private fun SmallAction(label: String, filled: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Infusion.colors
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.clip(shape)
            .then(if (filled) Modifier.background(if (enabled) c.accent else c.accent.copy(alpha = 0.4f)) else Modifier.border(1.5.dp, c.line, shape))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.labelMedium, color = if (filled) c.onAccent else if (enabled) c.ink else c.muted) }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().infusionCard().background(Infusion.colors.card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
    )
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = Infusion.colors.ink)
}

/** Toute la ligne bascule l'interrupteur, et le lecteur d'écran la lit d'un seul arrêt (« Bip, activé »). */
@Composable
private fun ToggleRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Infusion.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = c.ink)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = c.muted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked, onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedThumbColor = c.onAccent, checkedTrackColor = c.accent, uncheckedTrackColor = c.background, uncheckedBorderColor = c.line),
        )
    }
}

@Composable
private fun SettingRow(icon: Int, title: String, detail: String, detailColor: Color? = null, trailing: @Composable (() -> Unit)? = null) {
    val c = Infusion.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(c.accentSoft), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, tint = c.accentInk, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = c.ink)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = detailColor ?: c.muted)
        }
        trailing?.invoke()
    }
}


/** Date de la dernière vérification de la base, au motif de la langue (« 04/11 à 13:31 », « 4 Nov at 13:31 »). */
internal fun formatCheck(millis: Long, pattern: String, locale: java.util.Locale): String =
    if (millis <= 0) "—" else java.text.SimpleDateFormat(pattern, locale).format(java.util.Date(millis))

/** « Envoi à la machine… » pendant l'action, puis son résultat, dit au lecteur d'écran quand il paraît. */
@Composable
private fun Feedback(sending: Boolean, message: UiText?) {
    val c = Infusion.colors
    if (sending) Text(stringResource(R.string.machine_sending), style = MaterialTheme.typography.bodyMedium, color = c.muted)
    else message?.let {
        Text(it.asString(), style = MaterialTheme.typography.bodyMedium, color = c.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

private fun Info?.at(spot: Spot): UiText? = this?.takeIf { it.spot == spot }?.text

/** Mises à jour depuis les Releases GitHub : vérifier, télécharger, confier à l'installateur d'Android. */
@Composable
private fun UpdateRow(updater: Updater, appScope: CoroutineScope) {
    val c = Infusion.colors
    val install = rememberUpdateInstaller(updater, appScope)
    val u by updater.status.collectAsStateWithLifecycle()
    Label(stringResource(R.string.updates_title))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            when {
                u.progress != null -> stringResource(R.string.update_row_downloading, u.available.orEmpty(), u.progress!!)
                u.verifying -> stringResource(R.string.update_row_verifying, u.available.orEmpty())
                u.waitingBrew -> stringResource(R.string.update_row_after_brew, u.available.orEmpty())
                u.installing -> stringResource(R.string.update_row_installing, u.available.orEmpty())
                u.checking -> stringResource(R.string.update_row_searching)
                u.error != null -> u.error!!.asString()
                u.available != null -> stringResource(R.string.update_row_available, u.available!!, u.current)
                u.checkedAt > 0 -> stringResource(R.string.update_row_up_to_date, u.current)
                else -> stringResource(R.string.app_version, u.current)
            },
            style = MaterialTheme.typography.bodySmall, color = if (u.error != null) c.heatInk else c.muted, modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        if (u.available != null) {
            SmallAction(stringResource(R.string.action_install), filled = true, enabled = !u.busy, onClick = install)
        } else {
            SmallAction(stringResource(R.string.action_check), filled = false, enabled = !u.checking) { appScope.launch { updater.check(force = true) } }
        }
    }
}
