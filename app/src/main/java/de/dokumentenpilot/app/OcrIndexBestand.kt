package de.dokumentenpilot.app

import android.content.Context
import java.io.File

/** Reconciles only index artifacts, using the authoritative local archive catalog. */
internal object OcrIndexBestand {
    @Volatile
    var revision: Long = 0
        private set

    @Synchronized
    fun speichern(context: Context, id: String, text: String, key: javax.crypto.SecretKey, pruefen: () -> Unit) {
        val klartext = text.toByteArray(Charsets.UTF_8)
        val verschluesselt = try { ArchivKryptografie.verschluesseln(klartext, key) } finally { klartext.fill(0) }
        val datei = android.util.AtomicFile(OcrHintergrundDienst.ocrDatei(context, id))
        val ausgabe = datei.startWrite()
        try {
            ausgabe.write(verschluesselt)
            pruefen()
            datei.finishWrite(ausgabe)
            revision++
        } catch (e: Exception) {
            datei.failWrite(ausgabe)
            throw e
        }
    }

    fun dokumenteVorhanden(context: Context, katalog: List<Pair<String, String>>): List<Pair<String, String>> {
        val archiv = File(context.filesDir, "dokumente")
        return katalog.distinctBy { it.first }.filter { (id, _) ->
            FamilienArchivAustausch.gueltig(id) && File(archiv, id).isFile
        }
    }

    @Synchronized
    fun abgleichen(context: Context, dokumente: List<Pair<String, String>>, queue: OcrWarteschlange): Set<String> {
        revision++
        val ids = dokumente.map { it.first }.toSet()
        val index = File(context.filesDir, "ocr_index")
        val dateien = index.listFiles().orEmpty().filter { it.isFile }
        val textIds = mutableSetOf<String>()
        for (datei in dateien.filter { it.name.endsWith(".ocr") || it.name.endsWith(".ocr.bak") || it.name.endsWith(".ocr.new") }) {
            val name = datei.name.substringBeforeLast(".bak").substringBeforeLast(".new")
            val id = name.removeSuffix(".ocr")
            if (!FamilienArchivAustausch.gueltig(id) || id !in ids) {
                datei.delete()
                continue
            }
            if (!datei.name.endsWith(".ocr")) continue
            when {
                datei.length() > ArchivKryptografie.DATEI_OVERHEAD -> textIds.add(id)
                !(File(index, "$name.bak").isFile || File(index, "$name.new").isFile) -> {
                    val leer = datei.length() == ArchivKryptografie.DATEI_OVERHEAD.toLong()
                    if (datei.delete() && !queue.enthaelt(id)) queue.abschliessen(id, fehler = !leer, keinText = leer)
                }
            }
        }
        // AtomicFile can recover a backup left by an interrupted older write.
        for (datei in dateien.filter { it.name.endsWith(".ocr.bak") }) {
            val id = datei.name.removeSuffix(".ocr.bak")
            if (id in ids && datei.length() > ArchivKryptografie.DATEI_OVERHEAD) textIds.add(id)
        }
        return textIds
    }

    @Synchronized
    fun validiertenTextLesen(context: Context, id: String, queue: OcrWarteschlange): String? {
        val text = try {
            OcrHintergrundDienst.ocrLesen(context, id)
        } catch (_: javax.crypto.AEADBadTagException) {
            android.util.AtomicFile(OcrHintergrundDienst.ocrDatei(context, id)).delete()
            revision++
            if (!queue.enthaelt(id)) queue.abschliessen(id, fehler = true)
            return null
        }
        if (text.isNotBlank()) return text
        android.util.AtomicFile(OcrHintergrundDienst.ocrDatei(context, id)).delete()
        revision++
        if (!queue.enthaelt(id)) queue.abschliessen(id, keinText = true)
        return null
    }

    @Synchronized
    fun textFuerMomentaufnahme(context: Context, id: String, schluessel: () -> javax.crypto.SecretKey): String? {
        val datei = OcrHintergrundDienst.ocrDatei(context, id)
        if (!datei.isFile && !File(datei.path + ".bak").isFile) return null
        val klartext = try {
            ArchivKryptografie.entschluesseln(android.util.AtomicFile(datei).readFully(), schluessel())
        } catch (_: javax.crypto.AEADBadTagException) {
            return null
        } catch (_: java.io.FileNotFoundException) {
            return null
        }
        return try { klartext.toString(Charsets.UTF_8).takeIf { it.isNotBlank() } } finally { klartext.fill(0) }
    }

    fun anzahl(dokumente: List<Pair<String, String>>, textIds: Set<String>): Pair<Int, Int> {
        val ids = dokumente.map { it.first }.toSet()
        return ids.count { it in textIds } to ids.size
    }
}
