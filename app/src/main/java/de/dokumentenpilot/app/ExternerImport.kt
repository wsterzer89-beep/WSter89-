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

    private const val MAX_SCAN_BYTES = 64 * 1024 * 1024

    enum class Grund { FORMAT, BESCHAEDIGT, ZU_GROSS }
    class Ungueltig(val grund: Grund, ursache: Throwable? = null) : IllegalArgumentException(null, ursache)

    data class Quelle(val uri: Uri, val mime: String?, val scan: Boolean = false, val seiten: List<Uri> = emptyList(), val erwarteteSeiten: Int? = null)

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
    fun quellen(intent: Intent, eigeneAuthorities: Set<String>): List<Quelle> {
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
        require(uris.size in 1..MAX_DATEIEN && (intent.action == Intent.ACTION_SEND_MULTIPLE || uris.size <= 1))
        require(uris.all { it.scheme == ContentResolver.SCHEME_CONTENT &&
            !it.authority.isNullOrBlank() && it.authority !in eigeneAuthorities })
        return uris.map { Quelle(it, intent.type) }
    }

    data class Rohdatei(val name: String?, val mime: String?, val daten: ByteArray)

    fun rohdaten(resolver: ContentResolver, quelle: Quelle, abbruch: CancellationSignal, grenze: Int = MAX_BYTES, diagnose: ScanDiagnose? = null): Rohdatei {
        abbruch.throwIfCanceled()
        val angezeigt = if (quelle.scan) null else resolver.query(quelle.uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null, null, null, abbruch)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val groesse = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (groesse >= 0 && !cursor.isNull(groesse)) if (cursor.getLong(groesse) > grenze) throw Ungueltig(Grund.ZU_GROSS)
            val name = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (name < 0 || cursor.isNull(name)) null else cursor.getString(name)
        }
        val mime = if (quelle.scan) quelle.mime else resolver.getType(quelle.uri)
        diagnose?.teil = ScanDiagnose.Teil.OPEN_STREAM
        val daten = checkNotNull(resolver.openAssetFileDescriptor(quelle.uri, "r", abbruch)).use { fd ->
            if (fd.length > grenze) throw Ungueltig(Grund.ZU_GROSS)
            val poll = StructPollfd().apply {
                this.fd = fd.fileDescriptor
                events = OsConstants.POLLIN.toShort()
            }
            val bis = SystemClock.elapsedRealtime() + 30_000L
            fd.createInputStream().use { stream ->
                diagnose?.teil = ScanDiagnose.Teil.COPY_STREAM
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

    /** ML Kit beta1 copies result files into this private client cache before returning file URIs. */
    fun gmsScanDatei(uri: Uri, cache: java.io.File, endungen: Set<String>): Uri? {
        if (uri.scheme != ContentResolver.SCHEME_FILE || !uri.authority.isNullOrEmpty() ||
            uri.query != null || uri.fragment != null) return null
        val pfad = uri.path ?: return null
        val wurzel = java.io.File(cache.canonicalFile, "mlkit_docscan_ui_client")
        if (wurzel.canonicalFile != wurzel) return null
        val datei = java.io.File(pfad)
        val kanonisch = datei.canonicalFile
        return uri.takeIf {
            kanonisch.parentFile == wurzel && datei.name == kanonisch.name &&
                (datei.parentFile == wurzel || datei.parentFile == java.io.File(cache.absoluteFile, wurzel.name)) &&
                kanonisch.extension.lowercase(java.util.Locale.ROOT) in endungen
        }
    }

    fun scanQuelle(pdf: Uri?, direkt: Uri?, seiten: List<Uri>, paket: String,
                   clips: List<Uri> = emptyList(), erwarteteSeiten: Int? = null,
                   gmsCache: java.io.File? = null, diagnose: ScanDiagnose? = null): Quelle {
        fun erlaubt(uri: Uri) = uri.scheme == ContentResolver.SCHEME_CONTENT &&
            !uri.authority.isNullOrBlank() && uri.authority !in setOf("$paket.fileprovider", "$paket.familienkopie", "$paket.kamera")
        diagnose?.teil = ScanDiagnose.Teil.URI_POLICY
        if (erwarteteSeiten != null && erwarteteSeiten !in 1..30)
            throw ScanDiagnose.Fehler(ScanDiagnose.Teil.PAGE_COUNT)
        fun gmsErlaubt(uri: Uri, endungen: Set<String>): Boolean =
            erlaubt(uri) || (gmsCache != null && gmsScanDatei(uri, gmsCache, endungen) != null)
        val pdfUri = pdf?.takeIf { gmsErlaubt(it, setOf("pdf")) }
        val bildQuellen = if (seiten.isNotEmpty()) seiten else clips.takeIf { it.size > 1 }.orEmpty()
        val bilder = bildQuellen.takeIf { it.size <= 30 && it.all { uri ->
            if (seiten.isEmpty()) erlaubt(uri) else gmsErlaubt(uri, setOf("jpg", "jpeg", "png"))
        } && (erwarteteSeiten == null || it.size == erwarteteSeiten) }.orEmpty()
        if (pdfUri != null) return Quelle(pdfUri, "application/pdf", true, bilder, erwarteteSeiten)
        if (bilder.isNotEmpty()) {
            val direktUri = direkt?.takeIf(::erlaubt)
            return if (direktUri != null) Quelle(direktUri, "application/pdf", true, bilder, bilder.size)
                else Quelle(bilder.first(), "image/jpeg", true, bilder, bilder.size)
        }
        if (bildQuellen.isNotEmpty()) throw ScanDiagnose.Fehler(ScanDiagnose.Teil.PAGE_POLICY)
        val uri = (direkt ?: clips.singleOrNull())?.takeIf(::erlaubt)
            ?: throw ScanDiagnose.Fehler(if (pdf == null) ScanDiagnose.Teil.NO_SOURCE else ScanDiagnose.Teil.URI_POLICY)
        return Quelle(uri, null, scan = true, erwarteteSeiten = erwarteteSeiten)
    }

    fun laden(
        resolver: ContentResolver, quelle: Quelle, abbruch: CancellationSignal, standardName: String,
        bildZuPdf: (ByteArray) -> ByteArray, scanSeitenZuPdf: ((List<Uri>, CancellationSignal) -> ByteArray)? = null,
        diagnose: ScanDiagnose? = null,
        pdfVorschau: (ByteArray) -> Bitmap
    ): Datei {
        val grenze = if (quelle.scan) MAX_SCAN_BYTES else MAX_BYTES
        fun vorbereiten(roh: Rohdatei, mime: String?): Datei {
            diagnose?.phase = ScanDiagnose.Phase.PDF
            diagnose?.teil = ScanDiagnose.Teil.PDF_VALIDATION
            diagnose?.pdf = "fehler"
            return pdfAufbereiten(roh, mime, abbruch, standardName, bildZuPdf, pdfVorschau, grenze)
                .also { diagnose?.pdf = "ok" }
        }
        if (!quelle.scan || quelle.mime != "image/jpeg" || quelle.seiten.isEmpty()) {
            try {
                diagnose?.phase = ScanDiagnose.Phase.URI
                diagnose?.zugriff = "fehler"
                val roh = rohdaten(resolver, quelle, abbruch, grenze, diagnose)
                diagnose?.zugriff = "ok"
                return vorbereiten(roh, quelle.mime)
            } catch (fehler: Exception) {
                abbruch.throwIfCanceled()
                if (quelle.seiten.isEmpty() || scanSeitenZuPdf == null) throw fehler
            }
        }
        val umwandeln = checkNotNull(scanSeitenZuPdf)
        diagnose?.phase = ScanDiagnose.Phase.URI
        diagnose?.zugriff = "fehler"
        val pdf = try { umwandeln(quelle.seiten, abbruch) } catch (_: IllegalArgumentException) {
            diagnose?.phase = ScanDiagnose.Phase.PDF
            diagnose?.teil = ScanDiagnose.Teil.PDF_VALIDATION
            diagnose?.pdf = "fehler"
            throw Ungueltig(Grund.BESCHAEDIGT)
        }
        diagnose?.zugriff = "ok"
        return vorbereiten(Rohdatei(null, "application/pdf", pdf), "application/pdf")
    }

    fun pdfAufbereiten(
        roh: Rohdatei, intentMime: String?, abbruch: CancellationSignal, standardName: String,
        bildZuPdf: (ByteArray) -> ByteArray, pdfVorschau: (ByteArray) -> Bitmap, grenze: Int = MAX_BYTES
    ): Datei {
        val (angezeigt, mime, daten) = roh
        var pdf: ByteArray? = null
        var datenUebergeben = false
        try {
            val format = format(daten)
            if (!mimePasst(mime, format) || !mimePasst(intentMime, format)) throw Ungueltig(Grund.FORMAT)
            val id = FamilienArchivAustausch.einreichId("externer-import", "", daten)
            if (format != Format.PDF) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(daten, 0, daten.size, bounds)
                if (bounds.outMimeType != format.mime || bounds.outWidth <= 0 || bounds.outHeight <= 0)
                    throw Ungueltig(Grund.BESCHAEDIGT)
                if (bounds.outWidth > 20_000 || bounds.outHeight > 20_000 ||
                    bounds.outWidth.toLong() * bounds.outHeight > 60_000_000) throw Ungueltig(Grund.ZU_GROSS)
            }
            abbruch.throwIfCanceled()
            val pdfBytes = if (format == Format.PDF) daten else try {
                bildZuPdf(daten)
            } catch (e: IllegalArgumentException) {
                abbruch.throwIfCanceled()
                throw Ungueltig(Grund.BESCHAEDIGT, e)
            }
            pdf = pdfBytes
            if (pdfBytes.size > grenze) throw Ungueltig(Grund.ZU_GROSS)
            val vorschau = try { pdfVorschau(pdfBytes) } catch (_: IllegalArgumentException) {
                throw Ungueltig(Grund.BESCHAEDIGT)
            } catch (_: java.io.IOException) {
                throw Ungueltig(Grund.BESCHAEDIGT)
            } catch (_: SecurityException) {
                throw Ungueltig(Grund.FORMAT)
            }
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
                require(gelesen > 0)
                if (gelesen > grenze - ausgabe.size()) throw Ungueltig(Grund.ZU_GROSS)
                ausgabe.write(teil, 0, gelesen)
            }
            return ausgabe.toByteArray()
        } finally {
            teil.fill(0)
            ausgabe.loeschen()
        }
    }

    internal fun format(bytes: ByteArray): Format {
        fun startet(vararg signatur: Int) = bytes.size >= signatur.size &&
            signatur.indices.all { (bytes[it].toInt() and 255) == signatur[it] }
        if (bytes.isEmpty()) throw Ungueltig(Grund.BESCHAEDIGT)
        if (startet(255, 216, 255)) {
            val ende = bildEnde(bytes, 2) { offset ->
                bytes[offset] == 0xff.toByte() && bytes[offset + 1] == 0xd9.toByte()
            }
            if (!ende) throw Ungueltig(Grund.BESCHAEDIGT)
            return Format.JPEG
        }
        if (startet(137, 80, 78, 71, 13, 10, 26, 10)) {
            val iend = byteArrayOf(0, 0, 0, 0, 73, 69, 78, 68, -82, 66, 96, -126)
            if (!bildEnde(bytes, iend.size) { offset ->
                    iend.indices.all { bytes[offset + it] == iend[it] }
                }) throw Ungueltig(Grund.BESCHAEDIGT)
            return Format.PNG
        }
        val pdfKopf = bytes.take(1024).toByteArray().toString(Charsets.ISO_8859_1)
        if (pdfKopf.contains("%PDF-")) {
            var ende = bytes.lastIndex
            while (ende >= 0) {
                when (bytes[ende].toInt()) {
                    0, 9, 10, 12, 13, 32 -> ende--
                    else -> break
                }
            }
            val schluss = bytes.copyOfRange((ende - 1023).coerceAtLeast(0), ende + 1).toString(Charsets.ISO_8859_1)
            if (!schluss.contains("%%EOF")) throw Ungueltig(Grund.BESCHAEDIGT)
            return Format.PDF
        }
        throw Ungueltig(Grund.FORMAT)
    }

    /** A provider may pad the file. Do not ignore arbitrary trailing payloads. */
    private fun bildEnde(bytes: ByteArray, markierung: Int, passt: (Int) -> Boolean): Boolean {
        var offset = bytes.size - markierung
        var nachlauf = 0
        while (offset >= 3) {
            if (passt(offset)) return true
            if (nachlauf++ == 64 || bytes[offset + markierung - 1].toInt() !in listOf(0, 9, 10, 13, 32)) return false
            offset--
        }
        return false
    }

    internal fun mimePasst(mime: String?, format: Format): Boolean = when (val typ = mime?.substringBefore(';')?.trim()?.lowercase(java.util.Locale.ROOT)) {
        null, "*/*", "application/octet-stream" -> true
        "image/*" -> format != Format.PDF
        "image/jpg" -> format == Format.JPEG
        else -> typ == format.mime
    }

    fun dateiname(name: String, standard: String): String {
        val bereinigt = name.take(256).filterNot {
            it.isISOControl() || it in "|/\\" || Character.getType(it) == Character.FORMAT.toInt()
        }.trim().replace(Regex("\\.(pdf|jpe?g|png)$", RegexOption.IGNORE_CASE), "").trim().take(196)
        return (bereinigt.ifBlank { standard }) + ".pdf"
    }
}
