package fr.theworms.infusion.ui

import fr.theworms.infusion.ble.ScheduledBrew
import fr.theworms.infusion.ble.TimerPlan
import fr.theworms.infusion.ble.demo
import fr.theworms.infusion.ui.brew.TimerSheetContent
import android.graphics.Bitmap
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.printToString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.core.app.ApplicationProvider
import fr.theworms.infusion.InfusionApp
import fr.theworms.infusion.R
import fr.theworms.infusion.ble.BrewPhase
import fr.theworms.infusion.ble.BrewProblem
import fr.theworms.infusion.ble.BrewSession
import fr.theworms.infusion.ble.MachineLanguage
import fr.theworms.infusion.ble.MachineSetup
import fr.theworms.infusion.ble.MachineState
import fr.theworms.infusion.data.AppSettings
import fr.theworms.infusion.data.Tea
import fr.theworms.infusion.domain.TeaType
import fr.theworms.infusion.launcher.LauncherTiles
import fr.theworms.infusion.launcher.WidgetFace
import fr.theworms.infusion.text.text
import fr.theworms.infusion.ui.brew.BrewOverlay
import fr.theworms.infusion.ui.brew.ManualBrewScreen
import fr.theworms.infusion.ui.home.HomeScreen
import fr.theworms.infusion.ui.machine.MachineScreen
import fr.theworms.infusion.ui.machine.PairScreen
import fr.theworms.infusion.ui.teas.TeaEditScreen
import fr.theworms.infusion.ui.teas.TeaPageScreen
import fr.theworms.infusion.ui.teas.TeasScreen
import fr.theworms.infusion.ui.theme.Accent
import fr.theworms.infusion.ui.theme.Infusion
import fr.theworms.infusion.ui.theme.InfusionTheme
import fr.theworms.infusion.ui.theme.NavDisplay
import fr.theworms.infusion.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Captures des écrans principaux au format d'un grand téléphone (412 × 915 dp), en sombre et
 * ambre comme chez lui, en français, en anglais et en allemand : build/captures/<langue>-<écran>.png. Sert à repérer
 * un texte coupé ou débordant sans téléphone ; rien n'est comparé automatiquement, sauf en paysage et en
 * grande police, où les boutons de l'accueil et de la fenêtre d'infusion doivent garder leur hauteur.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EcransCaptureTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<InfusionApp>()
    private val out = File("build/captures").apply { mkdirs() }

    @Config(qualifiers = "fr-w412dp-h915dp-xxhdpi", sdk = [35])
    @Test fun `écrans en français`() = captureAll("fr")

    @Config(qualifiers = "en-w412dp-h915dp-xxhdpi", sdk = [35])
    @Test fun `écrans en anglais`() = captureAll("en")

    @Config(qualifiers = "de-w412dp-h915dp-xxhdpi", sdk = [35])
    @Test fun `écrans en allemand`() = captureAll("de")

    @Config(qualifiers = "fr-w915dp-h412dp-land-xxhdpi", sdk = [35])
    @Test fun `accueil et infusion en paysage`() = captureCramped("fr-paysage")

    @Config(qualifiers = "fr-w412dp-h915dp-xxhdpi", sdk = [35], fontScale = 1.3f)
    @Test fun `accueil et infusion en grande police`() = captureCramped("fr-police130")

    private fun captureAll(lang: String) {
        val container = app.container
        val ids = insertTeas()
        val settings = AppSettings(theme = ThemeMode.DARK, accent = Accent.AMBRE, navDisplay = NavDisplay.ICONS, lastTeaId = ids[2])
        setUp(settings)
        shot("$lang-accueil", "Sencha") { InfusionAppUi(container, settings) }
        shot("$lang-accueil-texte", "Sencha") { InfusionTheme(ThemeMode.DARK, Accent.AMBRE, NavDisplay.BOTH) { InfusionAppUi(container, settings.copy(navDisplay = NavDisplay.BOTH)) } }
        shot("$lang-thes", "Sencha") { TeasScreen(container, onEdit = {}) }
        shot("$lang-fiche", "Darjeeling") { TeaPageScreen(container, ids[0], connected = false, onBack = {}, onEdit = {}, onBrew = {}) }
        shot("$lang-edition", "Darjeeling") { TeaEditScreen(container, ids[0], null, onDone = {}, onDeleted = {}) }
        shot("$lang-machine") { MachineScreen(container, settings, onPair = {}, onRequestPermissions = {}) }
        shot("$lang-infuser") { ManualBrewScreen() }
        shot("$lang-infusion-erreur", "Earl Grey") { BrewError() }
        // Infusion en cours (0.1.23) : plongée dans la chambre, feuilles qui dansent ; puis fenêtre réduite, bandeau sur l'accueil.
        val steeping = steepingSession(ids[1])
        shot("$lang-infusion-feuilles") { BrewSteeping(steeping, ids[1]) }
        shot("$lang-accueil-infusion", "Sencha") {
            HomeScreen(container, lastTeaId = ids[2], onManual = {}, onManageFavorites = {}, onOpenTea = {}, onRepeat = {}, brew = steeping, onOpenBrew = {})
        }
        // Minuteur (0.1.25) : la feuille « Programmer », puis l'accueil avec le thé programmé demain à 7:00.
        shot("$lang-programmer") {
            Box(Modifier.fillMaxSize().background(Infusion.colors.card)) { TimerSheetContent("Sencha", 80, 250, 90, dose = when (lang) { "fr" -> "4,5 g de thé"; "de" -> "4,5 g Tee"; else -> "4.5 g of tea" }, onConfirm = { _, _ -> }) }
        }
        val start = TimerPlan.startAt(System.currentTimeMillis(), 7, 0)
        runBlocking { container.settings.setScheduledBrew(ScheduledBrew("Sencha", 80, 250, 90, ids[1], 7, 0, start)) }
        shot("$lang-accueil-minuteur", "7:00") {
            HomeScreen(container, lastTeaId = ids[2], onManual = {}, onManageFavorites = {}, onOpenTea = {}, onRepeat = {})
        }
        runBlocking { container.settings.setScheduledBrew(null) }
        // Widget (0.1.27) : chaque cas sur un fond de lanceur, à la largeur de quatre cases.
        shot("$lang-widget") { Widgets() }
        // Démonstration (0.1.27) : association, puis accueil et onglet Machine une fois dedans.
        shot("$lang-associer") { PairScreen(container, permissionTick = 0, onRequestPermissions = {}, onDone = {}) }
        container.machine.startDemo()
        compose.waitUntil(10_000) { Thread.sleep(20); container.machine.state.value.run { demo && connected } }
        shot("$lang-demo-accueil", "Sencha") { InfusionAppUi(container, settings) }
        shot("$lang-demo-machine") { MachineScreen(container, settings, onPair = {}, onRequestPermissions = {}) }
        runBlocking { container.machine.leaveDemo() }
        // Sans menu de langue (0.1.28) : l'écran de la machine dans une autre langue que l'app, puis dans la même.
        val other = if (lang == "en") MachineLanguage.FR else MachineLanguage.EN
        // Puis en espagnol (que l'app n'a pas), sans réponse de la machine, et pendant la lecture (rien à dire encore).
        val same = requireNotNull(MachineLanguage.ofTag(lang)).code
        for ((name, code) in listOf("autre-langue" to other.code, "meme-langue" to same, "espagnol" to 3, "langue-inconnue" to null, "lecture-en-cours" to null)) {
            container.machine.showForCapture(MachineState("AA:BB:CC:DD:EE:FF", "Maker One", MachineState.Connection.CONNECTED, status = 1, subStatus = 0, setup = code?.let { MachineSetup(it, true, 0, 10) }, setupAsked = name != "lecture-en-cours"))
            shot("$lang-machine-$name", scrollTo = R.string.options_title) { MachineScreen(container, settings, onPair = {}, onRequestPermissions = {}) }
            val said = mapOf("espagnol" to R.string.machine_language_differs_other, "langue-inconnue" to R.string.machine_language_unknown)[name]
            if (said != null) compose.onNodeWithText(app.getString(said)).assertExists()
            val button = app.getString(R.string.machine_language_apply, app.getString(requireNotNull(MachineLanguage.ofTag(lang)).nameRes))
            assertEquals("bouton de langue de la machine ($name)", if (name in setOf("autre-langue", "espagnol", "langue-inconnue")) 1 else 0, compose.onAllNodesWithText(button).fetchSemanticsNodes().size)
        }
    }

    @Composable
    private fun Widgets() {
        val now = System.currentTimeMillis()
        val faces = listOf(
            WidgetFace.Repeat("Sencha", 80, 250, 90, metric = true),
            WidgetFace.Repeat("Verveine citronnée du jardin", 100, 300, 360, metric = true),
            WidgetFace.Brewing("Sencha", BrewPhase.STEEPING, System.currentTimeMillis() + 61_000, null),
            WidgetFace.Brewing("Sencha", BrewPhase.FILLING, 0L, text(R.string.alert_water_title)),
            WidgetFace.Timer("Earl Grey", 7, 0),
            WidgetFace.Over("Sencha", R.string.widget_ready),
            WidgetFace.Empty,
        )
        Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF5B7A8C)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            faces.forEach { f ->
                AndroidView({ c -> FrameLayout(c).also { it.addView(LauncherTiles.views(c, f).apply(c, it)) } }, Modifier.fillMaxWidth().height(82.dp))
            }
        }
    }

    private fun steepingSession(teaId: Long): BrewSession {
        val now = System.currentTimeMillis()
        return BrewSession("Sencha", 80, 250, 90, phase = BrewPhase.STEEPING, accepted = true, acceptedAt = now - 60_000, steepStartedAt = now - 40_000, teaId = teaId)
    }

    @Composable
    private fun BrewSteeping(session: BrewSession, teaId: Long) {
        BrewOverlay(
            session = session, machine = MachineState(name = "Maker One", connection = MachineState.Connection.CONNECTED),
            onStop = {}, onRetry = {}, onEdit = null, onClose = {},
            tea = Tea(id = teaId, name = "Sencha", type = TeaType.GREEN, temperature = 80, waterMl = 250, steepSeconds = 90,
                notes = "Thé vert le plus bu au Japon, fixé à la vapeur puis roulé en aiguilles. Tasse verte, fraîche et herbacée."),
            onMinimize = {},
        )
    }

    /**
     * Écran bas (paysage) ou grande police : l'accueil et la fenêtre d'infusion défilent au lieu d'écraser leurs
     * boutons (avant, « Réessayer » et « Refaire » tombaient à 0 dp de haut en paysage).
     */
    private fun captureCramped(name: String) {
        val container = app.container
        val ids = insertTeas()
        val settings = AppSettings(theme = ThemeMode.DARK, accent = Accent.AMBRE, navDisplay = NavDisplay.ICONS, lastTeaId = ids[2])
        setUp(settings)
        shot("$name-accueil", "Sencha") { InfusionAppUi(container, settings) }
        compose.onNodeWithContentDescription(app.getString(R.string.home_repeat)).assertHeightIsAtLeast(48.dp)
        shot("$name-infusion-erreur", "Earl Grey") { BrewError() }
        compose.onNodeWithText(app.getString(R.string.action_retry)).assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText(app.getString(R.string.action_close)).assertHeightIsAtLeast(48.dp)
    }

    /** Infusion coupée par une liaison perdue, avec le message que l'app produit vraiment dans ce cas. */
    @Composable
    private fun BrewError() {
        BrewOverlay(
            session = BrewSession(
                "Earl Grey", 95, 250, 240, phase = BrewPhase.STEEPING, finished = true, problem = BrewProblem.OFFLINE,
                error = text(R.string.problem_unreachable, text(R.string.link_no_answer)),
            ),
            machine = MachineState(name = "Maker One", connection = MachineState.Connection.OFFLINE),
            onStop = {}, onRetry = {}, onEdit = null, onClose = {},
        )
    }

    private fun insertTeas(): List<Long> {
        val dao = app.container.database.teas()
        // Photo réelle si la copie de tea-db est là (sinon la vignette de l'app).
        val photo = File(System.getProperty("user.home"), "work/tea-db-ref/docs/assets/photos/catalogue/black-darjeeling-autumnal.webp")
            .takeIf { it.exists() }?.let { src -> File(app.filesDir, "photos/darjeeling.webp").also { it.parentFile?.mkdirs(); src.copyTo(it, overwrite = true) }.path }
        return runBlocking {
            listOf(
                Tea(name = "Darjeeling Autumnal", type = TeaType.BLACK, origin = "Inde (Darjeeling)", temperature = 90, waterMl = 250, steepSeconds = 180,
                    favorite = true, photoPath = photo, onMachine = true, machineSlot = 1, synced = false, catalogId = "black-darjeeling-autumnal",
                    notes = "3 g de thé pour 250 ml. Récolte d'automne, après la mousson. Tasse plus ronde et plus douce que les récoltes de printemps et d'été, liqueur cuivrée, notes boisées et de fruits mûrs."),
                Tea(name = "Sencha", type = TeaType.GREEN, origin = "Japon", temperature = 80, waterMl = 250, steepSeconds = 90, favorite = true, onMachine = true, machineSlot = 2),
                Tea(name = "Earl Grey", type = TeaType.BLACK, temperature = 95, waterMl = 250, steepSeconds = 240, favorite = true),
                Tea(name = "Verveine citronnée du jardin", type = TeaType.HERBAL, temperature = 100, waterMl = 300, steepSeconds = 360, favorite = true,
                    notes = "2 g de thé pour 300 ml. Sans théine. Verveine du jardin, séchée à l'ombre."),
                Tea(name = "Bai Hao Yin Zhen", type = TeaType.WHITE, temperature = 80, waterMl = 200, steepSeconds = 240),
            ).map { dao.insert(it) }
        }
    }

    private var screen by androidx.compose.runtime.mutableStateOf<@Composable () -> Unit>({})

    private fun setUp(settings: AppSettings) {
        compose.setContent {
            InfusionTheme(theme = settings.theme, accent = settings.accent, navDisplay = settings.navDisplay) {
                Box(Modifier.fillMaxSize().background(Infusion.colors.background)) { screen() }
            }
        }
    }

    private fun shot(name: String, waitFor: String? = null, scrollTo: Int? = null, content: @Composable () -> Unit) {
        screen = content
        if (waitFor != null) runCatching {
            compose.waitUntil(5_000) {
                Thread.sleep(20) // Room relit sur ses propres fils : on leur laisse la main.
                compose.onAllNodesWithText(waitFor, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        }.onFailure { println("[$name] « $waitFor » absent :\n" + compose.onRoot(useUnmergedTree = true).printToString(maxDepth = 6).take(3000)) }
        compose.waitForIdle()
        scrollTo?.let { compose.onNodeWithText(app.getString(it)).performScrollTo(); compose.waitForIdle() }
        // Dessin direct de la fenêtre (captureToImage attend un rendu matériel que Robolectric ne fait pas).
        val view = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(android.graphics.Canvas(bmp)) }
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
