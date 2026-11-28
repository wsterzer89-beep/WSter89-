package de.dokumentenpilot.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import java.io.FileNotFoundException
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore

/** Grant protected, memory-only PDF transfer to the native Android chooser. */
class FamilienKopieProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri): String = "application/pdf"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
                       sortOrder: String?): Cursor? {
        val kopie = finden(uri) ?: return null
        val spalten = projection?.toList() ?: listOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(spalten.toTypedArray()).apply {
            addRow(spalten.map {
                when (it) {
                    OpenableColumns.DISPLAY_NAME -> kopie.titel
                    OpenableColumns.SIZE -> kopie.bytes.size
                    else -> null
                }
            })
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException()
        val kopie = finden(uri) ?: throw FileNotFoundException()
        if (!leser.tryAcquire()) throw FileNotFoundException()
        val pipe = try { ParcelFileDescriptor.createReliablePipe() }
                   catch (fehler: Exception) { leser.release(); throw fehler }
        executor.execute {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { output ->
                    var offset = 0
                    while (offset < kopie.bytes.size && finden(uri) === kopie) {
                        val laenge = minOf(64 * 1024, kopie.bytes.size - offset)
                        output.write(kopie.bytes, offset, laenge)
                        offset += laenge
                    }
                }
            } catch (_: java.io.IOException) {
                // The receiving application may close its pipe without reading the entire PDF.
            } finally { leser.release() }
        }
        return pipe[0]
    }

    companion object {
        private const val DAUER = 120_000L
        private data class Kopie(val titel: String, val bytes: ByteArray, val bis: Long, val uri: Uri)
        private val lock = Any()
        private val leser = Semaphore(2)
        private val executor = Executors.newFixedThreadPool(2)
        private var aktuell: Kopie? = null

        private fun finden(uri: Uri): Kopie? = synchronized(lock) {
            aktuell?.takeIf { it.uri == uri && SystemClock.elapsedRealtime() < it.bis }
        }

        internal fun bereitstellen(context: Context, titel: String, bytes: ByteArray): Uri {
            require(bytes.size in 5..FamilienArchivAustausch.MAX_PDF)
            val app = context.applicationContext
            val uri = Uri.Builder().scheme("content").authority(app.packageName + ".familienkopie")
                .appendPath(UUID.randomUUID().toString()).build()
            val kopie = Kopie(titel, bytes, SystemClock.elapsedRealtime() + DAUER, uri)
            val alt = synchronized(lock) { aktuell.also { aktuell = kopie } }
            if (alt != null) bereinigen(app, alt)
            Handler(Looper.getMainLooper()).postDelayed({
                val entfernen = synchronized(lock) {
                    if (aktuell !== kopie) null else aktuell.also { aktuell = null }
                }
                if (entfernen != null) bereinigen(app, entfernen)
            }, DAUER)
            return uri
        }

        private fun bereinigen(context: Context, kopie: Kopie) {
            kopie.bytes.fill(0)
            context.revokeUriPermission(kopie.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
