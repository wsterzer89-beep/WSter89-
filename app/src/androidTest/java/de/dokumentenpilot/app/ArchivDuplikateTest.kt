package de.dokumentenpilot.app

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ArchivDuplikateTest {
    @Test fun vorhandeneDateiWirdKategorieUndMappenUnabhaengigErkanntUndHashVerschluesseltWiederverwendet() {
        val basis = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "synthetisch-duplikate-${UUID.randomUUID()}"
        val ordner = File(basis.cacheDir, prefix).apply { mkdir() }
        val kontext = object : ContextWrapper(basis) {
            override fun getFilesDir(): File = ordner
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) = basis.getSharedPreferences("$prefix-$name", mode)
        }
        try {
            val id = "${UUID.randomUUID()}.dp"
            val pdf = checkNotNull(FamilienTestPdf.erstellen("demo-1"))
            val dateiname = "Synthetischer Steuerbescheid Lena 2024.pdf"
            val schluessel = ArchivSchluessel.holen(kontext, erzeugen = true)
            val datei = File(File(ordner, "dokumente").apply { mkdir() }, id)
            datei.writeBytes(ArchivKryptografie.verschluesseln(pdf, schluessel))
            FamilienArchivDaten.indexSpeichern(kontext, listOf(id to dateiname))
            assertTrue(ArchivEinstellungen(kontext, ArchivEinstellungen.KATEGORIEN).speichern(id, "Arbeit"))
            val mappen = UnterlagenMappen(kontext)
            mappen.speichern(listOf(mappen.neueMappe("Synthetische Mappe").apply { dokumentIds.add(id) }))
            val hash = DokumentDuplikate.sha256(pdf)

            val gefunden = ArchivDuplikate(kontext).finden("Anderer Titel.pdf", pdf, hash, null, null) {}
            assertEquals(ArchivDuplikate.Treffer(id, dateiname, DokumentDuplikate.Art.IDENTISCH), gefunden)
            val verschluesselt = kontext.getSharedPreferences("archiv_duplikate_dateien_v1", 0).getString(id, null)
            assertTrue(verschluesselt?.startsWith("gcm:v1:") == true && hash !in verschluesselt)

            val neu = checkNotNull(FamilienTestPdf.erstellen("demo-2"))
            val gleichnamig = ArchivDuplikate(kontext).finden(
                "Synthetischer Steuerbescheid Lena 2024 (1).pdf", neu, DokumentDuplikate.sha256(neu), null, null) {}
            assertEquals(DokumentDuplikate.Art.TITEL, gleichnamig?.art)
            assertEquals(listOf(id to dateiname), FamilienArchivDaten.indexLesen(kontext))
        } finally {
            ordner.deleteRecursively()
            listOf("archiv_duplikate_dateien_v1", "archiv_duplikate_texte_v1", ArchivEinstellungen.KATEGORIEN).forEach {
                basis.deleteSharedPreferences("$prefix-$it")
            }
        }
    }
}
