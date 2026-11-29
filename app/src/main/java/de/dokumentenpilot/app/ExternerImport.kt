package de.dokumentenpilot.app

import android.content.ContentResolver
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.provider.OpenableColumns
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.ByteArrayOutputStream
import java.io.InputStream

internal object ExternerImport {
    const val MAX_DATEIEN = 12
    const val MAX_BYTES = 20 * 1024 * 1024

    data class Quelle(val uri: Uri, val mime: String?)

    enum class Format(val mime: String) { PDF("application/pdf"), JPEG("image/jpeg"), PNG("image/png") }

    data class Datei(val id: String, val name: String, val pdf: ByteArray, val vorschau: Bitmap) {
        fun freigeben() {
            pdf.fill(0)
            vorschau.recycle()
        }
    }

    fun istDateiIntent(intent: Intent): Boolean = when (intent.action) {
        Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> true
        Intent.ACTION_VIEW -> intent.data?.scheme == ContentResolver.SCHEME_CONTENT
        else -> false
    }

    @Suppress("DEPRECATION")
    fun quellen(intent: Intent, eigeneAuthorities: Set<String>, ohneDatei: Boolean = false): List<Quelle> {
        require(istDateiIntent(intent))
        val extras: List<Uri> = when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(if (Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else intent.getParcelableExtra(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE -> if (Build.VERSION.SDK_INT >= 33)
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> emptyList()
        }
        val clip = intent.clipData
        require(extras.size <= MAX_DATEIEN && (clip?.itemCount ?: 0) <= MAX_DATEIEN)
        val uris = (extras + (0 until (clip?.itemCount ?: 0)).mapNotNull { clip?.getItemAt(it)?.uri })
            .distinct()
        require(uris.size in (if (ohneDatei) 0 else 1)..MAX_DATEIEN && (intent.action == Intent.ACTION_SEND_MULTIPLE || uris.size <= 1))
        require(uris.all { it.scheme == ContentResolver.SCHEME_CONTENT &&
            !it.authority.isNullOrBlank() && it.authority !in eigeneAuthorities })
        return uris.map { Quelle(it, intent.type?.takeUnless { typ -> ohneDatei && typ == "text/plain" }) }
    }

    data class Rohdatei(val name: String?, val mime: String?, val daten: ByteArray)

    fun rohdaten(resolver: ContentResolver, quelle: Quelle, abbruch: CancellationSignal, grenze: Int = MAX_BYTES): Rohdatei {
        abbruch.throwIfCanceled()
        val angezeigt = resolver.query(quelle.uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null, null, null, abbruch)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val groesse = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (groesse >= 0 && !cursor.isNull(groesse)) require(cursor.getLong(groesse) <= grenze)
            val name = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (name < 0 || cursor.isNull(name)) null else cursor.getString(name)
        }
        val mime = resolver.getType(quelle.uri)
        val daten = checkNotNull(resolver.openAssetFileDescriptor(quelle.uri, "r", abbruch)).use { fd ->
            require(fd.length <= grenze)
            val poll = StructPollfd().apply {
                this.fd = fd.fileDescriptor
                events = OsConstants.POLLIN.toShort()
            }
            val bis = SystemClock.elapsedRealtime() + 30_000L
            fd.createInputStream().use { stream ->
                lesen(stream, abbruch, grenze, vorLesen = {
                    while (true) {
                        abbruch.throwIfCanceled()
                        val rest = bis - SystemClock.elapsedRealtime()
                        require(rest > 0)
                        if (Os.poll(arrayOf(poll), minOf(rest, 200).toInt()) > 0) break
                    }
                })
            }
        }
        return Rohdatei(angezeigt, mime, daten)
    }

    fun laden(
        resolver: ContentResolver, quelle: Quelle, abbruch: CancellationSignal, standardName: String,
        bildZuPdf: (ByteArray) -> ByteArray, pdfVorschau: (ByteArray) -> Bitmap
    ): Datei {
        val roh = rohdaten(resolver, quelle, abbruch)
        return pdfAufbereiten(roh, quelle.mime, abbruch, standardName, bildZuPdf, pdfVorschau)
    }

    fun pdfAufbereiten(
        roh: Rohdatei, intentMime: String?, abbruch: CancellationSignal, standardName: String,
        bildZuPdf: (ByteArray) -> ByteArray, pdfVorschau: (ByteArray) -> Bitmap
    ): Datei {
        val (angezeigt, mime, daten) = roh
        var pdf: ByteArray? = null
        var datenUebergeben = false
        try {
            val format = format(daten)
            require(mimePasst(mime, format) && mimePasst(intentMime, format))
            val id = FamilienArchivAustausch.einreichId("externer-import", "", daten)
            if (format != Format.PDF) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(daten, 0, daten.size, bounds)
                require(bounds.outMimeType == format.mime && bounds.outWidth in 1..20_000 &&
                    bounds.outHeight in 1..20_000 && bounds.outWidth.toLong() * bounds.outHeight <= 60_000_000)
            }
            abbruch.throwIfCanceled()
            val pdfBytes = if (format == Format.PDF) daten else bildZuPdf(daten)
            pdf = pdfBytes
            require(pdfBytes.size <= MAX_BYTES)
            val vorschau = pdfVorschau(pdfBytes)
            datenUebergeben = pdfBytes === daten
            pdf = null
            return Datei(id, dateiname(angezeigt ?: standardName, standardName), pdfBytes, vorschau)
        } finally {
            if (!datenUebergeben) daten.fill(0)
            pdf?.fill(0)
        }
    }

    internal fun lesen(
        stream: InputStream, abbruch: CancellationSignal, grenze: Int = MAX_BYTES, vorLesen: () -> Unit = {}
    ): ByteArray {
        val teil = ByteArray(32 * 1024)
        val ausgabe = object : ByteArrayOutputStream() {
            fun loeschen() = buf.fill(0)
        }
        try {
            while (true) {
                abbruch.throwIfCanceled()
                vorLesen()
                val gelesen = stream.read(teil)
                if (gelesen == -1) break
                require(gelesen > 0 && gelesen <= grenze - ausgabe.size())
                ausgabe.write(teil, 0, gelesen)
            }
            return ausgabe.toByteArray()
        } finally {
            teil.fill(0)
            ausgabe.loeschen()
        }
    }

    internal fun format(bytes: ByteArray): Format {
        fun startet(vararg signatur: Int) = bytes.size > signatur.size &&
            signatur.indices.all { (bytes[it].toInt() and 255) == signatur[it] }
        return when {
            startet(37, 80, 68, 70, 45) &&
                bytes.copyOfRange((bytes.size - 1024).coerceAtLeast(0), bytes.size)
                    .toString(Charsets.ISO_8859_1).contains("%%EOF") -> Format.PDF
            startet(255, 216, 255) && bytes[bytes.lastIndex - 1] == 0xff.toByte() && bytes.last() == 0xd9.toByte() -> Format.JPEG
            startet(137, 80, 78, 71, 13, 10, 26, 10) && bytes.size >= 20 &&
                bytes.copyOfRange(bytes.size - 12, bytes.size).contentEquals(
                    byteArrayOf(0, 0, 0, 0, 73, 69, 78, 68, -82, 66, 96, -126)) -> Format.PNG
            else -> throw IllegalArgumentException()
        }
    }

    internal fun mimePasst(mime: String?, format: Format): Boolean = when (mime?.lowercase()) {
        null, "*/*", "application/octet-stream" -> true
        "image/*" -> format != Format.PDF
        "image/jpg" -> format == Format.JPEG
        else -> mime.equals(format.mime, ignoreCase = true)
    }

    fun dateiname(name: String, standard: String): String {
        val bereinigt = name.take(256).filterNot {
            it.isISOControl() || it in "|/\\" || Character.getType(it) == Character.FORMAT.toInt()
        }.trim().replace(Regex("\\.(pdf|jpe?g|png)$", RegexOption.IGNORE_CASE), "").trim().take(196)
        return (bereinigt.ifBlank { standard }) + ".pdf"
    }
}
