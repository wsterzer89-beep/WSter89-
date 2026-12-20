package de.dokumentenpilot.app

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import java.io.FileNotFoundException
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

internal object TemporaerePdfFreigabe {
    private val ordner = setOf("pdf_vorschau", "pdf_versand", "pdf_einzelversand", "zip_versand")
    private const val DAUER_MS = 120_000L
    private var bereinigt = false
    private val endzeiten = java.util.concurrent.ConcurrentHashMap<Uri, Long>()

    fun verfuegbar(uri: Uri): Boolean =
        endzeiten[uri]?.let { SystemClock.elapsedRealtime() < it } == true

    /** Run once per process: abandoned plaintext from a killed process has no live session. */
    fun beimStart(context: Context) {
        if (bereinigt) return
        bereinigt = true
        for (name in ordner) {
            val wurzel = File(context.cacheDir, name)
            wurzel.walkBottomUp().filter { it.isFile }.forEach { entfernen(context, it) }
            wurzel.deleteRecursively()
        }
    }

    fun erstellen(context: Context, bereich: String, name: String, klartext: ByteArray, dauerMs: Long = DAUER_MS): File =
        try { erstellen(context, bereich, name, dauerMs) { it.write(klartext) } }
        finally { klartext.fill(0) }

    fun erstellen(context: Context, bereich: String, name: String, dauerMs: Long = DAUER_MS,
                  schreiben: (java.io.OutputStream) -> Unit): File {
        val datei = neueDatei(context, bereich, name)
        try {
            datei.outputStream().buffered().use(schreiben)
            freigeben(context, datei, dauerMs)
            return datei
        } catch (e: Exception) {
            entfernen(context, datei)
            throw e
        }
    }

    fun neueDatei(context: Context, bereich: String, name: String): File {
        require(bereich in ordner)
        require(name.isNotBlank() && name !in setOf(".", "..") && name.none { it in "/\\" || it.isISOControl() })
        val mappe = File(File(context.cacheDir, bereich), UUID.randomUUID().toString())
        check(mappe.mkdirs())
        return File(mappe, name)
    }

    fun freigeben(context: Context, datei: File, dauerMs: Long = DAUER_MS): Uri {
        require(datei.isFile)
        val app = context.applicationContext
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", datei)
        endzeiten[uri] = SystemClock.elapsedRealtime() + dauerMs
        Handler(Looper.getMainLooper()).postDelayed({ entfernen(app, datei) }, dauerMs)
        return uri
    }

    fun verwerfen(context: Context, datei: File) = entfernen(context, datei)

    private fun entfernen(context: Context, datei: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", datei)
            endzeiten.remove(uri)
            context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        datei.delete()
        datei.parentFile?.takeIf { it.name !in ordner }?.delete()
    }
}

/** A surviving file or Android URI grant alone never authorizes reopening. */
class TemporaerePdfProvider : FileProvider() {
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r" || !TemporaerePdfFreigabe.verfuegbar(uri)) throw FileNotFoundException()
        return super.openFile(uri, mode) ?: throw FileNotFoundException()
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        if (!TemporaerePdfFreigabe.verfuegbar(uri))
            return android.database.MatrixCursor(projection ?: emptyArray())
        return super.query(uri, projection, selection, selectionArgs, sortOrder)
    }
}
