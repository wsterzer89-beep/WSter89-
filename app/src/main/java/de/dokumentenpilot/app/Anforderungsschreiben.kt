package de.dokumentenpilot.app

import android.content.Context

internal object Anforderungsschreiben {
    fun zuordnen(context: Context, mappeId: String, quelle: String, text: String,
                 pruefen: () -> Unit): UnterlagenMappe? {
        val punkte = UnterlagenErkennung.anforderungenErkennen(text, java.time.YearMonth.now())
        val bestand = OcrIndexBestand.dokumenteVorhanden(context, FamilienArchivDaten.indexLesen(context))
        val kategorien = ArchivEinstellungen(context, ArchivEinstellungen.KATEGORIEN).alleLesen()
        val katalog = MappenImportRegeln.nachweise(bestand, { kategorien[it].orEmpty() })
            .filterNot { it.first == quelle }
        val texte = mutableMapOf<String, String>()
        val queue = OcrWarteschlange(context)
        if (punkte.isNotEmpty()) for ((id, _) in katalog) {
            pruefen()
            if (OcrHintergrundDienst.ocrDatei(context, id).isFile) {
                OcrIndexBestand.validiertenTextLesen(context, id, queue)?.let { texte[id] = it }
            }
        }
        val verwaltung = UnterlagenMappen(context)
        val aktuell = verwaltung.laden().firstOrNull { it.id == mappeId } ?: return null
        val ziel = aktuell.copy(anforderungen = aktuell.anforderungen.toMutableList())
        fun ergaenzen(mappe: UnterlagenMappe) {
            mappe.anforderungen.addAll(punkte.filter { punkt ->
                punkt.schluessel !in mappe.entferntePunkte &&
                    mappe.anforderungen.none { it.schluessel == punkt.schluessel }
            })
        }
        ergaenzen(ziel)
        val vorschlaege = AutomatischeUnterlagen.vorschlagen(katalog, texte, ziel, ziel.checklistenpunkte())
        pruefen()
        return verwaltung.aendern(mappeId) { mappe ->
            pruefen()
            ergaenzen(mappe)
            val ids = katalog.map { it.first }.filter { java.io.File(context.filesDir, "dokumente/$it").isFile }.toSet()
            AutomatischeUnterlagen.uebernehmen(mappe,
                AutomatischeUnterlagen.eindeutigeZuordnungen(mappe, vorschlaege, ids, katalog.toMap(), texte), ids)
        }
    }
}
