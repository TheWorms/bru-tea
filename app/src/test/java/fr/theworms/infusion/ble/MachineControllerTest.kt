package fr.theworms.infusion.ble

import android.app.Application
import fr.theworms.infusion.R
import fr.theworms.infusion.data.AppSettings
import fr.theworms.infusion.data.MachineSettings
import fr.theworms.infusion.data.TeaDao
import fr.theworms.infusion.text.UiText
import fr.theworms.infusion.text.text
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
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
import java.io.IOException
import java.lang.reflect.Proxy
import java.time.ZoneId
import java.time.ZonedDateTime

private const val ADDRESS = "AA:BB:CC:DD:EE:FF"
private const val OTHER = "11:22:33:44:55:66"

/** Une Maker One simulée : elle répond aux trames comme la vraie, et peut se taire ou refuser. */
internal class FakeMachine(bus: MachineBus = MachineBus()) : MachineTransport {
    override val link = bus.link
    override val incoming = bus.incoming
    override val bluetoothOn = MutableStateFlow(true)
    override val keyMissing = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** État et sous-état affichés. */
    var screen = MachineTexts.STANDBY to 0
    /** Relève d'état : muette quand c'est faux. */
    var answersStatus = true
    var answersBrew = true
    /** « Annuler » : l'appui sur le bouton droit quitte l'écran « minuteur », pour celui-ci. */
    var takesCancel = true
    var afterCancel = MachineTexts.STANDBY to 0
    /** Se tait dès qu'elle a accepté une infusion ou un minuteur. */
    var mutedByBrew = false
    /** Durée de l'abonnement (fenêtre d'appairage d'Android), puis son résultat. */
    var subscribeMs = 0L
    var subscribed = WriteResult.OK as WriteResult
    var clockWrites = true
    /** Écran après un ordre d'arrêt. */
    var afterStop = MachineTexts.STANDBY to 0
    /** Connexions ratées avant la première réussie. */
    var failures = 0
    var connections = 0
    var reachable = true
    val written = mutableListOf<ByteArray>()

    fun sent(code: Int) = written.filter { (it[2].toInt() and 0xFF) == code }

    var allowed = true
    override fun hasPermissions() = allowed
    override fun isBluetoothOn() = bluetoothOn.value
    override fun isBonded(address: String) = true
    override fun scan(): Flow<FoundMachine> = emptyFlow()

    override suspend fun connect(address: String): Boolean {
        connections++
        if (!reachable || !bluetoothOn.value || failures-- > 0) { link.value = Link.Lost(address, text(R.string.link_no_answer)); return false }
        link.value = Link.Ready(address, "BRU Machine", "290626")
        return true
    }

    override fun disconnect() { link.value = Link.Idle }
    /** Coupée en attendant, elle répond aussitôt, comme la vraie liaison. */
    override suspend fun subscribe(): WriteResult =
        if (subscribeMs > 0 && withTimeoutOrNull(subscribeMs) { link.first { it !is Link.Ready } } != null) WriteResult.Failed else subscribed

    override suspend fun write(frame: ByteArray): WriteResult {
        if (link.value !is Link.Ready) return WriteResult.Failed
        written += frame
        if (!clockWrites && (frame[2].toInt() and 0xFF) == 8) return WriteResult.Failed
        when (frame[2].toInt() and 0xFF) {
            MakerOneProtocol.STATUS_REQUEST -> if (answersStatus) say(MakerOneProtocol.STATUS, screen.first, screen.second)
            MakerOneProtocol.BREW -> {
                screen = if (frame[3].toInt() == MakerOneProtocol.TASK_ALARM) MachineTexts.ALARM_TIMER to 0 else MachineTexts.BREWING to MachineTexts.SUB_FILLING
                if (mutedByBrew) answersStatus = false
                if (answersBrew) say(MakerOneProtocol.RESULT_BREW, 0)
            }
            MakerOneProtocol.CANCEL -> screen = afterStop
            MakerOneProtocol.BUTTON -> { if (takesCancel && screen.first == MachineTexts.ALARM_TIMER) screen = afterCancel; say(MakerOneProtocol.RESULT_CONTROL, 0) }
        }
        return WriteResult.OK
    }

    private fun say(code: Int, vararg values: Int) { incoming.tryEmit(MakerOneProtocol.frame(code, values.map { it.toByte() }.toByteArray())) }
}

/** Réglages en mémoire. */
internal class FakeSettings(timer: ScheduledBrew? = null) : MachineSettings {
    override val settings = MutableStateFlow(AppSettings(machineAddress = ADDRESS, machineName = "Infusion", machineFirmware = "290626"))
    override val scheduledBrew = MutableStateFlow(timer)
    var full = false
    override suspend fun setScheduledBrew(value: ScheduledBrew?) { if (full) throw IOException("plein"); scheduledBrew.value = value }
    /** La machine associée ne s'enregistre plus (stockage plein). */
    var stuck = false
    override suspend fun setMachine(address: String, bleName: String) { if (stuck) throw IOException("plein"); settings.value = settings.value.run { copy(machineAddress = address, machineBleName = bleName, machinePresets = machinePresets.takeIf { machineAddress == address }) } }
    override suspend fun setMachineBleName(name: String) {}
    override suspend fun setMachineName(name: String) {}
    override suspend fun setMachineFirmware(value: String) {}
    override suspend fun setMetric(value: Boolean) {}
    override suspend fun setMachinePresets(value: Int) { settings.value = settings.value.copy(machinePresets = value) }
    override suspend fun setLastBrew(teaId: Long) { settings.value = settings.value.copy(lastTeaId = teaId) }
    override suspend fun installId() = "essai"
}

/** Le contrôleur face à une machine simulée, à l'heure virtuelle des tests : 28/11/2026, 22:00. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MachineControllerTest {
    private val zone = ZoneId.systemDefault()
    private val evening = ZonedDateTime.of(2026, 11, 28, 22, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val seven = ZonedDateTime.of(2026, 11, 29, 7, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val timer = ScheduledBrew("Sencha", 80, 250, 90, 3L, 7, 0, seven)
    private val teas = Proxy.newProxyInstance(TeaDao::class.java.classLoader, arrayOf(TeaDao::class.java)) { _, _, _ -> Unit } as TeaDao

    private fun TestScope.controller(machine: FakeMachine, settings: FakeSettings, start: Long = evening) =
        MachineController(machine, settings, teas, backgroundScope, resolve = { "" }, clock = { start + currentTime })

    private suspend fun MachineController.schedule(hour: Int = 7, minute: Int = 0, waterMl: Int = 250) =
        scheduleBrew("Sencha", 80, waterMl, 90, 3L, hour, minute)

    private fun res(id: Int): UiText = text(id)

    // --- Minuteur : réglage ------------------------------------------------------------------------------------

    @Test fun `minuteur réglé et retenu, avec l'heure de départ`() = runTest {
        val m = FakeMachine(); val s = FakeSettings(); val c = controller(m, s); runCurrent()
        assertNull(c.schedule())
        assertEquals(timer, s.scheduledBrew.value)
        assertEquals(MachineController.TimerOutcome.Set, c.timerOutcome.value)
        val f = m.sent(MakerOneProtocol.BREW).single()
        assertEquals(listOf(2, 7, 0), listOf(f[3].toInt(), f[11].toInt(), f[12].toInt()))
    }

    @Test fun `à deux minutes du départ - accepté, et compté aujourd'hui`() = runTest {
        val m = FakeMachine(); val s = FakeSettings()
        val c = controller(m, s, start = seven - 125_000); runCurrent()
        assertNull(c.schedule())
        assertEquals(seven, s.scheduledBrew.value!!.startAt)
    }

    @Test fun `départ dans moins de deux minutes - refusé, rien n'est envoyé`() = runTest {
        val m = FakeMachine(); val s = FakeSettings()
        val c = controller(m, s, start = seven - 60_000); runCurrent()
        assertEquals(res(R.string.timer_too_soon), c.schedule())
        assertTrue(m.sent(MakerOneProtocol.BREW).isEmpty())
        assertEquals(MachineController.TimerOutcome.Failed(res(R.string.timer_too_soon)), c.timerOutcome.value)
    }

    @Test fun `réponse perdue mais écran « minuteur » - il est réglé`() = runTest {
        val m = FakeMachine().apply { answersBrew = false }; val s = FakeSettings(); val c = controller(m, s); runCurrent()
        assertNull(c.schedule())
        assertNotNull(s.scheduledBrew.value)
    }

    @Test fun `stockage plein après l'accord de la machine - pas d'échec annoncé`() = runTest {
        val m = FakeMachine(); val s = FakeSettings().apply { full = true }; val c = controller(m, s); runCurrent()
        assertNull(c.schedule())
        assertNull(c.operation.value)
    }

    @Test fun `accepté puis machine muette - retenu, et à vérifier sur son écran`() = runTest {
        val m = FakeMachine().apply { mutedByBrew = true }; val s = FakeSettings(); val c = controller(m, s); runCurrent()
        assertEquals(res(R.string.timer_unverified), c.schedule())
        assertEquals(timer, s.scheduledBrew.value)
        assertTrue((c.timerOutcome.value as MachineController.TimerOutcome.Failed).unsure)
    }

    @Test fun `accepté, encore en veille à la première relecture puis muette - retenu, et à vérifier`() = runTest {
        val m = FakeMachine(); val s = FakeSettings(); val c = controller(m, s); runCurrent()
        val job = backgroundScope.launch {
            while (m.screen.first != MachineTexts.ALARM_TIMER) delay(10)
            m.screen = MachineTexts.STANDBY to 0
            delay(700)
            m.answersStatus = false
        }
        assertEquals(res(R.string.timer_unverified), c.schedule())
        assertEquals(timer, s.scheduledBrew.value)
        job.cancel()
    }

    @Test fun `accepté mais un autre écran reste affiché - pas confirmé, rien de retenu`() = runTest {
        val m = FakeMachine(); val s = FakeSettings(); val c = controller(m, s); runCurrent()
        val job = backgroundScope.launch { while (true) { if (m.screen.first == MachineTexts.ALARM_TIMER) m.screen = MachineTexts.STANDBY to 0; delay(10) } }
        assertEquals(res(R.string.timer_not_confirmed), c.schedule())
        assertNull(s.scheduledBrew.value)
        assertFalse((c.timerOutcome.value as MachineController.TimerOutcome.Failed).unsure)
        job.cancel()
    }

    @Test fun `« bonne dégustation » n'est pas une infusion en cours - le minuteur se règle`() = runTest {
        val m = FakeMachine().apply { screen = MachineTexts.BREWING to MachineTexts.SUB_ENJOY }; val s = FakeSettings(); val c = controller(m, s); runCurrent()
        assertNull(c.schedule())
        assertEquals(timer, s.scheduledBrew.value)
    }

    // --- Minuteur : annulation ---------------------------------------------------------------------------------

    @Test fun `après l'appui, un menu ou un avertissement ne veut pas dire « annulé »`() = runTest {
        for (screen in listOf(MachineTexts.MENU, MachineTexts.WARNING)) {
            val m = FakeMachine().apply { this.screen = MachineTexts.ALARM_TIMER to 0; afterCancel = screen to 0 }; val s = FakeSettings(timer); val c = controller(m, s); runCurrent()
            assertEquals(res(R.string.timer_cancel_unverified), c.cancelSchedule())
            assertEquals(timer, s.scheduledBrew.value)
        }
    }

    @Test fun `annulé seulement quand la machine quitte l'écran « minuteur »`() = runTest {
        val m = FakeMachine().apply { screen = MachineTexts.ALARM_TIMER to 0 }; val s = FakeSettings(timer); val c = controller(m, s); runCurrent()
        assertEquals(res(R.string.timer_cancelled), c.cancelSchedule())
        assertNull(s.scheduledBrew.value)
        assertEquals(1, m.sent(MakerOneProtocol.BUTTON).size)
    }

    @Test fun `machine muette - jamais « annulé », le minuteur reste retenu`() = runTest {
        val m = FakeMachine().apply { screen = MachineTexts.ALARM_TIMER to 0; answersStatus = false }; val s = FakeSettings(timer); val c = controller(m, s); runCurrent()
        assertEquals(res(R.string.timer_cancel_unknown), c.cancelSchedule())
        assertEquals(timer, s.scheduledBrew.value)
        assertTrue(m.sent(MakerOneProtocol.BUTTON).isEmpty())
    }

    @Test fun `menu ou avertissement à l'écran - rien n'est envoyé ni oublié`() = runTest {
        for (screen in listOf(MachineTexts.MENU, MachineTexts.WARNING, MachineTexts.LID_REMINDER)) {
            val m = FakeMachine().apply { this.screen = screen to 0 }; val s = FakeSettings(timer); val c = controller(m, s); runCurrent()
            assertEquals(res(R.string.timer_cancel_other), c.cancelSchedule())
            assertEquals(timer, s.scheduledBrew.value)
            assertTrue(m.sent(MakerOneProtocol.BUTTON).isEmpty())
        }
    }

    @Test fun `machine qui infuse déjà - le dire, sans appui de bouton`() = runTest {
        val m = FakeMachine().apply { screen = MachineTexts.BREWING to MachineTexts.SUB_FILLING }; val s = FakeSettings(timer); val c = controller(m, s); runCurrent()
        assertEquals(res(R.string.timer_cancel_brewing), c.cancelSchedule())
        assertTrue(m.sent(MakerOneProtocol.BUTTON).isEmpty())
    }

    @Test fun `annulation refusée par la machine - le minuteur reste`() = runTest {
        val m = FakeMachine().apply { screen = MachineTexts.ALARM_TIMER to 0; takesCancel = false }; val s = FakeSettings(timer); val c = controller(m, s); runCurrent()
        assertEquals(res(R.string.timer_cancel_refused), c.cancelSchedule())
        assertEquals(timer, s.scheduledBrew.value)
    }

    @Test fun `machine en veille - minuteur retiré de l'app, et c'est dit`() = runTest {
        val m = FakeMachine(); val s = FakeSettings(timer); val c = controller(m, s); runCurrent()
        assertEquals(res(R.string.timer_cancel_none), c.cancelSchedule())
        assertNull(s.scheduledBrew.value)
    }

    @Test fun `annulé sur la machine - signalé après deux relevés, pas effacé, et retiré si l'écran revient`() = runTest {
        val m = FakeMachine().apply { screen = MachineTexts.ALARM_TIMER to 0 }; val s = FakeSettings(timer); val c = controller(m, s); runCurrent()
        c.onForeground()
        advanceTimeBy(4_000); assertFalse(c.timerGone.value)
        m.screen = MachineTexts.STANDBY to 0
        advanceTimeBy(7_000); assertTrue(c.timerGone.value)
        assertEquals(timer, s.scheduledBrew.value)
        m.screen = MachineTexts.ALARM_TIMER to 0
        advanceTimeBy(3_500); assertFalse(c.timerGone.value)
    }

    @Test fun `« Infuser » n'écrase pas un minuteur en attente`() = runTest {
        val m = FakeMachine().apply { screen = MachineTexts.ALARM_TIMER to 0 }; val s = FakeSettings(timer); val c = controller(m, s); runCurrent()
        assertEquals(res(R.string.brew_timer_waiting), c.brew("Assam", 95, 250, 180))
        assertTrue(m.sent(MakerOneProtocol.BREW).isEmpty())
        assertEquals(BrewProblem.NOT_READY, c.brew.value!!.problem)
    }

    @Test fun `« Infuser » avec un minuteur attendu - rien ne part si la machine se tait, infuse ou montre un autre écran`() = runTest {
        val cases = listOf(
            Triple(false, MachineTexts.STANDBY to 0, R.string.brew_no_answer_retry to BrewProblem.OFFLINE),
            Triple(true, MachineTexts.BREWING to MachineTexts.SUB_FILLING, R.string.brew_machine_busy to BrewProblem.NOT_READY),
            Triple(true, MachineTexts.WARNING to 124, R.string.brew_timer_unsure to BrewProblem.NOT_READY),
        )
        for ((answers, screen, expected) in cases) {
            val m = FakeMachine().apply { answersStatus = answers; this.screen = screen }; val s = FakeSettings(timer); val c = controller(m, s); runCurrent()
            assertEquals(res(expected.first), c.brew("Assam", 95, 250, 180))
            assertEquals(expected.second, c.brew.value!!.problem)
            assertTrue(m.sent(MakerOneProtocol.BREW).isEmpty())
            assertEquals(timer, s.scheduledBrew.value)
        }
    }

    @Test fun `« Infuser », minuteur disparu de la machine - l'infusion part et le minuteur est oublié`() = runTest {
        val m = FakeMachine(); val s = FakeSettings(timer); val c = controller(m, s); runCurrent()
        assertNull(c.brew("Assam", 95, 250, 180))
        runCurrent()
        assertNull(s.scheduledBrew.value)
        assertEquals("Assam", c.brew.value!!.name)
    }

    @Test fun `thé lancé à la main juste après l'heure du minuteur - pas suivi une seconde fois à sa place`() = runTest {
        val m = FakeMachine(); val s = FakeSettings(timer); val c = controller(m, s, start = seven + 60_000); runCurrent()
        assertNull(c.brew("Assam", 95, 250, 180))
        advanceTimeBy(1_000)
        assertNull(s.scheduledBrew.value)
        assertEquals("Assam", c.brew.value!!.name)
        c.closeBrew()
        advanceTimeBy(10_000)
        assertNull(c.brew.value)
    }

    @Test fun `thé lancé à la main, réponse perdue - pas pris pour celui du minuteur passé`() = runTest {
        val m = FakeMachine().apply { answersBrew = false }; val s = FakeSettings(timer); val c = controller(m, s, start = seven + 60_000); runCurrent()
        assertEquals(res(R.string.brew_no_answer), c.brew("Assam", 95, 250, 180))
        advanceTimeBy(10_000)
        assertNull(s.scheduledBrew.value)
        assertEquals("Assam", c.brew.value!!.name)
        assertEquals(BrewProblem.NO_ANSWER, c.brew.value!!.problem)
    }

    @Test fun `« bonne dégustation » du minuteur vue - un autre thé lancé sur la machine n'est pas pris pour lui`() = runTest {
        val m = FakeMachine().apply { screen = MachineTexts.BREWING to MachineTexts.SUB_ENJOY }; val s = FakeSettings(timer); val c = controller(m, s, start = seven + 4 * 60_000); runCurrent()
        c.onForeground(); advanceTimeBy(10_000)
        assertNull(s.scheduledBrew.value)
        m.screen = MachineTexts.BREWING to MachineTexts.SUB_FILLING
        advanceTimeBy(4_000)
        assertNull(c.brew.value)
    }

    @Test fun `« bonne dégustation » à l'heure du minuteur - aucune infusion ouverte`() = runTest {
        val m = FakeMachine().apply { screen = MachineTexts.BREWING to MachineTexts.SUB_ENJOY }; val s = FakeSettings(timer); val c = controller(m, s, start = seven + 60_000); runCurrent()
        c.onForeground(); advanceTimeBy(10_000)
        assertNull(c.brew.value)
        m.screen = MachineTexts.BREWING to MachineTexts.SUB_FILLING
        advanceTimeBy(4_000)
        assertEquals("Sencha", c.brew.value!!.name)
    }

    @Test fun `« Mettre à l'heure » avec un minuteur en attente - reportée, et c'est dit`() = runTest {
        val m = FakeMachine().apply { screen = MachineTexts.ALARM_TIMER to 0 }; val s = FakeSettings(timer); val c = controller(m, s); runCurrent()
        c.onForeground(); runCurrent()
        assertEquals(res(R.string.machine_clock_after_timer), c.syncClock())
        assertTrue(m.sent(8).isEmpty())
        s.scheduledBrew.value = null; runCurrent()
        assertEquals(res(R.string.machine_clock_done), c.syncClock())
        assertEquals(1, m.sent(8).size)
    }

    @Test fun `mise à l'heure ratée à la connexion - refaite à la suivante`() = runTest {
        val m = FakeMachine().apply { clockWrites = false }; val c = controller(m, FakeSettings()); runCurrent()
        c.onForeground(); runCurrent()
        assertTrue(c.state.value.connected)
        c.disconnect(); m.clockWrites = true
        val before = m.sent(8).size
        assertTrue(c.ensureConnected())
        assertEquals(before + 1, m.sent(8).size)
    }

    @Test fun `horloge de la machine laissée tranquille tant qu'un minuteur attend`() = runTest {
        val m = FakeMachine().apply { screen = MachineTexts.ALARM_TIMER to 0 }; val s = FakeSettings(timer); val c = controller(m, s); runCurrent()
        c.onForeground(); runCurrent()
        assertTrue(c.state.value.connected)
        assertTrue(m.sent(8).isEmpty())
        c.disconnect(); s.scheduledBrew.value = null; runCurrent()
        // Reconnexion automatique : la mise à l'heure reportée est faite.
        assertTrue(c.ensureConnected())
        assertEquals(1, m.sent(8).size)
    }

    @Test fun `autre machine associée - minuteur de l'ancienne retiré, et rappelé`() = runTest {
        val m = FakeMachine(); val s = FakeSettings(timer); val c = controller(m, s); runCurrent()
        c.startPairing(FoundMachine("11:22:33:44:55:66", "BRU Machine", -50, bonded = false))
        assertEquals("11:22:33:44:55:66", c.pairingWith.value)
        advanceTimeBy(5_000)
        assertNull(c.pairingWith.value)
        assertNull(s.scheduledBrew.value)
        assertEquals(res(R.string.timer_other_machine), c.timerMessage.value)
    }

    @Test fun `autre machine associée après un premier raté - l'ancienne ne reprend pas la main`() = runTest {
        val m = FakeMachine(); val s = FakeSettings(); val c = controller(m, s); runCurrent()
        c.onForeground(); advanceTimeBy(1_000)
        assertTrue(c.state.value.connected)
        // Première connexion ratée aussitôt, puis la fenêtre d'appairage d'Android reste ouverte quelques secondes.
        m.failures = 1; m.subscribeMs = 8_000
        c.startPairing(FoundMachine(OTHER, "BRU Machine", -50, bonded = false))
        advanceTimeBy(60_000)
        assertNull(c.pairingWith.value)
        assertTrue(c.state.value.connected)
        assertEquals(OTHER, c.state.value.address)
        assertEquals(OTHER, (m.link.value as Link.Ready).address)
        assertEquals(OTHER, s.settings.value.machineAddress)
    }

    @Test fun `association ratée - la raison reste dite, et l'ancienne machine est rejointe`() = runTest {
        val m = FakeMachine(); val s = FakeSettings(); val c = controller(m, s); runCurrent()
        c.onForeground(); advanceTimeBy(1_000)
        m.subscribed = WriteResult.PairingNeeded
        c.startPairing(FoundMachine(OTHER, "BRU Machine", -50, bonded = false)); runCurrent()
        assertNull(c.pairingWith.value)
        assertEquals(res(R.string.problem_pairing_first), c.pairingFailure.value)
        m.subscribed = WriteResult.OK
        advanceTimeBy(10_000)
        assertTrue(c.state.value.connected)
        assertEquals(ADDRESS, c.state.value.address)
        assertEquals(res(R.string.problem_pairing_first), c.pairingFailure.value)
    }

    // --- Mise à jour -----------------------------------------------------------------------------------------------

    @Test fun `la mise à jour attend la fin de l'infusion et de la vérification de l'arrêt`() = runTest {
        val m = FakeMachine(); val c = controller(m, FakeSettings()); runCurrent()
        assertNull(c.brew("Assam", 95, 250, 180))
        var idle = false
        backgroundScope.launch { c.awaitIdle(); idle = true }
        advanceTimeBy(5_000); assertFalse(idle)
        c.cancelBrew(); runCurrent()
        assertTrue(c.brew.value!!.finished); assertFalse(idle)
        advanceTimeBy(4_000); assertTrue(idle)
    }

    // --- Arrêt ---------------------------------------------------------------------------------------------------

    @Test fun `arrêt vérifié app en arrière-plan - la liaison attend la réponse de la machine`() = runTest {
        val m = FakeMachine(); val s = FakeSettings(); val c = controller(m, s); runCurrent()
        c.onForeground(); advanceTimeBy(1_000)
        assertNull(c.brew("Assam", 95, 250, 180))
        c.onBackground(); advanceTimeBy(60_000)
        c.cancelBrew()
        assertNotNull(c.stopping.value)
        advanceTimeBy(4_000)
        assertNull(c.stopping.value)
        assertEquals(BrewRules.StopCheck.STOPPED, c.brew.value!!.stopCheck)
        assertEquals(res(R.string.brew_stop_confirmed), c.brew.value!!.message)
        advanceTimeBy(5_000)
        assertFalse(c.state.value.connected)
    }

    @Test fun `machine qui infuse encore puis se tait - « infuse encore » reste dit`() = runTest {
        val m = FakeMachine().apply { afterStop = MachineTexts.BREWING to MachineTexts.SUB_STEEPING }; val s = FakeSettings(); val c = controller(m, s); runCurrent()
        assertNull(c.brew("Assam", 95, 250, 180))
        advanceTimeBy(20_000)
        c.cancelBrew()
        advanceTimeBy(4_000)
        m.answersStatus = false
        advanceTimeBy(8_000)
        assertNull(c.stopping.value)
        assertEquals(BrewRules.StopCheck.STILL_BREWING, c.brew.value!!.stopCheck)
    }

    @Test fun `arrêt hors de portée - la session continue et le dit`() = runTest {
        val m = FakeMachine(); val s = FakeSettings(); val c = controller(m, s); runCurrent()
        assertNull(c.brew("Assam", 95, 250, 180))
        m.disconnect()
        c.cancelBrew()
        assertNull(c.stopping.value)
        assertFalse(c.brew.value!!.finished)
        assertEquals(res(R.string.brew_stop_failed), c.brew.value!!.message)
    }

    // --- Liaison -------------------------------------------------------------------------------------------------

    @Test fun `échec immédiat retenté sur un geste, pas tout seul`() = runTest {
        val m = FakeMachine().apply { failures = 2 }; val c = controller(m, FakeSettings()); runCurrent()
        assertNull(c.brew("Assam", 95, 250, 180))
        assertEquals(3, m.connections)
        // Ouverture de l'app : un essai, puis le rythme du reconnecteur (2 s, 5 s…).
        val other = FakeMachine().apply { failures = 2 }; val c2 = controller(other, FakeSettings()); runCurrent()
        c2.onForeground(); advanceTimeBy(1_500)
        assertEquals(1, other.connections)
    }

    @Test fun `machine qui a oublié le téléphone - la marche à suivre, sans insister`() = runTest {
        val m = FakeMachine(); val c = controller(m, FakeSettings()); runCurrent()
        c.onForeground(); advanceTimeBy(1_000)
        assertTrue(c.state.value.connected)
        m.reachable = false
        m.keyMissing.emit(ADDRESS)
        m.link.value = Link.Lost(ADDRESS, text(R.string.link_lost))
        advanceTimeBy(60_000)
        assertEquals(res(R.string.problem_key_missing), c.state.value.problem)
        assertEquals(1, m.connections)
    }

    @Test fun `Bluetooth coupé puis rallumé - la machine est rejointe sans geste`() = runTest {
        val m = FakeMachine(); val c = controller(m, FakeSettings()); runCurrent()
        c.onForeground(); advanceTimeBy(1_000)
        m.bluetoothOn.value = false; runCurrent()
        assertFalse(c.state.value.connected)
        advanceTimeBy(20_000)
        m.bluetoothOn.value = true; runCurrent()
        assertTrue(c.state.value.connected)
        assertNull(c.state.value.problem)
    }

    // --- Réponse perdue -------------------------------------------------------------------------------------------

    @Test fun `infusion retrouvée après une réponse perdue - comptée depuis l'envoi`() = runTest {
        val m = FakeMachine().apply { answersBrew = false }; val c = controller(m, FakeSettings()); runCurrent()
        assertEquals(res(R.string.brew_no_answer), c.brew("Assam", 95, 250, 180))
        val sentAt = c.brew.value!!.sentAt
        advanceTimeBy(60_000)
        m.screen = MachineTexts.BREWING to MachineTexts.SUB_STEEPING
        assertNull(c.retryBrew())
        advanceTimeBy(4_000)
        assertEquals(BrewPhase.STEEPING, c.brew.value!!.phase)
        assertEquals(sentAt + BrewSession.FILL_MS, c.brew.value!!.steepStartedAt)
    }
}
