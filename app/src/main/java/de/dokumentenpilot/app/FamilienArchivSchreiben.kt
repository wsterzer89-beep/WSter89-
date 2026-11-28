package de.dokumentenpilot.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** Serializes owner-side mutations with local archive operations on the main looper. */
internal class FamilienArchivSchreiben(
    private val context: Context, private val owner: String, private val aktiv: (String) -> Boolean
) {
    private val store = FamilienArchivFreigaben(context)
    private val handler = Handler(Looper.getMainLooper())

    fun umbenennen(peer: String, id: String, alt: String, neu: String) = aendern(peer, id) { eintrag, regeln ->
        val titel = if (neu.endsWith(".pdf", ignoreCase = true)) neu else "$neu.pdf"
        if (eintrag.titel != alt || !FamilienArchivAustausch.gueltigerTitel(titel) ||
            !FamilienBerechtigungen.erlaubt(peer, eintrag.dokument, FamilienBerechtigungen.Aktion.UMBENENNEN, regeln.freigaben) ||
            !aktiv(peer)) return@aendern false
        val index = FamilienArchivDaten.indexLesen(context)
        if (index.count { it.first == id && it.second == alt } != 1) return@aendern false
        FamilienArchivDaten.indexSpeichern(context, index.map { if (it.first == id) id to titel else it })
        true
    }

    fun verschieben(peer: String, id: String, quelle: String, ziel: String) = aendern(peer, id) { eintrag, regeln ->
        val doc = eintrag.dokument
        if (doc.kategorie != quelle || ziel !in FamilienArchivDaten.kategorien(context) ||
            regeln.ausgeschlossen(doc.copy(kategorie = ziel)) ||
            !FamilienArchivRegeln.darfVerschieben(peer, doc, ziel, regeln.freigaben) ||
            !aktiv(peer)) return@aendern false
        val prefs = context.getSharedPreferences("dokument_kategorien", Context.MODE_PRIVATE)
        val vorher = prefs.getString(id, null)
        if (prefs.edit().putString(id, ziel).commit()) true
        else {
            prefs.edit().putString(id, vorher).commit()
            false
        }
    }

    private fun aendern(
        peer: String, id: String, schreiben: (FamilienArchivDaten.Eintrag, FamilienArchivFreigaben.Regeln) -> Boolean
    ): Boolean {
        val bis = SystemClock.elapsedRealtime() + 4_000L
        val auftrag = FutureTask {
            if (!aktiv(peer) || SystemClock.elapsedRealtime() >= bis) return@FutureTask false
            val eintrag = FamilienArchivDaten.vomDatentraeger(context, owner).singleOrNull { it.dokument.id == id }
                ?: return@FutureTask false
            val regeln = store.lesen(owner, peer) ?: return@FutureTask false
            if (regeln.ausgeschlossen(eintrag.dokument) ||
                !FamilienBerechtigungen.erlaubt(peer, eintrag.dokument, FamilienBerechtigungen.Aktion.ANSEHEN, regeln.freigaben) ||
                !aktiv(peer) || SystemClock.elapsedRealtime() >= bis || !schreiben(eintrag, regeln)) return@FutureTask false
            context.getSharedPreferences(FamilienArchivDaten.AENDERUNGEN, Context.MODE_PRIVATE).edit()
                .putString("revision", java.util.UUID.randomUUID().toString()).apply()
            true
        }
        if (!handler.post(auftrag)) return false
        return try { auftrag.get(8, TimeUnit.SECONDS) }
        catch (_: Exception) { auftrag.cancel(false); false }
    }
}
