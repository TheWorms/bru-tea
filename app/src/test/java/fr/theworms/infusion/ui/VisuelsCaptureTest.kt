package fr.theworms.infusion.ui

import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onAllNodesWithText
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
        // Bluetooth autorisé : l'onglet Machine propose d'associer la machine (et pas d'autoriser le Bluetooth).
        org.robolectric.Shadows.shadowOf(app).grantPermissions(*fr.theworms.infusion.ble.BleTransport.REQUIRED_PERMISSIONS)
        // La base SQLite ouverte ici, sur le fil principal : son premier appel natif depuis un fil de Room arrêterait le
        // processus (« Class not found: java/nio/… »). Les thés sont ajoutés après le premier dessin, pour la même raison.
        app.container.database.openHelper.writableDatabase
        // Même chose pour le moteur graphique natif : sa première lecture de tampon (java.nio) et son premier décodage
        // d'image se font ici, sur le fil principal, avant que les photos ne se décodent sur un autre fil.
        compose.runOnUiThread {
            Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(java.nio.ByteBuffer.allocate(4))
            File(System.getProperty("user.home"), "work/tea-db-ref/docs/assets/photos/catalogue/green-gunpowder.webp")
                .takeIf { it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.path) }
        }
        var lastTea = 0L
        val connectee = MachineState(name = "Maker One", address = "AA:BB:CC:DD:EE:FF", connection = MachineState.Connection.CONNECTED, status = 1, subStatus = 0, firmware = "011126-3")
        val stills = listOf<Pair<String, @Composable () -> Unit>>(
            "minuteur-infuser" to { ManualBrewScreen(connected = true) },
            "minuteur-programmer" to {
                Box(Modifier.fillMaxSize().background(Infusion.colors.card)) {
                    TimerSheetContent("Gunpowder", 85, 250, 120, dose = "3 g de thé", onConfirm = { _, _ -> })
                }
            },
            "accueil-minuteur" to {
                Box(Modifier.onGloballyPositioned { blocBounds = it.boundsInWindow() }.padding(18.dp)) {
                    Bloc(
                        stringResource(R.string.home_connected, MachineTexts.status(MachineTexts.ALARM_TIMER).asString()),
                        timer = ScheduledBrew("Gunpowder", 85, 250, 120, 1L, 7, 0, TimerPlan.startAt(now, 7, 0)), clock = now,
                    )
                }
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
            // Réglage refusé par la machine : la fenêtre d'infusion propose « Modifier le thé ».
            "infusion-refusee" to {
                BrewOverlay(
                    session = BrewSession(
                        "Gunpowder", 85, 250, 120, teaId = 1L, commandSent = true, finished = true,
                        problem = fr.theworms.infusion.ble.BrewProblem.REFUSED, error = fr.theworms.infusion.text.text(R.string.brew_refused),
                    ),
                    machine = connectee, onStop = {}, onRetry = {}, onEdit = {}, onClose = {},
                )
            },
            // En dernier, l'app entière (les photos des thés se décodent hors du fil principal).
            "accueil" to {
                InfusionAppUi(app.container, fr.theworms.infusion.data.AppSettings(theme = ThemeMode.LIGHT, accent = Accent.SAUGE, navDisplay = NavDisplay.ICONS, lastTeaId = lastTea))
            },
        )
        compose.setContent {
            InfusionTheme(theme = ThemeMode.LIGHT, accent = Accent.SAUGE, navDisplay = NavDisplay.ICONS) {
                Box(Modifier.fillMaxSize().background(Infusion.colors.background)) { key(current) { stills[current].second() } }
            }
        }
        compose.waitForIdle()
        save(shot(bloc = false), File(out, "${stills[0].first}.png"))
        icones(app)
        lastTea = theDeThib(app)
        stills.forEachIndexed { index, (name, _) ->
            current = index
            compose.waitForIdle()
            if (name == "accueil") montrer(app, connectee)
            save(shot(bloc = name.startsWith("accueil-")), File(out, "$name.png"))
        }
        // L'app entière, parcourue comme par un utilisateur.
        // La pastille de l'en-tête dans ses états (découpée ensuite).
        val bluetoothOff = MachineState(name = "Maker One", address = "AA:BB:CC:DD:EE:FF", connection = MachineState.Connection.OFFLINE)
        listOf(
            "pastille-connectee" to connectee,
            "pastille-connexion" to connectee.copy(connection = MachineState.Connection.CONNECTING, status = null, subStatus = null),
            // Bluetooth du téléphone coupé (c'est ce que voit l'environnement de test, sans Bluetooth).
            "pastille-bluetooth-coupe" to bluetoothOff,
        ).forEach { (name, state) -> montrer(app, state); save(shot(bloc = false), File(out, "$name.png")) }
        montrer(app, connectee)
        // L'onglet Infuser (réglages à la main), machine connectée.
        onglet(R.string.tab_brew); save(shot(bloc = false), File(out, "app-infuser.png"))
        onglet(R.string.tab_home)
        // Fiche d'un thé (depuis les favoris de l'accueil), liste des thés, modification d'un thé.
        compose.onAllNodesWithText("Gunpowder")[0].performClick(); compose.waitForIdle(); Thread.sleep(300); compose.waitForIdle()
        save(shot(bloc = false), File(out, "app-fiche.png"))
        retour(); onglet(R.string.tab_teas); save(shot(bloc = false), File(out, "app-thes.png"))
        compose.onAllNodesWithText("Gunpowder")[0].performClick(); compose.waitForIdle(); Thread.sleep(300); compose.waitForIdle()
        save(shot(bloc = false), File(out, "app-modifier.png"))
        // Onglet Machine : la machine et ses thés, puis ses réglages et les options de l'app.
        retour(); onglet(R.string.tab_machine); save(shot(bloc = false), File(out, "app-machine.png"))
        // Défiler jusqu'à un titre plus bas amène le précédent en haut de l'écran.
        compose.onNodeWithText(app.getString(R.string.options_title)).performScrollTo(); compose.waitForIdle()
        save(shot(bloc = false), File(out, "app-reglages.png"))
        compose.onNodeWithText(app.getString(R.string.updates_title)).performScrollTo(); compose.waitForIdle()
        save(shot(bloc = false), File(out, "app-options.png"))
        // « Infuser » grisé, machine hors de portée : la raison sous le bouton.
        montrer(app, bluetoothOff); onglet(R.string.tab_brew); save(shot(bloc = false), File(out, "app-infuser-grise.png"))
        // Pas encore de machine : l'onglet Machine invite à l'associer.
        montrer(app, MachineState()); onglet(R.string.tab_machine)
        // Remonté en haut de l'onglet (il garde sa position d'avant) : la carte « Associer la machine ».
        compose.onAllNodes(hasScrollAction())[0].performTouchInput { repeat(4) { swipeDown() } }; compose.waitForIdle()
        save(shot(bloc = false), File(out, "app-a-associer.png"))
    }

    /** L'état de machine montré par l'app, l'écran relu. */
    private fun montrer(app: fr.theworms.infusion.InfusionApp, state: MachineState) {
        Thread.sleep(200)
        compose.waitForIdle()
        app.container.machine.showForCapture(state)
        compose.waitForIdle()
        Thread.sleep(200)
        compose.waitForIdle()
    }

    /** Retour arrière (la fiche et la modification d'un thé n'ont pas la barre des onglets). */
    private fun retour() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle(); Thread.sleep(300); compose.waitForIdle()
    }

    /** Un appui sur un onglet du bas (nommé pour le lecteur d'écran), puis l'écran relu. */
    private fun onglet(label: Int) {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<fr.theworms.infusion.InfusionApp>()
        compose.onNodeWithContentDescription(app.getString(label)).performClick()
        compose.waitForIdle(); Thread.sleep(300); compose.waitForIdle()
    }

    /** Les icônes de l'app, dans la couleur de l'accent (repères du wiki) ; l'icône de l'app, ronde, pour le README. */
    private fun icones(app: fr.theworms.infusion.InfusionApp) = compose.runOnUiThread {
        val icon = requireNotNull(app.getDrawable(R.mipmap.ic_launcher))
        val bmp = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        canvas.clipPath(android.graphics.Path().apply { addCircle(216f, 216f, 216f, android.graphics.Path.Direction.CW) })
        icon.setBounds(0, 0, 432, 432)
        icon.draw(canvas)
        save(bmp, File(out, "icone.png"))
        val dir = File(out, "icones").apply { mkdirs() }
        listOf(
            "feuille" to R.drawable.ic_leaf, "tasse" to R.drawable.ic_cup, "horloge" to R.drawable.ic_clock, "machine" to R.drawable.ic_machine,
            "goutte" to R.drawable.ic_drop, "telecharger" to R.drawable.ic_download, "bluetooth" to R.drawable.ic_bluetooth, "reglages" to R.drawable.ic_sliders,
            "alerte" to R.drawable.ic_warn, "synchro" to R.drawable.ic_sync, "photo" to R.drawable.ic_photo, "temperature" to R.drawable.ic_temp,
            "lecture" to R.drawable.ic_play, "recherche" to R.drawable.ic_search, "nuage" to R.drawable.ic_cloud, "crayon" to R.drawable.ic_pen,
        ).forEach { (name, id) ->
            val d = requireNotNull(app.getDrawable(id)).mutate()
            d.setTint(0xFF5B7A45.toInt())
            val b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            d.setBounds(8, 8, 88, 88)
            d.draw(android.graphics.Canvas(b))
            save(b, File(dir, "$name.png"))
        }
    }

    /**
     * Les thés de la capture, avec les photos de Thib publiées dans la Théothèque (CC BY 4.0) : la copie locale de
     * tea-db (si elle est là). Rend l'id du dernier thé infusé (« Refaire »).
     */
    private fun theDeThib(app: fr.theworms.infusion.InfusionApp): Long {
        val dao = app.container.database.teas()
        fun photo(id: String) = File(System.getProperty("user.home"), "work/tea-db-ref/docs/assets/photos/catalogue/$id.webp").takeIf { it.exists() }
            ?.let { src -> File(app.filesDir, "photos/$id.webp").also { it.parentFile?.mkdirs(); src.copyTo(it, overwrite = true) }.path }
        return kotlinx.coroutines.runBlocking {
            listOf(
                Tea(name = "Dian Hong", type = TeaType.BLACK, origin = "Chine (Yunnan)", temperature = 100, waterMl = 250, steepSeconds = 240, favorite = true,
                    photoPath = photo("black-dian-hong"), catalogId = "black-dian-hong", onMachine = true, machineSlot = 1, synced = true,
                    notes = "3 g de thé pour 250 ml. Thé noir du Yunnan, à grandes feuilles et nombreux bourgeons dorés. Liqueur rouge orangé, douce et ronde, aux notes de malt, de miel et de patate douce, très peu amère."),
                Tea(name = "Gunpowder", type = TeaType.GREEN, origin = "Chine (Zhejiang)", temperature = 85, waterMl = 250, steepSeconds = 120, favorite = true,
                    photoPath = photo("green-gunpowder"), catalogId = "green-gunpowder", onMachine = true, machineSlot = 2, synced = true,
                    notes = "3 g de thé pour 250 ml. Thé vert roulé en petites billes serrées qui s'ouvrent à l'infusion. Tasse corsée et légèrement fumée ; c'est la base du thé à la menthe marocain."),
                Tea(name = "Thé noir chai", type = TeaType.BLACK, origin = "Inde", temperature = 95, waterMl = 250, steepSeconds = 210, favorite = true,
                    photoPath = photo("black-the-noir-chai"), catalogId = "black-the-noir-chai",
                    notes = "3 g de thé pour 250 ml. Thé noir corsé mélangé à des épices (cardamome, cannelle, gingembre, clou de girofle, poivre)."),
                Tea(name = "Maté citron", type = TeaType.HERBAL, origin = "Amérique du Sud", temperature = 80, waterMl = 250, steepSeconds = 300, favorite = true,
                    photoPath = photo("herbal-mate-citron"), catalogId = "herbal-mate-citron",
                    notes = "3,5 g pour 250 ml. Maté aromatisé au citron. Infusion végétale et vive, qui contient de la théine."),
                Tea(name = "Thé vert au litchi", type = TeaType.GREEN, temperature = 80, waterMl = 250, steepSeconds = 180,
                    photoPath = photo("green-the-vert-au-litchi"), catalogId = "green-the-vert-au-litchi", onMachine = true, machineSlot = 3, synced = false,
                    notes = "3,5 g de thé pour 250 ml. Thé vert aromatisé au litchi. Tasse fruitée et florale, douce."),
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
