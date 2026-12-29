package fr.theworms.infusion.ble

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Minuteur réglé sur la machine (elle le garde et lance le thé seule à l'heure dite) : ce que l'app en retient pour
 * l'afficher et suivre l'infusion à l'heure. `startAt` : heure de départ (millisecondes), calculée à l'envoi.
 */
data class ScheduledBrew(
    val name: String, val temperature: Int, val waterMl: Int, val steepSeconds: Int, val teaId: Long?,
    val hour: Int, val minute: Int, val startAt: Long,
) {
    /** Thé prêt vers (millisecondes) : départ, remplissage et service estimés, infusion. */
    val readyAt: Long get() = startAt + TimerPlan.FILL_SERVE_MS + steepSeconds * 1000L

    fun toJson(): String = JsonObject(
        buildMap {
            put("nom", JsonPrimitive(name)); put("temperature", JsonPrimitive(temperature)); put("eau", JsonPrimitive(waterMl))
            put("duree", JsonPrimitive(steepSeconds)); put("heure", JsonPrimitive(hour)); put("minute", JsonPrimitive(minute))
            put("depart", JsonPrimitive(startAt)); if (teaId != null) put("the", JsonPrimitive(teaId))
        },
    ).toString()

    companion object {
        /** Relu tel qu'enregistré ; null s'il est illisible (rien n'est alors affiché). */
        fun fromJson(text: String?): ScheduledBrew? = runCatching {
            val o = Json.parseToJsonElement(text ?: return null).jsonObject
            ScheduledBrew(
                o.getValue("nom").jsonPrimitive.content, o.getValue("temperature").jsonPrimitive.int, o.getValue("eau").jsonPrimitive.int,
                o.getValue("duree").jsonPrimitive.int, o["the"]?.jsonPrimitive?.longOrNull,
                o.getValue("heure").jsonPrimitive.int, o.getValue("minute").jsonPrimitive.int, o.getValue("depart").jsonPrimitive.long,
            )
        }.getOrNull()
    }
}

object TimerPlan {
    /** Remplissage et service estimés, en plus de la durée d'infusion (comme l'heure de fin de la fenêtre d'infusion). */
    const val FILL_SERVE_MS = 50_000L
    /** Après l'heure de départ, l'infusion lancée par la machine est reconnue comme celle du minuteur pendant ce temps. */
    const val FOLLOW_WINDOW_MS = 10 * 60_000L

    /**
     * Temps minimum avant le départ : la machine est jointe, relue et remise à l'heure avant de recevoir le minuteur
     * (quelques secondes, quinze au plus pour la connexion). Plus près, elle partirait tout de suite, ou demain.
     */
    const val MIN_LEAD_MS = 2 * 60_000L

    /**
     * Prochain passage à hh:mm, comme le compte la machine : aujourd'hui s'il est encore à venir, même dans quelques
     * secondes, sinon demain. Un départ trop proche se refuse avec [tooSoon] ; il ne se dit pas « demain ».
     */
    fun startAt(now: ZonedDateTime, hour: Int, minute: Int): ZonedDateTime {
        val today = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    /** Heure de la minute en cours, ou à moins de deux minutes : trop tard pour un minuteur (« Infuser » le fait). */
    fun tooSoon(now: ZonedDateTime, hour: Int, minute: Int): Boolean =
        startAt(now.withSecond(0).withNano(0).minusSeconds(1), hour, minute).isBefore(now.plusSeconds(MIN_LEAD_MS / 1000))

    fun tooSoon(nowMillis: Long, hour: Int, minute: Int, zone: ZoneId = ZoneId.systemDefault()): Boolean =
        tooSoon(Instant.ofEpochMilli(nowMillis).atZone(zone), hour, minute)

    /**
     * Heure et minute à envoyer pour partir à `startAt`. La machine vient d'être mise à l'heure avec le décalage
     * d'aujourd'hui et ne change pas d'heure seule : la nuit d'un changement d'heure, 7:00 demain n'est pas 7:00 sur
     * son horloge.
     */
    fun machineClock(nowMillis: Long, startAt: Long, zone: ZoneId = ZoneId.systemDefault()): Pair<Int, Int> {
        val t = Instant.ofEpochMilli(startAt).atOffset(zone.rules.getOffset(Instant.ofEpochMilli(nowMillis)))
        return t.hour to t.minute
    }

    fun startAt(nowMillis: Long, hour: Int, minute: Int, zone: ZoneId = ZoneId.systemDefault()): Long =
        startAt(Instant.ofEpochMilli(nowMillis).atZone(zone), hour, minute).toInstant().toEpochMilli()

    /**
     * Flèches des minutes : le multiple de 5 suivant ou précédent, l'heure suit (18:55 → 19:00, et pas 18:00 qui serait
     * demain ; 18:13 → 18:15).
     */
    fun stepMinutes(hour: Int, minute: Int, up: Boolean): Pair<Int, Int> {
        val total = hour * 60 + minute
        val next = (if (up) (total / 5 + 1) * 5 else (total + 4) / 5 * 5 - 5).mod(24 * 60)
        return next / 60 to next % 60
    }

    /** Départ demain (et pas aujourd'hui) ? */
    fun isTomorrow(nowMillis: Long, startAt: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean =
        Instant.ofEpochMilli(startAt).atZone(zone).toLocalDate().isAfter(Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate())

    /** Minuteur passé : son infusion est finie depuis longtemps, il n'y a plus rien à montrer. */
    fun isOver(s: ScheduledBrew, nowMillis: Long): Boolean = nowMillis > s.readyAt + FOLLOW_WINDOW_MS

    /** Une infusion vue maintenant sur la machine est-elle celle du minuteur ? (départ passé depuis peu) */
    fun isItsStart(s: ScheduledBrew, nowMillis: Long): Boolean = nowMillis >= s.startAt - 60_000L && nowMillis <= s.startAt + FOLLOW_WINDOW_MS
}

/** Ce que la machine, relue, dit d'un minuteur (sans Android, testé dans MinuteurTest). */
object TimerRules {
    enum class Check {
        /** Pas de réponse : on ne sait pas. */
        NO_ANSWER,
        /** Écran « minuteur » (état 7) : il est réglé. */
        SET,
        /** Elle infuse ou elle sert : le thé est parti. */
        BREWING,
        /** En veille : elle n'affiche pas de minuteur. */
        NONE,
        /** Menu, avertissement, réglages… : l'écran ne dit rien du minuteur. */
        OTHER,
    }

    fun check(status: Int?, sub: Int? = null): Check = when {
        status == null -> Check.NO_ANSWER
        status == MachineTexts.ALARM_TIMER -> Check.SET
        BrewRules.stopCheck(status, sub) == BrewRules.StopCheck.STILL_BREWING -> Check.BREWING
        status == MachineTexts.STANDBY -> Check.NONE
        else -> Check.OTHER
    }

    /** Relevés « en veille » de suite avant de dire que la machine n'affiche plus le minuteur (toutes les 3 s). */
    const val STANDBY_READS = 2
}
