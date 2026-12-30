package fr.theworms.infusion.text

import androidx.compose.ui.res.stringResource
import fr.theworms.infusion.R
import androidx.compose.runtime.Composable
import android.content.Context
import fr.theworms.infusion.ble.MachineLanguage

/**
 * Langue de l'app : celle du téléphone (français, allemand, ou anglais pour toute autre langue), sans réglage dans l'app.
 * Pour une autre langue que le téléphone : paramètres d'Android, Applications › Infusion › Langue (res/xml/locales_config.xml).
 */
object AppLanguage {
    /**
     * Langue des textes réellement affichés (celle choisie, sinon celle qu'Android a retenue parmi les langues
     * du téléphone), lue dans les ressources elles-mêmes : juste aussi avec un téléphone à plusieurs langues.
     */
    fun current(context: Context): MachineLanguage = MachineLanguage.ofTag(context.getString(R.string.lang_code)) ?: MachineLanguage.EN
}

/** Langue dans laquelle l'écran est affiché (pour ce qui s'écrit selon la langue : décimales, notes enregistrées). */
@Composable
fun displayedLanguage(): MachineLanguage = MachineLanguage.ofTag(stringResource(R.string.lang_code)) ?: MachineLanguage.EN
