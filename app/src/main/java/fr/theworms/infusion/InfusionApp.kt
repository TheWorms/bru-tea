package fr.theworms.infusion

import fr.theworms.infusion.text.AppLanguage
import fr.theworms.infusion.text.resolve
import android.app.Application
import android.content.res.Configuration
import fr.theworms.infusion.ble.BleTransport
import fr.theworms.infusion.ble.DemoMachine
import fr.theworms.infusion.ble.MachineBus
import fr.theworms.infusion.ble.MachineSetup
import fr.theworms.infusion.ble.MachineSwitch
import fr.theworms.infusion.ble.MachineController
import fr.theworms.infusion.ble.AlertFeedback
import fr.theworms.infusion.ble.BrewService
import fr.theworms.infusion.catalog.CatalogNotifier
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import fr.theworms.infusion.catalog.TeaCatalog
import fr.theworms.infusion.update.Http
import fr.theworms.infusion.update.Updater
import fr.theworms.infusion.data.AppDatabase
import fr.theworms.infusion.data.Backup
import fr.theworms.infusion.domain.MachineLimits
import fr.theworms.infusion.launcher.LaunchAsk
import fr.theworms.infusion.launcher.LauncherTiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import fr.theworms.infusion.data.PhotoStore
import fr.theworms.infusion.data.SettingsStore
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Dépendances de l'app, créées une fois (pas de framework d'injection : l'app est petite). */
class AppContainer(app: Application) {
    /**
     * Travaux qui doivent survivre à un écran (infusion, écritures, téléchargements). Une exception qui
     * s'échapperait est journalisée au lieu de faire tomber l'app.
     */
    val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.e("Infusion", "erreur non rattrapée", e) },
    )
    val database: AppDatabase = AppDatabase.create(app)
    val settings = SettingsStore(app)
    val catalog = TeaCatalog(app)
    val photos = PhotoStore(app)
    val backup = Backup(app, database.teas(), photos, settings)
    private val bus = MachineBus()
    private val demo = DemoMachine(
        bus, appScope, name = { app.getString(R.string.demo_name) }, timer = { settings.scheduledBrew.first() },
        setup = { MachineSetup(AppLanguage.current(app).code, settings.settings.first().metric, 0, MachineLimits.PRESETS) },
    )
    val machine = MachineController(MachineSwitch(BleTransport(app, bus), demo, bus), settings, database.teas(), appScope, resolve = { it.resolve(app) }, appLanguage = { AppLanguage.current(app) })
    /** Mises à jour par les Releases GitHub ; null dans le paquet Google Play, que seul le Play Store met à jour. */
    val updater: Updater? = if (BuildConfig.PLAY_STORE) null else Updater(app, Http.client) { machine.awaitIdle() }
    private val alertFeedback = AlertFeedback(app, settings)
    val tiles = LauncherTiles(app, settings, database.teas(), machine)
    /** Demande venue d'un raccourci de l'icône ou du widget, que l'interface prend dès qu'elle est prête. */
    val launchAsk = MutableStateFlow<LaunchAsk?>(null)

    init {
        alertFeedback.start(appScope, machine)
        tiles.start(appScope)
        // Nouvelles fiches dans tea-db à l'ouverture : une notification l'annonce.
        appScope.launch { catalog.added.collect { n -> CatalogNotifier.notify(app, n) } }
        // Une infusion commence : son suivi passe dans un service, pour pouvoir quitter l'app. En démonstration, sans
        // l'autorisation Bluetooth, Android refuserait ce service (type « appareil connecté ») : l'app s'en passe.
        appScope.launch {
            machine.brew.map { it != null && !it.finished }.distinctUntilChanged().collect { active -> if (active && machine.hasPermissions()) BrewService.start(app) }
        }
        // Base et mises à jour sont vérifiées à chaque ouverture (MainActivity.onStart), pas ici : Android réveille aussi l'app
        // pour son widget, sans personne devant.
        appScope.launch { catalog.loadCached() }
        updater?.let { u -> appScope.launch { u.abandonOldSessions() } }
        // Photos qu'aucun thé n'utilise plus (saisie abandonnée, app tuée en route) : supprimées.
        appScope.launch { photos.sweep(database.teas().photoPaths().toSet()) }
    }
}

class InfusionApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    /** Langue de l'app changée : widget et raccourcis sont réécrits. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        container.tiles.refresh()
    }
}
