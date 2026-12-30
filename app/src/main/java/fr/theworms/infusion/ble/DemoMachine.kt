package fr.theworms.infusion.ble

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** « Adresse » de la machine de démonstration, gardée comme celle d'une vraie : l'app rouverte reste en démonstration. */
const val DEMO_ADDRESS = "DEMO"

/** Durée d'infusion en démonstration : assez pour voir le décompte et le dessin, sans attendre 4 minutes. */
const val DEMO_STEEP_SECONDS = 20

/** Démonstration : aucune machine n'est pilotée, ni Bluetooth ni autorisation ne servent. */
val MachineState.demo: Boolean get() = address == DEMO_ADDRESS

/** Ce que dit la machine, la vraie ou celle de démonstration : une seule parle à la fois, sur ces flux. */
class MachineBus {
    val link = MutableStateFlow<Link>(Link.Idle)
    val incoming = MutableSharedFlow<ByteArray>(extraBufferCapacity = 64)
}

/** Aiguille chaque échange vers la vraie machine ([ble]) ou celle de démonstration, d'après l'adresse demandée. */
class MachineSwitch(private val ble: MachineTransport, private val demo: DemoMachine, private val bus: MachineBus) : MachineTransport by ble {
    override val link: StateFlow<Link> = bus.link.asStateFlow()
    override val incoming: SharedFlow<ByteArray> = bus.incoming.asSharedFlow()
    @Volatile private var onDemo = false

    override fun isBonded(address: String): Boolean = address == DEMO_ADDRESS || ble.isBonded(address)

    override suspend fun connect(address: String): Boolean {
        val toDemo = address == DEMO_ADDRESS
        if (toDemo != onDemo) disconnect()
        onDemo = toDemo
        return if (onDemo) demo.connect() else ble.connect(address)
    }

    override fun disconnect() { if (onDemo) demo.disconnect() else ble.disconnect() }
    override suspend fun subscribe(): WriteResult = if (onDemo) WriteResult.OK else ble.subscribe()
    override suspend fun write(frame: ByteArray): WriteResult = if (onDemo) demo.write(frame) else ble.write(frame)
    override fun forget(address: String) { if (address == DEMO_ADDRESS) demo.reset() }
}

/**
 * Machine de démonstration : elle répond aux mêmes trames qu'une Maker One, sans Bluetooth. Pour découvrir l'app sans
 * machine : tout le reste (décompte, minuteur, synchronisation, langue) tourne pour de vrai au-dessus d'elle.
 */
class DemoMachine(
    private val bus: MachineBus,
    private val scope: CoroutineScope,
    /** Nom affiché, dans la langue de l'app. */
    private val name: () -> String,
    /** Langue et unités de départ : celles de l'app, pour que la démonstration n'y change rien. */
    private val setup: suspend () -> MachineSetup,
    /** Minuteur retenu par l'app : l'app fermée puis rouverte, la démonstration l'a gardé comme le ferait la machine. */
    private val timer: suspend () -> ScheduledBrew?,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Volatile private var screen = MachineTexts.STANDBY to 0
    @Volatile private var current: MachineSetup? = null
    @Volatile private var wanted = false
    private var running: Job? = null
    /** Infusions lancées : la première demande une tasse, la deuxième de l'eau, la troisième rien, et ainsi de suite. */
    private var brews = 0

    suspend fun connect(): Boolean {
        wanted = true
        bus.link.value = Link.Connecting(DEMO_ADDRESS)
        delay(CONNECT_MS)
        if (current == null) {
            current = setup()
            timer()?.let { if (it.startAt > clock()) arm(it.startAt) }
        }
        if (!wanted) return false
        bus.link.value = Link.Ready(DEMO_ADDRESS, name(), MakerOneProtocol.FW_EXTENDED)
        return true
    }

    /** La liaison seulement : comme la vraie, la machine garde son infusion ou son minuteur. */
    fun disconnect() { wanted = false; bus.link.value = Link.Idle }

    /** Démonstration quittée : plus d'infusion ni de minuteur, et une machine neuve la prochaine fois. */
    fun reset() { running?.cancel(); running = null; screen = MachineTexts.STANDBY to 0; current = null; brews = 0 }

    fun write(frame: ByteArray): WriteResult {
        if (bus.link.value !is Link.Ready || frame.size < 4) return WriteResult.Failed
        when (frame[2].toInt() and 0xFF) {
            MakerOneProtocol.STATUS_REQUEST -> sayScreen()
            MakerOneProtocol.BREW -> {
                if (frame[3].toInt() == MakerOneProtocol.TASK_ALARM) arm(TimerPlan.startAt(clock(), frame[11].toInt(), frame[12].toInt()))
                else brew(ask = listOf(CUP, WATER, null)[brews++ % 3])
                say(MakerOneProtocol.RESULT_BREW, 0)
            }
            MakerOneProtocol.CANCEL -> standby()
            MakerOneProtocol.BUTTON -> { if (screen.first == MachineTexts.ALARM_TIMER) standby(); say(MakerOneProtocol.RESULT_CONTROL, 0) }
            MakerOneProtocol.PRESET_WRITE -> say(MakerOneProtocol.RESULT_PRESET, 0)
            MakerOneProtocol.SETUP_WRITE -> if (frame.size >= 8) current = MachineSetup(frame[3].toInt(), frame[4].toInt() == 1, frame[5].toInt(), frame[6].toInt())
            MakerOneProtocol.SETUP_READ -> current?.let { say(MakerOneProtocol.SETUP_READ + 1, it.languageCode, if (it.metric) 1 else 0, it.time, it.presets) }
        }
        return WriteResult.OK
    }

    private fun standby() { running?.cancel(); running = null; show(MachineTexts.STANDBY to 0) }

    /**
     * Minuteur : la démonstration part à l'heure dite, tant que l'app n'est pas fermée. L'heure se relit de temps en temps :
     * une attente d'un seul tenant ne compte pas le temps où le téléphone dort.
     */
    private fun arm(startAt: Long) {
        running?.cancel()
        screen = MachineTexts.ALARM_TIMER to 0
        running = scope.launch {
            while (clock() < startAt) delay(minOf(startAt - clock(), CLOCK_CHECK_MS))
            if (clock() - startAt > LATE_MS) show(MachineTexts.STANDBY to 0) else steps(ask = null)
        }
    }

    private fun brew(ask: Pair<Int, Int>?) {
        running?.cancel()
        screen = ask ?: FILLING
        running = scope.launch { steps(ask) }
    }

    /** Demande (tasse, eau) s'il y en a une, remplissage, infusion, service, « bonne dégustation », veille. */
    private suspend fun steps(ask: Pair<Int, Int>?) {
        if (ask != null) { show(ask); delay(ASK_MS) }
        show(FILLING); delay(FILL_MS)
        show(MachineTexts.BREWING to MachineTexts.SUB_STEEPING); delay(DEMO_STEEP_SECONDS * 1000L)
        show(MachineTexts.BREWING to MachineTexts.SUB_SERVING); delay(SERVE_MS)
        show(MachineTexts.BREWING to MachineTexts.SUB_ENJOY); delay(ENJOY_MS)
        show(MachineTexts.STANDBY to 0)
    }

    /** Se tait dès que la liaison est celle d'une vraie machine : ses états passeraient pour les siens. */
    private fun show(next: Pair<Int, Int>) { screen = next; if ((bus.link.value as? Link.Ready)?.address == DEMO_ADDRESS) sayScreen() }

    private fun sayScreen() = say(MakerOneProtocol.STATUS, screen.first, screen.second)

    private fun say(code: Int, vararg values: Int) {
        bus.incoming.tryEmit(MakerOneProtocol.frame(code, values.map { it.toByte() }.toByteArray()))
    }

    private companion object {
        const val CONNECT_MS = 600L
        const val ASK_MS = 6_000L
        const val FILL_MS = 6_000L
        const val SERVE_MS = 6_000L
        const val ENJOY_MS = 8_000L
        const val CLOCK_CHECK_MS = 10_000L
        /** Minuteur dépassé pendant que le téléphone dormait : ce thé-là ne part plus. */
        const val LATE_MS = 60_000L
        val FILLING = MachineTexts.BREWING to MachineTexts.SUB_FILLING
        /** Sous-états « placez la tasse » et « ajoutez de l'eau ». */
        val CUP = MachineTexts.WARNING to 120
        val WATER = MachineTexts.WARNING to 124
    }
}
