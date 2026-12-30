package fr.theworms.infusion.launcher

import android.app.Application
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import fr.theworms.infusion.R
import fr.theworms.infusion.ble.BrewPhase
import fr.theworms.infusion.ble.BrewProblem
import fr.theworms.infusion.ble.BrewRules
import fr.theworms.infusion.ble.BrewSession
import fr.theworms.infusion.ble.ScheduledBrew
import fr.theworms.infusion.data.Tea
import fr.theworms.infusion.text.text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Ce que montre le widget, et quand il doit changer tout seul. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "fr-w412dp-h915dp-420dpi")
class LauncherTest {
    private val now = 1_800_000_000_000L
    private val tea = Tea(id = 3, name = "Sencha", temperature = 80, waterMl = 250, steepSeconds = 90)
    private val timer = ScheduledBrew("Assam", 95, 250, 240, 4L, 7, 5, now + 3_600_000L)
    private val steeping = BrewSession("Sencha", 80, 250, 90, phase = BrewPhase.STEEPING, accepted = true, acceptedAt = now - 40_000L, steepStartedAt = now - 30_000L)

    private fun data(brew: BrewSession? = null, timer: ScheduledBrew? = null, last: Tea? = tea, over: Long = 0L) = TileData(brew, null, timer, last, true, over)

    @Test fun `dernier thé, minuteur, infusion - le plus pressé d'abord`() {
        assertEquals(WidgetFace.Empty, data(last = null).face(now))
        assertEquals("Sencha", (data().face(now) as WidgetFace.Repeat).name)
        assertEquals(WidgetFace.Timer("Assam", 7, 5), data(timer = timer).face(now))
        assertEquals(WidgetFace.Brewing("Sencha", BrewPhase.STEEPING, now + 60_000L, null), data(steeping, timer).face(now))
    }

    @Test fun `ce qui change avec l'heure`() {
        assertEquals(0L, data().changesAt(now))
        assertEquals(timer.startAt, data(timer = timer).changesAt(now))
        // Heure du minuteur passée : le dernier thé revient.
        assertTrue(data(timer = timer).face(timer.startAt) is WidgetFace.Repeat)
        // Fin du décompte, puis l'étape seule, jusqu'à l'échéance de l'infusion au plus tard.
        assertEquals(now + 60_000L, data(steeping).changesAt(now))
        val later = now + 61_000L
        assertEquals(0L, (data(steeping).face(later) as WidgetFace.Brewing).endsAt)
        assertEquals(steeping.deadline, data(steeping).changesAt(later))
        // « Thé prêt » pendant un quart d'heure, même fenêtre laissée ouverte.
        val done = data(steeping.copy(finished = true, phase = BrewPhase.DONE), over = now)
        assertEquals(WidgetFace.Over("Sencha", R.string.widget_ready), done.face(now))
        assertEquals(now + TileData.OVER_MS, done.changesAt(now))
        assertTrue(done.face(now + TileData.OVER_MS) is WidgetFace.Repeat)
        assertEquals(0L, done.changesAt(now + TileData.OVER_MS))
        assertEquals(WidgetFace.Over("Sencha", R.string.widget_stopped), data(steeping.copy(finished = true, problem = BrewProblem.MACHINE_ERROR), over = now).face(now))
    }

    @Test fun `raccourcis - seulement les actions connues`() {
        assertEquals(LaunchAsk.REPEAT, LaunchAsk.of("fr.theworms.infusion.REFAIRE"))
        assertEquals(LaunchAsk.MANUAL, LaunchAsk.of("fr.theworms.infusion.MANUEL"))
        assertNull(LaunchAsk.of("android.intent.action.MAIN"))
        assertNull(LaunchAsk.of(null))
    }

    private fun show(face: WidgetFace): View {
        val context = ApplicationProvider.getApplicationContext<Application>()
        return LauncherTiles.views(context, face).apply(context, FrameLayout(context))
    }

    private fun View.label(id: Int) = findViewById<TextView>(id).takeIf { it.visibility == View.VISIBLE }?.text?.toString()

    @Test fun `widget dessiné dans chaque cas`() {
        show(data().face(now)).run {
            assertEquals("Dernier thé", label(R.id.widget_label)); assertEquals("Sencha", label(R.id.widget_title))
            assertEquals("80 °C · 250 ml · 1:30", label(R.id.widget_detail)); assertEquals("Refaire", label(R.id.widget_repeat)); assertNull(label(R.id.widget_countdown))
        }
        show(data(timer = timer).face(now)).run { assertEquals("Départ à 7:05", label(R.id.widget_detail)); assertNull(label(R.id.widget_repeat)) }
        show(WidgetFace.Brewing("Sencha", BrewPhase.STEEPING, System.currentTimeMillis() + 60_000L, null)).run {
            assertEquals(View.VISIBLE, findViewById<View>(R.id.widget_countdown).visibility); assertNull(label(R.id.widget_repeat))
        }
        // La machine demande quelque chose : c'est ce qui compte, pas le décompte.
        show(WidgetFace.Brewing("Sencha", BrewPhase.FILLING, System.currentTimeMillis() + 60_000L, text(R.string.alert_water_title))).run { assertNull(label(R.id.widget_countdown)) }
        show(WidgetFace.Empty).run { assertNull(label(R.id.widget_detail)); assertNull(label(R.id.widget_repeat)) }
    }

    @Test fun `« arrêtée » seulement si la machine l'a montré`() {
        fun label(check: BrewRules.StopCheck?) = (data(steeping.copy(finished = true, problem = BrewProblem.STOPPED, stopCheck = check), over = now).face(now) as WidgetFace.Over).label
        assertEquals(R.string.widget_stop_sent, label(null))
        assertEquals(R.string.widget_stop_sent, label(BrewRules.StopCheck.UNKNOWN))
        assertEquals(R.string.widget_still_brewing, label(BrewRules.StopCheck.STILL_BREWING))
        assertEquals(R.string.widget_stopped, label(BrewRules.StopCheck.STOPPED))
        assertEquals(WidgetFace.Over("Sencha", R.string.overlay_no_answer), data(steeping.copy(finished = true, problem = BrewProblem.NO_ANSWER), over = now).face(now))
    }

    @Test fun `infusion reprise après un échec - « Thé prêt » compte à partir de sa vraie fin`() {
        val done = steeping.copy(finished = true)
        val failed = TileData.nextOver(0L to 0L, done, now)
        assertEquals(done.id to now, failed)
        assertEquals(failed, TileData.nextOver(failed, done, now + 5_000))
        assertEquals(failed, TileData.nextOver(failed, null, now + 5_000))
        val again = TileData.nextOver(failed, steeping, now + 60_000)
        assertEquals(done.id to now + 960_000, TileData.nextOver(again, done, now + 960_000))
    }
}
