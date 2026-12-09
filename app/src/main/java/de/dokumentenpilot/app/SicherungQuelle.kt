package de.dokumentenpilot.app

import android.content.ContentResolver
import android.net.Uri
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

internal object SicherungQuelle {
    class ZugriffFehler(cause: Throwable? = null) : IOException(cause)

    /** Only the read grant delivered by the system picker is used. */
    fun <T> lesen(resolver: ContentResolver, uri: Uri, block: (InputStream, Long) -> T): T {
        val datei = try {
            resolver.openAssetFileDescriptor(uri, "r") ?: throw ZugriffFehler()
        } catch (e: IOException) {
            throw ZugriffFehler(e)
        } catch (e: SecurityException) {
            throw ZugriffFehler(e)
        }
        return datei.use {
            val stream = try {
                it.createInputStream()
            } catch (e: IOException) {
                throw ZugriffFehler(e)
            }
            stream.use { ein -> block(ein, it.length) }
        }
    }

    /** Bounded provider reads allow cancellation even within a large PDF record. */
    class Fortschritt(ein: InputStream, private val melden: (Long) -> Unit) : FilterInputStream(ein) {
        private var gelesen = 0L

        override fun read(): Int {
            melden(gelesen)
            return zugreifen { super.read() }.also { if (it >= 0) gelesen++ }
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            melden(gelesen)
            return zugreifen { super.read(b, off, minOf(len, 256 * 1024)) }.also { if (it > 0) gelesen += it }
        }

        private fun zugreifen(lesen: () -> Int): Int = try {
            lesen()
        } catch (e: IOException) {
            throw ZugriffFehler(e)
        } catch (e: SecurityException) {
            throw ZugriffFehler(e)
        }
    }
}
