package de.dokumentenpilot.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmailImportTest {
    @Test fun dekodiertMetadatenTextUndMehrereAnhaenge() {
        val eml = """
            From: Synthetic <sender@example.invalid>
            Subject: =?UTF-8?Q?Synthetische_Pr=C3=BCfung?=
            MIME-Version: 1.0
            Content-Type: multipart/mixed;
              boundary="simulated"

            --simulated
            Content-Type: text/plain; charset=UTF-8
            Content-Transfer-Encoding: quoted-printable

            Status f=C3=BCr Test.
            --simulated
            Content-Type: application/pdf
            Content-Disposition: attachment; filename="synthetic.pdf"
            Content-Transfer-Encoding: base64

            JVBERg==
            --simulated
            Content-Type: image/png
            Content-Disposition: attachment; filename="synthetic.png"
            Content-Transfer-Encoding: base64

            iVBORw==
            --simulated--
        """.trimIndent().replace("\n", "\r\n")
        val mail = EmailImport.eml(eml.toByteArray()) { error("Nur Klartext erwartet") }
        assertEquals("Synthetische Prüfung", mail.betreff)
        assertEquals("Synthetic <sender@example.invalid>", mail.absender)
        assertNull(mail.empfaenger)
        assertNull(mail.datum)
        assertEquals("Status für Test.", mail.text)
        assertEquals(listOf("synthetic.pdf", "synthetic.png"), mail.anhaenge.map { it.name })
        assertEquals("%PDF", mail.anhaenge[0].daten.toString(Charsets.US_ASCII))
    }

    @Test fun htmlWirdAusschliesslichAnTextkonverterUebergeben() {
        val eml = "Subject: Synthetic\nContent-Type: text/html\n\n<img src='https://example.invalid/pixel'>"
        val mail = EmailImport.eml(eml.toByteArray()) { html ->
            assertTrue(html.startsWith("<img"))
            "Nur Text"
        }
        assertEquals("Nur Text", mail.text)
    }

    @Test fun lehntUnvollstaendigeStrukturenUndUngueltigeKodierungAb() {
        val beispiele = listOf("Keine E-Mail",
            "Subject: Test\nContent-Type: multipart/mixed; boundary=A\n\n--A\n\nTest",
            "Subject: Test\nContent-Transfer-Encoding: base64\n\n@@@@")
        beispiele.forEach { assertTrue(runCatching { EmailImport.eml(it.toByteArray()) { it } }.isFailure) }
        assertTrue(runCatching { EmailImport.eml(ByteArray(EmailImport.MAX_BYTES + 1)) { it } }.isFailure)
        assertFalse(EmailImport.bereinigen("A\u202eB").contains('\u202e'))
    }

    @Test fun begrenztRekursiveMimeVerschachtelung() {
        var eml = "Content-Type: text/plain\n\nSynthetic"
        repeat(7) { ebene ->
            eml = "Content-Type: multipart/mixed; boundary=level$ebene\n\n--level$ebene\n$eml\n--level$ebene--"
        }
        assertTrue(runCatching { EmailImport.eml(("Subject: Test\n" + eml).toByteArray()) { it } }.isFailure)
    }
}
