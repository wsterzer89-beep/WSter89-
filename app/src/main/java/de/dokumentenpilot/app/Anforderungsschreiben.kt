package de.dokumentenpilot.app

import android.content.Context
import java.time.YearMonth

internal object Anforderungsschreiben {
    enum class Phase { LESEN, ANFORDERUNGEN, ARCHIV, ZUORDNUNG, PRUEFUNG }
    class ArchivGeaendert : IllegalStateException()

    fun ausPdf(context: Context, mappeId: String, quelle: String?, pdf: ByteArray,
               phase: (Phase) -> Unit = {}, pruefen: () -> Unit): UnterlagenMappe? {
        val bezug = YearMonth.now()
        phase(Phase.LESEN)
        pruefen()
        val erkannt = OcrHilfe.textAusAnforderung(context, pdf, pruefen)
        if (erkannt.unvollstaendig || erkannt.text.isBlank()) return null
        return zuordnen(context, mappeId, quelle, erkannt.text, bezug, phase, pruefen)
    }

    fun zuordnen(context: Context, mappeId: String, quelle: String?, text: String,
                 bezug: YearMonth = YearMonth.now(), phase: (Phase) -> Unit = {},
                 pruefen: () -> Unit): UnterlagenMappe? {
        pruefen()
        phase(Phase.ANFORDERUNGEN)
        val punkte = UnterlagenErkennung.schreibenErkennen(text, bezug)
        return zusammenstellen(context, mappeId, quelle, punkte, phase, pruefen)
    }

    fun erneutZuordnen(context: Context, mappeId: String, phase: (Phase) -> Unit,
                       pruefen: () -> Unit): UnterlagenMappe? =
        zusammenstellen(context, mappeId, null, emptyList(), phase, pruefen)

    private fun zusammenstellen(context: Context, mappeId: String, quelle: String?,
                                 punkte: List<UnterlagenAnforderung>, phase: (Phase) -> Unit,
                                 pruefen: () -> Unit): UnterlagenMappe? {
        val verwaltung = UnterlagenMappen(context)
        val kategorien = ArchivEinstellungen(context, ArchivEinstellungen.KATEGORIEN)
        val queue = OcrWarteschlange(context)
        val schluessel by lazy { ArchivSchluessel.holen(context, erzeugen = false) }
        fun bestand() = OcrIndexBestand.dokumenteVorhanden(context, FamilienArchivDaten.indexLesen(context))
        repeat(3) {
            pruefen()
            phase(Phase.ARCHIV)
            val aktuell = verwaltung.laden().firstOrNull { it.id == mappeId } ?: return null
            val archiv = bestand()
            val kategorieStand = kategorien.schreibstand()
            val zuordnungen = kategorien.alleLesen()
            val quelleDerMappe = quelle ?: aktuell.anforderungsQuelle
            val katalog = MappenImportRegeln.nachweise(archiv, { zuordnungen[it].orEmpty() })
                .filterNot { it.first == quelleDerMappe }.sortedBy { it.first }
            val (revision, ocrStand) = synchronized(OcrIndexBestand) { OcrIndexBestand.revision to queue.indexStand() }
            val teilweise = katalog.mapNotNullTo(hashSetOf()) { (id, _) -> id.takeIf { ocrStand["teilweise:$id"] == true } }
            val texte = mutableMapOf<String, String>()
            if (punkte.isNotEmpty() || aktuell.checklistenpunkte().isNotEmpty()) for ((id, _) in katalog) {
                pruefen()
                if (OcrIndexBestand.revision != revision) return@repeat
                if (id !in teilweise)
                    OcrIndexBestand.textFuerMomentaufnahme(context, id) { schluessel }?.let { texte[id] = it }
            }
            phase(Phase.ZUORDNUNG)
            val ergebnis = berechnen(aktuell, punkte, katalog, texte, teilweise).copy(
                anforderungsQuelle = quelleDerMappe,
                archivTexteOffen = teilweise.isNotEmpty() || katalog.any { (id, _) -> id !in texte && "auftrag:$id" in ocrStand }
            )
            phase(Phase.PRUEFUNG)
            val gespeichert = synchronized(OcrIndexBestand) {
                verwaltung.ergebnisSpeichern(aktuell, ergebnis) {
                    pruefen()
                    OcrIndexBestand.revision == revision && queue.indexStand() == ocrStand &&
                        kategorien.schreibstand() == kategorieStand && bestand() == archiv
                }
            }
            if (gespeichert) return ergebnis
        }
        throw ArchivGeaendert()
    }

    internal fun berechnen(mappe: UnterlagenMappe, punkte: List<UnterlagenAnforderung>,
                           katalog: List<Pair<String, String>>, texte: Map<String, String>,
                           teilweise: Set<String> = emptySet()): UnterlagenMappe {
        val ziel = mappe.copy(
            dokumentIds = mappe.dokumentIds.toMutableList(),
            anforderungen = mappe.anforderungen.toMutableList(),
            manuelleNachweise = mappe.manuelleNachweise.mapValues { it.value.toMutableList() }.toMutableMap(),
            ausgeschlosseneNachweise = mappe.ausgeschlosseneNachweise.mapValues { it.value.toMutableList() }.toMutableMap(),
            offeneNachweise = mutableMapOf()
        )
        ziel.anforderungen.addAll(punkte.filter { punkt ->
            punkt.schluessel !in ziel.entferntePunkte &&
                ziel.anforderungen.none { it.schluessel == punkt.schluessel }
        })
        val sortiert = katalog.distinctBy { it.first }.sortedBy { it.first }
        val titel = sortiert.toMap()
        val vorschlaege = AutomatischeUnterlagen.vorschlagen(sortiert, texte, ziel, ziel.checklistenpunkte())
        val auswahl = AutomatischeUnterlagen.eindeutigeZuordnungen(ziel, vorschlaege, titel.keys, titel, texte)
        AutomatischeUnterlagen.uebernehmen(ziel, auswahl, titel.keys)

        val mehrdeutig = vorschlaege.flatMap { v -> v.arten.map { it to v.id } }
            .groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }
        ziel.checklistenpunkte().forEach { punkt ->
            val art = SynonymKatalog.kanonischeArt(punkt.dokumentenart) ?: punkt.dokumentenart
            val belegte = ziel.manuelleNachweise[punkt.schluessel].orEmpty()
            val monate = UnterlagenMonate.erwartet(punkt)
            val vorhandeneVorschlaege = mehrdeutig[punkt.schluessel].orEmpty()
            val offen = sortiert.filter { (id, name) ->
                id !in belegte && ziel.nachweisErlaubt(punkt.schluessel, id) &&
                    (id in vorhandeneVorschlaege || (id in teilweise || id !in texte) &&
                        DokumentKlassifikation.passt(art, name, "") &&
                        (monate.isEmpty() || UnterlagenMonate.dokument(art, name, "").let { bekannte ->
                            bekannte.isEmpty() || bekannte.any { it in monate }
                        }))
            }.map { it.first }
            if (offen.isNotEmpty()) ziel.offeneNachweise[punkt.schluessel] = offen.toMutableList()
        }
        return ziel
    }
}
