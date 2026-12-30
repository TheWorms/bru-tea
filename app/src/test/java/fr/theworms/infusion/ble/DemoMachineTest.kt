package fr.theworms.infusion.ble

import android.app.Application
import fr.theworms.infusion.R
import fr.theworms.infusion.data.AppSettings
import fr.theworms.infusion.data.Tea
import fr.theworms.infusion.data.TeaDao
import fr.theworms.infusion.text.text
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.ZoneId
import java.time.ZonedDateTime

private const val REAL = "AA:BB:CC:DD:EE:FF"

/** Démonstration sans machine : ni autorisation, ni Bluetooth, et rien n'en reste quand on la quitte. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DemoMachineTest {
    private val evening = ZonedDateTime.of(2026, 12, 30, 22, 0, 0, 0, ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val calls = mutableListOf<String>()
    private val teas = Proxy.newProxyInstance(TeaDao::class.java.classLoader, arrayOf(TeaDao::class.java)) { _, m, _ -> calls += m.name; if (m.name == "onMachine") emptyList<Tea>() else Unit } as TeaDao

    /** Téléphone sans autorisation ni Bluetooth, et aucune machine associée. */
    private inner class Setting(scope: TestScope, val settings: FakeSettings = FakeSettings().also { it.settings.value = AppSettings() }) {
        private val bus = MachineBus()
        /** La vraie machine, jointe par le Bluetooth du téléphone. */
        val ble = FakeMachine(bus).also { it.allowed = false; it.bluetoothOn.value = false }
        private val clock = { evening + scope.currentTime }
        private val demo = DemoMachine(bus, scope.backgroundScope, { "Démonstration" }, { MachineSetup(1, true, 0, 10) }, { settings.scheduledBrew.value }, clock)
        val machine = MachineController(MachineSwitch(ble, demo, bus), settings, teas, scope.backgroundScope, resolve = { "" }, clock = clock)
    }

    private fun TestScope.demo(s: Setting) {
        runCurrent()
        s.machine.onForeground()
        s.machine.startDemo()
        advanceTimeBy(5_000)
    }

    @Test fun `sans autorisation ni Bluetooth, la démonstration se connecte`() = runTest {
        val s = Setting(this)
        demo(s)
        assertTrue(s.machine.state.value.connected)
        assertTrue(s.machine.state.value.demo)
        assertEquals("Démonstration", s.machine.state.value.name)
        assertNull(s.machine.state.value.problem)
        assertEquals(DEMO_ADDRESS, s.settings.settings.value.machineAddress)
        assertEquals(0, s.ble.connections)
        assertTrue(s.ble.written.isEmpty())
    }

    @Test fun `une infusion demande une tasse, dure 20 secondes et finit`() = runTest {
        val s = Setting(this)
        demo(s)
        assertNull(s.machine.brew("Sencha", 80, 250, 240, 3L))
        assertEquals(DEMO_STEEP_SECONDS, s.machine.brew.value!!.steepSeconds)
        runCurrent()
        assertEquals(AlertKind.CUP, MachineTexts.alert(s.machine.state.value.status, s.machine.state.value.subStatus)?.kind)
        advanceTimeBy(13_000)
        assertEquals(BrewPhase.STEEPING, s.machine.brew.value!!.phase)
        advanceTimeBy(27_000)
        assertTrue(s.machine.brew.value!!.finished)
        assertNull(s.machine.brew.value!!.problem)
        // La suivante demande de l'eau.
        s.machine.closeBrew()
        advanceTimeBy(10_000)
        assertNull(s.machine.brew("Sencha", 80, 250, 240, 3L))
        runCurrent()
        assertEquals(AlertKind.WATER, MachineTexts.alert(s.machine.state.value.status, s.machine.state.value.subStatus)?.kind)
    }

    @Test fun `arrêter une infusion de démonstration`() = runTest {
        val s = Setting(this)
        demo(s)
        s.machine.brew("Sencha", 80, 250, 240, 3L)
        advanceTimeBy(15_000)
        s.machine.cancelBrew()
        advanceTimeBy(5_000)
        assertEquals(BrewRules.StopCheck.STOPPED, s.machine.brew.value!!.stopCheck)
    }

    @Test fun `le minuteur part à l'heure et s'annule`() = runTest {
        val s = Setting(this)
        demo(s)
        assertNull(s.machine.scheduleBrew("Sencha", 80, 250, 90, 3L, 22, 5))
        assertNotNull(s.settings.scheduledBrew.value)
        assertEquals(MachineTexts.ALARM_TIMER, s.machine.state.value.status)
        advanceTimeBy(5 * 60_000L)
        assertEquals("Sencha", s.machine.brew.value?.name)
        assertEquals(DEMO_STEEP_SECONDS, s.machine.brew.value?.steepSeconds)
        assertNull(s.settings.scheduledBrew.value)
        advanceTimeBy(60_000)
        assertTrue(s.machine.brew.value!!.finished)
        s.machine.closeBrew()
        assertNull(s.machine.scheduleBrew("Sencha", 80, 250, 90, 3L, 23, 0))
        assertEquals(text(R.string.timer_cancelled), s.machine.cancelSchedule())
        assertNull(s.settings.scheduledBrew.value)
    }

    @Test fun `app rouverte - la démonstration revient, avec son minuteur`() = runTest {
        val settings = FakeSettings().also {
            it.settings.value = AppSettings(machineAddress = DEMO_ADDRESS, machineBleName = "Démonstration")
            it.scheduledBrew.value = ScheduledBrew("Sencha", 80, 250, 90, 3L, 23, 0, evening + 3_600_000L)
        }
        val s = Setting(this, settings)
        runCurrent()
        s.machine.onForeground()
        advanceTimeBy(5_000)
        assertTrue(s.machine.state.value.connected)
        assertEquals(MachineTexts.ALARM_TIMER, s.machine.state.value.status)
        assertFalse(s.machine.timerGone.value)
    }

    @Test fun `quitter la démonstration ne laisse rien`() = runTest {
        val s = Setting(this)
        demo(s)
        s.machine.brew("Sencha", 80, 250, 240, 3L)
        assertEquals(3L, s.settings.settings.value.lastTeaId)
        s.machine.cancelBrew()
        advanceTimeBy(5_000)
        s.machine.scheduleBrew("Sencha", 80, 250, 90, 3L, 23, 0)
        calls.clear()
        assertNull(s.machine.leaveDemo())
        advanceTimeBy(60_000)
        assertEquals(MachineState.Connection.NONE, s.machine.state.value.connection)
        assertEquals("", s.settings.settings.value.machineAddress)
        assertNull(s.settings.scheduledBrew.value)
        assertEquals(0L, s.settings.settings.value.lastTeaId)
        assertTrue("forgetMachineSync" in calls)
        // Et elle repart à neuf.
        s.machine.startDemo()
        advanceTimeBy(5_000)
        assertEquals(MachineTexts.STANDBY, s.machine.state.value.status)
    }

    @Test fun `Bluetooth coupé pendant la démonstration - rien ne change`() = runTest {
        val s = Setting(this)
        demo(s)
        s.ble.bluetoothOn.value = true
        runCurrent()
        s.ble.bluetoothOn.value = false
        advanceTimeBy(10_000)
        assertTrue(s.machine.state.value.connected)
        assertEquals(0, s.ble.connections)
    }

    @Test fun `associer la vraie machine depuis la démonstration`() = runTest {
        val s = Setting(this)
        demo(s)
        s.machine.scheduleBrew("Sencha", 80, 250, 90, 3L, 23, 0)
        s.machine.cancelSchedule()
        s.machine.clearTimerMessage()
        s.machine.brew("Sencha", 80, 250, 240, 3L)
        s.ble.allowed = true
        s.ble.bluetoothOn.value = true
        calls.clear()
        s.machine.startPairing(FoundMachine(REAL, "BRU Machine", -50, false))
        advanceTimeBy(60_000)
        assertTrue(s.machine.state.value.connected)
        assertFalse(s.machine.state.value.demo)
        assertEquals(REAL, s.settings.settings.value.machineAddress)
        // Ni infusion ni minuteur de la démonstration ; les thés ne sont pas sur cette machine-là.
        assertNull(s.machine.brew.value)
        assertNull(s.machine.timerMessage.value)
        assertTrue("forgetMachineSync" in calls)
        assertTrue(s.ble.sent(MakerOneProtocol.BREW).isEmpty())
        assertEquals(MachineTexts.STANDBY, s.machine.state.value.status)
        // Une infusion y garde sa vraie durée.
        s.machine.brew("Sencha", 80, 250, 240, 3L)
        assertEquals(240, s.machine.brew.value!!.steepSeconds)
        assertEquals(1, s.ble.sent(MakerOneProtocol.BREW).size)
    }

    @Test fun `association ratée depuis la démonstration - elle revient`() = runTest {
        val s = Setting(this)
        demo(s)
        s.ble.allowed = true
        s.ble.bluetoothOn.value = true
        s.ble.reachable = false
        s.machine.startPairing(FoundMachine(REAL, "BRU Machine", -50, false))
        advanceTimeBy(60_000)
        assertNotNull(s.machine.pairingFailure.value)
        assertTrue(s.machine.state.value.connected)
        assertTrue(s.machine.state.value.demo)
    }

    @Test fun `réglages de la démonstration jamais repris par la vraie machine`() = runTest {
        val s = Setting(this)
        demo(s)
        assertEquals(10, s.machine.state.value.setup?.presets)
        // Aucun thé sur la machine : la synchronisation y met zéro préréglage.
        s.machine.syncPresets()
        assertEquals(0, s.machine.state.value.setup?.presets)
        s.ble.allowed = true
        s.ble.bluetoothOn.value = true
        s.machine.startPairing(FoundMachine(REAL, "BRU Machine", -50, false))
        advanceTimeBy(60_000)
        assertTrue(s.machine.state.value.connected)
        // Celle-ci ne dit pas ses réglages.
        assertNull(s.machine.state.value.setup)
        s.machine.changeSetup(metric = false)
        assertEquals(10, s.ble.sent(MakerOneProtocol.SETUP_WRITE).last()[6].toInt())
    }

    @Test fun `quitter la démonstration pendant l'association de la vraie machine - la vraie reste`() = runTest {
        val s = Setting(this)
        demo(s)
        s.ble.allowed = true
        s.ble.bluetoothOn.value = true
        s.ble.subscribeMs = 20_000
        s.machine.startPairing(FoundMachine(REAL, "BRU Machine", -50, false))
        advanceTimeBy(5_000)
        assertNull(s.machine.leaveDemo())
        advanceTimeBy(30_000)
        assertTrue(s.machine.state.value.connected)
        assertEquals(REAL, s.machine.state.value.address)
        assertEquals(REAL, s.settings.settings.value.machineAddress)
    }

    @Test fun `l'infusion de démonstration se tait pendant l'association de la vraie machine`() = runTest {
        val s = Setting(this)
        demo(s)
        s.machine.brew("Sencha", 80, 250, 240, 3L)
        advanceTimeBy(1_000)
        s.ble.allowed = true
        s.ble.bluetoothOn.value = true
        s.ble.subscribeMs = 20_000
        s.ble.screen = MachineTexts.BLUETOOTH_MENU to 0
        s.machine.startPairing(FoundMachine(REAL, "BRU Machine", -50, false))
        repeat(19) { advanceTimeBy(1_000); assertNull(s.machine.state.value.status) }
        advanceTimeBy(10_000)
        assertTrue(s.machine.state.value.connected)
        assertEquals(3, s.ble.sent(MakerOneProtocol.BUTTON).size)
    }

    @Test fun `Bluetooth coupé pendant l'association de la vraie machine - la démonstration revient`() = runTest {
        val s = Setting(this)
        demo(s)
        s.ble.allowed = true
        s.ble.bluetoothOn.value = true
        runCurrent()
        s.ble.subscribeMs = 20_000
        s.machine.startPairing(FoundMachine(REAL, "BRU Machine", -50, false))
        advanceTimeBy(2_000)
        s.ble.bluetoothOn.value = false
        runCurrent()
        assertFalse(s.machine.state.value.connected)
        assertTrue(s.ble.link.value !is Link.Ready)
        advanceTimeBy(60_000)
        assertTrue(s.machine.state.value.connected)
        assertTrue(s.machine.state.value.demo)
    }

    @Test fun `stockage plein - la démonstration reste, et l'app le dit`() = runTest {
        val s = Setting(this)
        demo(s)
        s.settings.stuck = true
        assertEquals(text(R.string.msg_error), s.machine.leaveDemo())
        assertTrue(s.machine.state.value.connected)
        assertTrue(s.machine.state.value.demo)
    }
}
