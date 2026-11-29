package fr.theworms.infusion.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import fr.theworms.infusion.R
import fr.theworms.infusion.ble.BrewPhase
import fr.theworms.infusion.ble.BrewSession
import fr.theworms.infusion.ble.MachineState
import fr.theworms.infusion.ble.MachineTexts
import fr.theworms.infusion.ble.ScheduledBrew
import fr.theworms.infusion.ble.TimerPlan
import fr.theworms.infusion.data.Tea
import fr.theworms.infusion.domain.TeaType
import fr.theworms.infusion.ui.anim.MachineLook
import fr.theworms.infusion.ui.anim.MachinePart
import fr.theworms.infusion.ui.brew.BrewOverlay
import fr.theworms.infusion.ui.brew.BrewTimeline
import fr.theworms.infusion.ui.brew.ManualBrewScreen
import fr.theworms.infusion.ui.brew.SteepFamily
import fr.theworms.infusion.ui.brew.TimerSheetContent
import fr.theworms.infusion.ui.brew.machineLook
import fr.theworms.infusion.ui.home.MachineBlock
import fr.theworms.infusion.ui.theme.Accent
import fr.theworms.infusion.ui.theme.Infusion
import fr.theworms.infusion.ui.theme.InfusionTheme
import fr.theworms.infusion.ui.theme.NavDisplay
import fr.theworms.infusion.ui.theme.ThemeMode
import fr.theworms.infusion.update.UpdateStatus
import fr.theworms.infusion.text.asString
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.roundToInt

/**
 * Visuels du README et du wiki, en thème clair (comme les captures du README) : build/visuels/<nom>/NNN.png pour une
 * animation (une image toutes les 55 ms sur 2,2 s), build/visuels/<nom>.png pour une image fixe. Les étapes de
 * l'infusion et les cinq familles de thé (fenêtre d'infusion, demi-taille), l'infusion réduite et le minuteur sur
 * l'accueil, les demandes de la machine. Assemblés en GIF ou en JPEG par scripts/visuels.py ; rien n'est comparé.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VisuelsCaptureTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val out = File("build/visuels").apply { mkdirs() }
    /** Le bloc de la machine tel qu'il est dessiné (la sémantique, relue sans attendre, gardait la scène précédente). */
    private var blocBounds = androidx.compose.ui.geometry.Rect.Zero

    /** Une scène : animée (images) ou fixe ; `bloc` : seulement le bloc de la machine, sinon tout l'écran à demi-taille. */
    private class Scene(val name: String, val animated: Boolean, val bloc: Boolean, val warmUpMs: Long = 0L, val content: @Composable () -> Unit)

    @Config(qualifiers = "fr-w412dp-h915dp-xxhdpi", sdk = [35])
    @Test fun `visuels du README et du wiki, thème clair`() {
        val now = System.currentTimeMillis()
        val machine = MachineState(name = "Maker One", connection = MachineState.Connection.CONNECTED)
        fun tea(name: String, type: TeaType, catalog: String? = null, notes: String) =
            Tea(id = 1, name = name, type = type, temperature = 80, waterMl = 250, steepSeconds = 90, catalogId = catalog, notes = notes)
        val sencha = tea("Sencha", TeaType.GREEN, notes = "Thé vert le plus bu au Japon, fixé à la vapeur puis roulé en aiguilles. Tasse verte, fraîche et herbacée.")
        fun session(t: Tea, phase: BrewPhase, startedAgo: Long, finished: Boolean = false) = BrewSession(
            t.name, t.temperature, t.waterMl, t.steepSeconds, phase = phase, accepted = true, acceptedAt = now - startedAgo - 5_000,
            steepStartedAt = now - startedAgo, teaId = t.id, commandSent = true, finished = finished,
        )
        @Composable fun overlay(s: BrewSession, t: Tea) =
            BrewOverlay(session = s, machine = machine, onStop = {}, onRetry = {}, onEdit = null, onClose = {}, tea = t, onMinimize = {})

        val scenes = mutableListOf<Scene>()
        // Étapes de l'infusion (Sencha) : remplissage, plongée dans la chambre, service, thé prêt.
        scenes += Scene("infusion-remplissage", animated = true, bloc = false) { overlay(session(sencha, BrewPhase.FILLING, 9_000), sencha) }
        scenes += Scene("infusion-feuilles", animated = true, bloc = false, warmUpMs = 1_500) { overlay(session(sencha, BrewPhase.STEEPING, 35_000), sencha) }
        scenes += Scene("infusion-service", animated = true, bloc = false) { overlay(session(sencha, BrewPhase.SERVING, 100_000), sencha) }
        scenes += Scene("infusion-prete", animated = true, bloc = false) { overlay(session(sencha, BrewPhase.DONE, 130_000, finished = true), sencha) }
        // Les cinq familles, pendant l'infusion.
        listOf(
            "noir" to tea("Thé noir au chocolat", TeaType.BLACK, notes = "Thé noir parfumé au cacao."),
            "blanc" to tea("Bai Hao Yin Zhen", TeaType.WHITE, notes = "Bourgeons argentés du Fujian."),
            "rooibos" to tea("Rooibos", TeaType.HERBAL, notes = "Infusion sud-africaine, sans théine."),
            "autres" to tea("Mao Xie", TeaType.OOLONG, notes = "Oolong du Fujian."),
        ).forEach { (k, t) -> scenes += Scene("famille-$k", animated = true, bloc = false, warmUpMs = 1_500) { overlay(session(t, BrewPhase.STEEPING, 35_000), t) } }
        // Accueil : infusion réduite (bandeau), minuteur réglé, demandes de la machine.
        scenes += Scene("accueil-infusion", animated = true, bloc = true) {
            val s = session(sencha, BrewPhase.STEEPING, 35_000)
            val vis = BrewTimeline.of(s, now)
            Bloc(
                stringResource(R.string.home_connected, MachineTexts.status(MachineTexts.BREWING).asString()),
                look = machineLook(vis, s.waterMl, null, live = true, offline = false), family = SteepFamily.VERT, brewing = true,
                brew = s, vis = vis, now = now,
            )
        }
        listOf("eau" to 124, "couvercle-fermer" to 122, "couvercle-ouvrir" to 123, "tasse-placer" to 120, "tasse-retirer" to 121,
            "chambre" to 125, "buse" to 126, "erreur" to 127).forEach { (k, code) ->
            scenes += Scene("demande-$k", animated = true, bloc = true) {
                val alert = MachineTexts.alert(MachineTexts.BREWING, code)
                Bloc(
                    stringResource(R.string.home_connected, stringResource(if (alert?.error == true) R.string.home_state_error else R.string.home_state_waiting)),
                    alert = alert, look = MachineLook(part = alert?.let { MachinePart.of(it.motion) }),
                )
            }
        }

        var current by mutableIntStateOf(0)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            InfusionTheme(theme = ThemeMode.LIGHT, accent = Accent.SAUGE, navDisplay = NavDisplay.ICONS) {
                Box(Modifier.fillMaxSize().background(Infusion.colors.background)) {
                    key(current) {
                        val sc = scenes[current]
                        if (sc.bloc) Box(Modifier.onGloballyPositioned { blocBounds = it.boundsInWindow() }.padding(18.dp)) { sc.content() } else sc.content()
                    }
                }
            }
        }
        scenes.forEachIndexed { index, sc ->
            current = index
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeBy(sc.warmUpMs + 100)
            if (sc.animated) {
                val dir = File(out, sc.name).apply { deleteRecursively(); mkdirs() }
                repeat(FRAMES) { i ->
                    compose.mainClock.advanceTimeBy(FRAME_MS)
                    save(shot(sc.bloc), File(dir, "%03d.png".format(i)))
                }
            } else {
                compose.mainClock.advanceTimeBy(600)
                save(shot(sc.bloc), File(out, "${sc.name}.png"))
            }
        }
    }

    /**
     * Images fixes du minuteur, à part : horloge de test libre et attente du repos entre deux écrans (avec l'horloge
     * tenue, un écran sans animation n'était pas redessiné et gardait le précédent).
     */
    @Config(qualifiers = "fr-w412dp-h915dp-xxhdpi", sdk = [35])
    @Test fun `images fixes, thème clair`() {
        val now = System.currentTimeMillis()
        var current by mutableIntStateOf(0)
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<fr.theworms.infusion.InfusionApp>()
        // Thés ajoutés après le premier dessin : la base (fil à part) démarrerait sinon le moteur natif hors du fil
        // principal, et le processus s'arrête (« Class not found: java/nio/… »).
        var lastTea = 0L
        // La base SQLite ouverte ici, sur le fil principal : son premier appel natif depuis un fil de Room arrêterait le
        // processus (« Class not found: java/nio/… »).
        app.container.database.openHelper.writableDatabase
        val connectee = MachineState(name = "Maker One", address = "AA:BB:CC:DD:EE:FF", connection = MachineState.Connection.CONNECTED, status = 1, subStatus = 0)
        val stills = listOf<Pair<String, @Composable () -> Unit>>(
            "minuteur-infuser" to { ManualBrewScreen(connected = true) },
            "minuteur-programmer" to {
                Box(Modifier.fillMaxSize().background(Infusion.colors.card)) {
                    TimerSheetContent("Sencha", 80, 250, 90, dose = "4,5 g de thé", onConfirm = { _, _ -> })
                }
            },
            "accueil-minuteur" to {
                Box(Modifier.onGloballyPositioned { blocBounds = it.boundsInWindow() }.padding(18.dp)) {
                    Bloc(
                        stringResource(R.string.home_connected, MachineTexts.status(MachineTexts.ALARM_TIMER).asString()),
                        timer = ScheduledBrew("Sencha", 80, 250, 90, 1L, 7, 0, TimerPlan.startAt(now, 7, 0)), clock = now,
                    )
                }
            },
            // En dernier : les photos des favoris se décodent hors du fil principal, ce que le moteur graphique de test
            // n'accepte qu'une fois démarré sur ce fil (sinon, arrêt du processus : « Class not found: java/nio/… »).
            // L'accueil de l'app entière : la machine connectée, « Refaire », les favoris avec leurs photos.
            "accueil" to {
                InfusionAppUi(app.container, fr.theworms.infusion.data.AppSettings(theme = ThemeMode.LIGHT, accent = Accent.SAUGE, navDisplay = NavDisplay.ICONS, lastTeaId = lastTea))
            },
            "accueil-mise-a-jour" to {
                Box(Modifier.onGloballyPositioned { blocBounds = it.boundsInWindow() }.padding(18.dp)) {
                    MachineBlock(
                        machineName = "Maker One", stateLine = stringResource(R.string.home_connected, MachineTexts.status(1).asString()), hint = null,
                        connected = true, alert = null, update = UpdateStatus(available = "0.1.26"), onUpdate = {},
                        lastTea = null, onRepeat = {}, onManual = {},
                    )
                }
            },
        )
        compose.setContent {
            InfusionTheme(theme = ThemeMode.LIGHT, accent = Accent.SAUGE, navDisplay = NavDisplay.ICONS) {
                Box(Modifier.fillMaxSize().background(Infusion.colors.background)) { key(current) { stills[current].second() } }
            }
        }
        compose.waitForIdle()
        save(shot(bloc = false), File(out, "${stills[0].first}.png"))
        // L'icône de l'app (icône adaptative), ronde comme sur l'écran du téléphone, pour l'en-tête du README.
        compose.runOnUiThread {
            val icon = requireNotNull(app.getDrawable(R.mipmap.ic_launcher))
            val bmp = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            canvas.clipPath(android.graphics.Path().apply { addCircle(216f, 216f, 216f, android.graphics.Path.Direction.CW) })
            icon.setBounds(0, 0, 432, 432)
            icon.draw(canvas)
            save(bmp, File(out, "icone.png"))
        }
        lastTea = favoris(app)
        stills.forEachIndexed { index, (name, _) ->
            current = index
            compose.waitForIdle()
            if (name == "accueil") {
                // La base et la lecture des réglages sont passées : la machine est montrée connectée, puis l'écran relu.
                Thread.sleep(300)
                app.container.machine.showForCapture(connectee)
                compose.waitForIdle()
                Thread.sleep(300)
                compose.waitForIdle()
            }
            save(shot(bloc = name != "accueil" && name.startsWith("accueil")), File(out, "$name.png"))
        }
    }

    /** Quatre favoris avec les photos de la base (copie locale de tea-db, si elle est là) ; rend l'id du dernier thé. */
    private fun favoris(app: fr.theworms.infusion.InfusionApp): Long {
        val dao = app.container.database.teas()
        fun photo(id: String) = File(System.getProperty("user.home"), "work/tea-db-ref/docs/assets/photos/catalogue/$id.webp").takeIf { it.exists() }
            ?.let { src -> File(app.filesDir, "photos/$id.webp").also { it.parentFile?.mkdirs(); src.copyTo(it, overwrite = true) }.path }
        return kotlinx.coroutines.runBlocking {
            listOf(
                Tea(name = "Darjeeling Autumnal", type = TeaType.BLACK, temperature = 90, waterMl = 250, steepSeconds = 180, favorite = true,
                    photoPath = photo("black-darjeeling-autumnal"), catalogId = "black-darjeeling-autumnal"),
                Tea(name = "Sencha", type = TeaType.GREEN, temperature = 80, waterMl = 250, steepSeconds = 90, favorite = true,
                    photoPath = photo("green-sencha"), catalogId = "green-sencha"),
                Tea(name = "Earl Grey", type = TeaType.BLACK, temperature = 95, waterMl = 250, steepSeconds = 240, favorite = true,
                    photoPath = photo("black-earl-grey"), catalogId = "black-earl-grey"),
                Tea(name = "Rooibos orange", type = TeaType.HERBAL, temperature = 100, waterMl = 300, steepSeconds = 360, favorite = true,
                    photoPath = photo("herbal-rooibos-orange"), catalogId = "herbal-rooibos-orange"),
            ).map { dao.insert(it) }[1]
        }
    }

    /** Le bloc de la machine de l'accueil, comme HomeScreen le compose. */
    @Composable
    private fun Bloc(
        stateLine: String, alert: fr.theworms.infusion.ble.MachineAlert? = null, look: MachineLook = MachineLook(),
        family: SteepFamily = SteepFamily.AUTRES, brewing: Boolean = false, brew: BrewSession? = null,
        vis: fr.theworms.infusion.ui.brew.BrewVisual? = null, now: Long = 0L, timer: ScheduledBrew? = null, clock: Long = 0L,
    ) {
        MachineBlock(
            machineName = "Maker One", stateLine = stateLine, hint = null, connected = true, alert = alert, update = UpdateStatus(),
            onUpdate = {}, lastTea = null, onRepeat = {}, onManual = {}, look = look, family = family, brewing = brewing,
            brew = brew, vis = vis, now = now, timer = timer, clock = clock,
        )
    }

    /** Tout l'écran à demi-taille, ou seulement le bloc de la machine. */
    private fun shot(bloc: Boolean): Bitmap {
        val view = compose.activity.window.decorView
        val full = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(android.graphics.Canvas(full)) }
        if (!bloc) return Bitmap.createScaledBitmap(full, full.width / 2, full.height / 2, true)
        val box = blocBounds
        val left = box.left.roundToInt(); val top = box.top.roundToInt()
        return Bitmap.createBitmap(full, left, top, box.width.roundToInt().coerceAtMost(full.width - left), box.height.roundToInt().coerceAtMost(full.height - top))
    }

    private fun save(bmp: Bitmap, file: File) = file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private companion object {
        const val FRAME_MS = 55L
        const val FRAMES = 40
    }
}
