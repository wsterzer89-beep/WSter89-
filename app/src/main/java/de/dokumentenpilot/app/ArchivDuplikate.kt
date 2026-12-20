package de.dokumentenpilot.app

import android.content.Context
import java.io.File

internal class ArchivDuplikate(private val context: Context) {
    data class Treffer(val id: String, val titel: String, val art: DokumentDuplikate.Art)
    private val dateiMerkmale = ArchivEinstellungen(context, "archiv_duplikate_dateien_v1")
    private val textMerkmale = ArchivEinstellungen(context, "archiv_duplikate_texte_v1")

    fun speichern(id: String, hash: String, quelle: String?) {
        check(dateiMerkmale.speichern(id, hash + ":" + quelle.orEmpty()))
    }

    fun entfernen(id: String) {
        if (dateiMerkmale.vorhanden(id)) dateiMerkmale.speichern(id, null)
        if (textMerkmale.vorhanden(id)) textMerkmale.speichern(id, null)
    }

    fun findeGrossesPdf(hash: String, laenge: Int, pruefen: () -> Unit): Boolean {
        val ordner = File(context.filesDir, "dokumente")
        val kategorien = ArchivEinstellungen(context, ArchivEinstellungen.KATEGORIEN)
        val merkmale = dateiMerkmale.alleLesen()
        return FamilienArchivDaten.indexLesen(context).any { (id, _) ->
            pruefen()
            if (!FamilienArchivAustausch.gueltig(id) || kategorien.lesen(id) == MappenImportRegeln.KATEGORIE)
                return@any false
            val datei = File(ordner, id).takeIf { it.isFile } ?: File(ordner, "$id.familien-einreichung")
            if (!datei.isFile || runCatching { SicherungPdf.groesse(datei) }.getOrNull() != laenge)
                return@any false
            val vorhanden = merkmale[id]?.substringBefore(':') ?: FamilienGrossTransfer.mitSpeicher(context, laenge, ArchivPdfBloecke.istBlockdatei(datei)) {
                SicherungPdf.hash(datei, ArchivSchluessel.holen(context, erzeugen = false), pruefen)
            }
            vorhanden == hash
        }
    }

    fun finden(titel: String, pdf: ByteArray, hash: String, quelle: String?, text: String?, pruefen: () -> Unit): Treffer? {
        val name = DokumentDuplikate.titel(titel)
        val ordner = File(context.filesDir, "dokumente")
        val kategorien = ArchivEinstellungen(context, ArchivEinstellungen.KATEGORIEN)
        fun archivKandidat(id: String) = kategorien.lesen(id) != MappenImportRegeln.KATEGORIE
        val eintraege = FamilienArchivDaten.indexLesen(context)
        val merkmale = dateiMerkmale.alleLesen()
        var titelTreffer: Treffer? = null
        var aehnlicherTreffer: Treffer? = null
        for ((id, vorhanden) in eintraege) {
            pruefen()
            if (!FamilienArchivAustausch.gueltig(id)) continue
            val datei = File(ordner, id)
            if (!datei.isFile) continue
            val info = merkmale[id]
            val quellId = info?.substringAfter(':')?.takeIf { it.isNotBlank() } ?: id
            val vorhandenerHash = info?.substringBefore(':') ?: if (
                runCatching { SicherungPdf.groesse(datei) }.getOrNull() == pdf.size
            ) {
                val klar = SicherungPdf.dateiBytes(datei, ArchivSchluessel.holen(context), pruefen)
                val berechnet = try { DokumentDuplikate.sha256(klar) } finally { klar.fill(0) }
                speichern(id, berechnet, null)
                berechnet
            } else ""
            when (DokumentDuplikate.art(DokumentDuplikate.Vergleich(hash, quelle),
                DokumentDuplikate.Vergleich(vorhandenerHash, quellId), name.isNotEmpty() && name == DokumentDuplikate.titel(vorhanden))) {
                DokumentDuplikate.Art.IDENTISCH -> if (archivKandidat(id))
                    return Treffer(id, vorhanden, DokumentDuplikate.Art.IDENTISCH)
                DokumentDuplikate.Art.TITEL -> if (titelTreffer == null && archivKandidat(id))
                    titelTreffer = Treffer(id, vorhanden, DokumentDuplikate.Art.TITEL)
                else -> Unit
            }
        }
        if (titelTreffer != null) return titelTreffer
        pruefen()
        val eingang = DokumentDuplikate.text(text ?: textebene(pdf)) ?: return null
        val cache = textMerkmale.alleLesen()
        for ((id, vorhanden) in eintraege) {
            pruefen()
            if (!FamilienArchivAustausch.gueltig(id) || !File(ordner, id).isFile) continue
            val index = File(context.filesDir, "ocr_index/$id.ocr")
            if (!index.isFile) continue
            val version = "${index.lastModified()}:${index.length()}:"
            val alt = cache[id]?.takeIf { it.startsWith(version) }
            val merkmal = if (alt != null) {
                val werte = alt.removePrefix(version).split(':')
                if (werte.size == 3) werte[1].toLongOrNull()?.let {
                    DokumentDuplikate.TextMerkmal(werte[0], it, werte[2])
                } else null
            } else {
                val gefunden = runCatching { DokumentDuplikate.text(OcrHintergrundDienst.ocrLesen(context, id)) }.getOrNull()
                textMerkmale.speichern(id, version + (gefunden?.let { "${it.hash}:${it.aehnlichkeit}:${it.zahlen}" } ?: "-"))
                gefunden
            }
            if (DokumentDuplikate.art(DokumentDuplikate.Vergleich(hash, text = eingang),
                    DokumentDuplikate.Vergleich("", text = merkmal), false) == DokumentDuplikate.Art.MOEGLICH && archivKandidat(id)) {
                aehnlicherTreffer = Treffer(id, vorhanden, DokumentDuplikate.Art.MOEGLICH)
                break
            }
        }
        return aehnlicherTreffer
    }

    private fun textebene(bytes: ByteArray): String = PdfTextebene.fuerDuplikatpruefung(context, bytes)
}
