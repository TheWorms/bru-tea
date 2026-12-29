package fr.theworms.infusion.ui.about

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.theworms.infusion.AppContainer
import fr.theworms.infusion.BuildConfig
import fr.theworms.infusion.R
import fr.theworms.infusion.catalog.Catalog
import fr.theworms.infusion.catalog.CatalogEntry
import fr.theworms.infusion.ui.components.infusionCard
import fr.theworms.infusion.ui.theme.Infusion

private const val CODE_URL = "https://github.com/TheWorms/bru-tea"
private const val ISSUES_URL = "$CODE_URL/issues"
private const val GITHUB_PRIVACY_URL = "https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement"
/** Page d'origine de chaque photo, avec son auteur et sa licence. */
private const val PHOTO_SOURCES_URL = "${Catalog.REPO_URL}/blob/main/data/photos.json"

/** Textes de licence livrés avec l'app (app/src/main/assets/licences), à joindre à ce qu'elle redistribue. */
private val LICENCES = listOf("Apache 2.0" to "Apache-2.0.txt", "Outfit · SIL OFL 1.1" to "Outfit-OFL.txt", "Manrope · SIL OFL 1.1" to "Manrope-OFL.txt")

/** Confidentialité, contact, crédits des photos, licences : ce que Google Play et les auteurs demandent de dire dans l'app. */
@Composable
fun AboutScreen(container: AppContainer, onBack: () -> Unit) {
    val status by container.catalog.status.collectAsStateWithLifecycle()
    val photos = remember(status.count, status.version) { container.catalog.withPhoto().sortedBy { it.name.lowercase() } }
    AboutContent(photos, ownUpdates = container.updater != null, onBack = onBack)
}

@Composable
internal fun AboutContent(photos: List<CatalogEntry>, ownUpdates: Boolean, onBack: () -> Unit) {
    val c = Infusion.colors
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    var credits by rememberSaveable { mutableStateOf(false) }
    var licence by rememberSaveable { mutableStateOf<String?>(null) }
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(Modifier.fillMaxSize().background(c.background)) {
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = stringResource(R.string.action_back), onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.action_back), tint = c.ink)
            }
            Text(stringResource(R.string.about_title), style = MaterialTheme.typography.titleLarge, color = c.ink)
        }
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp + bottom),
        ) {
            item {
                Block("${stringResource(R.string.app_name)} · ${stringResource(R.string.about_version, BuildConfig.VERSION_NAME)}") { Body(stringResource(R.string.about_unofficial)) }
            }
            item {
                Block(stringResource(R.string.about_privacy_title)) {
                    Body(stringResource(R.string.about_privacy_1))
                    Body(stringResource(R.string.about_privacy_2))
                    Body(stringResource(R.string.about_privacy_3))
                    Body(stringResource(R.string.about_privacy_4))
                    if (ownUpdates) Body(stringResource(R.string.about_privacy_updates))
                    val policy = stringResource(R.string.about_privacy_url)
                    LinkRow(stringResource(R.string.about_privacy_link)) { uri.openSafely(policy) }
                    LinkRow(stringResource(R.string.about_github_privacy)) { uri.openSafely(GITHUB_PRIVACY_URL) }
                }
            }
            item {
                Block(stringResource(R.string.about_contact_title)) {
                    Body(stringResource(R.string.about_contact))
                    LinkRow(stringResource(R.string.about_contact_link)) { uri.openSafely(ISSUES_URL) }
                }
            }
            item {
                Block(stringResource(R.string.about_licences_title)) {
                    Body(stringResource(R.string.about_licences))
                    LICENCES.forEach { (label, file) -> LinkRow(label) { licence = file } }
                }
            }
            item {
                Block(stringResource(R.string.about_photos_title)) {
                    Body(stringResource(R.string.about_photos))
                    LinkRow(stringResource(R.string.about_photos_link)) { uri.openSafely(PHOTO_SOURCES_URL) }
                    LinkRow(stringResource(R.string.about_photos_licences)) { uri.openSafely("https://creativecommons.org/licenses/") }
                    if (photos.isEmpty()) Body(stringResource(R.string.about_photos_none))
                    else if (!credits) LinkRow(stringResource(R.string.about_photos_show, photos.size)) { credits = true }
                }
            }
            // Un crédit par photo ; un appui ouvre sa licence quand elle en a une.
            if (credits) items(photos, key = { it.id }) { e ->
                val url = remember(e.photoCredit) { Catalog.licenceUrl(e.photoCredit) }
                // 48 dp de haut pour le doigt, le texte au milieu.
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp))
                        .then(if (url != null) Modifier.clickable(role = Role.Button) { uri.openSafely(url) } else Modifier).padding(horizontal = 4.dp, vertical = 4.dp),
                    contentAlignment = Alignment.CenterStart,
                ) { Text(stringResource(R.string.about_photo_item, e.name, e.photoCredit), style = MaterialTheme.typography.bodySmall, color = c.ink) }
            }
        }
    }
    licence?.let { file ->
        val body = remember(file) { readLicence(context, file) }
        AlertDialog(
            onDismissRequest = { licence = null },
            text = { Text(body, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp), modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { licence = null }) { Text(stringResource(R.string.action_close), color = c.ink) } },
            containerColor = c.card, textContentColor = c.ink,
        )
    }
}

/** Texte d'une licence, retours à la ligne d'origine compris. */
internal fun readLicence(context: Context, file: String): String =
    runCatching { context.assets.open("licences/$file").bufferedReader().use { it.readText() } }.getOrDefault("")

/** Téléphone sans navigateur : le lien ne s'ouvre pas, l'app ne tombe pas. */
private fun UriHandler.openSafely(url: String) { runCatching { openUri(url) } }

@Composable
private fun Block(title: String, content: @Composable () -> Unit) {
    val c = Infusion.colors
    Column(Modifier.padding(bottom = 14.dp).fillMaxWidth().infusionCard().background(c.card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.ink)
        content()
    }
}

@Composable
private fun Body(text: String) { Text(text, style = MaterialTheme.typography.bodyMedium, color = Infusion.colors.ink) }

@Composable
private fun LinkRow(label: String, onClick: () -> Unit) {
    val c = Infusion.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(c.background).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { Text(label, style = MaterialTheme.typography.labelLarge, color = c.accentInk) }
}
