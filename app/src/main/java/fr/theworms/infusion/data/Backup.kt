package fr.theworms.infusion.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import fr.theworms.infusion.BuildConfig
import fr.theworms.infusion.R
import fr.theworms.infusion.catalog.Catalog
import fr.theworms.infusion.domain.MachineLimits
import fr.theworms.infusion.domain.TeaType
import fr.theworms.infusion.domain.catching
import fr.theworms.infusion.text.UiText
import fr.theworms.infusion.text.plural
import fr.theworms.infusion.text.text
import fr.theworms.infusion.ui.theme.Accent
import fr.theworms.infusion.ui.theme.NavDisplay
import fr.theworms.infusion.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Fichier qui n'est pas une sauvegarde d'Infusion, ou qui ne se lit pas. */
class NotABackupException : IOException("pas une sauvegarde d'Infusion")

/** Sauvegarde faite par une version plus récente de l'app, que celle-ci ne sait pas lire. */
class BackupTooRecentException : IOException("sauvegarde d'une version plus récente")

/**
 * Sauvegarde des thés dans un fichier choisi par l'utilisateur (zip : `infusion.json` et les photos), et reprise. La
 * machine associée n'y est pas : elle s'associe à nouveau sur chaque téléphone. La reprise ajoute, sans rien supprimer.
 */
class Backup(private val context: Context, private val dao: TeaDao, private val photos: PhotoStore, private val settings: SettingsStore) {
    private val lock = Mutex()

    data class Restored(val added: Int, val already: Int)

    /** Ce que montre la carte « Sauvegarde », gardé ici : le sélecteur de fichiers et la rotation recréent l'écran. */
    data class Status(val busy: Boolean = false, val message: UiText? = null, val failed: Boolean = false)
    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    /**
     * « Sauvegarder » dans le fichier choisi, préparé d'abord dans le cache : une photo illisible ou la place qui manque
     * n'abîment pas la sauvegarde qu'on remplace. Raté en route, le fichier est supprimé (coupé, il passerait pour bon) ;
     * une ancienne sauvegarde jamais ouverte reste là.
     */
    suspend fun saveTo(uri: Uri) = report(R.string.backup_save_failed) { withContext(Dispatchers.IO) {
        // Fichier que le sélecteur vient de créer : resté vide, il ne doit pas traîner sous le nom d'une sauvegarde.
        val empty = sizeOf(uri) == 0L
        var opened = false
        var tmp: File? = null
        try {
            val file = File.createTempFile("sauvegarde", ".zip", context.cacheDir).also { tmp = it }
            val n = write(file.outputStream())
            (context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("fichier non ouvert")).use { out ->
                opened = true
                file.inputStream().use { it.copyTo(out) }
            }
            plural(R.plurals.backup_saved, n, n)
        } catch (e: Throwable) {
            if (opened || empty) runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
            throw e
        } finally {
            tmp?.delete()
        }
    } }

    /** Taille du fichier choisi ; null si le gestionnaire de fichiers ne la dit pas. */
    private fun sizeOf(uri: Uri): Long? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
    }.getOrNull()

    /** « Reprendre » le fichier choisi. */
    suspend fun restoreFrom(uri: Uri) = report(R.string.backup_read_failed) {
        val r = (context.contentResolver.openInputStream(uri) ?: throw IOException("fichier non ouvert")).use { read(it) }
        when {
            r.added == 0 && r.already == 0 -> text(R.string.backup_nothing)
            r.already == 0 -> plural(R.plurals.backup_added, r.added, r.added)
            r.added == 0 -> text(R.string.backup_all_there)
            else -> UiText.Join(listOf(plural(R.plurals.backup_added, r.added, r.added), plural(R.plurals.backup_already, r.already, r.already)), " ")
        }
    }

    private suspend fun report(failure: Int, block: suspend () -> UiText) {
        _status.value = Status(busy = true)
        _status.value = try {
            Status(message = block())
        } catch (e: CancellationException) {
            _status.value = Status(); throw e
        } catch (e: Throwable) { // stockage plein, fichier en ligne injoignable, accès refusé, mémoire épuisée…
            Log.w("Infusion", "sauvegarde ou reprise impossible", e)
            Status(failed = true, message = text(when (e) {
                is NotABackupException -> R.string.backup_not_one
                is BackupTooRecentException -> R.string.backup_too_recent
                else -> failure
            }))
        }
    }

    /**
     * Écrit la sauvegarde et rend le nombre de thés. Une photo disparue du téléphone, même pendant l'écriture, est laissée
     * de côté. La liste vient en dernier : un fichier coupé n'en a pas, il est refusé au lieu de passer pour complet.
     */
    suspend fun write(out: OutputStream): Int = withContext(Dispatchers.IO) { lock.withLock {
        ZipOutputStream(out.buffered()).use { zip ->
            val teas = dao.observeAll().first()
            val options = settings.settings.first()
            val written = mutableMapOf<Long, String>()
            teas.forEachIndexed { i, t ->
                val file = t.photoPath?.let(::File)?.takeIf { it.isFile && it.length() in 1..MAX_PHOTO } ?: return@forEachIndexed
                val input = try { file.inputStream() } catch (e: FileNotFoundException) { return@forEachIndexed }
                val entry = "photos/${i + 1}.webp"
                input.use { zip.putNextEntry(ZipEntry(entry)); it.copyTo(zip); zip.closeEntry() }
                written[t.id] = entry
            }
            val json = JsonObject(mapOf(
                "format" to JsonPrimitive(FORMAT), "version" to JsonPrimitive(VERSION), "app" to JsonPrimitive(BuildConfig.VERSION_NAME),
                "options" to JsonObject(mapOf(
                    "theme" to JsonPrimitive(options.theme.name), "couleur" to JsonPrimitive(options.accent.name), "menu" to JsonPrimitive(options.navDisplay.name),
                    "metrique" to JsonPrimitive(options.metric), "bip" to JsonPrimitive(options.alertSound), "vibration" to JsonPrimitive(options.alertVibration),
                )),
                "thes" to JsonArray(teas.map { it.toJson(written[it.id]) }),
            ))
            zip.putNextEntry(ZipEntry(TEAS)); zip.write(json.toString().toByteArray()); zip.closeEntry()
            teas.size
        }
    } }

    /**
     * Reprend une sauvegarde : ses thés s'ajoutent, ceux déjà là (même nom, mêmes réglages) ne sont ni doublés ni
     * modifiés. Les options d'affichage ne sont reprises que sur une app encore vide. Rien n'est ajouté si le fichier
     * ne se lit pas jusqu'au bout.
     */
    suspend fun read(input: InputStream): Restored = withContext(Dispatchers.IO) { lock.withLock {
        val tmp = File(context.cacheDir, "reprise").apply { deleteRecursively(); mkdirs() }
        try {
            val (root, images) = unzip(input, tmp)
            if (root.text("format") != FORMAT) throw NotABackupException()
            if ((root.int("version") ?: 0) > VERSION) throw BackupTooRecentException()
            val items = (root["thes"] as? JsonArray)?.take(MAX_TEAS)?.mapNotNull { it as? JsonObject } ?: throw NotABackupException()
            val known = dao.observeAll().first()
            // Thés de la machine dans l'ordre de leurs positions : les premiers gardent leur place s'il n'y en a pas assez.
            val teas = items.sortedBy { it.int("position") ?: Int.MAX_VALUE }.mapNotNull { o -> o.toTea()?.let { o to it } }
            val present = alreadyThere(teas.map { it.second }, known)
            var places = MachineLimits.PRESETS - known.count { it.onMachine }
            val fresh = mutableListOf<Tea>()
            val adopted = mutableListOf<String>()
            try {
                for ((i, item) in teas.withIndex()) {
                    if (i in present) continue
                    val (o, tea) = item
                    val onMachine = tea.onMachine && places > 0
                    if (onMachine) places--
                    val photo = o.text("photo")?.let { images.remove(it) }?.let { photos.adopt(it) }?.also { adopted += it }
                    fresh += tea.copy(
                        onMachine = onMachine, synced = !onMachine, photoPath = photo,
                        // Positions reprises telles quelles si rien n'est encore sur la machine : l'ordre d'avant revient.
                        machineSlot = tea.machineSlot.takeIf { onMachine && known.none { it.onMachine } },
                        photoSource = tea.photoSource.takeIf { photo != null }, photoEtag = tea.photoEtag.takeIf { photo != null },
                    )
                }
                dao.insertAll(fresh)
            } catch (e: Throwable) { // plus de place : rien n'est repris à moitié, la reprise peut être refaite
                adopted.forEach { photos.delete(it) }
                throw e
            }
            // Les thés sont là : des options non écrites ne font pas échouer la reprise.
            if (known.isEmpty()) (root["options"] as? JsonObject)?.let { o -> catching { restoreOptions(o) }.onFailure { Log.w("Infusion", "options non reprises", it) } }
            Restored(fresh.size, present.size)
        } finally {
            tmp.deleteRecursively()
        }
    } }

    /**
     * Rangs des thés du fichier déjà sur le téléphone. Chacun n'en vaut qu'un : de deux homonymes de mêmes réglages, seul
     * celui qui manque revient. Le même thé d'abord (date de création), puis la même origine, puis n'importe quel homonyme.
     */
    private fun alreadyThere(teas: List<Tea>, known: List<Tea>): Set<Int> {
        val left = known.groupBy { it.identity() }.mapValues { it.value.toMutableList() }
        val found = mutableSetOf<Int>()
        val same = listOf<(Tea, Tea) -> Boolean>({ a, b -> a.createdAt == b.createdAt }, { a, b -> a.origin.trim().equals(b.origin.trim(), ignoreCase = true) }, { _, _ -> true })
        for (match in same) teas.forEachIndexed { i, t ->
            if (i in found) return@forEachIndexed
            val here = left[t.identity()] ?: return@forEachIndexed
            val k = here.indexOfFirst { match(it, t) }
            if (k >= 0) { here.removeAt(k); found += i }
        }
        return found
    }

    /** Contenu du zip, borné (taille et nombre) : seulement `infusion.json` et `photos/…`, dont le nom ne sert jamais de chemin. */
    private fun unzip(input: InputStream, tmp: File): Pair<JsonObject, MutableMap<String, File>> {
        var root: JsonObject? = null
        val images = mutableMapOf<String, File>()
        var total = 0L
        try {
            ZipInputStream(input.buffered()).use { zip ->
                var count = 0
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (++count > MAX_ENTRIES) throw NotABackupException()
                    if (e.name == TEAS && root == null) {
                        val bytes = java.io.ByteArrayOutputStream().also { zip.copyAtMost(it, MAX_JSON) }.toByteArray()
                        root = Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)) as? JsonObject
                    } else if (PHOTO.matches(e.name) && e.name !in images) {
                        val f = File(tmp, "$count.img")
                        total += f.outputStream().use { zip.copyAtMost(it, MAX_PHOTO) }
                        if (isImage(f)) images[e.name] = f
                    } else {
                        // Rien à en faire, mais Android la lirait en entier pour passer à la suite : bornée aussi.
                        total += zip.copyAtMost(OutputStream.nullOutputStream(), MAX_PHOTO)
                    }
                    if (total > MAX_TOTAL) throw NotABackupException()
                }
            }
        } catch (e: IllegalArgumentException) { // JSON illisible (SerializationException), nom d'entrée illisible
            throw NotABackupException()
        } catch (e: java.util.zip.ZipException) {
            throw NotABackupException()
        } catch (e: StackOverflowError) { // tableaux imbriqués par milliers
            throw NotABackupException()
        }
        return (root ?: throw NotABackupException()) to images
    }

    private fun InputStream.copyAtMost(out: OutputStream, max: Long): Long {
        val buffer = ByteArray(64 * 1024)
        var n = 0L
        while (true) {
            val r = read(buffer)
            if (r < 0) return n
            n += r
            if (n > max) throw NotABackupException()
            out.write(buffer, 0, r)
        }
    }

    private fun isImage(f: File): Boolean {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        return o.outWidth in 1..MAX_SIDE && o.outHeight in 1..MAX_SIDE
    }

    private suspend fun restoreOptions(o: JsonObject) {
        ThemeMode.entries.firstOrNull { it.name == o.text("theme") }?.let { settings.setTheme(it) }
        Accent.entries.firstOrNull { it.name == o.text("couleur") }?.let { settings.setAccent(it) }
        NavDisplay.entries.firstOrNull { it.name == o.text("menu") }?.let { settings.setNavDisplay(it) }
        o.bool("metrique")?.let { settings.setMetric(it) }
        o.bool("bip")?.let { settings.setAlertSound(it) }
        o.bool("vibration")?.let { settings.setAlertVibration(it) }
    }

    /** Même thé : même nom (sans regarder les majuscules) et mêmes réglages, ramenés aux plages comme à la lecture. */
    private fun Tea.identity() =
        listOf(name.trim().lowercase(), MachineLimits.roundTemperature(temperature), MachineLimits.roundWater(waterMl), MachineLimits.roundSteep(steepSeconds))

    private fun Tea.toJson(photo: String?): JsonObject = JsonObject(buildMap {
        put("nom", JsonPrimitive(name)); put("famille", JsonPrimitive(type.name)); put("origine", JsonPrimitive(origin))
        put("temperature", JsonPrimitive(temperature)); put("eau", JsonPrimitive(waterMl)); put("duree", JsonPrimitive(steepSeconds))
        put("favori", JsonPrimitive(favorite)); put("notes", JsonPrimitive(notes)); put("machine", JsonPrimitive(onMachine))
        put("cree", JsonPrimitive(createdAt))
        machineSlot?.takeIf { onMachine }?.let { put("position", JsonPrimitive(it)) }
        catalogId?.let { put("fiche", JsonPrimitive(it)) }
        if (photo != null) {
            put("photo", JsonPrimitive(photo))
            photoSource?.let { put("photo_base", JsonPrimitive(it)) }
            photoEtag?.let { put("photo_etag", JsonPrimitive(it)) }
        }
    })

    /** Un thé de la sauvegarde, ramené dans les plages de la machine ; null sans nom ni réglages. */
    private fun JsonObject.toTea(): Tea? {
        val name = text("nom")?.trim()?.take(Catalog.NAME_MAX)?.ifEmpty { null } ?: return null
        return Tea(
            name = name, type = TeaType.entries.firstOrNull { it.name == text("famille") } ?: TeaType.GREEN,
            origin = text("origine")?.trim().orEmpty().take(Catalog.ORIGIN_MAX),
            temperature = MachineLimits.roundTemperature(int("temperature") ?: return null),
            waterMl = MachineLimits.roundWater(int("eau") ?: return null),
            steepSeconds = MachineLimits.roundSteep(int("duree") ?: return null),
            favorite = bool("favori") == true, notes = text("notes").orEmpty().take(Catalog.NOTES_MAX), onMachine = bool("machine") == true,
            machineSlot = int("position")?.takeIf { it in 1..MachineLimits.PRESETS },
            catalogId = text("fiche", MAX_REF), photoSource = text("photo_base", MAX_REF), photoEtag = text("photo_etag", MAX_REF),
            createdAt = (this["cree"] as? JsonPrimitive)?.longOrNull ?: System.currentTimeMillis(),
        )
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    /** Trop long : ignoré, une valeur coupée ne servirait à rien (et une ligne énorme rendrait la base illisible). */
    private fun JsonObject.text(key: String, max: Int): String? = text(key)?.takeIf { it.length <= max }
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

    companion object {
        const val MIME = "application/zip"
        /** Certains gestionnaires de fichiers ne savent pas qu'un zip en est un. */
        val READABLE = arrayOf(MIME, "application/x-zip-compressed", "application/octet-stream")
        private const val FORMAT = "infusion-sauvegarde"
        private const val VERSION = 1
        private const val TEAS = "infusion.json"
        private val PHOTO = Regex("photos/[0-9]{1,6}\\.webp")
        private const val MAX_JSON = 8L * 1024 * 1024
        private const val MAX_PHOTO = 8L * 1024 * 1024
        private const val MAX_TOTAL = 1024L * 1024 * 1024
        private const val MAX_TEAS = 5_000
        private const val MAX_ENTRIES = 6_000
        /** Identifiant de fiche, chemin et version d'une photo de la base. */
        private const val MAX_REF = 300
        /** Côté d'une image acceptée ; les photos de l'app en font 1600 au plus. */
        private const val MAX_SIDE = 8_000

        /** Nom proposé pour le fichier : la date du jour, pour ne pas confondre deux sauvegardes. */
        fun fileName(day: java.time.LocalDate = java.time.LocalDate.now()): String = "infusion-$day.zip"
    }
}
