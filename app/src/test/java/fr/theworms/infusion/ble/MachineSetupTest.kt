package fr.theworms.infusion.ble

import android.app.Application
import fr.theworms.infusion.data.Tea
import fr.theworms.infusion.data.TeaDao
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/** Langue et unités écrites sur une machine qui ne répond pas à la lecture de ses réglages (42), comme la machine simulée. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MachineSetupTest {
    private fun tea(slot: Int, synced: Boolean) =
        Tea(name = "Thé $slot", temperature = 80, waterMl = 250, steepSeconds = 90, onMachine = true, machineSlot = slot, synced = synced)

    private fun TestScope.controller(machine: FakeMachine, onMachine: List<Tea>, settings: FakeSettings = FakeSettings()) = MachineController(
        machine, settings,
        Proxy.newProxyInstance(TeaDao::class.java.classLoader, arrayOf(TeaDao::class.java)) { _, m, _ -> if (m.name == "onMachine") onMachine else Unit } as TeaDao,
        backgroundScope, resolve = { "" }, clock = { currentTime },
    )

    /** FF 08 44 langue unités heure préréglages somme. */
    private fun FakeMachine.setupFrame() = sent(44).single().map { it.toInt() }.let { Triple(it[3], it[4], it[6]) }

    /** Trois préréglages écrits par la dernière synchronisation. */
    private fun settings(presets: Int? = null) = FakeSettings().apply { settings.value = settings.value.copy(machinePresets = presets) }

    @Test fun `machine muette - la langue change, le nombre de préréglages reste celui que l'app a écrit`() = runTest {
        // Rien à voir avec la liste : tous les thés modifiés depuis l'envoi, un refusé, aucun, ou plus de thés que de préréglages.
        for ((written, list) in listOf(3 to listOf(tea(1, false), tea(2, false), tea(3, false)), 4 to listOf(tea(1, true), tea(5, false)), 0 to emptyList(), 2 to List(5) { tea(it + 1, true) })) {
            val m = FakeMachine(); val s = settings(written); val c = controller(m, list, s); runCurrent()
            c.changeSetup(language = MachineLanguage.DE)
            assertEquals(Triple(2, 1, written), m.setupFrame())
            assertEquals(written, s.settings.value.machinePresets)
        }
    }

    @Test fun `machine muette, jamais synchronisée - tous ses préréglages restent, même si trois ont été lus`() = runTest {
        for (list in listOf(emptyList(), listOf(tea(1, true), tea(2, true), tea(3, true)))) {
            val m = FakeMachine(); val s = settings(); val c = controller(m, list, s); runCurrent()
            c.changeSetup(language = MachineLanguage.EN)
            assertEquals(Triple(0, 1, 10), m.setupFrame())
            assertEquals(10, s.settings.value.machinePresets)
        }
    }

    @Test fun `langue écrite sans confirmation - l'écran reste « inconnu », on peut recommencer`() = runTest {
        val m = FakeMachine(); val c = controller(m, emptyList()); runCurrent()
        c.changeSetup(language = MachineLanguage.DE)
        assertEquals(2, c.state.value.setup?.languageCode)
        assertTrue(c.state.value.setupUnconfirmed)
    }

    @Test fun `app quittée pendant la connexion - les réglages sont demandés au retour`() = runTest {
        val m = FakeMachine().apply { subscribeMs = 500 }; val c = controller(m, emptyList()); runCurrent()
        c.onForeground(); advanceTimeBy(200); c.onBackground(); advanceTimeBy(10_000)
        assertFalse("jamais demandés", c.state.value.setupAsked)
        assertEquals(0, m.sent(42).size)
        m.subscribeMs = 0
        c.onForeground(); while (!c.state.value.connected) advanceTimeBy(50)
        advanceTimeBy(5_000)
        assertEquals(1, m.sent(42).size)
        assertTrue(c.state.value.setupAsked)
    }

    @Test fun `réglages demandés - dit seulement après la réponse ou son attente`() = runTest {
        val m = FakeMachine(); val c = controller(m, emptyList()); runCurrent()
        assertFalse(c.state.value.setupAsked)
        c.onForeground()
        while (!c.state.value.connected) advanceTimeBy(50)
        assertFalse("lecture en cours : la langue de l'écran n'est pas encore « inconnue »", c.state.value.setupAsked)
        advanceTimeBy(3_000)
        assertTrue(c.state.value.setupAsked)
        assertNull(c.state.value.setup)
    }
}
