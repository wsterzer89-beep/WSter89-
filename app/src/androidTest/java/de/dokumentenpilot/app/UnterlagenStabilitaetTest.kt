package de.dokumentenpilot.app

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class UnterlagenStabilitaetTest {
    @Test
    fun fuenfzigVollstaendigeZusammenstellungenTreffenDieSollZuordnungen() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("assemblyStability") == "verify")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val ordner = File(context.filesDir, "dokumente").apply { mkdirs() }
        val mappen = UnterlagenMappen(context)
        val kate = ArchivEinstellungen(context, ArchivEinstellungen.KATEGORIEN)
        val queue = OcrWarteschlange(context)
        val vorher = FamilienArchivDaten.indexLesen(context)
        val bisherigeMappen = mappen.laden()
        val key = ArchivSchluessel.holen(context)
        val ids = mutableMapOf<String, String>()
        val titel = mutableListOf<Pair<String, String>>()
        val texte = mutableMapOf<String, String>()
        val pdf = schreibenPdf()
        fun beleg(name: String, dateiname: String, text: String? = null, teilweise: Boolean = false) {
            val id = "${UUID.randomUUID()}.dp"
            ids[name] = id
            titel.add(id to dateiname)
            ordner.resolve(id).writeBytes(ArchivKryptografie.verschluesseln(pdf, key))
            assertTrue(kate.speichern(id, listOf("Arbeit", "Allgemein", "Wohnen")[titel.size % 3]))
            if (text != null) {
                OcrIndexBestand.speichern(context, id, text, key) {}
                if (!teilweise) texte[id] = text
            }
            if (teilweise) queue.abschliessen(id, unvollstaendig = true)
        }
        try {
            for ((person, firma) in listOf("Alpha" to "Musterwerk", "Beta" to "Testbetrieb")) {
                for (monat in 8..10) {
                    beleg("$person-$monat", "Entgeltnachweis_${firma}_2026-${"%02d".format(java.util.Locale.ROOT, monat)}.pdf",
                        "Entgeltabrechnung\nArbeitnehmer: Testperson $person\nAbrechnungsmonat: $monat/2026")
                }
            }
            beleg("rente-a-alt", "Renteninformation Testperson Alpha 2024.pdf")
            beleg("rente-a-neu", "Renteninformation Testperson Alpha 2026.pdf",
                "Ihre Renteninformation\nAusstellungsdatum: 08.06.2026")
            beleg("rente-b", "Renteninformation Testperson Beta.pdf",
                "Unvollstaendige synthetische Texterkennung", teilweise = true)
            beleg("konto", "Kontoauszug August bis Oktober 2026.pdf",
                "Kontoauszug\nAuszugszeitraum: 01.08.2026 bis 31.10.2026")
            beleg("steuer", "Einkommensteuerbescheid 2025.pdf")
            beleg("energie", "Energiebedarfsausweis Testhaus.pdf")
            beleg("falsch-lohn", "Jahreslohnsteuerbescheinigung 2026.pdf")
            beleg("falsch-rente", "Rentenbescheid Testperson Beta.pdf")
            beleg("falsch-steuer", "Einkommensteuererklärung 2025.pdf")
            beleg("falsch-jahr", "Einkommensteuerbescheid 2024.pdf")
            beleg("offen", "Gehaltsabrechnung ohne Datum Testbeleg.pdf",
                "Unvollstaendige OCR", teilweise = true)
            beleg("schreiben", "Synthetische Unterlagenanforderung.pdf")
            val quelle = ids.getValue("schreiben")
            val soll = mapOf(
                "Gehaltsabrechnungen" to (8..10).flatMap { monat ->
                    listOf(ids.getValue("Alpha-$monat"), ids.getValue("Beta-$monat"))
                }.toSet(),
                "Renteninformation" to setOf(ids.getValue("rente-a-alt"), ids.getValue("rente-a-neu"), ids.getValue("rente-b")),
                "Kontoauszüge" to setOf(ids.getValue("konto")),
                "Steuerbescheid" to setOf(ids.getValue("steuer")),
                "Energieausweis" to setOf(ids.getValue("energie"))
            )
            var referenz: List<MappenCheckliste.Punkt>? = null
            val start = System.nanoTime()
            val random = Random(42)
            repeat(50) { lauf ->
                val eigenerBestand = titel.map { if (it.first == quelle && lauf % 2 == 0)
                    it.first to "Identischer PDF-Inhalt anderer Dateiname.pdf" else it }.shuffled(random)
                FamilienArchivDaten.indexSpeichern(context, eigenerBestand)
                val ziel = aktualisiertesZiel(mappen, "Synthetischer Durchlauf $lauf")
                val bytes = if (lauf % 2 == 0) pdf else FamilienArchivDaten.entschluesseln(context, quelle)
                try {
                    assertNotNull(Anforderungsschreiben.ausPdf(context, ziel.id, quelle.takeIf { lauf % 2 != 0 }, bytes) {})
                } finally {
                    if (bytes !== pdf) bytes.fill(0)
                }
                val gespeichert = mappen.laden().single { it.id == ziel.id }
                val checkliste = MappenCheckliste(gespeichert, eigenerBestand, texte)
                assertEquals("Soll-IDs in Durchlauf $lauf", soll, checkliste.punkte.associate {
                    it.anforderung.dokumentenart to it.dokumente.map { dokument -> dokument.first }.toSet()
                })
                val gehalt = checkliste.punkte.single { it.anforderung.dokumentenart == "Gehaltsabrechnungen" }
                val monate = setOf(202608, 202609, 202610)
                assertEquals(monate, UnterlagenMonate.erwartet(gehalt.anforderung))
                assertEquals(mapOf("testperson alpha" to monate, "testperson beta" to monate), gehalt.nachweiseProPerson)
                assertEquals(5, checkliste.erfuellt)
                assertEquals(100, checkliste.prozent)
                assertEquals(12, gespeichert.dokumentIds.distinct().size)
                if (referenz == null) referenz = checkliste.punkte
                assertEquals("Fachlicher Stand in Durchlauf $lauf", referenz, checkliste.punkte)
                mappen.mappeEntfernen(ziel.id) { _, _ -> true }
                assertEquals(eigenerBestand, FamilienArchivDaten.indexLesen(context))
            }
            android.util.Log.i("DokumentenPilotStabil", "50/50 Soll-Zuordnungen und identische Fachresultate; Dauer ms=" +
                (System.nanoTime() - start) / 1_000_000)

            // Publish an OCR entry just before committing. The first proposed result must be discarded.
            val ziel = aktualisiertesZiel(mappen, "Synthetischer Indexwechsel")
            val fremd = ids.getValue("falsch-rente")
            var versuche = 0
            Anforderungsschreiben.zuordnen(context, ziel.id, quelle, "Renteninformation", phase = { phase ->
                if (phase == Anforderungsschreiben.Phase.PRUEFUNG && ++versuche == 1) {
                    OcrIndexBestand.speichern(context, fremd, "Rentenbescheid\nSynthetische Ablehnung", key) {}
                }
            }) {}
            assertEquals(2, versuche)
            assertEquals(soll.getValue("Renteninformation"),
                mappen.laden().single { it.id == ziel.id }.dokumentIds.toSet())

            val abbruch = aktualisiertesZiel(mappen, "Synthetischer Abbruch")
            val abgebrochen = runCatching {
                Anforderungsschreiben.zuordnen(context, abbruch.id, quelle, "Renteninformation",
                    phase = { if (it == Anforderungsschreiben.Phase.PRUEFUNG) throw InterruptedException() }) {}
            }
            assertTrue(abgebrochen.exceptionOrNull() is InterruptedException)
            assertEquals(abbruch, mappen.laden().single { it.id == abbruch.id })
            assertNotNull(Anforderungsschreiben.zuordnen(context, abbruch.id, quelle, "Renteninformation") {})
        } finally {
            mappen.speichern(bisherigeMappen)
            FamilienArchivDaten.indexSpeichern(context, vorher)
            ids.values.forEach { id ->
                ordner.resolve(id).delete()
                kate.speichern(id, null)
                queue.abschliessen(id)
                OcrHintergrundDienst.ocrDatei(context, id).delete()
            }
            pdf.fill(0)
        }
    }

    private fun aktualisiertesZiel(mappen: UnterlagenMappen, name: String): UnterlagenMappe {
        val mappe = mappen.neueMappe(name).copy(anforderungsmappe = true)
        mappen.speichern(mappen.laden() + mappe)
        return mappe
    }

    private fun schreibenPdf(): ByteArray {
        val text = listOf(
            "Synthetisches Anforderungsschreiben", "Datum: 01.11.2026", "",
            "1. Gehaltsabrechnungen der letzten drei Monate von beiden Personen",
            "2. Renteninformationen",
            "3. Kontoauszüge der letzten drei Monate",
            "4. Steuerbescheid 2025",
            "5. Energieausweis"
        )
        val dokument = PdfDocument()
        try {
            val seite = dokument.startPage(PdfDocument.PageInfo.Builder(1000, 620, 1).create())
            val schrift = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 24f }
            text.forEachIndexed { index, zeile -> seite.canvas.drawText(zeile, 38f, 60f + 36f * index, schrift) }
            dokument.finishPage(seite)
            return ByteArrayOutputStream().use { ausgabe -> dokument.writeTo(ausgabe); ausgabe.toByteArray() }
        } finally { dokument.close() }
    }
}
