package de.dokumentenpilot.app

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest
import javax.crypto.SecretKey
import org.json.JSONObject

/** One independently authenticated, atomically replaceable record per page. */
internal class OcrZwischenstand(context: Context, private val id: String, private val key: SecretKey,
                                 private val version: String) {
    constructor(context: Context, id: String, key: SecretKey, pdf: ByteArray) : this(context, id, key,
        MessageDigest.getInstance("SHA-256").digest(pdf).joinToString("") { "%02x".format(it) })
    private val wurzel = ordner(context, id)

    fun lesen(seite: Int, gesamt: Int): String? = runCatching {
        val geheim = AtomicFile(datei(seite)).readFully()
        val bytes = ArchivKryptografie.entschluesseln(geheim, key, aad(seite))
        try {
            val record = JSONObject(bytes.toString(Charsets.UTF_8))
            if (record.getString("version") != version || record.getInt("seiten") != gesamt ||
                record.getString("id") != id || record.getInt("seite") != seite || record.getBoolean("fehler")) null
            else record.getString("text")
        } finally { bytes.fill(0) }
    }.getOrNull()

    fun speichern(seite: Int, gesamt: Int, text: String?) {
        check(wurzel.isDirectory || wurzel.mkdirs())
        val record = JSONObject().put("id", id).put("version", version).put("seite", seite)
            .put("seiten", gesamt).put("fehler", text == null).put("text", text.orEmpty())
        val bytes = record.toString().toByteArray(Charsets.UTF_8)
        val geheim = try { ArchivKryptografie.verschluesseln(bytes, key, aad(seite)) } finally { bytes.fill(0) }
        val datei = AtomicFile(datei(seite))
        val out = datei.startWrite()
        try {
            out.write(geheim)
            datei.finishWrite(out)
            check(datei.readFully().contentEquals(geheim))
        } catch (e: Exception) {
            datei.failWrite(out)
            throw e
        }
    }

    fun loeschen() { wurzel.deleteRecursively() }

    private fun datei(seite: Int): File {
        require(seite > 0)
        return File(wurzel, "$seite.gcm")
    }

    private fun aad(seite: Int) = "de.dokumentenpilot.ocr.page.v1:$id:$seite".toByteArray(Charsets.UTF_8)

    companion object {
        fun ordner(context: Context, id: String): File {
            require(FamilienArchivAustausch.gueltig(id))
            return File(context.filesDir, "ocr_zwischenstand/$id")
        }
    }
}
