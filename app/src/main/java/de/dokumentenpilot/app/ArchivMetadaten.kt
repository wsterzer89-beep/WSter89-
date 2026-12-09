package de.dokumentenpilot.app

import android.content.Context
import android.util.AtomicFile
import java.io.File

/** New encrypted metadata commits are authoritative; legacy plaintext is removed only after read-back. */
internal object ArchivMetadaten {
    data class Bestand(val alt: String, val verschluesselt: String)
    val TITEL = Bestand("dokumentnamen.txt", "dokumentnamen.gcm")
    val MAPPEN = Bestand("unterlagen_mappen.json", "unterlagen_mappen.gcm")

    @Synchronized
    fun lesen(context: Context, bestand: Bestand, pruefen: (String) -> Unit): String? {
        val alt = File(context.filesDir, bestand.alt)
        val neu = File(context.filesDir, bestand.verschluesselt)
        if (vorhanden(neu)) {
            val wert = entschluesseln(context, neu)
            pruefen(wert)
            altLoeschen(alt)
            return wert
        }
        if (!vorhanden(alt)) return null
        val bytes = AtomicFile(alt).readFully()
        try {
            val wert = bytes.toString(Charsets.UTF_8)
            pruefen(wert)
            speichern(context, bestand, wert)
            return wert
        } finally { bytes.fill(0) }
    }

    @Synchronized
    fun speichern(context: Context, bestand: Bestand, text: String) {
        val neu = File(context.filesDir, bestand.verschluesselt)
        val key = ArchivSchluessel.holen(context, erzeugen = true)
        val klartext = text.toByteArray(Charsets.UTF_8)
        val daten = try { ArchivKryptografie.verschluesseln(klartext, key, aad(neu)) } finally { klartext.fill(0) }
        val atomar = AtomicFile(neu)
        val out = atomar.startWrite()
        try {
            out.write(daten)
            atomar.finishWrite(out)
        } catch (e: Exception) {
            atomar.failWrite(out)
            throw e
        }
        check(entschluesseln(context, neu) == text)
        altLoeschen(File(context.filesDir, bestand.alt))
    }

    private fun vorhanden(datei: File): Boolean = datei.isFile || File(datei.path + ".bak").isFile

    private fun entschluesseln(context: Context, datei: File): String {
        val bytes = ArchivKryptografie.entschluesseln(AtomicFile(datei).readFully(), ArchivSchluessel.holen(context), aad(datei))
        return try { bytes.toString(Charsets.UTF_8) } finally { bytes.fill(0) }
    }

    private fun aad(datei: File) = "de.dokumentenpilot.metadata.v1:${datei.name}".toByteArray(Charsets.UTF_8)

    private fun altLoeschen(alt: File) {
        AtomicFile(alt).delete()
        if (alt.name == TITEL.alt) File(alt.parentFile, "dokumentnamen_neu.tmp").delete()
    }
}
