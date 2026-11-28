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
            if (kategorie == MappenImportRegeln.KATEGORIE || !FamilienArchivAustausch.gueltig(id) ||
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
        val kategorieSichtbar = regeln.freigaben.any { regel ->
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
        val namen = File(context.filesDir, "dokumentnamen.txt")
        if (!namen.isFile) return emptyList()
        return namen.useLines { lines ->
            lines.mapNotNull { line ->
                val sep = line.indexOf('|')
                if (sep <= 0) null else line.substring(0, sep) to line.substring(sep + 1)
            }.toList()
        }
    }

    // All index writers run on the application's main looper.
    fun indexSpeichern(context: Context, eintraege: List<Pair<String, String>>) {
        val index = File(context.filesDir, "dokumentnamen.txt")
        val temp = File(context.filesDir, "dokumentnamen_neu.tmp")
        try {
            java.io.FileOutputStream(temp).use { ausgabe ->
                for ((id, titel) in eintraege) ausgabe.write("$id|$titel\n".toByteArray(Charsets.UTF_8))
                ausgabe.fd.sync()
            }
            check(temp.renameTo(index))
        } finally { temp.delete() }
    }

    fun kategorien(context: Context): List<String> =
        context.getSharedPreferences("eigene_kategorien", Context.MODE_PRIVATE).getString("liste", null)
            ?.lines()?.filter { it.isNotBlank() && it != MappenImportRegeln.KATEGORIE }?.distinct()
            .orEmpty()

    fun darfKopie(peer: String, eintraege: List<Eintrag>, id: String, kopie: FamilienArchivAustausch.Kopie,
                  regeln: FamilienArchivFreigaben.Regeln?): Boolean {
        val doc = eintraege.singleOrNull { it.dokument.id == id }?.dokument ?: return false
        return regeln != null && !regeln.ausgeschlossen(doc) &&
            FamilienBerechtigungen.erlaubt(peer, doc, FamilienBerechtigungen.Aktion.ANSEHEN, regeln.freigaben) &&
            FamilienBerechtigungen.erlaubt(peer, doc, kopie.recht, regeln.freigaben)
    }

    fun vomDatentraeger(context: Context, owner: String): List<Eintrag> {
        val kategorien = context.getSharedPreferences("dokument_kategorien", Context.MODE_PRIVATE)
        return katalog(context, owner, indexLesen(context)) { kategorien.getString(it, "Allgemein") ?: "Allgemein" }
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
