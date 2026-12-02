package de.dokumentenpilot.app

import android.content.Context
import java.io.File
import java.security.KeyStore
import javax.crypto.SecretKey

internal object FamilienArchivDaten {
    const val SCHLUESSEL = "DokumentenPilotSchluessel"
    data class Eintrag(val dokument: FamilienBerechtigungen.Dokument, val titel: String, val mappen: Map<String, String>)

    fun katalog(
        context: Context, owner: String, index: List<Pair<String, String>>, kategorieVon: (String) -> String
    ): List<Eintrag> {
        val mappen = UnterlagenMappen(context).laden()
        return index.mapNotNull { (id, titel) ->
            val kategorie = kategorieVon(id)
            if (kategorie in setOf(MappenImportRegeln.KATEGORIE, MappenImportRegeln.OHNE_KATEGORIE_PRIVAT) || !FamilienArchivAustausch.gueltig(id) ||
                !File(context.filesDir, "dokumente/$id").isFile) return@mapNotNull null
            val zuordnung = mappen.filter { id in it.dokumentIds }.associate { it.id to it.name }
            Eintrag(FamilienBerechtigungen.Dokument(id, owner, kategorie, zuordnung.keys), titel, zuordnung)
        }
    }

    fun neuesAngebot(
        peer: String, eintraege: List<Eintrag>, kategorien: List<String>,
        regeln: FamilienArchivFreigaben.Regeln, bearbeiten: Boolean, loeschen: Boolean = bearbeiten
    ): List<FamilienArchivAustausch.Eintrag> = eintraege.mapNotNull { (doc, titel, mappen) ->
        fun erlaubt(aktion: FamilienBerechtigungen.Aktion) =
            FamilienBerechtigungen.erlaubt(peer, doc, aktion, regeln.freigaben)
        val ansehen = FamilienBerechtigungen.Aktion.ANSEHEN
        if (regeln.ausgeschlossen(doc) || !erlaubt(ansehen)) return@mapNotNull null
        val sichtbareMappen = mappen.filterKeys { id ->
            regeln.freigaben.any { regel ->
                regel.bereich == FamilienBerechtigungen.Bereich.MAPPE && regel.bereichId == id &&
                    FamilienBerechtigungen.erlaubt(peer, doc, ansehen, listOf(regel))
            }
        }.values.toList()
        // A document or folder grant alone does not authorize publishing its category name.
        val kategorieSichtbar = MappenImportRegeln.hatKategorie(doc.kategorie) && regeln.freigaben.any { regel ->
            (regel.bereich == FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV ||
                regel.bereich == FamilienBerechtigungen.Bereich.KATEGORIE) &&
                FamilienBerechtigungen.erlaubt(peer, doc, ansehen, listOf(regel))
        }
        FamilienArchivAustausch.Eintrag(doc.id, titel,
            erlaubt(FamilienBerechtigungen.Aktion.SUCHEN), erlaubt(FamilienBerechtigungen.Aktion.ASSISTENT),
            bearbeiten && erlaubt(FamilienBerechtigungen.Aktion.UMBENENNEN),
            if (bearbeiten) kategorien.filter {
                !regeln.ausgeschlossen(doc.copy(kategorie = it)) &&
                    FamilienArchivRegeln.darfVerschieben(peer, doc, it, regeln.freigaben)
            } else emptyList(),
            doc.kategorie,
            loeschen && erlaubt(FamilienBerechtigungen.Aktion.LOESCHEN),
            sichtbareMappen,
            kategorieSichtbar,
            FamilienArchivAustausch.Kopie.entries.filter { erlaubt(it.recht) }.toSet())
    }

    const val AENDERUNGEN = "familien_archiv_aenderungen"

    fun indexLesen(context: Context): List<Pair<String, String>> {
        val text = ArchivMetadaten.lesen(context, ArchivMetadaten.TITEL) { titelEintraege(it) }
        return text?.let(::titelEintraege).orEmpty()
    }

    private fun titelEintraege(text: String): List<Pair<String, String>> = text.lineSequence()
        .filter { it.isNotEmpty() }.map { line ->
            val sep = line.indexOf('|')
            require(sep > 0)
            val id = line.substring(0, sep)
            require(FamilienArchivAustausch.gueltig(id))
            id to line.substring(sep + 1)
        }.toList().also { eintraege -> require(eintraege.map { it.first }.toSet().size == eintraege.size) }

    fun indexSpeichern(context: Context, eintraege: List<Pair<String, String>>) {
        val text = buildString { for ((id, titel) in eintraege) append("$id|$titel\n") }
        titelEintraege(text)
        ArchivMetadaten.speichern(context, ArchivMetadaten.TITEL, text)
    }

    fun kategorien(context: Context): List<String> =
        ArchivEinstellungen(context, ArchivEinstellungen.EIGENE).lesen("liste")
            ?.lines()?.filter { it.isNotBlank() && it != MappenImportRegeln.KATEGORIE }?.distinct()
            .orEmpty()

    fun darfKopie(peer: String, eintraege: List<Eintrag>, id: String, kopie: FamilienArchivAustausch.Kopie,
                  regeln: FamilienArchivFreigaben.Regeln?): Boolean {
        val doc = eintraege.singleOrNull { it.dokument.id == id }?.dokument ?: return false
        return regeln != null && !regeln.ausgeschlossen(doc) &&
            FamilienBerechtigungen.erlaubt(peer, doc, FamilienBerechtigungen.Aktion.ANSEHEN, regeln.freigaben) &&
            FamilienBerechtigungen.erlaubt(peer, doc, kopie.recht, regeln.freigaben)
    }

    fun vomDatentraeger(context: Context, owner: String, dokumentId: String? = null): List<Eintrag> {
        val kategorien = ArchivEinstellungen(context, ArchivEinstellungen.KATEGORIEN)
        val index = indexLesen(context)
        return katalog(context, owner, if (dokumentId == null) index else index.filter { it.first == dokumentId }) {
            kategorien.lesen(it) ?: "Allgemein"
        }
    }

    fun entschluesseln(context: Context, id: String): ByteArray {
        require(FamilienArchivAustausch.gueltig(id))
        val datei = File(context.filesDir, "dokumente/$id")
        val schluessel = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            .getKey(SCHLUESSEL, null) as? SecretKey ?: error("Archivschlüssel fehlt")
        val verschluesselt = datei.inputStream().use { stream ->
            val laenge = datei.length()
            require(laenge in 1L..(FamilienArchivAustausch.MAX_PDF + 64L))
            ByteArray(laenge.toInt()).also { java.io.DataInputStream(stream).readFully(it) }
        }
        return ArchivKryptografie.entschluesseln(verschluesselt, schluessel)
    }
}
