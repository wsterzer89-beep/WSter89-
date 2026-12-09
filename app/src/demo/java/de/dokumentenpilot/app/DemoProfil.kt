package de.dokumentenpilot.app

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.YearMonth
import java.util.UUID

/** Synthetic fixtures. This source set is never compiled into Test or Release. */
internal object DemoProfil {
    const val aktiv = true
    const val MAPPE = "demo-baufinanzierung"

    fun sicherungAnzeigen(context: Context) {
        check(context.packageName == "de.dokumentenpilot.app.demo")
        AlertDialog.Builder(context)
            .setTitle(R.string.demo_backup_title)
            .setMessage(R.string.demo_backup_overview)
            .setPositiveButton(R.string.demo_backup_create) { _, _ ->
                sicherungSchrittAnzeigen(context, R.string.demo_backup_create, R.string.demo_backup_create_steps)
            }
            .setNeutralButton(R.string.demo_backup_restore) { _, _ ->
                sicherungSchrittAnzeigen(context, R.string.demo_backup_restore, R.string.demo_backup_restore_steps)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun sicherungSchrittAnzeigen(context: Context, titel: Int, schritte: Int) {
        AlertDialog.Builder(context)
            .setTitle(titel)
            .setMessage(schritte)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private data class Beleg(val kategorie: String, val titel: String, val inhalt: String) {
        val id = "${UUID.nameUUIDFromBytes("demo:$titel".toByteArray())}.dp"
        val text = "$titel\n$inhalt"
    }

    @Synchronized
    fun vorbereiten(context: Context) {
        check(context.packageName == "de.dokumentenpilot.app.demo")
        val status = context.getSharedPreferences("demo_fixtures", 0)
        if (status.getBoolean("bereit", false)) return
        val monate = (1L..8L).map { YearMonth.now().minusMonths(it) }.reversed()
        val jahr = YearMonth.now().year - 1
        val belege = buildList {
            monate.forEachIndexed { index, monat ->
                add(Beleg("Finanzen", "Kontoauszug • $monat",
                    "Kontoinhaberin: Mira Fiktiv\nBuchungszeitraum ${monat.atDay(1)} bis ${monat.atEndOfMonth()}\nAnfangssaldo: 8.200,00 EUR\nEndsaldo: ${8300 + index * 75},00 EUR"))
                add(Beleg("Beruf", "Entgeltabrechnung • $monat • Mira Fiktiv",
                    "Arbeitnehmerin: Mira Fiktiv\nArbeitgeber: Fiktivwerk GmbH\nAbrechnungsmonat: $monat\nPersonalnummer: DEMO-104\nBruttogehalt: 4.250,00 EUR\nNettogehalt: 2.810,00 EUR"))
            }
            listOf(
                "Immobilien" to listOf("Energieausweis Wohnhaus", "Grundbuchauszug Mustergrundstück", "Darlehensvertrag Wohnhaus",
                    "Darlehensübersicht", "Rechnung Fenster", "Kaufvertragsentwurf", "Wohnflächenberechnung", "Exposé Beispielhaus"),
                "Versicherungen" to listOf("Wohngebäudeversicherung", "Hausratversicherung", "Haftpflichtversicherung",
                    "Rechtsschutzversicherung", "Versicherungsvertrag Unfall", "Beitragsrechnung Hausrat", "Versicherungsbescheinigung Reise", "Versicherungspolice Fahrrad"),
                "Steuern" to listOf("Einkommensteuerbescheid $jahr", "Einkommensteuerbescheid ${jahr - 1}", "Einkommensteuererklärung $jahr",
                    "Lohnsteuerbescheinigung $jahr", "Beleg Spendenbescheinigung", "Bescheid Grundsteuer", "Rechnung Steuerberatung", "Zahlungsnachweis Einkommensteuer"),
                "Familie" to listOf("Renteninformation Mira Fiktiv", "Renteninformation Jona Beispiel", "Kindergeldbescheid",
                    "Schulbescheinigung", "Betreuungsvertrag", "Rechnung Kindertagesstätte", "Meldebescheinigung", "Nachweis Familienversicherung")
            ).forEach { (kategorie, titel) ->
                titel.forEachIndexed { index, name ->
                    val person = if ("Jona" in name) "Jona Beispiel" else "Mira Fiktiv"
                    val merkmale = when {
                        name.startsWith("Renteninformation") -> "Deutsche Renteninformation · Muster\nVersicherungsverlauf\nVoraussichtliche monatliche Altersrente: 1.540,00 EUR"
                        name.startsWith("Einkommensteuerbescheid") -> "Veranlagungszeitraum: ${name.takeLast(4)}\nFestgesetzte Einkommensteuer: 4.380,00 EUR"
                        name.startsWith("Energieausweis") -> "Endenergiebedarf: 86 kWh/(m²·a)\nEnergieeffizienzklasse: C"
                        name.startsWith("Grundbuchauszug") -> "Blatt DEMO-104 · Abteilung I\nEigentümerin: Mira Fiktiv\nFlurstück DEMO-8"
                        name.startsWith("Darlehensvertrag") -> "Darlehensnehmerin: Mira Fiktiv\nDarlehensbetrag: 185.000,00 EUR\nSollzins: 3,10 %"
                        name == "Kindergeldbescheid" -> "Familienkasse Muster · Bewilligung\nKindergeldnummer: DEMO-KG-81"
                        else -> "Aktenzeichen: DEMO-${kategorie.take(3).uppercase()}-${index + 101}\nBeispielvorgang für die Kategorie $kategorie"
                    }
                    add(Beleg(kategorie, name, "$person\nFiktivweg 0 · 00000 Beispielort\n$merkmale"))
                }
            }
        }
        check(belege.size == 48)
        val key = ArchivSchluessel.holen(context, erzeugen = true)
        val ordner = File(context.filesDir, "dokumente").apply { mkdirs() }
        val kategorien = ArchivEinstellungen(context, ArchivEinstellungen.KATEGORIEN)
        check(ArchivEinstellungen(context, ArchivEinstellungen.EIGENE)
            .speichern("liste", belege.map { it.kategorie }.distinct().sorted().joinToString("\n")))
        belege.forEach {
            val bytes = pdf(it)
            try { File(ordner, it.id).writeBytes(ArchivKryptografie.verschluesseln(bytes, key)) }
            finally { bytes.fill(0) }
            check(kategorien.speichern(it.id, it.kategorie))
            OcrIndexBestand.speichern(context, it.id, it.text, key) {}
        }
        val bestand = belege.map { it.id to it.titel }
        FamilienArchivDaten.indexSpeichern(context, bestand)
        val punkte = listOf(
            UnterlagenAnforderung("Energieausweis", 1, false),
            UnterlagenAnforderung("Steuerbescheid", 3, true, titel = "Steuerbescheide der letzten drei Jahre"),
            UnterlagenAnforderung("Baugenehmigung", 1, false),
            UnterlagenAnforderung("Gehaltsabrechnungen", 3, true),
            UnterlagenAnforderung("Kontoauszüge", 3, true),
            UnterlagenAnforderung("Grundbuchauszug", 2, false, titel = "Grundbuchauszüge für beide Flurstücke")
        )
        val texte = belege.associate { it.id to it.text }
        val mappe = Anforderungsschreiben.berechnen(UnterlagenMappe(MAPPE, "Baufinanzierung",
            mutableListOf(), anforderungsmappe = true), punkte, bestand, texte)
        val checkliste = MappenCheckliste(mappe, bestand, texte)
        check(checkliste.erfuellt > 0)
        check(checkliste.punkte.any { !it.erfuellt && it.dokumente.isNotEmpty() })
        check(checkliste.punkte.any { it.dokumente.isEmpty() })
        UnterlagenMappen(context).speichern(listOf(mappe))
        familie(context, belege, mappe.dokumentIds.toSet())
        check(status.edit().putBoolean("bereit", true).commit())
    }

    private fun familie(context: Context, belege: List<Beleg>, mappe: Set<String>) {
        val owner = FamilienGeraeteIdentitaet.laden().fingerprint
        val trust = FamilienGeraeteVertrauen(context)
        val regeln = FamilienArchivFreigaben(context)
        val katalog = belege.map {
            FamilienBerechtigungen.Dokument(it.id, owner, it.kategorie, if (it.id in mappe) setOf(MAPPE) else emptySet())
        }
        val namen = listOf("Jona Beispiel", "Nela Muster", "Eli Demo")
        val kategorie = listOf("Immobilien", "Versicherungen", "Familie")
        val dauern = listOf(FamilienFreigabedauer.STUNDE, FamilienFreigabedauer.STUNDEN_4, FamilienFreigabedauer.AUS)
        for ((i, name) in namen.withIndex()) {
            val peer = ('a' + i).toString().repeat(64)
            check(trust.weiteresGeraetBestaetigen(peer) && trust.geraeteNameSpeichern(peer, name))
            check(FamilienHintergrundRechte(context).speichern(peer, dauern[i]))
            val freigegeben = belege.filter { it.kategorie == kategorie[i] }.take(i + 2)
            val rechte = setOf(FamilienBerechtigungen.Aktion.ANSEHEN, FamilienBerechtigungen.Aktion.SUCHEN) +
                if (i == 0) setOf(FamilienBerechtigungen.Aktion.UEBERNEHMEN) else emptySet()
            val freigaben = buildList {
                add(FamilienBerechtigungen.Freigabe(peer, FamilienBerechtigungen.Bereich.KATEGORIE,
                    kategorie[i], rechte, freigegeben.map { it.id }.toSet(), archivEigentuemerId = owner))
                if (i == 0) add(FamilienBerechtigungen.Freigabe(peer, FamilienBerechtigungen.Bereich.MAPPE,
                    MAPPE, setOf(FamilienBerechtigungen.Aktion.ANSEHEN), mappe, archivEigentuemerId = owner))
                if (i == 1) add(FamilienBerechtigungen.Freigabe(peer, FamilienBerechtigungen.Bereich.DOKUMENT,
                    belege.first { it.kategorie == "Finanzen" }.id, rechte, archivEigentuemerId = owner))
            }
            check(regeln.speichern(owner, peer, FamilienArchivFreigaben.Regeln(freigaben,
                if (i == 0) setOf(freigegeben.last().id) else emptySet()), katalog))
            check(FamilienSynchronbestand(context).speichern(peer, freigegeben.map {
                FamilienArchivAustausch.Eintrag(it.id, it.titel, true, false,
                    quellKategorie = it.kategorie, mappen = listOf("Beispiel-Freigaben"))
            }, emptyList()))
        }
    }

    private fun pdf(beleg: Beleg): ByteArray {
        val doc = PdfDocument()
        try {
            val seite = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
            val canvas = seite.canvas
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = Color.rgb(10, 35, 57)
            canvas.drawRect(0f, 0f, 595f, 112f, paint)
            paint.color = Color.WHITE
            paint.textSize = 25f
            paint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
            canvas.drawText(beleg.kategorie, 44f, 61f, paint)
            paint.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            paint.textSize = 12f
            canvas.drawText("DOKUMENTENPILOT DEMO  /  SYNTHETISCHES BEISPIEL", 44f, 87f, paint)
            paint.color = Color.rgb(10, 35, 57)
            paint.textSize = 17f
            canvas.drawText(beleg.titel, 44f, 170f, paint)
            paint.textSize = 14f
            beleg.inhalt.lines().forEachIndexed { i, zeile -> canvas.drawText(zeile, 44f, 225f + i * 27f, paint) }
            canvas.drawLine(44f, 739f, 551f, 739f, paint)
            canvas.drawText("Frei erfunden · Nur für Demonstrationszwecke", 44f, 775f, paint)
            doc.finishPage(seite)
            return ByteArrayOutputStream().also(doc::writeTo).toByteArray()
        } finally {
            doc.close()
        }
    }
}
