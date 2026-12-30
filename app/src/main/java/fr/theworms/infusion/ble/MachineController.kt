package fr.theworms.infusion.ble

import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import fr.theworms.infusion.text.text
import fr.theworms.infusion.text.raw
import fr.theworms.infusion.text.plural
import fr.theworms.infusion.text.UiText
import fr.theworms.infusion.R
import fr.theworms.infusion.data.MachineSettings
import fr.theworms.infusion.data.machineDisplayName
import fr.theworms.infusion.data.Tea
import fr.theworms.infusion.data.TeaDao
import fr.theworms.infusion.domain.MachineLimits
import fr.theworms.infusion.domain.catching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong

/** Ce que l'interface sait de la machine. */
data class MachineState(
    val address: String = "",
    val name: String = "Maker One",
    val connection: Connection = Connection.NONE,
    val firmware: String? = null,
    val status: Int? = null,
    val subStatus: Int? = null,
    /** Dernier problème à montrer (appairage, refus de la machine…). */
    val problem: UiText? = null,
    /** Langue, unités et nombre de préréglages lus sur la machine, si elle les donne. */
    val setup: MachineSetup? = null,
    /** Ces réglages ont été demandés, avec ou sans réponse : avant, l'app ne dit rien de la langue de l'écran. */
    val setupAsked: Boolean = false,
    /** [setup] vient de l'app, la machine ne l'a pas confirmé : son écran est peut-être resté dans une autre langue. */
    val setupUnconfirmed: Boolean = false,
) {
    enum class Connection { NONE, OFFLINE, CONNECTING, CONNECTED }
    val connected get() = connection == Connection.CONNECTED
    val supportsNickname get() = MakerOneProtocol.firmwareAtLeast(firmware, MakerOneProtocol.FW_NICKNAME)
    val supportsHalfWater get() = MakerOneProtocol.firmwareAtLeast(firmware, MakerOneProtocol.FW_HALF_WATER)
    val supportsExtended get() = MakerOneProtocol.firmwareAtLeast(firmware, MakerOneProtocol.FW_EXTENDED)
    /** Firmware lisible et antérieur au dernier seuil connu (29/06/2026) : à mettre à jour avec l'app BRU. */
    val firmwareOutdated get() = MakerOneProtocol.firmwareKey(firmware) != null && !supportsExtended
}

/**
 * Une infusion, suivie d'après l'état envoyé par la machine. La machine se tait pendant qu'elle infuse :
 * le décompte part de l'acceptation (réponse 65 = 0) et se recale sur le début réel de l'infusion
 * (sous-état 26) quand il arrive. Les règles de suivi sont dans [BrewRules].
 */
data class BrewSession(
    val name: String,
    val temperature: Int,
    val waterMl: Int,
    val steepSeconds: Int,
    val phase: BrewPhase = BrewPhase.SENDING,
    val message: UiText? = null,
    /** Point de départ du décompte. */
    val steepStartedAt: Long = 0,
    val error: UiText? = null,
    val finished: Boolean = false,
    /** Thé de la liste, pour « Modifier le thé » quand la machine refuse ses réglages. */
    val teaId: Long? = null,
    val problem: BrewProblem? = null,
    /** La machine a accepté la commande d'infusion. */
    val accepted: Boolean = false,
    val acceptedAt: Long = 0,
    /** Un état « infusion » (5) a été vu depuis l'acceptation (hors écran « bonne dégustation »). */
    val seenBrewing: Boolean = false,
    /** Liaison perdue pendant l'infusion : la session reste ouverte en attendant de la retrouver. */
    val linkDown: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    /** La commande d'infusion (64) part ou est partie : avant, « Arrêter » clôt la session sans rien écrire. */
    val commandSent: Boolean = false,
    /** Identifie la session d'un bout à l'autre (les copies le gardent) : une autre, ouverte entre-temps, n'est pas touchée. */
    val id: Long = nextId(),
    /** Heure de départ de la commande d'infusion : une infusion retrouvée après une réponse perdue se compte d'ici. */
    val sentAt: Long = 0,
    /** Le début de l'infusion n'a peut-être pas été vu (liaison perdue avant, suivi pris en route) : il est estimé. */
    val lateStart: Boolean = false,
    /** Après « Arrêter » : ce que la machine, relue, en dit ; null tant qu'elle n'a pas été relue. */
    val stopCheck: BrewRules.StopCheck? = null,
) {
    /** Sans nouvelles de la machine passé cette heure, l'infusion est tenue pour finie (durée + 5 min). */
    val deadline: Long get() = acceptedAt + (steepSeconds + MARGIN_S) * 1000L

    /** Fin du décompte local (depuis l'acceptation, ou le début réel de l'infusion), 0 s'il n'y en a pas. */
    val steepEnd: Long get() = if (accepted && phase < BrewPhase.SERVING && steepStartedAt > 0) steepStartedAt + steepSeconds * 1000L else 0L

    companion object {
        /** Remplissage, service et marge, en plus de la durée d'infusion. */
        const val MARGIN_S = 300
        /** Juste après l'acceptation, la machine peut encore se dire en veille : la clôture attend 10 s. */
        const val STANDBY_GRACE_MS = 10_000L
        /** Remplissage estimé, pour situer un début d'infusion qui n'a pas été vu. */
        const val FILL_MS = 25_000L
        private val ids = AtomicLong()
        private fun nextId() = ids.incrementAndGet()
    }
}

/** Pourquoi une infusion n'a pas abouti : décide des boutons de la fenêtre d'infusion. */
enum class BrewProblem {
    /** Refus au départ, machine pas prête (eau, couvercle, tasse) : relancer quand c'est réglé. */
    NOT_READY,
    /** Réglages refusés par le firmware : modifier le thé. */
    REFUSED,
    /** La machine signale une erreur en cours de route. */
    MACHINE_ERROR,
    /** Machine injoignable : rien n'est parti. */
    OFFLINE,
    /** Commande envoyée sans réponse de la machine : elle infuse peut-être (« Réessayer » relit son état d'abord). */
    NO_ANSWER,
    /** Arrêtée par l'utilisateur (« Arrêter ») : ni « Thé prêt », ni reprise par une acceptation tardive. */
    STOPPED,
}

/** Règles de suivi d'une infusion, sans Android (testées dans BrewRulesTest). */
object BrewRules {
    /** États qui, après l'acceptation, clôturent l'infusion comme chez BRU : veille, menu, menu Bluetooth. */
    private val CLOSING = setOf(MachineTexts.STANDBY, MachineTexts.MENU, MachineTexts.BLUETOOTH_MENU)

    /**
     * Trame d'état reçue pendant une session, valide ou non : un état se lit dès 5 octets, longueur et somme
     * ne sont que notées (voir MakerOneProtocol.parse).
     */
    fun onStatus(b: BrewSession, status: Int, sub: Int, now: Long): BrewSession {
        if (b.finished) return b
        val phase = MachineTexts.phase(sub)
        // Infusion vue en cours : seulement après l'acceptation, et pas sur l'écran « bonne dégustation » (30), qui
        // appartient aussi à l'état 5 et peut être celui de l'infusion précédente.
        val brewingNow = b.accepted && status == MachineTexts.BREWING && sub != MachineTexts.SUB_ENJOY
        // Vue en train de se remplir : le début de l'infusion, lui, sera vu.
        val late = b.lateStart && sub != MachineTexts.SUB_FILLING
        var next = b.copy(message = MachineTexts.message(sub), linkDown = false, seenBrewing = b.seenBrewing || brewingNow, lateStart = late)
        when {
            // Rejointe en route : repartir de la durée entière annoncerait un thé prêt trop tard.
            phase == BrewPhase.STEEPING && b.phase != BrewPhase.STEEPING ->
                next = next.copy(phase = phase, steepStartedAt = if (late) minOf(now, b.acceptedAt + BrewSession.FILL_MS) else now)
            // L'étape « fin » ne s'affiche qu'à la clôture (ci-dessous), pas sur l'écran d'une infusion précédente.
            phase != null && phase != BrewPhase.DONE && phase.ordinal > b.phase.ordinal -> next = next.copy(phase = phase)
            sub in 120..122 && b.phase < BrewPhase.FILLING -> next = next.copy(phase = BrewPhase.CUP)
        }
        // Fin d'infusion (« bonne dégustation », veille, menu) : seulement pour cette infusion-ci, acceptée
        // puis vue en cours ou acceptée depuis plus de 10 s (sinon c'est l'écran de l'infusion précédente).
        // Vue en cours sur une trame précédente : celle qui décide ne compte pas elle-même.
        val settled = b.accepted && (b.seenBrewing || now - b.acceptedAt > BrewSession.STANDBY_GRACE_MS)
        if (phase == BrewPhase.DONE && settled) return next.copy(phase = BrewPhase.DONE, finished = true, message = null)
        if (status == MachineTexts.ERROR) {
            return next.copy(error = MachineTexts.message(sub) ?: text(R.string.msg_error), problem = BrewProblem.MACHINE_ERROR, finished = true)
        }
        if (settled && status in CLOSING) {
            return next.copy(phase = BrewPhase.DONE, finished = true, message = null)
        }
        return next
    }

    /** La machine a répondu il y a moins de ce temps : elle donne encore des nouvelles. */
    const val NEWS_MS = 30_000L
    /** Au-delà de l'échéance, une machine qui répond en infusant ou en attendant (eau, tasse…) garde la session ce temps au plus. */
    const val HOLD_MS = 30 * 60_000L

    /**
     * Sans nouvelles au-delà de l'échéance : clôture neutre (pas d'erreur, donc pas de bip). Une machine qui répond
     * encore en infusant ou en attendant l'utilisateur (`machineBusy`) n'est pas « sans nouvelles » : la session reste.
     */
    fun onTick(b: BrewSession, now: Long, lastFrameAt: Long = 0L, machineBusy: Boolean = false): BrewSession =
        if (b.finished || !b.accepted || now <= b.deadline) b
        else if (machineBusy && now - lastFrameAt < NEWS_MS && now <= b.deadline + HOLD_MS) b
        else b.copy(
            phase = BrewPhase.DONE, finished = true, linkDown = false,
            message = text(if (b.linkDown) R.string.brew_tracking_interrupted else R.string.brew_done_no_news),
        )

    /** Liaison perdue : une infusion acceptée reste ouverte (avant l'acceptation, brew() conclut seul). */
    fun onLinkLost(b: BrewSession): BrewSession =
        if (b.finished || !b.accepted) b
        else b.copy(linkDown = true, message = text(R.string.notif_reconnecting), lateStart = b.lateStart || b.phase < BrewPhase.STEEPING)

    /**
     * Acceptation par la machine (réponse 65 = 0, ou état « infusion » relu après une absence de réponse).
     * Une session close par une erreur de la machine ou arrêtée par l'utilisateur n'est pas rouverte ; sinon
     * elle repart du remplissage (les états vus avant l'acceptation ne comptent pas).
     */
    fun onAccepted(b: BrewSession, now: Long, brewing: Boolean = false): BrewSession =
        if (b.finished && (b.problem == BrewProblem.MACHINE_ERROR || b.problem == BrewProblem.STOPPED)) b
        else b.copy(
            accepted = true, acceptedAt = now, steepStartedAt = now, seenBrewing = brewing,
            phase = BrewPhase.FILLING, finished = false, error = null, problem = null, linkDown = false, message = null,
            lateStart = brewing,
        )

    /** « Arrêter » avant le départ de la commande d'infusion (connexion en cours) : rien n'est parti, la session se clôt. */
    fun onStopBeforeSend(b: BrewSession): BrewSession =
        if (b.finished || b.commandSent) b
        else b.copy(finished = true, problem = BrewProblem.STOPPED, error = null, message = text(R.string.brew_cancelled), stopCheck = StopCheck.STOPPED)

    /** Ordre d'arrêt (66) écrit ou non : parti, la session se clôt « arrêtée » ; sinon elle continue. */
    fun onStopSent(b: BrewSession, sent: Boolean): BrewSession = when {
        b.finished -> b
        sent -> b.copy(finished = true, problem = BrewProblem.STOPPED, error = null, linkDown = false, message = text(R.string.brew_stop_sent))
        else -> b.copy(message = text(R.string.brew_stop_failed))
    }

    /** Ce que dit une relecture de l'état après l'arrêt : sans réponse, rien n'est affirmé. */
    enum class StopCheck { UNKNOWN, STOPPED, STILL_BREWING }

    /** Écrans où la machine n'a plus d'infusion en cours, même en attente : veille, menus, minuteur réglé. */
    private val IDLE = CLOSING + MachineTexts.ALARM_TIMER

    /** La machine infuse ou sert ; l'écran « bonne dégustation » (5/30) est la fin d'une infusion, elle n'infuse plus. */
    fun stillBrewing(status: Int?, sub: Int? = null): Boolean =
        MachineTexts.isBrewing(status) && !(status == MachineTexts.BREWING && sub == MachineTexts.SUB_ENJOY)

    /**
     * Un avertissement (eau, couvercle, tasse) ou un autre écran ne dit pas que l'infusion est arrêtée : elle attend
     * peut-être qu'on règle la chose pour repartir. Seuls la veille, les menus, le minuteur et « bonne dégustation » le disent.
     */
    fun stopCheck(status: Int?, sub: Int? = null): StopCheck = when {
        stillBrewing(status, sub) -> StopCheck.STILL_BREWING
        status in IDLE || (status == MachineTexts.BREWING && sub == MachineTexts.SUB_ENJOY) -> StopCheck.STOPPED
        else -> StopCheck.UNKNOWN
    }

    /** Message de la session arrêtée selon la relecture (seulement si elle est toujours arrêtée par l'utilisateur). */
    fun onStopChecked(b: BrewSession, check: StopCheck): BrewSession = when {
        b.problem != BrewProblem.STOPPED -> b
        check == StopCheck.STOPPED -> b.copy(message = text(R.string.brew_stop_confirmed), stopCheck = check)
        check == StopCheck.STILL_BREWING -> b.copy(message = text(R.string.brew_stop_still), stopCheck = check)
        else -> b.copy(stopCheck = check)
    }

    /** Deux relectures de suite : une machine muette à la seconde n'efface pas « elle infuse encore » de la première. */
    fun lastWord(before: StopCheck, now: StopCheck): StopCheck = if (now == StopCheck.UNKNOWN) before else now

    /**
     * Appairage refusé à l'abonnement, hors association : plus de tentative automatique ensuite, sauf pendant une
     * infusion acceptée et pas finie (liaison perdue), où l'échec peut être passager. Une session pas encore
     * acceptée (« Infuser », « Refaire », « Relancer » machine déconnectée) ne fait pas exception : elle se clôt
     * aussitôt hors ligne, et l'app ne doit pas retenter seule vers une machine qui a oublié le téléphone.
     */
    fun losesPairing(pairing: Boolean, b: BrewSession?): Boolean = !pairing && !(b != null && b.accepted && !b.finished)

    /** Refus de la machine (ou pas de réponse) : la session se clôt sur l'erreur, sauf si l'utilisateur l'a arrêtée. */
    fun onRefused(b: BrewSession, error: UiText, problem: BrewProblem): BrewSession =
        if (b.finished && b.problem == BrewProblem.STOPPED) b else b.copy(error = error, problem = problem, finished = true)
}

/**
 * Pilote la machine au-dessus de la liaison Bluetooth (MachineTransport) : connexion dans l'ordre de l'app d'origine (heure,
 * abonnement, relève d'état toutes les 3 s), infusion, écriture des 10 préréglages, nom, réglages.
 *
 * Écritures vers la machine : seulement sur un geste de l'utilisateur, sauf la mise à l'heure et la lecture
 * des réglages (42), faites à la première connexion du processus (voir [greets]). La mise à l'heure suit l'app
 * d'origine à l'ouverture ; la lecture 42 est propre à Infusion, et la forme de sa réponse n'est que supposée.
 */
class MachineController(
    private val transport: MachineTransport,
    private val settings: MachineSettings,
    private val teas: TeaDao,
    private val scope: CoroutineScope,
    /** Texte dans la langue de l'app, pour ce qui est enregistré tel quel (note d'un thé repris de la machine). */
    private val resolve: (UiText) -> String,
    /** Langue de l'app : envoyée à la machine quand elle ne donne pas la sienne (commande 42 sans réponse). */
    private val appLanguage: () -> MachineLanguage = { MachineLanguage.FR },
    /** Heure du téléphone (avancée à la main dans les tests). */
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(MachineState())

    /** Captures et essais d'écrans (tests seulement) : un état de machine, une infusion, un minuteur, sans liaison. */
    @androidx.annotation.VisibleForTesting
    internal fun showForCapture(state: MachineState = _state.value, brew: BrewSession? = null, timer: TimerOutcome? = null) {
        _state.value = state; _brew.value = brew; _timerOutcome.value = timer
    }
    val state: StateFlow<MachineState> = _state.asStateFlow()

    private val _brew = MutableStateFlow<BrewSession?>(null)
    val brew: StateFlow<BrewSession?> = _brew.asStateFlow()

    /** Minuteur réglé sur la machine, tel que l'app l'a retenu (null s'il n'y en a pas). */
    val scheduled: StateFlow<ScheduledBrew?> = settings.scheduledBrew.stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * La machine, connectée, n'affiche plus le minuteur retenu avant son heure (annulé sur elle, ou remplacé) : l'accueil
     * le dit au lieu de promettre un thé. Il n'est pas oublié pour autant : elle peut l'afficher de nouveau.
     */
    private val _timerGone = MutableStateFlow(false)
    val timerGone: StateFlow<Boolean> = _timerGone.asStateFlow()
    private var standbyReads = 0

    /** Issue du dernier réglage de minuteur, gardée ici : tourner le téléphone recrée l'écran qui l'attendait. */
    sealed interface TimerOutcome {
        data object Set : TimerOutcome
        data class Failed(val why: UiText) : TimerOutcome {
            /** La machine n'a pas répondu : le minuteur est peut-être réglé. */
            val unsure get() = why == text(R.string.timer_no_answer) || why == text(R.string.timer_unverified)
        }
    }
    private val _timerOutcome = MutableStateFlow<TimerOutcome?>(null)
    val timerOutcome: StateFlow<TimerOutcome?> = _timerOutcome.asStateFlow()
    fun timerOutcomeSeen() { _timerOutcome.value = null }

    /** Résultat de la dernière annulation de minuteur, affiché sur l'accueil. */
    private val _timerMessage = MutableStateFlow<UiText?>(null)
    val timerMessage: StateFlow<UiText?> = _timerMessage.asStateFlow()
    fun clearTimerMessage() { _timerMessage.value = null }

    /** Infusion (par son identifiant) dont l'arrêt est en cours de vérification : la liaison et le service attendent la réponse. */
    private val _stopping = MutableStateFlow<Long?>(null)
    val stopping: StateFlow<Long?> = _stopping.asStateFlow()

    /** Résultat du dernier changement de langue ou d'unités, gardé ici : changer de langue recrée l'écran. */
    private val _setupMessage = MutableStateFlow<UiText?>(null)
    val setupMessage: StateFlow<UiText?> = _setupMessage.asStateFlow()

    /** Bluetooth du téléphone allumé ou non, en direct. */
    val bluetoothOn: StateFlow<Boolean> = transport.bluetoothOn

    /** Machine (adresse) en cours d'association : suivie ici, l'écran peut être recréé pendant (rotation). */
    private val _pairingWith = MutableStateFlow<String?>(null)
    val pairingWith: StateFlow<String?> = _pairingWith.asStateFlow()

    /**
     * Pourquoi la dernière association a raté, gardé à part : la reconnexion à l'ancienne machine, qui suit, efface le
     * problème affiché ou le remplace par le sien.
     */
    private val _pairingFailure = MutableStateFlow<UiText?>(null)
    val pairingFailure: StateFlow<UiText?> = _pairingFailure.asStateFlow()

    private val responses = MutableSharedFlow<Incoming>(extraBufferCapacity = 32)
    private val connectLock = Mutex()
    /** Synchronisation, lecture des préréglages, langue ou unités : une seule à la fois (voir OperationGate). */
    private val gate = OperationGate()
    /** Opération de l'onglet Machine en cours, lue par l'écran (qui peut être recréé pendant). */
    val operation: StateFlow<MachineOp?> = gate.current
    private var poller: Job? = null
    private var reconnector: Job? = null
    private var backgroundJob: Job? = null
    private var sessionWatch: Job? = null
    /** Dernière trame reçue (hors infusion, une minute de silence vaut liaison perdue). */
    @Volatile private var lastFrameAt = 0L
    /** Mise à l'heure et lecture des réglages (42) déjà envoyées dans ce processus : plus sans geste ensuite. */
    @Volatile private var greeted = false
    /** La machine ne reconnaît plus ce téléphone : plus de tentative automatique, il faut l'associer de nouveau. */
    @Volatile private var pairingLost = false
    /** Android dit que cette machine a oublié le téléphone (Android 16) : il faut l'oublier aussi dans ses réglages. */
    @Volatile private var keyMissingFor: String? = null
    /** Mise à l'heure reportée (minuteur en attente) : faite à la première connexion après lui. */
    @Volatile private var clockDue = false
    @Volatile private var foreground = false

    /** L'app est à l'écran (sinon, seule une infusion en cours garde la liaison). */
    val inForeground get() = foreground

    private fun sessionOpen() = _brew.value?.finished == false

    /**
     * Attend que l'app n'ait plus rien en cours avec la machine : infusion, arrêt à vérifier, envoi, association. Une mise à
     * jour s'installe seulement ensuite : elle fermerait l'app au milieu.
     */
    suspend fun awaitIdle() {
        combine(_brew, _stopping, gate.current, _pairingWith) { b, stopping, op, pairing ->
            (b == null || b.finished) && stopping == null && op == null && pairing == null
        }.first { it }
    }

    /** Hors de l'écran, la liaison reste le temps d'une infusion, d'un envoi, d'une connexion ou d'un arrêt à vérifier. */
    private fun busyOffScreen() = sessionOpen() || _stopping.value != null || gate.current.value != null || connectLock.isLocked

    /**
     * Mise à jour de cette session-là seulement : une autre, ouverte entre-temps, n'est pas touchée. Rend la
     * session mise à jour, ou null si elle n'est plus affichée.
     */
    private inline fun updateSession(id: Long, f: (BrewSession) -> BrewSession): BrewSession? {
        var result: BrewSession? = null
        _brew.update { cur -> result = null; if (cur != null && cur.id == id) f(cur).also { result = it } else cur }
        return result
    }

    /** Hors liaison : « hors ligne » vers une machine associée, « aucune machine » après un premier appairage raté. */
    private fun MachineState.unlinked() = if (address.isBlank()) MachineState.Connection.NONE else MachineState.Connection.OFFLINE

    init {
        scope.launch {
            val s = settings.settings.first()
            _state.update { it.copy(address = s.machineAddress, name = s.machineDisplayName, firmware = s.machineFirmware.ifBlank { null },
                connection = if (s.machineAddress.isBlank()) MachineState.Connection.NONE else MachineState.Connection.OFFLINE) }
        }
        scope.launch { transport.incoming.collect { onFrame(MakerOneProtocol.parse(it)) } }
        scope.launch {
            transport.link.collect { link ->
                if (link is Link.Lost) linkLost()
            }
        }
        scope.launch { transport.bluetoothOn.drop(1).collect { on -> if (on) bluetoothBack() else bluetoothGone() } }
        scope.launch { transport.keyMissing.collect { onKeyMissing(it) } }
    }

    /** Bluetooth rallumé : la demande de l'activer disparaît et la machine est rejointe aussitôt. */
    private fun bluetoothBack() {
        _state.update { if (it.problem == text(R.string.problem_bluetooth_off)) it.copy(problem = null) else it }
        if (foreground || sessionOpen()) scope.launch { if (!ensureConnected()) startReconnecting() }
    }

    /** Bluetooth coupé : la liaison n'existe plus, sans attendre que trois relèves échouent. La démonstration s'en passe. */
    private fun bluetoothGone() {
        // Sauf si une vraie machine est en train de s'associer depuis elle : cette attente-là s'arrête tout de suite.
        if (_state.value.demo && (_pairingWith.value ?: DEMO_ADDRESS) == DEMO_ADDRESS) return
        val c = _state.value.connection
        if (c != MachineState.Connection.CONNECTED && c != MachineState.Connection.CONNECTING) return
        transport.disconnect()
        linkLost()
    }

    private fun onKeyMissing(address: String) {
        keyMissingFor = address
        if (address != _state.value.address) return
        pairingLost = true
        _state.update { it.copy(problem = text(R.string.problem_key_missing)) }
    }

    /**
     * Liaison perdue (coupure Bluetooth, relèves impossibles, machine muette) : une infusion en cours reste
     * ouverte et attend la liaison, qui est retentée (avant : il fallait se reconnecter à la main).
     */
    private fun linkLost() {
        poller?.cancel()
        _state.update { it.copy(connection = it.unlinked(), status = null, subStatus = null) }
        _setupMessage.value = null
        _brew.update { it?.let(BrewRules::onLinkLost) }
        startReconnecting()
    }

    fun hasPermissions() = transport.hasPermissions()
    fun scan() = transport.scan()

    /** Appelé quand l'app revient au premier plan. */
    fun onForeground() {
        foreground = true
        backgroundJob?.cancel()
        scope.launch { if (!ensureConnected()) startReconnecting() }
        // Minuteur d'un autre jour : il n'y a plus rien à en dire.
        scope.launch { settings.scheduledBrew.first()?.let { if (TimerPlan.isOver(it, clock())) retainTimer(null) } }
    }

    /**
     * Retente la liaison tant que l'app est à l'écran (ou qu'une infusion est ouverte) : après 2, 5, 10, 20 s,
     * puis toutes les 30 s. Seulement vers une machine associée dans Android (sinon chaque essai ouvrirait la
     * fenêtre d'appairage), et plus du tout si elle ne reconnaît plus ce téléphone.
     */
    private fun startReconnecting() {
        // Pendant une association, l'ancienne machine n'est pas rejointe : sa liaison couperait celle de la nouvelle.
        if (reconnector?.isActive == true || _pairingWith.value != null) return
        reconnector = scope.launch {
            val waits = listOf(2_000L, 5_000L, 10_000L, 20_000L)
            var attempt = 0
            while (isActive) {
                delay(waits.getOrElse(attempt) { 30_000L })
                attempt++
                if (!foreground && !sessionOpen()) break
                val address = _state.value.address
                if (address.isBlank() || _state.value.connected || pairingLost || _pairingWith.value != null) break
                if (address != DEMO_ADDRESS && (!transport.hasPermissions() || !transport.isBluetoothOn())) continue
                if (!transport.isBonded(address)) {
                    _state.update { it.copy(problem = text(R.string.problem_pairing_lost)) }
                    break
                }
                if (ensureConnected()) break
            }
        }
    }

    /** Appelé quand l'app passe en arrière-plan : on garde le lien pendant une infusion, puis on le coupe. */
    fun onBackground() {
        foreground = false
        backgroundJob?.cancel()
        backgroundJob = scope.launch {
            delay(5_000)
            while (busyOffScreen()) delay(2_000)
            if (!foreground) disconnect()
        }
    }

    fun disconnect() {
        poller?.cancel()
        reconnector?.cancel()
        transport.disconnect()
        if (_state.value.address.isNotBlank()) _state.update { it.copy(connection = MachineState.Connection.OFFLINE, status = null, subStatus = null) }
    }

    /**
     * Lance l'association dans le scope de l'app : quitter l'écran ou tourner le téléphone ne la coupe pas en route.
     * `before` arrête d'abord la recherche. Un second appui pendant ce temps est ignoré.
     */
    fun startPairing(found: FoundMachine, before: suspend () -> Unit = {}) {
        if (!_pairingWith.compareAndSet(null, found.address)) return
        reconnector?.cancel()
        _pairingFailure.value = null
        scope.launch {
            try {
                before()
                if (!pair(found)) _pairingFailure.value = _state.value.problem ?: text(R.string.machine_unreachable)
            } catch (e: java.io.IOException) {
                // Stockage plein : la machine n'est pas retenue, l'app le dit au lieu de se taire.
                android.util.Log.w("Infusion", "machine non enregistrée", e)
                _state.update { it.copy(problem = text(R.string.msg_error)) }
                _pairingFailure.value = text(R.string.msg_error)
            } finally {
                _pairingWith.value = null
            }
            // Association ratée : la machine d'avant, s'il y en a une, est rejointe comme après une coupure.
            if (!_state.value.connected && _state.value.address.isNotBlank()) startReconnecting()
        }
    }

    /** « Essayer sans machine » : la machine de démonstration s'associe comme une vraie, sans Bluetooth ni autorisation. */
    fun startDemo(before: suspend () -> Unit = {}) = startPairing(FoundMachine(DEMO_ADDRESS, "", 0, true), before)

    /**
     * Démonstration quittée : plus aucune machine associée, et rien n'est gardé d'elle (minuteur, dernier thé, thés
     * « synchronisés »). Renvoie ce qui ne va pas (stockage plein : la démonstration reste), sinon null.
     */
    suspend fun leaveDemo(): UiText? {
        if (!_state.value.demo) return null
        reconnector?.cancel()
        closeBrew()
        return connectLock.withLock {
            // Une vraie machine s'est associée pendant l'attente du verrou : il n'y a plus de démonstration à quitter.
            if (!_state.value.demo) return@withLock null
            // Les réglages d'abord : une reconnexion en attente du verrou y relit l'adresse (voir connectTo).
            try {
                settings.setMachine("", "")
                settings.setMachineFirmware("")
            } catch (e: java.io.IOException) {
                android.util.Log.w("Infusion", "démonstration non quittée", e)
                if (!_state.value.connected) startReconnecting()
                return@withLock text(R.string.msg_error)
            }
            poller?.cancel()
            transport.disconnect()
            forgetDemo()
            catching { teas.forgetMachineSync() }.onFailure { android.util.Log.w("Infusion", "thés encore marqués synchronisés", it) }
            retainTimer(null)
            _state.value = MachineState()
            null
        }
    }

    private suspend fun forgetDemo() {
        transport.forget(DEMO_ADDRESS)
        // Le « dernier thé » d'une démonstration n'a jamais été infusé.
        try { settings.setLastBrew(0) } catch (e: java.io.IOException) { android.util.Log.w("Infusion", "dernier thé non effacé", e) }
        standbyReads = 0
        _timerGone.value = false
        _timerMessage.value = null
        _setupMessage.value = null
    }

    /** Associe une machine trouvée par la recherche (la première fois, Android demande de confirmer). */
    suspend fun pair(found: FoundMachine): Boolean {
        val previous = _state.value.address
        val fromDemo = previous == DEMO_ADDRESS && found.address != DEMO_ADDRESS
        // Une infusion de démonstration n'est pas celle de la vraie machine : elle ne serait pas suivie avec elle.
        if (fromDemo) closeBrew()
        val ok = connectTo(found.address, pairing = true, userInitiated = true)
        if (ok) {
            pairingLost = false
            if (previous.isNotBlank() && previous != found.address) {
                teas.forgetMachineSync()
                // Le minuteur retenu est celui de l'ancienne machine, qui le garde et le lancera seule.
                if (fromDemo) forgetDemo()
                else if (scheduled.value?.let { clock() < it.startAt } == true) _timerMessage.value = text(R.string.timer_other_machine)
                retainTimer(null)
            }
            settings.setMachine(found.address, (transport.link.value as? Link.Ready)?.name ?: found.name)
            _state.update { it.copy(address = found.address, name = settings.settings.first().machineDisplayName) }
            // L'app d'origine sort ensuite du menu Bluetooth de la machine par trois « Retour ». Juste après la
            // connexion, l'état n'est pas encore relu : on attend la première trame d'état (2 s au plus).
            val status = withTimeoutOrNull(2_000L) { _state.first { it.status != null || !it.connected } }?.status
            if (status == MachineTexts.BLUETOOTH_MENU) repeat(3) { transport.write(MakerOneProtocol.button(MakerOneProtocol.BUTTON_BACK)); delay(300) }
        }
        return ok
    }

    /** `userInitiated` : demandé par un geste (pastille, « Se connecter ») : mise à l'heure et relecture des réglages. */
    suspend fun ensureConnected(userInitiated: Boolean = false): Boolean {
        val address = _state.value.address.ifBlank { settings.settings.first().machineAddress }
        if (address.isBlank()) return false
        if (_state.value.connected) return true
        if (userInitiated) pairingLost = false
        // Tentative automatique (ouverture, infusion, reconnecteur) : pas si l'appairage est perdu ou si la
        // machine n'est plus liée à Android, sinon la fenêtre d'appairage reviendrait à chaque ouverture.
        else if (pairingLost || !transport.isBonded(address)) return false
        return connectTo(address, pairing = false, userInitiated = userInitiated)
    }

    private suspend fun connectTo(address: String, pairing: Boolean, userInitiated: Boolean): Boolean = connectLock.withLock {
        if (_state.value.connected && _state.value.address == address) return true
        // Une autre machine a été associée pendant l'attente : celle-ci n'est plus la bonne.
        if (!pairing && _state.value.address.isNotBlank() && _state.value.address != address) return false
        if (address == DEMO_ADDRESS) {
            // Démonstration quittée pendant l'attente : elle ne revient pas toute seule.
            if (!pairing && settings.settings.first().machineAddress != DEMO_ADDRESS) return false
        } else {
            if (!transport.hasPermissions()) { _state.update { it.copy(problem = text(R.string.problem_permission)) }; return false }
            if (!transport.isBluetoothOn()) { _state.update { it.copy(problem = text(R.string.problem_bluetooth_off)) }; return false }
        }
        // L'état relu sur une liaison précédente ne vaut plus pour celle-ci.
        _state.update { it.copy(connection = MachineState.Connection.CONNECTING, problem = null, status = null, subStatus = null) }
        // Relève de la liaison précédente (autre machine) arrêtée : elle écrirait sur la nouvelle avant l'abonnement
        // et la couperait au bout de trois échecs. Le reconnecteur, lui, peut être l'appelant : il n'est pas touché.
        poller?.cancel()
        keyMissingFor = null
        fun failed(problem: UiText): Boolean {
            // Android a dit pourquoi (machine qui a oublié ce téléphone) : c'est cette raison-là qui sert.
            val why = if (keyMissingFor == address) text(R.string.problem_key_missing) else problem
            _state.update { it.copy(connection = it.unlinked(), problem = why) }
            return false
        }
        try {
            if (!connectWithRetry(address, tries = if (userInitiated) GESTURE_TRIES else 1)) {
                return failed(text(R.string.problem_unreachable, (transport.link.value as? Link.Lost)?.reason ?: text(R.string.link_no_answer)))
            }
            val link = transport.link.value as? Link.Ready
            val fw = link?.firmware
            // Autre machine (association) : le firmware de l'ancienne ne décide plus de la forme des trames.
            val otherMachine = address != _state.value.address
            if (!fw.isNullOrBlank()) settings.setMachineFirmware(fw) else if (otherMachine) settings.setMachineFirmware("")
            // Ordre de l'app d'origine : heure, puis abonnement (peut déclencher l'appairage), puis relève d'état.
            val greet = greets(pairing, userInitiated, greeted)
            // Un minuteur attend sur l'horloge de la machine, réglée avec lui : la remettre à l'heure entre-temps (changement
            // d'heure, voyage) déplacerait son départ. Elle le sera à la première connexion après lui.
            val waiting = !otherMachine && settings.scheduledBrew.first()?.let { clock() < it.startAt } == true
            if (waiting) clockDue = clockDue || greet
            // Écriture ratée : l'heure reste à faire, à la connexion suivante.
            else if (greet || clockDue) clockDue = !setClock()
            when (transport.subscribe()) {
                WriteResult.OK -> Unit
                WriteResult.PairingNeeded -> {
                    transport.disconnect()
                    // Pendant une infusion acceptée (liaison perdue), un échec de sécurité peut être passager : la
                    // reprise continue jusqu'à la fin de la session, ensuite on n'essaie plus sans geste.
                    if (BrewRules.losesPairing(pairing, _brew.value)) pairingLost = true
                    return failed(if (pairing) text(R.string.problem_pairing_first) else text(R.string.problem_pairing_lost))
                }
                WriteResult.Failed -> {
                    transport.disconnect()
                    return failed(text(R.string.problem_subscribe))
                }
            }
            // La machine ne renvoie que son nom Bluetooth (générique) : gardé à part, il ne remplace jamais
            // le nom choisi dans l'app (comme l'app de BRU, qui garde le sien sur le téléphone).
            link?.name?.trim()?.takeIf { it.isNotEmpty() }?.let { settings.setMachineBleName(it) }
            val machineName = settings.settings.first().machineDisplayName
            _state.update { it.copy(address = address, connection = MachineState.Connection.CONNECTED, firmware = fw ?: if (otherMachine) null else it.firmware, setup = if (otherMachine) null else it.setup, setupAsked = !greet && it.setupAsked, name = machineName, problem = null) }
            startPolling()
            // Réglages (42) lus avec la mise à l'heure, et seulement avec elle : une reconnexion automatique (retour au
            // premier plan, reconnecteur, y compris pendant une infusion) ne les redemande pas, même restés sans réponse, sauf si
            // la question n'a pas pu être posée jusqu'au bout (liaison coupée entre-temps, machine en pleine infusion).
            // Un nouvel essai attend un geste (« Se connecter », langue, unités).
            val ask = greet || !_state.value.setupAsked
            if (greet) greeted = true
            if (ask) scope.launch {
                readSetup()
                _state.update { it.copy(setupAsked = it.setupAsked || it.connected && it.status != null && it.status != MachineTexts.BREWING) }
            }
            // Liaison retrouvée pendant une infusion (machine muette) : la session n'est plus « liaison perdue ».
            _brew.update { b -> if (b != null && !b.finished && b.linkDown) b.copy(linkDown = false, message = null) else b }
            // App passée en arrière-plan pendant la connexion, sans infusion ni envoi en cours : on ne garde pas la liaison.
            if (!foreground && !pairing && !sessionOpen() && gate.current.value == null) {
                poller?.cancel()
                transport.disconnect()
                _state.update { it.copy(connection = MachineState.Connection.OFFLINE, status = null, subStatus = null) }
                return false
            }
            true
        } catch (e: CancellationException) {
            // Écran quitté pendant la connexion : pas de liaison à moitié ouverte ni d'état « Connexion… » figé.
            transport.disconnect()
            _state.update { it.copy(connection = it.unlinked()) }
            throw e
        } catch (e: Exception) {
            // Écriture impossible (stockage plein…) : pas de liaison sans abonnement ni d'état « Connexion… » figé.
            android.util.Log.w("Infusion", "connexion interrompue par une erreur", e)
            poller?.cancel()
            transport.disconnect()
            _state.update { it.copy(connection = it.unlinked(), problem = text(R.string.msg_error)) }
            false
        }
    }

    /**
     * Une connexion Bluetooth échoue parfois aussitôt sans raison (le « 133 » d'Android) et réussit l'instant d'après.
     * Sur un geste, elle est retentée ; un échec lent (machine éteinte ou loin) ne l'est pas.
     */
    private suspend fun connectWithRetry(address: String, tries: Int): Boolean {
        repeat(tries) { attempt ->
            if (attempt > 0) {
                delay(RETRY_PAUSE_MS)
                _state.update { it.copy(connection = MachineState.Connection.CONNECTING) }
            }
            val started = clock()
            if (transport.connect(address)) return true
            if (clock() - started > QUICK_FAILURE_MS || !transport.isBluetoothOn() || keyMissingFor == address) return false
        }
        return false
    }

    private suspend fun setClock(): Boolean =
        transport.write(MakerOneProtocol.setTime(localEpochSeconds(Instant.ofEpochMilli(clock())))) == WriteResult.OK

    /**
     * Relève d'état toutes les 3 s. La machine se tait pendant qu'elle infuse : pendant une infusion, son
     * silence est attendu (la session se clôt à son échéance) ; hors infusion, une minute de silence vaut
     * liaison perdue. 3 relèves de suite impossibles à envoyer aussi.
     */
    private fun startPolling() {
        poller?.cancel()
        lastFrameAt = clock()
        poller = scope.launch {
            var failures = 0
            while (isActive) {
                failures = if (transport.write(MakerOneProtocol.statusRequest()) == WriteResult.OK) 0 else failures + 1
                val silence = clock() - lastFrameAt
                if (failures >= MAX_POLL_FAILURES || (!sessionOpen() && silence > IDLE_SILENCE_MS)) {
                    android.util.Log.i("Infusion", "liaison tenue pour perdue (échecs $failures, silence ${silence / 1000} s)")
                    transport.disconnect()
                    linkLost()
                    break
                }
                delay(POLL_MS)
            }
        }
    }

    /** Durée du décompte : celle du thé, ou celle, raccourcie, de la machine de démonstration. */
    private fun sessionSteep(seconds: Int) = if (_state.value.demo) DEMO_STEEP_SECONDS else seconds

    /** Clôt une infusion acceptée à son échéance si la machine ne donne plus de nouvelles (liaison tenue ou non). */
    private fun startSessionWatch() {
        sessionWatch?.cancel()
        sessionWatch = scope.launch {
            while (isActive && sessionOpen()) {
                delay(5_000)
                val st = _state.value
                val busy = st.connected && BrewRules.stillBrewing(st.status, st.subStatus)
                _brew.update { it?.let { b -> BrewRules.onTick(b, clock(), lastFrameAt, busy) } }
            }
        }
    }

    private fun onFrame(f: Incoming) {
        lastFrameAt = clock()
        responses.tryEmit(f)
        // Tout état d'au moins 5 octets décide, que sa longueur et sa somme soient justes ou non : elles ne sont que
        // notées (voir MakerOneProtocol.parse). Exiger des trames « valides » (0.1.16) ferait ignorer la fin d'une infusion.
        if (f is Incoming.Status) {
            _state.update { it.copy(status = f.status, subStatus = f.subStatus) }
            _brew.update { it?.let { b -> BrewRules.onStatus(b, f.status, f.subStatus, clock()) } }
            followTimerStart(f.status, f.subStatus)
            watchTimer(f.status)
        }
    }

    /**
     * À l'heure du minuteur, la machine lance le thé seule : si l'app la voit infuser à ce moment (téléphone près
     * d'elle), elle suit cette infusion comme une infusion lancée depuis l'app (fenêtre, décompte depuis l'heure de
     * départ, notification), puis oublie le minuteur.
     */
    private fun followTimerStart(status: Int, sub: Int) {
        val t = scheduled.value ?: return
        val now = clock()
        if (status == MachineTexts.BREWING && sub == MachineTexts.SUB_ENJOY) {
            // « Bonne dégustation » (5/30) est la fin d'une infusion : rien à suivre. Celle du minuteur, si elle a eu le
            // temps de se faire : il est oublié, un thé lancé ensuite sur la machine n'est pas pris pour lui.
            if (now >= t.startAt + t.steepSeconds * 1000L) scope.launch { retainTimer(null) }
            return
        }
        if (status != MachineTexts.BREWING || sessionOpen() || !TimerPlan.isItsStart(t, now)) return
        val session = BrewSession(t.name, t.temperature, t.waterMl, sessionSteep(MachineLimits.roundSteep(t.steepSeconds)), teaId = t.teaId, commandSent = true)
        _brew.value = BrewRules.onAccepted(session, minOf(now, maxOf(t.startAt, now - TimerPlan.FOLLOW_WINDOW_MS)), brewing = true)
        startSessionWatch()
        scope.launch { retainTimer(null) }
    }

    /** Minuteur retenu et machine en veille avant l'heure, deux relevés de suite : elle ne l'affiche plus (voir [timerGone]). */
    private fun watchTimer(status: Int) {
        val t = scheduled.value
        val waiting = t != null && clock() < t.startAt
        standbyReads = if (waiting && TimerRules.check(status) == TimerRules.Check.NONE) standbyReads + 1 else 0
        if (!waiting || TimerRules.check(status) == TimerRules.Check.SET) _timerGone.value = false
        else if (standbyReads >= TimerRules.STANDBY_READS) _timerGone.value = true
    }

    /** Retient le minuteur (ou l'oublie). Stockage plein : c'est noté, sans contredire ce que la machine a accepté. */
    private suspend fun retainTimer(t: ScheduledBrew?) {
        try { settings.setScheduledBrew(t) } catch (e: java.io.IOException) { android.util.Log.w("Infusion", "minuteur non enregistré", e) }
    }

    /**
     * Minuteur (comme l'app BRU 1.13.1) : la machine est relue (pas de minuteur déjà réglé, pas d'infusion en cours),
     * remise à l'heure (elle part sur son horloge), puis reçoit la commande d'infusion de type « minuteur » avec l'heure
     * et la minute de départ ; armé, elle passe à l'état « minuteur » (7), relu jusqu'à 4 fois. Renvoie null s'il est
     * réglé (et retenu), sinon ce qui ne va pas ; l'issue reste aussi dans [timerOutcome]. Accepté, mais jamais relu (la
     * machine se tait) : il est retenu quand même, et l'app dit de regarder l'écran de la machine.
     */
    suspend fun scheduleBrew(name: String, temperature: Int, waterMl: Int, steepSeconds: Int, teaId: Long?, hour: Int, minute: Int): UiText? {
        val why = try {
            gate.run(MachineOp.TIMER, text(R.string.machine_busy)) { armTimer(name, temperature, waterMl, steepSeconds, teaId, hour, minute) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Infusion", "réglage du minuteur interrompu par une erreur", e)
            text(R.string.timer_no_answer)
        }
        _timerOutcome.value = if (why == null) TimerOutcome.Set else TimerOutcome.Failed(why)
        return why
    }

    private suspend fun armTimer(name: String, temperature: Int, waterMl: Int, steepSeconds: Int, teaId: Long?, hour: Int, minute: Int): UiText? {
        if (_brew.value?.finished == false) return text(R.string.timer_busy_brewing)
        if (TimerPlan.tooSoon(clock(), hour, minute)) return text(R.string.timer_too_soon)
        if (!ensureConnected(userInitiated = true)) return _state.value.problem ?: text(R.string.machine_unreachable)
        val before = readStatus()
        if (before?.status == MachineTexts.ALARM_TIMER) return text(R.string.timer_already)
        if (BrewRules.stillBrewing(before?.status, before?.subStatus)) return text(R.string.timer_busy_brewing)
        if (!setClock()) return text(R.string.timer_clock_failed)
        delay(200)
        // Heure de départ fixée avant l'envoi : relue après, elle passerait à « demain » si la minute tombe entre les deux.
        // La connexion a pris du temps : le départ peut être devenu trop proche.
        val now = clock()
        if (TimerPlan.tooSoon(now, hour, minute)) return text(R.string.timer_too_soon)
        val startAt = TimerPlan.startAt(now, hour, minute)
        val (machineHour, machineMinute) = TimerPlan.machineClock(now, startAt)
        val st = _state.value
        val codes = BrewCodes(
            MakerOneProtocol.temperatureCode(temperature),
            MakerOneProtocol.timeCode(steepSeconds),
            MakerOneProtocol.waterCode(waterMl, st.supportsHalfWater),
        )
        val identity = if (st.supportsExtended) BrewIdentity(MakerOneProtocol.installId8(settings.installId()), name) else null
        val result = sendAndAwait(MakerOneProtocol.alarm(codes, identity, machineHour, machineMinute)) { it is Incoming.BrewResult || it is Incoming.PresetResult }
        when (result) {
            is Incoming.BrewResult -> MachineTexts.brewResult(result.code)?.let { return it }
            is Incoming.PresetResult -> MachineTexts.presetResult(result.code)?.let { return text(R.string.brew_refused_preset, it) }
            // Réponse perdue : l'écran de la machine dit quand même si le minuteur est réglé (il ne l'était pas avant).
            null -> if (before == null) return text(R.string.timer_no_answer)
            else -> Unit
        }
        suspend fun retain() {
            standbyReads = 0
            _timerGone.value = false
            _timerMessage.value = null
            // Durée et eau réellement envoyées (un firmware ancien n'a que des pas de 50 ml).
            retainTimer(ScheduledBrew(name, temperature, MakerOneProtocol.waterMl(codes.water), MachineLimits.steepDurations[codes.time], teaId, hour, minute, startAt))
        }
        // La machine montre-t-elle un autre écran à la dernière relecture ? Muette, elle ne dit pas que le minuteur n'y est
        // pas ; encore en veille à la première seulement, elle n'avait peut-être pas fini de changer d'écran.
        var otherScreen = false
        repeat(if (result == null) 2 else 4) {
            delay(500)
            val seen = readStatus()?.status
            if (seen == MachineTexts.ALARM_TIMER) { retain(); return null }
            otherScreen = seen != null
        }
        return when {
            result == null -> text(R.string.timer_no_answer)
            otherScreen -> text(R.string.timer_not_confirmed)
            // Accepté : l'eau chaude partira sans doute à l'heure. L'accueil le montre, et permet de l'annuler.
            else -> { retain(); text(R.string.timer_unverified) }
        }
    }

    /**
     * Annule le minuteur : comme l'app BRU, un appui sur le bouton droit de la machine (contrôle 70, réponse 71), puis
     * relecture. Le bouton ne part que vers l'écran « minuteur » (ailleurs, « OK » pourrait lancer autre chose), et rien
     * n'est dit annulé sans que la machine revienne en veille : sinon l'eau chaude partirait à l'heure, sans personne.
     */
    suspend fun cancelSchedule(): UiText {
        val said = try {
            gate.run(MachineOp.TIMER_CANCEL, text(R.string.machine_busy)) { cancelTimer() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Infusion", "annulation du minuteur interrompue par une erreur", e)
            text(R.string.timer_cancel_unknown)
        }
        _timerMessage.value = said
        return said
    }

    private suspend fun timerCheck() = readStatus().let { TimerRules.check(it?.status, it?.subStatus) }

    private suspend fun cancelTimer(): UiText {
        if (!ensureConnected(userInitiated = true)) return text(R.string.timer_cancel_unreachable)
        var seen = timerCheck()
        // « En veille » se vérifie : un relevé de trop, et le minuteur serait oublié alors qu'il tient toujours.
        if (seen == TimerRules.Check.NONE) { delay(500); seen = timerCheck() }
        when (seen) {
            TimerRules.Check.NO_ANSWER -> return text(R.string.timer_cancel_unknown)
            TimerRules.Check.BREWING -> return text(R.string.timer_cancel_brewing)
            TimerRules.Check.OTHER -> return text(R.string.timer_cancel_other)
            TimerRules.Check.NONE -> { retainTimer(null); return text(R.string.timer_cancel_none) }
            TimerRules.Check.SET -> Unit
        }
        sendAndAwait(MakerOneProtocol.control(MakerOneProtocol.BUTTON_OK), timeoutMs = 3_000L) { it is Incoming.ControlResult }
        for (attempt in 1..3) {
            delay(500)
            seen = timerCheck()
            // Un autre écran (menu, avertissement) ou un silence ne dit pas que le minuteur est parti : relire.
            if (seen == TimerRules.Check.NONE || seen == TimerRules.Check.BREWING) break
        }
        return when (seen) {
            TimerRules.Check.SET -> text(R.string.timer_cancel_refused)
            TimerRules.Check.NO_ANSWER -> text(R.string.timer_cancel_unknown)
            TimerRules.Check.BREWING -> text(R.string.timer_cancel_brewing)
            TimerRules.Check.OTHER -> text(R.string.timer_cancel_unverified)
            TimerRules.Check.NONE -> { retainTimer(null); text(R.string.timer_cancelled) }
        }
    }

    /**
     * Envoie les réglages et lance l'infusion. Renvoie un message d'erreur, ou null si la machine a accepté (ou si
     * la session a été arrêtée ou fermée entre-temps).
     * Une exception imprévue (stockage, Bluetooth) termine la session avec une erreur, au lieu de la laisser
     * ouverte sans fin.
     */
    suspend fun brew(name: String, temperature: Int, waterMl: Int, steepSeconds: Int, teaId: Long? = null): UiText? {
        // Synchronisation, lecture ou réglages en cours : leurs réponses (83) seraient prises pour celle de l'infusion.
        if (gate.current.value != null) return text(R.string.brew_machine_op_busy)
        // La fenêtre d'infusion s'ouvre tout de suite, y compris pour dire que rien n'est parti.
        val session = BrewSession(name, temperature, waterMl, MachineLimits.roundSteep(steepSeconds), teaId = teaId)
        _brew.value = session
        return try {
            startBrew(session.id, name, temperature, waterMl, steepSeconds, teaId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Infusion", "infusion interrompue par une erreur", e)
            val why = text(R.string.msg_error)
            updateSession(session.id) { it.copy(error = why, problem = BrewProblem.MACHINE_ERROR, finished = true) }
            why
        }
    }

    /**
     * Suite de [brew] pour la session `id` seulement : arrêtée ou fermée pendant la connexion, rien ne part ; la
     * réponse de la machine ne touche qu'elle. Renvoie null quand il n'y a rien à dire (session arrêtée ou fermée).
     */
    private suspend fun startBrew(id: Long, name: String, temperature: Int, waterMl: Int, steepSeconds: Int, teaId: Long?): UiText? {
        if (!ensureConnected(userInitiated = true)) {
            val why = _state.value.problem ?: text(R.string.machine_unreachable)
            val s = updateSession(id) { b -> if (b.finished) b else b.copy(error = why, problem = BrewProblem.OFFLINE, finished = true) }
            return why.takeIf { s?.error === why }
        }
        // Un minuteur attend sur la machine : une infusion lancée par-dessus le perdrait sans le dire, avec le thé déjà
        // préparé pour lui. Relue quand l'app en retient un, ou quand l'état n'est pas encore connu (juste après la
        // connexion). Un minuteur que la machine a cessé d'afficher (voir [timerGone]) ne retient plus rien.
        val expected = scheduled.value?.let { clock() < it.startAt } == true && !_timerGone.value
        val known = _state.value.let { it.status to it.subStatus }
        val (screen, sub) = if (expected || known.first == null) readStatus().let { it?.status to it?.subStatus } else known
        val seen = TimerRules.check(screen, sub)
        val stop = when {
            seen == TimerRules.Check.NO_ANSWER -> text(R.string.brew_no_answer_retry) to BrewProblem.OFFLINE
            seen == TimerRules.Check.SET -> text(R.string.brew_timer_waiting) to BrewProblem.NOT_READY
            expected && seen == TimerRules.Check.BREWING -> text(R.string.brew_machine_busy) to BrewProblem.NOT_READY
            expected && seen == TimerRules.Check.OTHER -> text(R.string.brew_timer_unsure) to BrewProblem.NOT_READY
            else -> null
        }
        if (stop != null) {
            val (why, problem) = stop
            val s = updateSession(id) { b -> if (b.finished) b else b.copy(error = why, problem = problem, finished = true) }
            return why.takeIf { s?.error === why }
        }
        val st = _state.value
        val codes = BrewCodes(
            MakerOneProtocol.temperatureCode(temperature),
            MakerOneProtocol.timeCode(steepSeconds),
            MakerOneProtocol.waterCode(waterMl, st.supportsHalfWater),
        )
        val identity = if (st.supportsExtended) BrewIdentity(MakerOneProtocol.installId8(settings.installId()), name) else null
        // « Arrêter » touché ou fenêtre fermée pendant la connexion : la commande ne part pas. Vérifié et noté d'un
        // seul coup, contre un « Arrêter » touché au même moment (il voit alors que la commande part et l'arrête).
        // Durée et eau réellement envoyées (un firmware ancien n'a que des pas de 50 ml : 125 ml partent en 150 ml).
        val sending = updateSession(id) { b ->
            if (b.finished) b else b.copy(steepSeconds = sessionSteep(MachineLimits.steepDurations[codes.time]), waterMl = MakerOneProtocol.waterMl(codes.water), commandSent = true, sentAt = clock())
        }
        if (sending == null || sending.finished) return null
        val result = sendAndAwait(MakerOneProtocol.brew(codes, identity)) { it is Incoming.BrewResult || it is Incoming.PresetResult }
        val error = when (result) {
            null -> text(R.string.brew_no_answer)
            is Incoming.BrewResult -> MachineTexts.brewResult(result.code)
            is Incoming.PresetResult -> MachineTexts.presetResult(result.code)?.let { text(R.string.brew_refused_preset, it) }
            else -> null
        }
        val problem = when {
            // Une écriture sans réponse ne prouve pas que rien n'est parti : « pas de réponse ».
            result == null -> BrewProblem.NO_ANSWER
            result is Incoming.BrewResult && result.code == 16 -> BrewProblem.NOT_READY
            else -> BrewProblem.REFUSED
        }
        // Minuteur retenu que la machine n'affichait plus (en veille avant l'envoi), ou dont l'heure est passée : cette
        // infusion n'est pas la sienne, elle ne doit pas être suivie une seconde fois à sa place.
        val timerOver = scheduled.value?.let { seen == TimerRules.Check.NONE || clock() >= it.startAt } == true
        if (error != null) {
            // Réponse perdue : l'infusion est peut-être partie, et c'est celle-ci. Un refus, lui, ne dit rien du minuteur,
            // que la machine sert peut-être à l'instant.
            if (result == null && timerOver && seen != TimerRules.Check.BREWING) retainTimer(null)
            val s = updateSession(id) { BrewRules.onRefused(it, error, problem) }
            return error.takeIf { s?.error === error }
        }
        // Acceptation : seulement pour cette session, et pas si l'utilisateur l'a arrêtée entre-temps.
        val s = updateSession(id) { BrewRules.onAccepted(it, clock()) }
        if (timerOver) retainTimer(null)
        if (s != null && s.accepted && !s.finished) {
            startSessionWatch()
            // « Refaire » n'est qu'un confort : une écriture des réglages impossible (stockage plein) ne fait pas passer
            // pour une erreur une infusion que la machine a acceptée.
            if (teaId != null) {
                try { settings.setLastBrew(teaId) } catch (e: java.io.IOException) { android.util.Log.w("Infusion", "dernier thé non enregistré", e) }
            }
            delay(300)
            transport.write(MakerOneProtocol.statusRequest())
        }
        return null
    }

    /**
     * « Relancer » ou « Réessayer » : on demande d'abord son état à la machine. Elle infuse (5) après une
     * commande restée sans réponse : on suit cette infusion sans rien renvoyer. Elle infuse autre chose :
     * rien n'est envoyé. Elle ne répond pas : rien n'est renvoyé. Un renvoi n'a lieu qu'après un autre état.
     */
    suspend fun retryBrew(): UiText? {
        val b = _brew.value ?: return null
        if (gate.current.value != null) return text(R.string.brew_machine_op_busy)
        // Échec noté sur cette session-là seulement : fenêtre fermée et autre infusion lancée pendant le réessai,
        // il ne la touche pas (et il n'y a plus rien à dire).
        fun fail(why: UiText): UiText? = why.takeIf { updateSession(b.id) { it.copy(error = why) } != null }
        if (!ensureConnected(userInitiated = true)) return fail(_state.value.problem ?: text(R.string.machine_unreachable))
        val st = sendAndAwait(MakerOneProtocol.statusRequest(), timeoutMs = 3_000L) { it is Incoming.Status } as? Incoming.Status
        return when {
            st == null -> fail(text(R.string.brew_no_answer_retry))
            // « Bonne dégustation » (5/30) : fin de cette infusion-ci ou de la précédente, on ne sait pas. Rien n'est renvoyé.
            st.status == MachineTexts.BREWING && st.subStatus == MachineTexts.SUB_ENJOY -> fail(text(R.string.brew_retry_enjoy))
            // Partie à l'envoi de la commande, pas à cette relecture ; trop vieille pour être celle-là, c'en est une autre.
            st.status == MachineTexts.BREWING && b.problem == BrewProblem.NO_ANSWER && clock() <= b.sentAt + (b.steepSeconds + BrewSession.MARGIN_S) * 1000L -> {
                val s = updateSession(b.id) { BrewRules.onAccepted(it, it.sentAt, brewing = true) }
                if (s != null && s.accepted && !s.finished) startSessionWatch()
                null
            }
            st.status == MachineTexts.BREWING -> fail(text(R.string.brew_machine_busy))
            // Fenêtre fermée (ou autre infusion) pendant la relecture : rien n'est renvoyé.
            _brew.value?.id != b.id -> null
            else -> brew(b.name, b.temperature, b.waterMl, b.steepSeconds, b.teaId)
        }
    }

    /**
     * « Arrêter ». Commande d'infusion pas encore partie (connexion en cours) : rien à arrêter sur la machine, la
     * session se clôt sans rien écrire. Sinon elle ne s'arrête que si l'ordre est bien parti vers la machine.
     */
    suspend fun cancelBrew() {
        val id = _brew.value?.id ?: return
        val before = updateSession(id) { BrewRules.onStopBeforeSend(it) }
        if (before == null || before.finished) return
        // Dit avant que la session se close : le service et la liaison attendent alors la relecture au lieu de s'arrêter.
        _stopping.value = id
        var checking = false
        try {
            val sent = transport.write(MakerOneProtocol.cancel()) == WriteResult.OK
            // La machine s'est tue en infusant : le silence se compte d'ici, sinon la relève suivante (hors infusion)
            // tiendrait aussitôt la liaison pour perdue.
            if (sent) lastFrameAt = clock()
            val after = updateSession(id) { BrewRules.onStopSent(it, sent) }
            if (sent && after != null) {
                checking = true
                scope.launch { try { confirmStopped(id) } finally { _stopping.value = null } }
            }
        } finally {
            if (!checking) _stopping.value = null
        }
    }

    /**
     * Arrêt plus clair : 3 s après l'ordre d'arrêt (le 66, seul ordre d'arrêt de l'app BRU), la machine est relue ;
     * si elle infuse encore, une seconde fois 3 s plus tard. Arrêtée : « la machine s'est bien arrêtée » ; toujours en
     * infusion : le message dit de l'arrêter sur la machine. Aucun appui de bouton n'est envoyé (sur un autre écran,
     * « OK » pourrait lancer autre chose). Sans réponse, « Arrêt envoyé » reste : rien n'est affirmé.
     */
    private suspend fun confirmStopped(id: Long) {
        var check = BrewRules.StopCheck.UNKNOWN
        for (attempt in 1..2) {
            delay(STOP_CHECK_MS)
            if (_brew.value?.id != id) return
            check = BrewRules.lastWord(check, readStatus().let { BrewRules.stopCheck(it?.status, it?.subStatus) })
            if (check == BrewRules.StopCheck.STOPPED) break
        }
        updateSession(id) { BrewRules.onStopChecked(it, check) }
    }

    /** Relecture de l'état de la machine (68 → 69), ou null sans réponse. */
    private suspend fun readStatus(): Incoming.Status? =
        sendAndAwait(MakerOneProtocol.statusRequest(), timeoutMs = 3_000L) { it is Incoming.Status } as? Incoming.Status

    fun closeBrew() {
        sessionWatch?.cancel()
        _brew.value = null
    }

    /**
     * Écrit les thés « sur la machine » en positions 1 à 10, dans l'ordre, puis le nombre de préréglages.
     * La machine accuse réception de chacun (elle ne permet pas de les relire). Renvoie un résumé.
     */
    suspend fun syncPresets(): UiText = exclusive(MachineOp.SYNC, text(R.string.machine_busy)) { writePresets() }

    /** Une opération de l'onglet Machine à la fois, et jamais pendant une infusion (la machine n'y répondrait pas). */
    private suspend fun <T> exclusive(op: MachineOp, busy: T, block: suspend () -> T): T =
        if (sessionOpen()) busy else gate.run(op, busy) { if (sessionOpen()) busy else block() }

    private suspend fun writePresets(): UiText {
        if (!ensureConnected()) return _state.value.problem ?: text(R.string.sync_unreachable)
        val list = teas.onMachine().take(MachineLimits.PRESETS)
        val st = _state.value
        if (list.isEmpty()) { sendSetup(presets = 0); return text(R.string.sync_none) }
        var ok = 0
        var lastSlot = 0
        val failures = mutableListOf<UiText>()
        list.forEachIndexed { i, tea ->
            val slot = i + 1
            val codes = BrewCodes(MakerOneProtocol.temperatureCode(tea.temperature), MakerOneProtocol.timeCode(tea.steepSeconds), MakerOneProtocol.waterCode(tea.waterMl, st.supportsHalfWater))
            val frame = MakerOneProtocol.presetWrite(slot, codes, tea.name, if (st.supportsExtended) MakerOneProtocol.NULL_TEA_ID else null)
            val r = sendAndAwait(frame) { it is Incoming.PresetResult } as? Incoming.PresetResult
            val problem = if (r == null) text(R.string.sync_no_answer) else MachineTexts.presetResult(r.code)
            // Mise à jour ciblée : une modification du thé faite pendant la synchronisation n'est pas écrasée, et un thé
            // modifié entre-temps reste « à synchroniser » (ce sont ses anciennes valeurs qui sont parties).
            // Démonstration : la position n'est pas notée, un préréglage de la vraie machine passerait pour déjà connu.
            teas.setMachineSync(tea.id, synced = problem == null, slot = if (st.demo) tea.machineSlot else slot, name = tea.name, temperature = tea.temperature, waterMl = tea.waterMl, steepSeconds = tea.steepSeconds)
            if (problem == null) { ok++; lastSlot = slot } else failures += text(R.string.sync_failure_item, tea.name, problem)
            delay(200)
        }
        // Les préréglages sont des positions : la machine en montre autant que la dernière reçue (un échec au milieu
        // ne cache pas ceux qui suivent ; sa position garde l'ancien thé, marqué « à synchroniser »).
        if (ok > 0) sendSetup(presets = lastSlot)
        return when {
            failures.isEmpty() -> plural(R.plurals.sync_done, ok, ok)
            else -> text(R.string.sync_partial, ok, list.size, UiText.Join(failures, " · "))
        }
    }

    /** Résultat de l'essai de lecture des préréglages de la machine. */
    data class ReadResult(val imported: Int, val alreadyKnown: Int, val message: UiText, val unknownReply: String? = null)

    /**
     * Essai : demande à la machine ses préréglages 1 à 10 (lecture seule, rien n'est écrit) et importe
     * ceux qui se comprennent comme thés « sur la machine ». Une réponse inattendue est rendue en
     * hexadécimal, pour comprendre son format.
     */
    suspend fun readMachinePresets(): ReadResult =
        exclusive(MachineOp.READ, ReadResult(0, 0, text(R.string.machine_busy))) { readPresets() }

    private suspend fun readPresets(): ReadResult {
        if (!ensureConnected()) return ReadResult(0, 0, _state.value.problem ?: text(R.string.machine_unreachable))
        val known = teas.onMachine().mapNotNull { it.machineSlot }.toSet()
        var imported = 0
        var already = 0
        for (slot in 1..MachineLimits.PRESETS) {
            val reply = sendAndAwait(MakerOneProtocol.presetRead(slot), timeoutMs = 2_000L) {
                it is Incoming.Unknown || it is Incoming.PresetResult
            } ?: return ReadResult(imported, already, if (slot == 1) text(R.string.read_unsupported) else readSummary(imported, already, text(R.string.read_done)))
            val bytes = (reply as? Incoming.Unknown)?.bytes
            val preset = bytes?.let { MakerOneProtocol.parsePresetReply(it, slot) }
            if (preset == null) {
                val raw = bytes?.let { MakerOneProtocol.hex(it) } ?: "83 · ${(reply as Incoming.PresetResult).code}"
                // Les préréglages lus avant restent importés : le message le dit au lieu de « rien n'a été importé ».
                return ReadResult(imported, already, readSummary(imported, already, text(R.string.read_unknown, slot)), raw)
            }
            if (slot in known) { already++; continue }
            teas.insert(
                Tea(
                    name = preset.name.take(30), temperature = preset.temperature, waterMl = preset.waterMl, steepSeconds = preset.steepSeconds,
                    notes = resolve(text(R.string.import_note, slot)), onMachine = true, machineSlot = slot, synced = true,
                ),
            )
            imported++
            delay(200)
        }
        return ReadResult(imported, already, readSummary(imported, already))
    }

    /**
     * Lit langue, unités et nombre de préréglages de la machine (lecture seule, commande 42) : l'app reprend
     * ses unités ; sa langue est seulement notée (la langue de l'app décide, l'onglet Machine montre l'écart).
     * Null si la machine ne répond pas sous la forme attendue.
     */
    suspend fun readSetup(): MachineSetup? {
        if (!_state.value.connected) return null
        val reply = sendAndAwait(MakerOneProtocol.setupRead(), timeoutMs = 2_000L) { it is Incoming.Unknown && MakerOneProtocol.parseSetupReply(it.bytes) != null }
        val setup = (reply as? Incoming.Unknown)?.let { MakerOneProtocol.parseSetupReply(it.bytes) } ?: return null
        android.util.Log.i("Infusion", "Réglages de la machine : ${MakerOneProtocol.hex((reply as Incoming.Unknown).bytes)} → $setup")
        _state.update { it.copy(setup = setup, setupUnconfirmed = false) }
        settings.setMetric(setup.metric)
        return setup
    }

    /**
     * Change la langue ou les unités de l'écran de la machine sans toucher à son nombre de préréglages
     * (relu avant ; si elle ne le donne pas, le dernier que l'app a écrit, ou 10), puis relit pour confirmer.
     * Renvoie le message à afficher.
     */
    suspend fun changeSetup(language: MachineLanguage? = null, metric: Boolean? = null): UiText =
        exclusive(MachineOp.SETUP, text(R.string.machine_busy)) { applySetup(language, metric) }.also { _setupMessage.value = it }

    private suspend fun applySetup(language: MachineLanguage?, metric: Boolean?): UiText {
        if (!ensureConnected()) return _state.value.problem ?: text(R.string.machine_unreachable)
        val before = _state.value.setup ?: readSetup()
        val s = settings.settings.first()
        val lang = language?.code ?: before?.languageCode ?: appLanguage().code
        val units = metric ?: before?.metric ?: s.metric
        // Machine muette sur ses réglages : elle montre le nombre écrit par l'app la dernière fois. La liste des thés ne le dit
        // pas : un thé lu sur la machine, modifié ou supprimé depuis n'y change rien. Jamais écrit : on ne cache rien.
        val presets = before?.presets ?: s.machinePresets ?: MachineLimits.PRESETS
        val frame = MakerOneProtocol.setup(lang, units, presets, before?.time ?: 0)
        if (transport.write(frame) != WriteResult.OK) return text(R.string.setup_send_failed)
        // Ce qui vient d'être écrit fait foi jusqu'à la prochaine lecture : une synchronisation ou un
        // changement d'unités ne remet pas l'ancienne langue.
        _state.update { it.copy(setup = MachineSetup(lang, units, before?.time ?: 0, presets), setupUnconfirmed = true) }
        rememberPresets(presets)
        if (metric != null) settings.setMetric(metric)
        delay(500)
        val after = readSetup()
        return when {
            after == null -> text(R.string.setup_unconfirmed)
            after.languageCode == lang && after.metric == units -> when {
                language != null -> text(R.string.setup_language_ok, text(language.nameRes))
                units -> text(R.string.setup_units_metric_ok)
                else -> text(R.string.setup_units_imperial_ok)
            }
            else -> text(if (language != null) R.string.setup_language_refused else R.string.setup_units_refused)
        }
    }

    /** Fin de synchronisation : `presets` préréglages affichés, langue et unités inchangées (celles de la machine si elle les a données). */
    private suspend fun sendSetup(presets: Int): Boolean {
        val s = settings.settings.first()
        val current = _state.value.setup
        val sent = MachineSetup(current?.languageCode ?: appLanguage().code, current?.metric ?: s.metric, current?.time ?: 0, presets)
        val frame = MakerOneProtocol.setup(sent.languageCode, sent.metric, presets, sent.time)
        val ok = transport.write(frame) == WriteResult.OK
        // Ce qui vient d'être écrit fait foi, même si les réglages n'ont pas pu être lus (comme dans applySetup) :
        // un changement de langue ou d'unités ensuite ne remet pas 10 préréglages.
        if (ok) {
            _state.update { it.copy(setup = sent, setupUnconfirmed = it.setupUnconfirmed || current == null) }
            rememberPresets(presets)
        }
        return ok
    }

    private suspend fun rememberPresets(presets: Int) {
        try { settings.setMachinePresets(presets) } catch (e: java.io.IOException) { android.util.Log.w("Infusion", "nombre de préréglages non enregistré", e) }
    }

    /**
     * Renomme la machine (12 caractères) : le nom est gardé dans l'app (la machine ne le renvoie pas) et
     * envoyé à la machine pour son écran quand c'est possible. Renvoie le message à afficher.
     */
    suspend fun rename(name: String): UiText {
        val n = name.trim().take(MachineLimits.NAME_MAX)
        if (n.isEmpty()) return text(R.string.rename_empty)
        try { settings.setMachineName(n) } catch (e: java.io.IOException) { android.util.Log.w("Infusion", "nom non enregistré", e); return text(R.string.msg_error) }
        _state.update { it.copy(name = n) }
        if (!_state.value.connected) return text(R.string.rename_offline, n)
        if (!_state.value.supportsNickname && _state.value.firmware != null) return text(R.string.rename_old_firmware, n)
        return if (transport.write(MakerOneProtocol.nickname(n)) == WriteResult.OK) text(R.string.rename_ok, n)
        else text(R.string.rename_failed, n)
    }

    /**
     * « Mettre à l'heure » (geste de l'utilisateur). Pas tant qu'un minuteur attend sur l'horloge de la machine : la changer
     * déplacerait son départ. Elle est alors réglée à la première connexion après lui. Renvoie le message à afficher.
     */
    suspend fun syncClock(): UiText {
        if (!ensureConnected()) return text(R.string.machine_unreachable)
        if (scheduled.value?.let { clock() < it.startAt } == true && !_timerGone.value) {
            clockDue = true
            return text(R.string.machine_clock_after_timer)
        }
        return text(if (setClock()) R.string.machine_clock_done else R.string.machine_unreachable)
    }

    private suspend fun sendAndAwait(frame: ByteArray, timeoutMs: Long = RESPONSE_TIMEOUT_MS, match: (Incoming) -> Boolean): Incoming? {
        // Abonnement à la réponse AVANT l'envoi (démarrage immédiat), pour ne pas la manquer.
        val deferred = CompletableDeferred<Incoming?>()
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) { deferred.complete(responses.firstOrNull { match(it) }) }
        try {
            if (transport.write(frame) != WriteResult.OK) return null
            return withTimeoutOrNull(timeoutMs) { deferred.await() }
        } finally {
            job.cancel()
        }
    }

    companion object {
        private const val POLL_MS = 3_000L
        /** Relèves d'état de suite impossibles à envoyer avant de tenir la liaison pour coupée. */
        private const val MAX_POLL_FAILURES = 3
        /** Hors infusion, une machine connectée qui ne répond plus depuis une minute est tenue pour perdue. */
        private const val IDLE_SILENCE_MS = 60_000L
        private const val RESPONSE_TIMEOUT_MS = 5_000L
        /** Attente avant de relire la machine après un arrêt (comme l'app BRU). */
        private const val STOP_CHECK_MS = 3_000L
        /** Essais de connexion sur un geste, quand l'échec est immédiat. */
        private const val GESTURE_TRIES = 3
        private const val RETRY_PAUSE_MS = 500L
        private const val QUICK_FAILURE_MS = 5_000L

        /**
         * Mise à l'heure et lecture des réglages (42) à cette connexion : à l'association, sur un geste, ou à la
         * première connexion du processus. Jamais sur une reconnexion automatique ensuite, même si la machine
         * n'a pas répondu au 42 : en dehors de ces deux-là, rien n'est écrit vers la machine sans geste.
         */
        fun greets(pairing: Boolean, userInitiated: Boolean, greeted: Boolean): Boolean = pairing || userInitiated || !greeted

        /** Heure locale comptée comme de l'UTC (ce qu'attend la machine), avec le vrai décalage horaire. */
        fun localEpochSeconds(now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Long =
            now.epochSecond + zone.rules.getOffset(now).totalSeconds

        /**
         * Bilan de la lecture des préréglages : la raison de l'arrêt s'il y en a une, puis ce qui a été importé
         * (« Rien n'a été importé. » seulement si c'est vrai : les préréglages lus avant un arrêt restent importés).
         */
        fun readSummary(imported: Int, already: Int, stop: UiText? = null): UiText {
            val counts = if (imported == 0 && already == 0) text(R.string.read_nothing)
            else UiText.Join(
                listOf(plural(R.plurals.read_imported, imported, imported), if (already > 0) plural(R.plurals.read_already, already, already) else raw(".")), "",
            )
            return if (stop == null) counts else UiText.Join(listOf(stop, counts))
        }
    }
}

/** Raccourci pour les écrans : un thé enregistré lancé tel quel. */
suspend fun MachineController.brew(tea: Tea): UiText? = brew(tea.name, tea.temperature, tea.waterMl, tea.steepSeconds, tea.id)
