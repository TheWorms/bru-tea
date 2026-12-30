package fr.theworms.infusion.launcher

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.StringRes
import fr.theworms.infusion.InfusionApp
import fr.theworms.infusion.MainActivity
import fr.theworms.infusion.R
import fr.theworms.infusion.ble.BrewPhase
import fr.theworms.infusion.ble.BrewProblem
import fr.theworms.infusion.ble.BrewRules
import fr.theworms.infusion.ble.BrewSession
import fr.theworms.infusion.ble.MachineController
import fr.theworms.infusion.ble.MachineLanguage
import fr.theworms.infusion.ble.MachineTexts
import fr.theworms.infusion.ble.ScheduledBrew
import fr.theworms.infusion.data.SettingsStore
import fr.theworms.infusion.data.Tea
import fr.theworms.infusion.data.TeaDao
import fr.theworms.infusion.domain.MachineLimits
import fr.theworms.infusion.text.AppLanguage
import fr.theworms.infusion.text.UiText
import fr.theworms.infusion.text.resolve
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Ce qu'on demande à l'app depuis l'écran d'accueil d'Android : elle s'ouvre là où il faut. Rien ne part sans confirmation. */
enum class LaunchAsk(val action: String) {
    /** « Refaire » le dernier thé : la confirmation habituelle s'affiche. */
    REPEAT("fr.theworms.infusion.REFAIRE"),
    /** « À la main » : le mode manuel. */
    MANUAL("fr.theworms.infusion.MANUEL");

    companion object {
        const val EXTRA = "demande"

        fun of(action: String?): LaunchAsk? = entries.firstOrNull { it.action == action }
    }
}

/** Ce que montre le widget, du plus pressé au plus calme (règles testées dans LauncherTest). */
sealed interface WidgetFace {
    /** Infusion en cours : `endsAt` est la fin du décompte, 0 s'il n'y en a pas ; `alert`, ce que la machine demande. */
    data class Brewing(val name: String, val phase: BrewPhase, val endsAt: Long, val alert: UiText?) : WidgetFace
    /** Fin d'infusion : un quart d'heure, ou jusqu'à la fermeture de sa fenêtre. */
    data class Over(val name: String, @StringRes val label: Int) : WidgetFace
    data class Timer(val name: String, val hour: Int, val minute: Int) : WidgetFace
    data class Repeat(val name: String, val temperature: Int, val waterMl: Int, val steepSeconds: Int, val metric: Boolean) : WidgetFace
    data object Empty : WidgetFace

    companion object {
        fun of(brew: BrewSession?, alert: UiText?, timer: ScheduledBrew?, last: Tea?, metric: Boolean, now: Long): WidgetFace = when {
            brew != null && !brew.finished ->
                Brewing(brew.name, if (brew.phase == BrewPhase.CUP) BrewPhase.SENDING else brew.phase, brew.steepEnd.takeIf { it > now } ?: 0L, alert)
            brew != null -> Over(brew.name, overLabel(brew))
            else -> calm(timer, last, metric, now)
        }

        /** Comme la notification de fin : « arrêtée » seulement si la machine l'a montré, relue après l'ordre. */
        @StringRes private fun overLabel(b: BrewSession): Int = when (b.problem) {
            null -> R.string.widget_ready
            BrewProblem.STOPPED -> when (b.stopCheck) {
                BrewRules.StopCheck.STOPPED -> R.string.widget_stopped
                BrewRules.StopCheck.STILL_BREWING -> R.string.widget_still_brewing
                else -> R.string.widget_stop_sent
            }
            BrewProblem.NO_ANSWER -> R.string.overlay_no_answer
            else -> R.string.widget_stopped
        }

        fun calm(timer: ScheduledBrew?, last: Tea?, metric: Boolean, now: Long): WidgetFace = when {
            timer != null && now < timer.startAt -> Timer(timer.name, timer.hour, timer.minute)
            last != null -> Repeat(last.name, last.temperature, last.waterMl, last.steepSeconds, metric)
            else -> Empty
        }
    }
}

/** Ce qu'il faut savoir pour dessiner le widget. `overSince` : heure à laquelle la fin de cette infusion a été vue. */
internal data class TileData(val brew: BrewSession?, val alert: UiText?, val timer: ScheduledBrew?, val last: Tea?, val metric: Boolean, val overSince: Long) {
    fun face(now: Long): WidgetFace = WidgetFace.of(brew.takeUnless { it?.finished == true && now >= overSince + OVER_MS }, alert, timer, last, metric, now)

    /** Heure à laquelle ce qui est montré changera tout seul : fin du décompte, « thé prêt » passé, départ du minuteur ; 0 sinon. */
    fun changesAt(now: Long): Long = when (val f = face(now)) {
        // Plus de décompte : à l'échéance de l'infusion au plus tard, au cas où l'app serait fermée d'ici là.
        is WidgetFace.Brewing -> f.endsAt.takeIf { it > 0 } ?: brew?.takeIf { it.accepted }?.deadline ?: 0L
        is WidgetFace.Over -> overSince + OVER_MS
        is WidgetFace.Timer -> timer?.startAt ?: 0L
        else -> 0L
    }

    companion object {
        /** « Thé prêt » reste affiché un quart d'heure. */
        const val OVER_MS = 15 * 60_000L

        /** Dernière infusion vue finie, et quand. Reprise après un échec (« Réessayer »), la même compte à partir de sa vraie fin. */
        fun nextOver(over: Pair<Long, Long>, brew: BrewSession?, now: Long): Pair<Long, Long> = when {
            brew == null || brew.finished == (over.first == brew.id) -> over
            brew.finished -> brew.id to now
            else -> 0L to 0L
        }
    }
}

/**
 * Widget et raccourcis de l'icône, réécrits quand ce qu'ils montrent change. Ce qui change avec l'heure est attendu ici, et
 * demandé aussi à Android (alarme qui ne réveille pas le téléphone) : l'app peut être endormie ou fermée d'ici là.
 */
class LauncherTiles(private val app: Context, private val settings: SettingsStore, private val teas: TeaDao, private val machine: MachineController) {
    /** Langue changée, widget posé : tout est réécrit. */
    private val refresh = MutableStateFlow(0)
    /** Dernière infusion vue finie, et quand. */
    @Volatile private var over = 0L to 0L

    fun refresh() { refresh.update { it + 1 } }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start(scope: CoroutineScope) {
        val last = settings.settings.map { it.lastTeaId }.distinctUntilChanged().flatMapLatest { teas.observe(it) }.distinctUntilChanged()
        val metric = settings.settings.map { it.metric }.distinctUntilChanged()
        val alert = machine.state.map { alertOf(it.connected, it.status, it.subStatus) }.distinctUntilChanged()
        scope.launch {
            combine(machine.brew, alert, settings.scheduledBrew, combine(last, metric, ::Pair), refresh) { b, a, t, (tea, m), _ -> data(b, a, t, tea, m) }
                .collectLatest { follow(it) }
        }
        scope.launch { combine(last, refresh, ::Pair).collect { (tea, _) -> shortcuts(tea) } }
    }

    private fun data(brew: BrewSession?, alert: UiText?, timer: ScheduledBrew?, last: Tea?, metric: Boolean): TileData {
        over = TileData.nextOver(over, brew, System.currentTimeMillis())
        return TileData(brew, alert, timer, last, metric, over.second)
    }

    private suspend fun follow(d: TileData) {
        while (true) {
            val now = System.currentTimeMillis()
            show(d, now)
            val next = d.changesAt(now)
            if (next <= now) return
            delay(next - now + MARGIN_MS)
        }
    }

    /** Une fois, avec ce qui est enregistré : widget posé ou réveillé par Android, app pas encore ouverte. */
    suspend fun renderNow() {
        val s = settings.settings.first()
        val st = machine.state.value
        show(data(machine.brew.value, alertOf(st.connected, st.status, st.subStatus), settings.scheduledBrew.first(), teas.get(s.lastTeaId), s.metric), System.currentTimeMillis())
    }

    private fun alertOf(connected: Boolean, status: Int?, sub: Int?): UiText? = if (connected) MachineTexts.alert(status, sub)?.title else null

    private fun show(d: TileData, now: Long) {
        // Un lanceur capricieux ne doit jamais gêner une infusion.
        runCatching {
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(app, TeaWidget::class.java))
            if (ids.isEmpty()) return
            manager.updateAppWidget(ids, views(app, d.face(now)))
            val alarms = app.getSystemService(AlarmManager::class.java) ?: return
            val wake = PendingIntent.getBroadcast(app, 0, Intent(app, TeaWidget::class.java).setAction(TeaWidget.REFRESH), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val next = d.changesAt(now)
            if (next > now) alarms.set(AlarmManager.RTC, next + MARGIN_MS, wake) else alarms.cancel(wake)
        }.onFailure { Log.w("Infusion", "widget non mis à jour", it) }
    }

    private fun shortcuts(last: Tea?) {
        runCatching {
            val manager = app.getSystemService(ShortcutManager::class.java) ?: return
            manager.dynamicShortcuts = listOfNotNull(
                last?.let { shortcut("refaire", LaunchAsk.REPEAT, app.getString(R.string.home_repeat), app.getString(R.string.shortcut_repeat, it.name), R.drawable.shortcut_repeat, 0) },
                shortcut("manuel", LaunchAsk.MANUAL, app.getString(R.string.home_manual), app.getString(R.string.shortcut_manual), R.drawable.shortcut_manual, 1),
            )
        }.onFailure { Log.w("Infusion", "raccourcis non mis à jour", it) }
    }

    private fun shortcut(id: String, ask: LaunchAsk, short: String, long: String, icon: Int, rank: Int): ShortcutInfo =
        ShortcutInfo.Builder(app, id).setShortLabel(short).setLongLabel(long).setIcon(Icon.createWithResource(app, icon)).setRank(rank).setIntent(intent(app, ask)).build()

    companion object {
        private const val MARGIN_MS = 1_000L

        private fun intent(context: Context, ask: LaunchAsk?): Intent =
            MainActivity.open(context).putExtra(LaunchAsk.EXTRA, ask?.action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        private fun open(context: Context, ask: LaunchAsk?): PendingIntent =
            PendingIntent.getActivity(context, 10 + (ask?.ordinal ?: -1), intent(context, ask), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        internal fun views(context: Context, face: WidgetFace): RemoteViews = RemoteViews(context.packageName, R.layout.widget_tea).apply {
            val (label, title, detail) = when (face) {
                is WidgetFace.Brewing -> Triple(
                    context.getString(R.string.widget_brewing), face.name,
                    // « Infusion en cours » dit déjà l'étape d'infusion.
                    face.alert?.resolve(context) ?: if (face.phase == BrewPhase.STEEPING) "" else context.getString(face.phase.label),
                )
                is WidgetFace.Over -> Triple(context.getString(face.label), face.name, "")
                is WidgetFace.Timer -> Triple(context.getString(R.string.widget_timer), face.name, context.getString(R.string.widget_timer_at, "%d:%02d".format(java.util.Locale.ROOT, face.hour, face.minute)))
                is WidgetFace.Repeat -> Triple(context.getString(R.string.widget_last), face.name, specs(context, face))
                WidgetFace.Empty -> Triple(context.getString(R.string.app_name), context.getString(R.string.widget_empty), "")
            }
            setTextViewText(R.id.widget_label, label)
            setTextViewText(R.id.widget_title, title)
            setTextViewText(R.id.widget_detail, detail)
            setViewVisibility(R.id.widget_detail, if (detail.isEmpty()) View.GONE else View.VISIBLE)
            val endsAt = (face as? WidgetFace.Brewing)?.takeIf { it.alert == null }?.endsAt ?: 0L
            setViewVisibility(R.id.widget_countdown, if (endsAt > 0) View.VISIBLE else View.GONE)
            setChronometerCountDown(R.id.widget_countdown, true)
            // Android fait avancer le décompte lui-même, sans réveiller l'app.
            setChronometer(R.id.widget_countdown, SystemClock.elapsedRealtime() + (endsAt - System.currentTimeMillis()).coerceAtLeast(0), null, endsAt > 0)
            setViewVisibility(R.id.widget_repeat, if (face is WidgetFace.Repeat) View.VISIBLE else View.GONE)
            setTextViewText(R.id.widget_repeat, context.getString(R.string.home_repeat))
            setOnClickPendingIntent(android.R.id.background, open(context, null))
            setOnClickPendingIntent(R.id.widget_repeat, open(context, LaunchAsk.REPEAT))
        }

        private fun specs(context: Context, r: WidgetFace.Repeat): String = listOf(
            MachineLimits.temperatureLabel(r.temperature, r.metric),
            MachineLimits.waterLabel(r.waterMl, r.metric, comma = AppLanguage.current(context) == MachineLanguage.FR),
            MachineLimits.steepLabel(r.steepSeconds),
        ).joinToString(" · ")
    }
}

/** Widget « dernier thé » : décompte pendant l'infusion, minuteur, ou « Refaire ». */
class TeaWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == REFRESH) render(context) else super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context)

    /** L'app a pu être réveillée pour ça seulement : le temps d'écrire le widget est demandé à Android. */
    private fun render(context: Context) {
        val container = (context.applicationContext as InfusionApp).container
        val pending = goAsync()
        container.appScope.launch { try { container.tiles.renderNow() } finally { pending.finish() } }
    }

    companion object {
        /** Alarme de [LauncherTiles] : l'heure de montrer autre chose est passée. */
        const val REFRESH = "fr.theworms.infusion.WIDGET"
    }
}
