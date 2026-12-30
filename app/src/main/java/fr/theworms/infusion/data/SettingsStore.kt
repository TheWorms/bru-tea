package fr.theworms.infusion.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import fr.theworms.infusion.ble.ScheduledBrew
import fr.theworms.infusion.ui.theme.Accent
import fr.theworms.infusion.ui.theme.NavDisplay
import fr.theworms.infusion.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import java.io.IOException

/** Fichier de réglages illisible (corrompu) : remplacé par des réglages vides plutôt que de bloquer l'app. */
private val Context.dataStore by preferencesDataStore(
    name = "reglages",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Options de l'app (onglet Machine → Options de l'app). */
data class AppSettings(
    val theme: ThemeMode = ThemeMode.LIGHT,
    val accent: Accent = Accent.SAUGE,
    val navDisplay: NavDisplay = NavDisplay.BOTH,
    /** Machine associée (adresse Bluetooth). */
    val machineAddress: String = "",
    /** Nom choisi pour la machine, gardé dans l'app (la machine ne le renvoie pas). Vide : pas encore choisi. */
    val machineName: String = "",
    /** Nom Bluetooth donné par la machine (générique), utilisé tant qu'aucun nom n'est choisi. */
    val machineBleName: String = "",
    val machineFirmware: String = "",
    /** Unités, reprises de la machine à la connexion. Sa langue n'est pas gardée ici : celle de l'app décide (AppLanguage). */
    val metric: Boolean = true,
    /** Nombre de préréglages que l'app a écrit en dernier sur la machine associée ; null : jamais (elle montre peut-être les siens). */
    val machinePresets: Int? = null,
    /** Dernier thé infusé, pour « Refaire ». */
    val lastTeaId: Long = 0,
    /** Bip et vibration quand la machine demande quelque chose ou qu'une infusion échoue (activés par défaut). */
    val alertSound: Boolean = true,
    val alertVibration: Boolean = true,
)

/** Nom affiché : celui choisi, sinon le nom Bluetooth, sinon « Maker One ». */
val AppSettings.machineDisplayName: String get() = machineName.ifBlank { machineBleName.ifBlank { "Maker One" } }

/** Ce que MachineController lit et écrit dans les réglages (des réglages en mémoire dans ses tests). */
interface MachineSettings {
    val settings: Flow<AppSettings>
    val scheduledBrew: Flow<ScheduledBrew?>
    suspend fun setScheduledBrew(value: ScheduledBrew?)
    suspend fun setMachine(address: String, bleName: String)
    suspend fun setMachineBleName(name: String)
    suspend fun setMachineName(name: String)
    suspend fun setMachineFirmware(value: String)
    suspend fun setMetric(value: Boolean)
    suspend fun setMachinePresets(value: Int)
    suspend fun setLastBrew(teaId: Long)
    suspend fun installId(): String
}

class SettingsStore(private val context: Context) : MachineSettings {
    private object Keys {
        val theme = stringPreferencesKey("theme")
        val accent = stringPreferencesKey("accent")
        val navDisplay = stringPreferencesKey("affichage_menu")
        val machineAddress = stringPreferencesKey("machine_adresse")
        val machineName = stringPreferencesKey("machine_surnom")
        val machineBleName = stringPreferencesKey("machine_nom_bluetooth")
        val machineFirmware = stringPreferencesKey("machine_firmware")
        val metric = booleanPreferencesKey("machine_metrique")
        val machinePresets = intPreferencesKey("machine_prereglages")
        val lastTeaId = longPreferencesKey("dernier_the")
        /** Identifiant stable de cette installation (forme longue de la commande d'infusion), lu par [installId]. */
        val installId = stringPreferencesKey("installation")
        val alertSound = booleanPreferencesKey("alerte_bip")
        val alertVibration = booleanPreferencesKey("alerte_vibration")
        /** Minuteur réglé sur la machine (JSON de ScheduledBrew), le temps de l'afficher et de suivre son infusion. */
        val timer = stringPreferencesKey("minuteur")
    }

    /**
     * Réglages en flux continu. Une erreur de lecture passagère donne les valeurs par défaut le temps de
     * relire (1 s, puis jusqu'à 10 s entre deux essais), sans terminer le flux.
     */
    override val settings: Flow<AppSettings> = context.dataStore.data
        .retryWhen { cause, attempt ->
            if (cause !is IOException) return@retryWhen false
            if (attempt == 0L) emit(emptyPreferences())
            delay(minOf(1_000L * (attempt + 1), 10_000L))
            true
        }
        .map { it.toSettings() }

    private fun Preferences.toSettings() = AppSettings(
        theme = enumOr(this[Keys.theme], ThemeMode.LIGHT),
        accent = enumOr(this[Keys.accent], Accent.SAUGE),
        navDisplay = enumOr(this[Keys.navDisplay], NavDisplay.BOTH),
        machineAddress = this[Keys.machineAddress].orEmpty(),
        machineName = this[Keys.machineName].orEmpty(),
        machineBleName = this[Keys.machineBleName].orEmpty(),
        machineFirmware = this[Keys.machineFirmware].orEmpty(),
        metric = this[Keys.metric] ?: true,
        machinePresets = this[Keys.machinePresets],
        lastTeaId = this[Keys.lastTeaId] ?: 0,
        alertSound = this[Keys.alertSound] ?: true,
        alertVibration = this[Keys.alertVibration] ?: true,
    )

    suspend fun setTheme(value: ThemeMode) = edit { it[Keys.theme] = value.name }

    /** Minuteur réglé sur la machine, ou null (aucun, ou illisible). Une erreur de lecture passagère donne null. */
    override val scheduledBrew: Flow<ScheduledBrew?> = context.dataStore.data
        .retryWhen { cause, attempt -> if (cause !is IOException) false else { if (attempt == 0L) emit(emptyPreferences()); delay(1_000); true } }
        .map { ScheduledBrew.fromJson(it[Keys.timer]) }

    override suspend fun setScheduledBrew(value: ScheduledBrew?) = edit { p ->
        if (value == null) p.remove(Keys.timer) else p[Keys.timer] = value.toJson()
    }
    suspend fun setAccent(value: Accent) = edit { it[Keys.accent] = value.name }
    suspend fun setNavDisplay(value: NavDisplay) = edit { it[Keys.navDisplay] = value.name }
    /** Nouvelle machine : l'adresse et son nom Bluetooth ; le nom choisi et le nombre de préréglages de l'ancienne sont oubliés. */
    override suspend fun setMachine(address: String, bleName: String) = edit {
        if (it[Keys.machineAddress] != address) { it[Keys.machineName] = ""; it.remove(Keys.machinePresets) }
        it[Keys.machineAddress] = address; it[Keys.machineBleName] = bleName
    }
    override suspend fun setMachineBleName(name: String) = edit { it[Keys.machineBleName] = name }
    override suspend fun setMachineName(name: String) = edit { it[Keys.machineName] = name }
    override suspend fun setMachineFirmware(value: String) = edit { it[Keys.machineFirmware] = value }
    override suspend fun setMetric(value: Boolean) = edit { it[Keys.metric] = value }
    override suspend fun setMachinePresets(value: Int) = edit { it[Keys.machinePresets] = value }
    suspend fun setAlertSound(value: Boolean) = edit { it[Keys.alertSound] = value }
    suspend fun setAlertVibration(value: Boolean) = edit { it[Keys.alertVibration] = value }
    override suspend fun setLastBrew(teaId: Long) = edit { it[Keys.lastTeaId] = teaId }

    /** Identifiant d'installation, créé au premier besoin puis gardé. */
    override suspend fun installId(): String {
        var id = ""
        context.dataStore.edit { p -> id = p[Keys.installId] ?: java.util.UUID.randomUUID().toString().also { p[Keys.installId] = it } }
        return id
    }

    private suspend fun edit(change: (MutablePreferences) -> Unit) { context.dataStore.edit { change(it) } }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: fallback
}
