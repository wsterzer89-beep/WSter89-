package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test

class DokumentDuplikateTest {
    @Test fun identischeBytesHabenVorrangAuchBeiAnderemTitelUndOhneOcr() {
        val hash = DokumentDuplikate.sha256("Synthetische PDF".toByteArray())
        val eingang = DokumentDuplikate.Vergleich(hash)
        assertEquals(DokumentDuplikate.Art.IDENTISCH, DokumentDuplikate.art(eingang, eingang.copy(), false))
        assertEquals(DokumentDuplikate.Art.IDENTISCH, DokumentDuplikate.art(eingang, eingang.copy(), true))
        assertEquals(DokumentDuplikate.Art.IDENTISCH, DokumentDuplikate.art(
            eingang.copy(quelle = "synthetisch"), DokumentDuplikate.Vergleich("anders", "synthetisch"), false))
    }

    @Test fun dateinamenzusaetzeAberKeinePersonenOderJahreEntfernen() {
        val grundtitel = DokumentDuplikate.titel("Steuerbescheid Anna Muster 2024.pdf")
        assertEquals(grundtitel, DokumentDuplikate.titel("Steuerbescheid_Anna_Muster_2024 Kopie (2).PDF"))
        assertNotEquals(grundtitel, DokumentDuplikate.titel("Steuerbescheid Anna Muster 2023.pdf"))
        assertEquals(grundtitel, DokumentDuplikate.titel("Steuerbescheid Anna Muster (2024).pdf"))
        assertNotEquals(grundtitel, DokumentDuplikate.titel("Steuerbescheid Ben Muster 2024.pdf"))
        assertEquals(DokumentDuplikate.Art.TITEL,
            DokumentDuplikate.art(DokumentDuplikate.Vergleich("neu"), DokumentDuplikate.Vergleich("alt"), true))
    }

    @Test fun textIstNurEinMoeglichesDuplikatUndAndereZeitraeumeSindGetrennt() {
        val text = "Synthetische Abrechnung für Anna Muster über geleistete Arbeit im März 2024 mit vollständiger Übersicht der eingetragenen Positionen"
        val vorher = DokumentDuplikate.Vergleich("vorher", text = DokumentDuplikate.text(text))
        val identischerText = DokumentDuplikate.Vergleich("nachher", text = DokumentDuplikate.text(text.replace(" ", "\n")))
        assertEquals(DokumentDuplikate.Art.MOEGLICH, DokumentDuplikate.art(identischerText, vorher, false))
        assertNull(DokumentDuplikate.art(identischerText.copy(text = DokumentDuplikate.text(text.replace("2024", "2023"))), vorher, false))
        assertNull(DokumentDuplikate.text("Kurzes Schlagwort"))
    }

    @Test fun archivMitZehntausendVorberechnetenHashes() {
        val eingang = DokumentDuplikate.Vergleich(DokumentDuplikate.sha256("Eingang".toByteArray()))
        val archiv = (0 until 10_000).map { DokumentDuplikate.Vergleich("synthetischer-hash-$it") } + eingang
        val beginn = System.nanoTime()
        val position = archiv.indexOfFirst { DokumentDuplikate.art(eingang, it, false) != null }
        assertEquals(10_000, position)
        println("Duplikatvergleich mit 10001 vorberechneten Einträgen: ${(System.nanoTime() - beginn) / 1_000_000} ms")
    }
}
