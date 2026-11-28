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
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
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
            val ausgang = pipe[1]
            var vollstaendig = false
            try {
                val fd = ausgang.fileDescriptor
                val flags = Os.fcntlInt(fd, OsConstants.F_GETFL, 0)
                Os.fcntlInt(fd, OsConstants.F_SETFL, flags or OsConstants.O_NONBLOCK)
                val poll = StructPollfd().apply {
                    this.fd = fd
                    events = OsConstants.POLLOUT.toShort()
                }
                var offset = 0
                while (offset < kopie.bytes.size && finden(uri) === kopie) {
                    val rest = kopie.bis - SystemClock.elapsedRealtime()
                    if (rest <= 0) break
                    if (Os.poll(arrayOf(poll), minOf(100L, rest).toInt()) == 0) continue
                    if (poll.revents.toInt() and (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL) != 0) break
                    val geschrieben = synchronized(lock) {
                        if (finden(uri) !== kopie) return@synchronized 0
                        try {
                            Os.write(fd, kopie.bytes, offset, minOf(64 * 1024, kopie.bytes.size - offset))
                        } catch (fehler: ErrnoException) {
                            if (fehler.errno != OsConstants.EAGAIN && fehler.errno != OsConstants.EINTR) throw fehler
                            0
                        }
                    }
                    offset += geschrieben
                }
                vollstaendig = offset == kopie.bytes.size
            } catch (_: ErrnoException) {
                // Android may close the pipe when the receiving application stops reading.
            } catch (_: java.io.IOException) {
                // The receiving application closed the pipe during a write.
            } finally {
                try {
                    if (vollstaendig) ausgang.close() else ausgang.closeWithError("PDF-Übertragung beendet")
                } catch (_: java.io.IOException) {
                    // The receiving application may already have closed its end.
                } finally {
                    leser.release()
                }
            }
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

        internal fun bereitstellen(context: Context, titel: String, bytes: ByteArray, dauerMs: Long = DAUER): Uri {
            require(bytes.size in 5..FamilienArchivAustausch.MAX_PDF)
            val app = context.applicationContext
            val uri = Uri.Builder().scheme("content").authority(app.packageName + ".familienkopie")
                .appendPath(UUID.randomUUID().toString()).build()
            val kopie = Kopie(titel, bytes, SystemClock.elapsedRealtime() + dauerMs, uri)
            val alt = synchronized(lock) { aktuell.also { aktuell = kopie } }
            if (alt != null) bereinigen(app, alt)
            Handler(Looper.getMainLooper()).postDelayed({
                val entfernen = synchronized(lock) {
                    if (aktuell !== kopie) null else aktuell.also { aktuell = null }
                }
                if (entfernen != null) bereinigen(app, entfernen)
            }, dauerMs)
            return uri
        }

        private fun bereinigen(context: Context, kopie: Kopie) {
            kopie.bytes.fill(0)
            context.revokeUriPermission(kopie.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
