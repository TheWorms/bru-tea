package fr.theworms.infusion.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import fr.theworms.infusion.InfusionApp
import fr.theworms.infusion.R
import fr.theworms.infusion.catalog.CatalogEntry
import fr.theworms.infusion.ui.about.AboutContent
import fr.theworms.infusion.ui.about.readLicence
import fr.theworms.infusion.domain.TeaType
import fr.theworms.infusion.ui.brew.TimerSheetContent
import fr.theworms.infusion.ui.components.specLine
import fr.theworms.infusion.ui.teas.BrewButtons
import fr.theworms.infusion.ui.theme.Accent
import fr.theworms.infusion.ui.theme.InfusionTheme
import fr.theworms.infusion.ui.theme.NavDisplay
import fr.theworms.infusion.ui.theme.ThemeMode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Écran étroit (360 dp) et police agrandie : rien de coupé, et les boutons restent atteignables. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PetitEcranTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<InfusionApp>()
    private fun s(id: Int, vararg args: Any) = app.getString(id, *args)

    private fun show(fontScale: Float = 1f, content: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            InfusionTheme(ThemeMode.LIGHT, Accent.SAUGE, NavDisplay.BOTH) { content() }
        }
    }

    /** Texte entier sur une ligne : ni coupé au milieu d'un mot, ni plus large que sa place. */
    private fun SemanticsNodeInteraction.assertWhole() {
        val results = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        val r = results.first()
        val need = r.multiParagraph.maxIntrinsicWidth
        assertTrue("texte coupé : « ${r.layoutInput.text} », ${r.lineCount} lignes, $need px pour ${r.size.width}",
            r.lineCount == 1 && !r.multiParagraph.didExceedMaxLines && need <= r.size.width + 1f)
    }

    private fun buttons(fontScale: Float) {
        show(fontScale) { Box(Modifier.padding(horizontal = 20.dp)) { BrewButtons(true, specLine(95, 250, 180), {}, {}) } }
        listOf(s(R.string.action_brew), s(R.string.action_schedule), "95 °C · 250 ml · 3:00").forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertWhole() }
    }

    @Config(qualifiers = "fr-w360dp-h640dp-xxhdpi", sdk = [35])
    @Test fun `« Infuser » et « Programmer » entiers à 360 dp`() = buttons(1f)

    @Config(qualifiers = "fr-w393dp-h852dp-xxhdpi", sdk = [35])
    @Test fun `« Infuser » et « Programmer » entiers à 393 dp`() = buttons(1f)

    @Config(qualifiers = "fr-w360dp-h640dp-xxhdpi", sdk = [35])
    @Test fun `« Infuser » et « Programmer » entiers à 360 dp en grande police`() = buttons(1.6f)

    @Config(qualifiers = "fr-w360dp-h640dp-xxhdpi", sdk = [35])
    @Test fun `minuteur, raccourcis entiers et bouton toujours visible à 360 × 640 dp`() {
        show(1.3f) { TimerSheetContent("Sencha", 80, 250, 90, dose = "4,5 g de thé", onConfirm = { _, _ -> }) }
        listOf(R.string.timer_in_30, R.string.timer_in_60).forEach { compose.onNodeWithText(s(it), useUnmergedTree = true).assertWhole() }
        compose.onNodeWithText(s(R.string.timer_confirm, "7:00")).assertIsDisplayed()
        compose.onNodeWithText(s(R.string.timer_check_cup)).performScrollTo().assertIsDisplayed()
    }

    @Config(qualifiers = "fr-w360dp-h640dp-xxhdpi", sdk = [35])
    @Test fun `à propos, confidentialité, licences lisibles et crédits`() {
        val e = CatalogEntry("a", "Achillée", emptyList(), TeaType.HERBAL, "", 100, 250, 300, null, "p.webp", "Untel, CC BY-SA 3.0", "", false, caution = null, cautionEn = null, unsuitable = null, adjusted = false)
        show { AboutContent(listOf(e), ownUpdates = false, onBack = {}) }
        compose.onNodeWithText(s(R.string.about_unofficial)).assertIsDisplayed()
        listOf("Apache-2.0.txt" to "Apache License", "Outfit-OFL.txt" to "SIL OPEN FONT LICENSE", "Manrope-OFL.txt" to "SIL OPEN FONT LICENSE")
            .forEach { (file, title) -> assertTrue(file, readLicence(app, file).contains(title)) }
    }
}
