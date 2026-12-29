package fr.theworms.infusion.ble

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Minuteur d'infusion (comme l'app BRU 1.13.1) : trames, heure de départ, ce que l'app en retient. */
class MinuteurTest {
    private fun hex(s: String): ByteArray = s.split(' ').filter { it.isNotBlank() }.map { it.toInt(16).toByte() }.toByteArray()
    private val paris = ZoneId.of("Europe/Paris")
    private fun at(day: Int, h: Int, m: Int) = ZonedDateTime.of(2026, 11, day, h, m, 0, 0, paris)

    @Test fun `minuteur à 7 h 05, même commande que l'infusion, type 2, heure et minute en fin de réglages`() {
        assertArrayEquals(hex("FF 0F 40 02 08 08 04 00 00 00 01 07 05 00 B5"), MakerOneProtocol.alarm(BrewCodes(8, 8, 4), null, 7, 5))
        // L'infusion immédiate ne change pas : type 0, heure et minute à 0.
        assertArrayEquals(hex("FF 0F 40 00 08 08 04 00 00 00 01 00 00 00 A7"), MakerOneProtocol.brew(BrewCodes(8, 8, 4), null))
    }

    @Test fun `minuteur, forme longue avec l'identité comme l'infusion`() {
        val id = BrewIdentity(hex("01 02 03 04 05 06 07 08"), "Sencha")
        val f = MakerOneProtocol.alarm(BrewCodes(8, 8, 4), id, 23, 59)
        assertEquals(75, f.size)
        assertEquals(2, f[3].toInt())
        assertEquals(23, f[11].toInt())
        assertEquals(59, f[12].toInt())
        assertTrue(MakerOneProtocol.isValid(f))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `heure hors de 0 à 23 refusée`() {
        MakerOneProtocol.alarm(BrewCodes(8, 8, 4), null, 24, 0)
    }

    @Test fun `annulation, bouton droit en contrôle 70, et sa réponse 71`() {
        assertArrayEquals(hex("FF 09 46 04 00 00 00 00 94"), MakerOneProtocol.control(MakerOneProtocol.BUTTON_OK))
        assertEquals(Incoming.ControlResult(0, true), MakerOneProtocol.parse(hex("FF 05 47 00 8F")))
    }

    @Test fun `départ, aujourd'hui s'il est encore à venir, sinon demain`() {
        assertEquals(at(29, 7, 0), TimerPlan.startAt(at(29, 5, 30), 7, 0))
        assertEquals(at(30, 7, 0), TimerPlan.startAt(at(29, 7, 30), 7, 0))
        // Trente secondes avant : la machine partirait aujourd'hui. C'est refusé (trop proche), jamais dit « demain ».
        assertEquals(at(29, 7, 0), TimerPlan.startAt(at(29, 6, 59).plusSeconds(30), 7, 0))
        val now = at(29, 22, 0).toInstant().toEpochMilli()
        assertTrue(TimerPlan.isTomorrow(now, TimerPlan.startAt(now, 7, 0, paris), paris))
        assertFalse(TimerPlan.isTomorrow(now, TimerPlan.startAt(now, 23, 15, paris), paris))
    }

    @Test fun `thé prêt vers, et infusion vue à l'heure reconnue comme celle du minuteur`() {
        val start = at(30, 7, 0).toInstant().toEpochMilli()
        val s = ScheduledBrew("Sencha", 80, 250, 90, 3L, 7, 0, start)
        assertEquals(start + TimerPlan.FILL_SERVE_MS + 90_000, s.readyAt)
        assertTrue(TimerPlan.isItsStart(s, start + 20_000))
        assertFalse(TimerPlan.isItsStart(s, start - 5 * 60_000))
        assertFalse(TimerPlan.isItsStart(s, start + TimerPlan.FOLLOW_WINDOW_MS + 1))
        assertFalse(TimerPlan.isOver(s, start))
        assertTrue(TimerPlan.isOver(s, s.readyAt + TimerPlan.FOLLOW_WINDOW_MS + 1))
    }

    @Test fun `ce que l'app retient, relu tel quel, et rien d'un texte illisible`() {
        val s = ScheduledBrew("Thé « du soir »", 90, 300, 180, null, 21, 30, 1_800_000_000_000L)
        assertEquals(s, ScheduledBrew.fromJson(s.toJson()))
        assertEquals(s.copy(teaId = 12L), ScheduledBrew.fromJson(s.copy(teaId = 12L).toJson()))
        assertNull(ScheduledBrew.fromJson("pas du json"))
        assertNull(ScheduledBrew.fromJson(null))
    }

    @Test fun `départ trop proche, minute en cours comprise`() {
        assertFalse(TimerPlan.tooSoon(at(29, 6, 58), 7, 0))
        assertTrue(TimerPlan.tooSoon(at(29, 6, 58).plusSeconds(1), 7, 0))
        assertTrue(TimerPlan.tooSoon(at(29, 7, 0).plusSeconds(40), 7, 0))
        assertFalse(TimerPlan.tooSoon(at(29, 7, 1), 7, 0))
        // De part et d'autre de minuit.
        assertTrue(TimerPlan.tooSoon(at(28, 23, 59).plusSeconds(10), 0, 0))
        assertFalse(TimerPlan.tooSoon(at(28, 23, 50), 0, 0))
    }

    @Test fun `heure envoyée à la machine, la nuit d'un changement d'heure`() {
        // Samedi 27/03/2027 à 22:00, minuteur dimanche à 7:00 (heure d'été) : l'horloge de la machine, restée à
        // l'heure d'hiver, marquera 6:00 à ce moment-là.
        val evening = ZonedDateTime.of(2027, 3, 27, 22, 0, 0, 0, paris).toInstant().toEpochMilli()
        assertEquals(6 to 0, TimerPlan.machineClock(evening, TimerPlan.startAt(evening, 7, 0, paris), paris))
        // Une nuit ordinaire : la même heure.
        val now = at(28, 22, 0).toInstant().toEpochMilli()
        assertEquals(7 to 5, TimerPlan.machineClock(now, TimerPlan.startAt(now, 7, 5, paris), paris))
    }

    @Test fun `flèches des minutes, multiple de 5 suivant, l'heure suit`() {
        assertEquals(19 to 0, TimerPlan.stepMinutes(18, 55, up = true))
        assertEquals(18 to 55, TimerPlan.stepMinutes(19, 0, up = false))
        assertEquals(18 to 15, TimerPlan.stepMinutes(18, 13, up = true))
        assertEquals(18 to 10, TimerPlan.stepMinutes(18, 13, up = false))
        assertEquals(0 to 0, TimerPlan.stepMinutes(23, 58, up = true))
        assertEquals(23 to 55, TimerPlan.stepMinutes(0, 0, up = false))
    }

    @Test fun `ce que la machine dit du minuteur`() {
        assertEquals(TimerRules.Check.NO_ANSWER, TimerRules.check(null))
        assertEquals(TimerRules.Check.SET, TimerRules.check(MachineTexts.ALARM_TIMER))
        assertEquals(TimerRules.Check.BREWING, TimerRules.check(MachineTexts.BREWING, MachineTexts.SUB_FILLING))
        assertEquals(TimerRules.Check.BREWING, TimerRules.check(MachineTexts.DISPENSING))
        assertEquals(TimerRules.Check.NONE, TimerRules.check(MachineTexts.STANDBY))
        listOf(MachineTexts.MENU, MachineTexts.WARNING, MachineTexts.ERROR, MachineTexts.BLUETOOTH_MENU).forEach { assertEquals(TimerRules.Check.OTHER, TimerRules.check(it)) }
        assertEquals(TimerRules.Check.OTHER, TimerRules.check(MachineTexts.BREWING, MachineTexts.SUB_ENJOY))
    }
}
