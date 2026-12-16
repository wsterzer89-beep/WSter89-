package de.dokumentenpilot.app

import java.security.MessageDigest
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FamilienTransferAuftragTest {
    @get:Rule val temp = TemporaryFolder()

    private val peer = "a".repeat(64)
    private val dokument = "aec322ad-3fdf-41f6-ab39-0cee989fb333.dp"
    private val pdf = "%PDF-1.4\nsynthetisch".toByteArray()
    private val hash = MessageDigest.getInstance("SHA-256").digest(pdf)
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test fun gesperrtesArchivErhaeltKeinenCommitUndKannNachEntsperrungEinmalSpeichern() {
        var entsperrt = false
        val ordner = temp.newFolder()
        val ziel = temp.newFolder().resolve("dokument.dp")
        FamilienTransferAuftrag(peer, dokument, { 10L },
            { p, d -> p == peer && d == dokument }, { entsperrt }).use { auftrag ->
            auftrag.empfangen(ordner, pdf.inputStream(), pdf.size, hash, {})
            assertFalse(auftrag.archivdatei(ziel, key, {}))
            assertFalse(ziel.exists())
            assertEquals(1, ordner.listFiles()!!.size)
            entsperrt = true
            assertTrue(auftrag.archivdatei(ziel, key, {}))
            assertArrayEquals(pdf, ArchivKryptografie.entschluesseln(ziel.readBytes(), key))
            assertThrows(IllegalStateException::class.java) {
                auftrag.archivdatei(ziel, key, {})
            }
        }
        assertTrue(ordner.listFiles()!!.isEmpty())
    }

    @Test fun widerrufUndAblaufVerwerfenStagingAuchNachErneuterEntsperrung() {
        for (ablaufen in listOf(false, true)) {
            var jetzt = 10L
            var berechtigt = true
            val ordner = temp.newFolder()
            val ziel = temp.newFolder().resolve("dokument.dp")
            FamilienTransferAuftrag(peer, dokument, { jetzt }, { _, _ -> berechtigt }, { true }).use { auftrag ->
                auftrag.empfangen(ordner, pdf.inputStream(), pdf.size, hash, {})
                if (ablaufen) jetzt += 5 * 60_000L else berechtigt = false
                assertThrows(IllegalStateException::class.java) {
                    auftrag.archivdatei(ziel, key, {})
                }
                assertFalse(ziel.exists())
                assertTrue(ordner.listFiles()!!.isEmpty())
            }
        }
    }

    @Test fun nichtPruefbareFreigabeVerwirftStaging() {
        var verfuegbar = true
        val ordner = temp.newFolder()
        val archiv = temp.newFolder()
        FamilienTransferAuftrag(peer, dokument, { 10L },
            { _, _ -> if (verfuegbar) true else throw SecurityException() }, { true }).use { auftrag ->
            auftrag.empfangen(ordner, pdf.inputStream(), pdf.size, hash, {})
            verfuegbar = false
            assertThrows(IllegalStateException::class.java) {
                auftrag.archivdatei(archiv.resolve("dokument.dp"), key, {})
            }
            assertTrue(ordner.listFiles()!!.isEmpty())
            assertTrue(archiv.listFiles()!!.isEmpty())
        }
    }

    @Test fun archivauftragLehntNichtSicherbaresDokumentVorEinlesenUndPlatzreservierungAb() {
        val ordner = temp.newFolder()
        val quelle = object : java.io.InputStream() {
            override fun read(): Int = error("Kein Empfang für nicht sicherbares Dokument")
        }
        FamilienTransferAuftrag(peer, dokument, { 10L }, { _, _ -> true }, { true }).use { auftrag ->
            assertThrows(IllegalArgumentException::class.java) {
                auftrag.empfangen(ordner, quelle, SicherungFormat.MAX_PDF + 1, ByteArray(32),
                    { error("Keine Platzreservierung für nicht sicherbares Dokument") })
            }
        }
        assertTrue(ordner.listFiles()!!.isEmpty())
    }

    @Test fun neueSperreKurzVorPublikationVerhindertCommit() {
        var pruefungen = 0
        val ordner = temp.newFolder()
        val archiv = temp.newFolder()
        FamilienTransferAuftrag(peer, dokument, { 10L }, { _, _ -> true },
            { ++pruefungen < 5 }).use { auftrag ->
            auftrag.empfangen(ordner, pdf.inputStream(), pdf.size, hash, {})
            assertFalse(auftrag.archivdatei(archiv.resolve("dokument.dp"), key, {}))
            assertTrue(archiv.listFiles()!!.isEmpty())
            assertEquals(1, ordner.listFiles()!!.size)
        }
        assertTrue(ordner.listFiles()!!.isEmpty())
    }
}
