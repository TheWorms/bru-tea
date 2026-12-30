package fr.theworms.infusion.data

import android.app.Application
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import fr.theworms.infusion.domain.TeaType
import fr.theworms.infusion.ui.theme.Accent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Sauvegarde des thés dans un fichier, et reprise : rien de perdu, rien de doublé, rien d'ajouté depuis un fichier abîmé. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // sans quoi tout fichier passe pour une image
@Config(sdk = [35], application = Application::class)
class BackupTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val settings = SettingsStore(context)
    private val photos = PhotoStore(context)

    private inner class Phone {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val dao = db.teas()
        val backup = Backup(context, dao, photos, settings)
        suspend fun teas() = dao.observeAll().first()
        fun save(): ByteArray = runBlocking { ByteArrayOutputStream().also { backup.write(it) }.toByteArray() }
        fun restore(bytes: ByteArray) = runBlocking { backup.read(bytes.inputStream()) }
    }
    private val old = Phone()
    private val new = Phone()

    @After fun close() { old.db.close(); new.db.close() }

    private fun photo(): String {
        val dir = File(context.filesDir, "photos").apply { mkdirs() }
        val f = File.createTempFile("essai", ".webp", dir)
        f.outputStream().use { Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, it) }
        return f.absolutePath
    }

    private fun tea(name: String, temperature: Int = 90, slot: Int? = null) =
        Tea(name = name, temperature = temperature, waterMl = 250, steepSeconds = 180, onMachine = slot != null, machineSlot = slot)

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray =
        ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { z -> entries.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } } }.toByteArray()

    @Test fun `un thé revient entier, avec sa photo`() = runBlocking {
        val original = Tea(
            name = "Échinacée « du soir »", type = TeaType.HERBAL, origin = "Drôme", temperature = 100, waterMl = 275, steepSeconds = 420, favorite = true,
            photoPath = photo(), notes = "2 g pour 275 ml.\nLe soir.", photoSource = "assets/x.webp", photoEtag = "\"e\"", catalogId = "herbal-echinacea", createdAt = 1234L,
        )
        old.dao.insert(original)
        assertEquals(Backup.Restored(1, 0), new.restore(old.save()))
        val back = new.teas().single()
        assertEquals(original.copy(id = back.id, photoPath = back.photoPath), back)
        assertNotEquals(original.photoPath, back.photoPath)
        assertArrayEquals(File(original.photoPath!!).readBytes(), File(back.photoPath!!).readBytes())
    }

    @Test fun `thés de la machine - même ordre, à synchroniser`() = runBlocking {
        old.dao.insert(tea("Assam", slot = 2)); old.dao.insert(tea("Bancha", slot = 1)); old.dao.insert(tea("Ceylan"))
        new.restore(old.save())
        assertEquals(listOf("Bancha", "Assam"), new.dao.onMachine().map { it.name })
        assertTrue(new.dao.onMachine().none { it.synced })
        assertTrue(new.teas().first { it.name == "Ceylan" }.synced)
    }

    @Test fun `jamais plus de dix thés sur la machine`() = runBlocking {
        (1..8).forEach { old.dao.insert(tea("Ancien $it", slot = it)); new.dao.insert(tea("Nouveau $it", slot = it)) }
        assertEquals(Backup.Restored(8, 0), new.restore(old.save()))
        assertEquals(10, new.dao.countOnMachine())
        // Les positions déjà prises ne sont pas partagées.
        assertEquals((1..8).toList(), new.dao.onMachine().mapNotNull { it.machineSlot })
    }

    @Test fun `reprise deux fois - rien n'est doublé, ni modifié`() = runBlocking {
        old.dao.insert(tea("Assam")); old.dao.insert(tea("Bancha"))
        new.dao.insert(tea("assam").copy(notes = "à moi"))
        val file = old.save()
        assertEquals(Backup.Restored(1, 1), new.restore(file))
        assertEquals(Backup.Restored(0, 2), new.restore(file))
        assertEquals("à moi", new.teas().first { it.name == "assam" }.notes)
        // Mêmes nom, autres réglages : c'est un autre thé.
        old.dao.insert(tea("Assam", temperature = 80))
        assertEquals(Backup.Restored(1, 2), new.restore(old.save()))
    }

    @Test fun `options reprises sur une app vide seulement`() = runBlocking {
        old.dao.insert(tea("Assam"))
        settings.setAccent(Accent.entries.last())
        val file = old.save()
        settings.setAccent(Accent.entries.first())
        new.restore(file)
        assertEquals(Accent.entries.last(), settings.settings.first().accent)
        settings.setAccent(Accent.entries.first())
        new.restore(file)
        assertEquals(Accent.entries.first(), settings.settings.first().accent)
    }

    @Test fun `fichier abîmé, étranger ou trop récent - rien n'est ajouté`() = runBlocking {
        old.dao.insert(tea("Assam").copy(photoPath = photo())); old.dao.insert(tea("Bancha").copy(photoPath = photo()))
        val file = old.save()
        assertThrows(IOException::class.java) { new.restore(file.copyOf(file.size / 2)) }
        assertThrows(NotABackupException::class.java) { new.restore("bonjour".toByteArray()) }
        assertThrows(NotABackupException::class.java) { new.restore(ByteArray(0)) }
        assertThrows(NotABackupException::class.java) { new.restore(zip("autre.txt" to "x".toByteArray())) }
        assertThrows(NotABackupException::class.java) { new.restore(zip("infusion.json" to "{".toByteArray())) }
        assertThrows(NotABackupException::class.java) { new.restore(zip("infusion.json" to "[]".toByteArray())) }
        assertThrows(NotABackupException::class.java) { new.restore(zip("infusion.json" to """{"format": "autre", "thes": []}""".toByteArray())) }
        assertThrows(BackupTooRecentException::class.java) { new.restore(zip("infusion.json" to """{"format": "infusion-sauvegarde", "version": 2, "thes": []}""".toByteArray())) }
        assertTrue(new.teas().isEmpty())
    }

    @Test fun `fichier modifié à la main - valeurs ramenées à celles de la machine, photo fausse ignorée`() = runBlocking {
        val json = """{"format": "infusion-sauvegarde", "version": 1, "thes": [
            {"nom": "Assam", "temperature": 82, "eau": 9000, "duree": 1, "famille": "INCONNUE", "photo": "photos/1.webp", "photo_base": "assets/x.webp", "machine": true, "position": 99},
            {"nom": "  ", "temperature": 80, "eau": 250, "duree": 60}, {"nom": "Sans réglages"}, 12]}"""
        val r = new.restore(zip("infusion.json" to json.toByteArray(), "photos/1.webp" to "pas une image".toByteArray(), "../../evasion.webp" to ByteArray(9)))
        assertEquals(Backup.Restored(1, 0), r)
        val t = new.teas().single()
        assertEquals(listOf(80, 350, 10), listOf(t.temperature, t.waterMl, t.steepSeconds))
        assertNull(t.photoPath); assertNull(t.photoSource); assertNull(t.machineSlot)
        assertTrue(t.onMachine)
    }

    @Test fun `photo disparue du téléphone - le thé est sauvegardé sans elle`() = runBlocking {
        old.dao.insert(tea("Assam").copy(photoPath = "/nulle/part.webp"))
        assertEquals(Backup.Restored(1, 0), new.restore(old.save()))
        assertNull(new.teas().single().photoPath)
        assertNotNull(new.teas().single())
    }

    @Test fun `deux thés de même nom et mêmes réglages reviennent tous les deux, une seule fois`() = runBlocking {
        old.dao.insert(tea("Earl Grey").copy(origin = "Marque A")); old.dao.insert(tea("Earl Grey").copy(origin = "Marque B"))
        val file = old.save()
        assertEquals(Backup.Restored(2, 0), new.restore(file))
        assertEquals(setOf("Marque A", "Marque B"), new.teas().map { it.origin }.toSet())
        assertEquals(Backup.Restored(0, 2), new.restore(file))
    }

    @Test fun `de deux homonymes, seul celui qui manque revient`() = runBlocking {
        val first = old.dao.insert(tea("Earl Grey").copy(origin = "Marque A", createdAt = 1L))
        old.dao.insert(tea("Earl Grey").copy(origin = "Marque B", createdAt = 2L))
        val file = old.save()
        old.dao.delete(old.dao.get(first)!!)
        assertEquals(Backup.Restored(1, 1), old.restore(file))
        assertEquals(listOf("Marque A", "Marque B"), old.teas().map { it.origin }.sorted())
    }

    @Test fun `thé hors des plages de la machine - pas doublé sur son propre téléphone`() = runBlocking {
        old.dao.insert(tea("Assam").copy(waterMl = 50))
        assertEquals(Backup.Restored(0, 1), old.restore(old.save()))
        assertEquals(50, old.teas().single().waterMl)
    }

    @Test fun `références démesurées ignorées, tableaux imbriqués refusés`() = runBlocking {
        val long = "x".repeat(3_000_000)
        new.restore(zip("infusion.json" to """{"format": "infusion-sauvegarde", "version": 1, "thes": [{"nom": "Assam", "temperature": 80, "eau": 250, "duree": 60, "fiche": "$long"}]}""".toByteArray()))
        assertNull(new.teas().single().catalogId)
        assertThrows(NotABackupException::class.java) { new.restore(zip("infusion.json" to "[".repeat(200_000).toByteArray())) }
        assertEquals(1, new.teas().size)
    }

    @Test fun `fichier coupé n'importe où - refusé en entier`() = runBlocking {
        repeat(3) { old.dao.insert(tea("Thé $it").copy(photoPath = photo())) }
        val file = old.save()
        // Jusqu'au début du répertoire du zip : au-delà, toutes les données sont là.
        val end = String(file, Charsets.ISO_8859_1).indexOf("PK\u0001\u0002")
        for (n in 0 until end - 16 step 7) assertThrows("coupé à $n", IOException::class.java) { new.restore(file.copyOf(n)) }
        assertTrue(new.teas().isEmpty())
        assertTrue(File(context.filesDir, "photos").listFiles().orEmpty().size == 3)
    }

    @Test fun `gros zip étranger refusé dès sa première grosse entrée`() = runBlocking {
        assertThrows(NotABackupException::class.java) { new.restore(zip("film.bin" to ByteArray(9 * 1024 * 1024))) }
        assertTrue(new.teas().isEmpty())
    }
}
