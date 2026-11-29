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

    /** Prochain passage à hh:mm : aujourd'hui s'il est encore à venir (d'au moins une minute), sinon demain. */
    fun startAt(now: ZonedDateTime, hour: Int, minute: Int): ZonedDateTime {
        val today = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        return if (today.isAfter(now.plusSeconds(59))) today else today.plusDays(1)
    }

    fun startAt(nowMillis: Long, hour: Int, minute: Int, zone: ZoneId = ZoneId.systemDefault()): Long =
        startAt(Instant.ofEpochMilli(nowMillis).atZone(zone), hour, minute).toInstant().toEpochMilli()

    /** Départ demain (et pas aujourd'hui) ? */
    fun isTomorrow(nowMillis: Long, startAt: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean =
        Instant.ofEpochMilli(startAt).atZone(zone).toLocalDate().isAfter(Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate())

    /** Minuteur passé : son infusion est finie depuis longtemps, il n'y a plus rien à montrer. */
    fun isOver(s: ScheduledBrew, nowMillis: Long): Boolean = nowMillis > s.readyAt + FOLLOW_WINDOW_MS

    /** Une infusion vue maintenant sur la machine est-elle celle du minuteur ? (départ passé depuis peu) */
    fun isItsStart(s: ScheduledBrew, nowMillis: Long): Boolean = nowMillis >= s.startAt - 60_000L && nowMillis <= s.startAt + FOLLOW_WINDOW_MS
}
