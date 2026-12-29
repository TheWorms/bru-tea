package fr.theworms.infusion.ble

import fr.theworms.infusion.R
import fr.theworms.infusion.text.UiText
import fr.theworms.infusion.text.text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Arrêt plus clair (0.1.24, comme l'app BRU 1.13.1) et firmware ancien signalé. */
class ArretEtFirmwareTest {
    private fun stopped() = BrewSession("Sencha", 80, 250, 90, accepted = true, commandSent = true, finished = true, problem = BrewProblem.STOPPED, message = text(R.string.brew_stop_sent))

    @Test fun `relecture après l'arrêt, en infusion ou en service, arrêtée, ou sans réponse`() {
        assertEquals(BrewRules.StopCheck.STILL_BREWING, BrewRules.stopCheck(MachineTexts.BREWING))
        assertEquals(BrewRules.StopCheck.STILL_BREWING, BrewRules.stopCheck(MachineTexts.DISPENSING))
        assertEquals(BrewRules.StopCheck.STOPPED, BrewRules.stopCheck(MachineTexts.STANDBY))
        assertEquals(BrewRules.StopCheck.STOPPED, BrewRules.stopCheck(MachineTexts.MENU))
        assertEquals(BrewRules.StopCheck.STOPPED, BrewRules.stopCheck(MachineTexts.BLUETOOTH_MENU))
        assertEquals(BrewRules.StopCheck.STOPPED, BrewRules.stopCheck(MachineTexts.ALARM_TIMER))
        assertEquals(BrewRules.StopCheck.UNKNOWN, BrewRules.stopCheck(null))
        // Elle attend de l'eau, une tasse, le couvercle : l'infusion repart peut-être ensuite. Rien n'est affirmé.
        assertEquals(BrewRules.StopCheck.UNKNOWN, BrewRules.stopCheck(MachineTexts.WARNING, 124))
        assertEquals(BrewRules.StopCheck.UNKNOWN, BrewRules.stopCheck(MachineTexts.LID_REMINDER))
        assertEquals(BrewRules.StopCheck.UNKNOWN, BrewRules.stopCheck(MachineTexts.ERROR))
        // « Bonne dégustation » (5/30) : la machine a fini, elle n'infuse plus.
        assertEquals(BrewRules.StopCheck.STOPPED, BrewRules.stopCheck(MachineTexts.BREWING, MachineTexts.SUB_ENJOY))
        assertEquals(BrewRules.StopCheck.STILL_BREWING, BrewRules.stopCheck(MachineTexts.BREWING, MachineTexts.SUB_STEEPING))
    }

    @Test fun `après l'échéance, une machine qui répond en infusant ou en attendant garde la session, une demi-heure au plus`() {
        val t0 = 1_000_000L
        val s = BrewSession("Sencha", 80, 250, 60, accepted = true, acceptedAt = t0, steepStartedAt = t0)
        val late = s.deadline + 60_000
        // Elle attend de l'eau et répond : la session reste.
        assertFalse(BrewRules.onTick(s, late, lastFrameAt = late - 2_000, machineBusy = true).finished)
        // Elle ne répond plus, ou n'infuse plus : clôture comme avant.
        assertTrue(BrewRules.onTick(s, late, lastFrameAt = late - 60_000, machineBusy = true).finished)
        assertTrue(BrewRules.onTick(s, late, lastFrameAt = late - 2_000, machineBusy = false).finished)
        // Au-delà d'une demi-heure, la session se clôt quand même.
        val muchLater = s.deadline + BrewRules.HOLD_MS + 1
        assertTrue(BrewRules.onTick(s, muchLater, lastFrameAt = muchLater - 2_000, machineBusy = true).finished)
    }

    @Test fun `eau, la quantité que la machine versera vraiment, pas de demi-pas sur un firmware ancien`() {
        assertEquals(150, MakerOneProtocol.waterMl(MakerOneProtocol.waterCode(125, halfStepsAllowed = false)))
        assertEquals(125, MakerOneProtocol.waterMl(MakerOneProtocol.waterCode(125, halfStepsAllowed = true)))
        assertEquals(250, MakerOneProtocol.waterMl(MakerOneProtocol.waterCode(250, halfStepsAllowed = false)))
        // Toutes les quantités de l'app (100 à 350 ml par 25) : le code envoyé redonne la quantité demandée.
        for (ml in 100..350 step 25) assertEquals(ml, MakerOneProtocol.waterMl(MakerOneProtocol.waterCode(ml, halfStepsAllowed = true)))
    }

    @Test fun `le message dit si la machine s'est arrêtée ou s'il faut l'arrêter sur la machine`() {
        assertEquals(text(R.string.brew_stop_confirmed), BrewRules.onStopChecked(stopped(), BrewRules.StopCheck.STOPPED).message)
        assertEquals(text(R.string.brew_stop_still), BrewRules.onStopChecked(stopped(), BrewRules.StopCheck.STILL_BREWING).message)
        // Sans réponse, rien n'est affirmé : « Arrêt envoyé » reste.
        assertEquals(text(R.string.brew_stop_sent), BrewRules.onStopChecked(stopped(), BrewRules.StopCheck.UNKNOWN).message)
    }

    @Test fun `une session qui n'est plus arrêtée par l'utilisateur n'est pas touchée`() {
        val refused = stopped().copy(problem = BrewProblem.REFUSED, message = null as UiText?)
        assertEquals(refused, BrewRules.onStopChecked(refused, BrewRules.StopCheck.STOPPED))
    }

    @Test fun `firmware ancien seulement s'il est lisible et antérieur au 29 juin 2026`() {
        assertTrue(MachineState(firmware = "150526-1").firmwareOutdated)
        assertTrue(MachineState(firmware = "181125").firmwareOutdated)
        assertFalse(MachineState(firmware = "290626").firmwareOutdated)
        assertFalse(MachineState(firmware = "011126-3").firmwareOutdated)
        assertFalse(MachineState(firmware = null).firmwareOutdated)
        assertFalse(MachineState(firmware = "v1.10").firmwareOutdated)
    }
}
