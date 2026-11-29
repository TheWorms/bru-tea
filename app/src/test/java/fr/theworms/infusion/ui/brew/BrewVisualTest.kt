package fr.theworms.infusion.ui.brew

import fr.theworms.infusion.ble.AlertKind
import fr.theworms.infusion.ble.AlertMotion
import fr.theworms.infusion.ble.BrewPhase
import fr.theworms.infusion.ble.BrewProblem
import fr.theworms.infusion.ble.BrewSession
import fr.theworms.infusion.ble.MachineAlert
import fr.theworms.infusion.ble.MachineTexts
import fr.theworms.infusion.domain.TeaType
import fr.theworms.infusion.text.raw
import fr.theworms.infusion.ui.anim.Display
import fr.theworms.infusion.ui.anim.MachinePart
import fr.theworms.infusion.ui.anim.tankDropFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ce que montre l'animation pendant l'infusion : étape (dite par la machine ou estimée), avancées, machine, familles, fiche. */
class BrewVisualTest {
    private val t0 = 1_000_000L
    private fun session(phase: BrewPhase = BrewPhase.FILLING, steep: Int = 120, accepted: Boolean = true, startedAt: Long = t0, finished: Boolean = false, problem: BrewProblem? = null) =
        BrewSession("Mao Xie", 90, 250, steep, phase = phase, accepted = accepted, acceptedAt = t0, steepStartedAt = if (accepted) startedAt else 0L, finished = finished, problem = problem)

    @Test fun `avant l'acceptation, l'envoi`() {
        val v = BrewTimeline.of(session(phase = BrewPhase.SENDING, accepted = false), t0)
        assertEquals(BrewStage.SEND, v.stage)
        assertEquals(0L, v.readyAt)
    }

    @Test fun `machine muette, remplissage estimé, puis infusion jusqu'à la fin du décompte, où l'image attend qu'elle parle`() {
        val s = session()
        BrewTimeline.of(s, t0 + 10_000).let { assertEquals(BrewStage.FILL, it.stage); assertEquals(0.4f, it.fill, 1e-3f) }
        BrewTimeline.of(s, t0 + 40_000).let { assertEquals(BrewStage.STEEP, it.stage); assertEquals(15f / 95f, it.steep, 1e-3f) }
        // Le service ne se devine pas : la machine qui se tait peut encore infuser.
        BrewTimeline.of(s, t0 + 130_000).let { assertEquals(BrewStage.STEEP, it.stage); assertEquals(1f, it.steep, 1e-3f) }
        assertEquals(t0 + 120_000 + BrewTimeline.SERVE_MS, BrewTimeline.of(s, t0 + 40_000).readyAt)
    }

    @Test fun `infusion courte, le remplissage estimé ne prend pas plus de 30 % de la durée`() {
        val s = session(steep = 60)
        assertEquals(BrewStage.FILL, BrewTimeline.of(s, t0 + 17_000).stage)
        assertEquals(BrewStage.STEEP, BrewTimeline.of(s, t0 + 19_000).stage)
    }

    @Test fun `début réel de l'infusion dit par la machine, l'avancée part de là`() {
        val s = session(phase = BrewPhase.STEEPING, startedAt = t0 + 30_000)
        BrewTimeline.of(s, t0 + 90_000).let { assertEquals(BrewStage.STEEP, it.stage); assertEquals(0.5f, it.steep, 1e-3f) }
        assertEquals(BrewStage.SERVE, BrewTimeline.of(s, t0 + 151_000).stage)
    }

    @Test fun `service et thé prêt dits par la machine`() {
        assertEquals(BrewStage.SERVE, BrewTimeline.of(session(phase = BrewPhase.SERVING), t0 + 5_000).stage)
        BrewTimeline.of(session(phase = BrewPhase.DONE, finished = true), t0 + 5_000).let { assertEquals(BrewStage.DONE, it.stage); assertEquals(1f, it.serve) }
    }

    @Test fun `arrêtée en route, l'image reste à son étape, le temps ne la fait plus avancer`() {
        val s = session(finished = true, problem = BrewProblem.STOPPED)
        assertEquals(BrewTimeline.of(s, t0 + 1_000), BrewTimeline.of(s, t0 + 500_000))
        assertEquals(BrewStage.FILL, BrewTimeline.of(s, t0 + 500_000).stage)
    }

    @Test fun `anneau, de 5 % à plein, sans jamais reculer`() {
        val s = session()
        val values = (0..160 step 5).map { BrewTimeline.ring(BrewTimeline.of(s, t0 + it * 1000L)) }
        assertEquals(0.05f, values.first(), 1e-3f)
        assertTrue(values.zipWithNext().all { (a, b) -> b >= a - 1e-4f })
        assertEquals(1f, BrewTimeline.ring(BrewTimeline.of(session(phase = BrewPhase.DONE, finished = true), t0)))
    }

    @Test fun `l'image ne recule pas quand la machine annonce le vrai début après l'estimation, ni quand on l'arrête`() {
        val silent = session(steep = 20)
        val shown = BrewTimeline.of(silent, t0 + 20_000)
        // 25 s après l'acceptation, la machine dit enfin « infusion » : le décompte repart de là, l'image attend.
        val told = session(phase = BrewPhase.STEEPING, steep = 20, startedAt = t0 + 25_000)
        assertEquals(shown, BrewTimeline.hold(shown, BrewTimeline.of(told, t0 + 26_000)))
        // Elle la dépasse ensuite : l'image repart.
        BrewTimeline.hold(shown, BrewTimeline.of(told, t0 + 50_000)).let { assertEquals(BrewStage.SERVE, it.stage) }
        // Arrêtée en pleine infusion estimée : l'image reste où elle était (et pas au remplissage, dernière étape dite).
        val steeping = BrewTimeline.of(session(), t0 + 90_000)
        assertEquals(steeping, BrewTimeline.hold(steeping, BrewTimeline.of(session(finished = true, problem = BrewProblem.STOPPED), t0 + 91_000)))
    }

    @Test fun `décompte, comme avant, depuis l'acceptation, rien une fois servi ou fini`() {
        assertEquals(110, BrewTimeline.remaining(session(), t0 + 10_000))
        assertEquals(0, BrewTimeline.remaining(session(), t0 + 200_000))
        assertNull(BrewTimeline.remaining(session(phase = BrewPhase.SERVING), t0 + 10_000))
        assertNull(BrewTimeline.remaining(session(finished = true), t0 + 10_000))
    }

    @Test fun `familles, noir, blanc, vert, rooibos (par sa fiche ou son nom), et le reste en autres`() {
        assertEquals(SteepFamily.NOIR, SteepFamily.of(TeaType.BLACK, "Thé noir au chocolat", "black-the-noir-au-chocolat"))
        assertEquals(SteepFamily.BLANC, SteepFamily.of(TeaType.WHITE, "Bai Hao Yin Zhen", null))
        assertEquals(SteepFamily.VERT, SteepFamily.of(TeaType.GREEN, "Sencha", null))
        assertEquals(SteepFamily.ROOIBOS, SteepFamily.of(TeaType.HERBAL, "Rooibos vanille", "herbal-rooibos-vanille"))
        assertEquals(SteepFamily.ROOIBOS, SteepFamily.of(TeaType.HERBAL, "Mon ROOIBOS du matin", null))
        assertEquals(SteepFamily.AUTRES, SteepFamily.of(TeaType.OOLONG, "Mao Xie", "oolong-mao-xie"))
        assertEquals(SteepFamily.AUTRES, SteepFamily.of(TeaType.HERBAL, "Camomille", "herbal-camomille"))
        assertEquals(SteepFamily.AUTRES, SteepFamily.of(null, "Infusion manuelle", null))
    }

    @Test fun `fiche, ses phrases, sans les bouts trop courts`() {
        val tips = teaTips("« Crabe velu », cultivar d'Anxi aux feuilles duveteuses et dentelées. Tasse florale et fraîche, plus simple que le Tie Guan Yin. Ok. 3 g de thé pour 250 ml.")
        assertEquals(listOf("« Crabe velu », cultivar d'Anxi aux feuilles duveteuses et dentelées.", "Tasse florale et fraîche, plus simple que le Tie Guan Yin.", "3 g de thé pour 250 ml."), tips)
        assertEquals(emptyList<String>(), teaTips(""))
    }

    @Test fun `machine, le réservoir baisse au remplissage, le thé coule au service, la vapeur monte une fois prêt`() {
        val drop = tankDropFor(250)
        machineLook(BrewVisual(BrewStage.FILL, 0.5f, 0f, 0f, 0L), 250, null, live = true, offline = false).let {
            assertEquals(drop / 2, it.tankDrop, 1e-3f); assertTrue(it.bubbles); assertEquals(Display.ON, it.display)
        }
        machineLook(BrewVisual(BrewStage.SERVE, 1f, 1f, 0.3f, 0L), 250, null, live = true, offline = false).let { assertTrue(it.pour); assertEquals(0.3f, it.cup) }
        machineLook(BrewVisual(BrewStage.DONE, 1f, 1f, 1f, 0L), 250, null, live = false, offline = false).let { assertTrue(it.steam); assertFalse(it.pour); assertEquals(1f, it.cup) }
        assertEquals(Display.PULSE, machineLook(BrewVisual(BrewStage.SEND, 0f, 0f, 0f, 0L), 250, null, live = true, offline = false).display)
    }

    @Test fun `demande pendant l'infusion, la pièce en cause, bulles et filet arrêtés, liaison perdue, rien d'arrêté, machine grisée`() {
        val water = MachineTexts.alert(5, 124)!!
        machineLook(BrewVisual(BrewStage.FILL, 0.5f, 0f, 0f, 0L), 250, water, live = true, offline = false).let {
            assertEquals(MachinePart.RESERVOIR, it.part); assertFalse(it.bubbles)
        }
        val lost = MachineAlert(AlertKind.OFFLINE, raw("Maker One ne répond pas"), raw("Reconnexion…"))
        machineLook(BrewVisual(BrewStage.SERVE, 1f, 1f, 0.5f, 0L), 250, lost, live = true, offline = true).let {
            assertNull(it.part); assertTrue(it.pour); assertTrue(it.offline)
        }
    }

    @Test fun `demandes, le geste et la pièce de chacune`() {
        assertEquals(AlertMotion.LID_CLOSE, MachineTexts.alert(5, 122)!!.motion)
        assertEquals(AlertMotion.LID_OPEN, MachineTexts.alert(5, 123)!!.motion)
        assertEquals(AlertMotion.CUP_PLACE, MachineTexts.alert(5, 120)!!.motion)
        assertEquals(AlertMotion.CUP_REMOVE, MachineTexts.alert(5, 121)!!.motion)
        assertEquals(MachinePart.PLATEAU, MachinePart.of(AlertMotion.CUP_PLACE))
        assertEquals(MachinePart.TASSE, MachinePart.of(AlertMotion.CUP_REMOVE))
        assertEquals(MachinePart.CHAMBRE, MachinePart.of(MachineTexts.alert(5, 125)!!.motion))
        assertEquals(MachinePart.BUSE, MachinePart.of(MachineTexts.alert(5, 126)!!.motion))
        assertEquals(MachinePart.ECRAN, MachinePart.of(MachineTexts.alert(MachineTexts.ERROR, null)!!.motion))
        assertEquals(MachinePart.COUVERCLE, MachinePart.of(MachineTexts.alert(MachineTexts.LID_REMINDER, null)!!.motion))
    }
}
