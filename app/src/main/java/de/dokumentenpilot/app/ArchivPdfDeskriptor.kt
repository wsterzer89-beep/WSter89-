package de.dokumentenpilot.app

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.OsConstants
import java.io.File
import javax.crypto.SecretKey

internal object ArchivPdfDeskriptor {
    fun oeffnen(context: Context, datei: File, key: SecretKey, pruefen: () -> Unit): ParcelFileDescriptor {
        pruefen()
        val leser = ArchivPdfBloecke.Leser(datei, key)
        val worker = HandlerThread("DokumentenPilot-Pdf-Bloecke").apply { start() }
        val callback = object : ProxyFileDescriptorCallback() {
            override fun onGetSize(): Long = lesenGesichert { leser.groesse.toLong() }
            override fun onRead(offset: Long, size: Int, data: ByteArray): Int =
                lesenGesichert { leser.lesen(offset, data, size, pruefen) }

            override fun onRelease() {
                try { leser.close() } finally { worker.quitSafely() }
            }

            private fun <T> lesenGesichert(block: () -> T): T = try {
                pruefen()
                block()
            } catch (e: Exception) {
                throw ErrnoException("read", OsConstants.EIO, e)
            }
        }
        try {
            return context.getSystemService(StorageManager::class.java).openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_READ_ONLY, callback, Handler(worker.looper))
        } catch (e: Exception) {
            callback.onRelease()
            throw e
        }
    }
}
