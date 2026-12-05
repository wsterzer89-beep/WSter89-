package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test

class AssistentFortschrittTest {
    @Test fun umfangreichesArchivVerwendetIndexUndTitelAuchWennTexteFehlen() {
        val dokumente = (1..800).map { "doc-$it" to "Synthetische Datei $it" } +
            ("titel" to "Wolkenarchiv.pdf")
        val texte = mapOf("doc-800" to "Synthetischer Inhalt zum Wolkenarchiv")
        val staende = mutableListOf<Int>()
        val vorschauen = mutableListOf<List<String>>()
        val fortschritt = AssistentFortschritt(dokumente.size, { _, geprueft, _, namen ->
            staende.add(geprueft)
            vorschauen.add(namen)
        }, zeit = { 100L })
        fortschritt.phase(R.string.assistant_scan)
        val gefunden = AssistentSuche.freieSuche(dokumente, texte, "Wolkenarchiv",
            fortschritt::dokument, fortschritt::kandidat)
        assertEquals(listOf("titel", "doc-800"), gefunden.map { it.first })
        assertEquals(0, staende.first())
        assertEquals(dokumente.size, staende.last())
        assertTrue(vorschauen.last().contains("Wolkenarchiv.pdf"))
        assertTrue("No document was overcounted", staende.all { it in 0..dokumente.size })
    }

    @Test fun doppeltePruefungZaehltNurEinmalUndAbbruchErlaubtNeueSuche() {
        val letztes = mutableListOf<Int>()
        val fortschritt = AssistentFortschritt(2, { _, geprueft, _, _ -> letztes.add(geprueft) }, zeit = { 100L })
        fortschritt.dokument("id" to "Synthetisch")
        fortschritt.dokument("id" to "Synthetisch")
        assertEquals(listOf(1), letztes)
        Thread.currentThread().interrupt()
        try {
            assertTrue(runCatching {
                AssistentSuche.freieSuche(listOf("id" to "Wolkenarchiv.pdf"), emptyMap(), "Wolkenarchiv")
            }.exceptionOrNull() is InterruptedException)
        } finally { Thread.interrupted() }
        assertEquals(1, AssistentSuche.freieSuche(listOf("id" to "Wolkenarchiv.pdf"), emptyMap(), "Wolkenarchiv").size)
    }
}
