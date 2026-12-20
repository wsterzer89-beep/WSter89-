package de.dokumentenpilot.app

import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Adapts the existing, single-tag archive PDF to a bounded backup record stream. */
internal object SicherungPdf {
    class ZuGross : java.io.IOException()
    fun groesse(datei: File): Int {
        require(datei.isFile)
        if (ArchivPdfBloecke.istBlockdatei(datei)) return ArchivPdfBloecke.groesse(datei)
        val laenge = datei.length() - ArchivKryptografie.DATEI_OVERHEAD
        if (laenge > SicherungFormat.MAX_PDF_DATEI) throw ZuGross()
        require(laenge > 0)
        return laenge.toInt()
    }

    fun lesen(datei: File, soll: Int, key: SecretKey, pruefen: () -> Unit, ziel: OutputStream,
              authentifiziertVorAusgabe: Boolean = false) {
        require(soll == groesse(datei))
        if (ArchivPdfBloecke.istBlockdatei(datei)) {
            ArchivPdfBloecke.ausgeben(datei, soll, key, pruefen, ziel)
            return
        }
        val chiffreLaenge = soll + 16
        val puffer = ByteArray(SicherungFormat.PDF_BLOCK)
        var geschrieben = 0
        fun ausgeben(bytes: ByteArray?) {
            if (bytes == null) return
            try {
                var offset = 0
                while (offset < bytes.size) {
                    pruefen()
                    val n = minOf(puffer.size, bytes.size - offset)
                    check(n <= soll - geschrieben)
                    ziel.write(bytes, offset, n)
                    geschrieben += n
                    offset += n
                }
            } finally { bytes.fill(0) }
        }
        try {
            DataInputStream(datei.inputStream().buffered()).use { ein ->
                require(ein.readUnsignedByte() == 12)
                val iv = ByteArray(12).also(ein::readFully)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                var reste = chiffreLaenge
                while (reste > 0) {
                    pruefen()
                    val n = minOf(puffer.size, reste)
                    ein.readFully(puffer, 0, n)
                    val teil = cipher.update(puffer, 0, n)
                    if (authentifiziertVorAusgabe && teil != null && teil.isNotEmpty()) {
                        teil.fill(0)
                        throw java.io.IOException()
                    }
                    ausgeben(teil)
                    reste -= n
                }
                check(ein.read() == -1)
                // Never finish the backup or publish a hash before the archive tag is verified.
                ausgeben(cipher.doFinal())
                check(geschrieben == soll)
                pruefen()
            }
        } finally { puffer.fill(0) }
    }

    fun hash(datei: File, key: SecretKey, pruefen: () -> Unit): String {
        val digest = MessageDigest.getInstance("SHA-256")
        lesen(datei, groesse(datei), key, pruefen, object : OutputStream() {
            override fun write(b: Int) { digest.update(b.toByte()) }
            override fun write(b: ByteArray, off: Int, len: Int) { digest.update(b, off, len) }
        })
        return hex(digest.digest())
    }

    fun eingabe(datei: File, key: SecretKey, pruefen: () -> Unit): java.io.InputStream {
        pruefen()
        if (!ArchivPdfBloecke.istBlockdatei(datei)) {
            val daten = dateiBytes(datei, key, pruefen)
            return object : java.io.ByteArrayInputStream(daten) {
                override fun close() { daten.fill(0) }
            }
        }
        val leser = ArchivPdfBloecke.Leser(datei, key)
        return object : java.io.InputStream() {
            private var position = 0L
            private val einzeln = ByteArray(1)
            override fun read(): Int =
                if (read(einzeln, 0, 1) == -1) -1 else einzeln[0].toInt() and 255

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                require(off >= 0 && len >= 0 && off <= b.size - len)
                if (len == 0) return 0
                val n = minOf(len, ArchivPdfBloecke.BLOCK)
                val puffer = if (off == 0) b else ByteArray(n)
                try {
                    val gelesen = leser.lesen(position, puffer, n, pruefen)
                    if (gelesen == 0) return -1
                    if (off != 0) puffer.copyInto(b, off, 0, gelesen)
                    position += gelesen
                    return gelesen
                } finally { if (puffer !== b) puffer.fill(0) }
            }

            override fun close() { einzeln.fill(0); leser.close() }
        }
    }

    /** Legacy byte-array callers avoid a second full-size ciphertext allocation for block files. */
    fun dateiBytes(datei: File, key: SecretKey, pruefen: () -> Unit = {}): ByteArray {
        if (!ArchivPdfBloecke.istBlockdatei(datei)) return ArchivKryptografie.entschluesseln(datei.readBytes(), key)
        ArchivPdfBloecke.Leser(datei, key).use { leser ->
            val speicher = Runtime.getRuntime().let { it.maxMemory() - (it.totalMemory() - it.freeMemory()) }
            if (speicher < leser.groesse.toLong() + 16 * 1024 * 1024) throw FamilienGrossTransfer.RessourcenFehlen()
            val daten = ByteArray(leser.groesse)
            try {
                check(leser.lesen(0, daten, daten.size, pruefen) == daten.size)
                pruefen()
                return daten
            } catch (e: Exception) {
                daten.fill(0)
                throw e
            }
        }
    }

    /** The caller owns a private temporary path and only commits after backup EOF validation. */
    fun ablegen(datei: File, soll: Int, key: SecretKey, pruefen: () -> Unit,
                quelle: (OutputStream) -> Unit): String = ablegen(datei, soll, key, pruefen, false, quelle)

    fun ablegen(datei: File, soll: Int, key: SecretKey, pruefen: () -> Unit,
                blockformat: Boolean, quelle: (OutputStream) -> Unit): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val rahmen = PdfRahmen()
        var geschrieben = 0
        fun validieren(aus: OutputStream) {
            quelle(object : OutputStream() {
                override fun write(b: Int) { write(byteArrayOf(b.toByte()), 0, 1) }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    pruefen()
                    check(off >= 0 && len in 0..(soll - geschrieben) && off <= b.size - len)
                    digest.update(b, off, len)
                    rahmen.anfuegen(b, off, len)
                    aus.write(b, off, len)
                    geschrieben += len
                }
            })
            check(geschrieben == soll && rahmen.gueltig())
            pruefen()
        }
        pruefen()
        val versuch = File.createTempFile("sicherung-pdf-", ".gcm", checkNotNull(datei.parentFile))
        try {
            if (blockformat) {
                ArchivPdfBloecke.schreiben(versuch, soll, key, pruefen, ::validieren)
            } else {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, key)
                require(cipher.iv.size == 12)
                FileOutputStream(versuch).use { aus ->
                    aus.write(12)
                    aus.write(cipher.iv)
                    validieren(object : OutputStream() {
                        override fun write(b: Int) { write(byteArrayOf(b.toByte()), 0, 1) }
                        override fun write(b: ByteArray, off: Int, len: Int) {
                            cipher.update(b, off, len)?.let(aus::write)
                        }
                    })
                    aus.write(cipher.doFinal())
                    aus.fd.sync()
                }
                check(versuch.length() == soll.toLong() + ArchivKryptografie.DATEI_OVERHEAD)
            }
            pruefen()
            java.nio.file.Files.move(versuch.toPath(), datei.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally {
            versuch.delete()
        }
        return hex(digest.digest())
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    private class PdfRahmen {
        private val kopf = ByteArray(1024)
        private val ende = ByteArray(1024)
        private val schluss = ByteArray(1024)
        private var kopfLaenge = 0
        private var endeLaenge = 0
        private var schlussLaenge = 0

        fun anfuegen(bytes: ByteArray, off: Int, len: Int) {
            val n = minOf(kopf.size - kopfLaenge, len)
            bytes.copyInto(kopf, kopfLaenge, off, off + n)
            kopfLaenge += n
            var zuletzt = off + len
            while (zuletzt > off && bytes[zuletzt - 1].toInt() in LEERRAUM) zuletzt--
            if (zuletzt > off) {
                val aktuell = minOf(schluss.size, zuletzt - off)
                val vorher = minOf(endeLaenge, schluss.size - aktuell)
                ende.copyInto(schluss, 0, endeLaenge - vorher, endeLaenge)
                bytes.copyInto(schluss, vorher, zuletzt - aktuell, zuletzt)
                schlussLaenge = vorher + aktuell
            }
            val neu = minOf(ende.size, len)
            val behalten = minOf(endeLaenge, ende.size - neu)
            ende.copyInto(ende, 0, endeLaenge - behalten, endeLaenge)
            bytes.copyInto(ende, behalten, off + len - neu, off + len)
            endeLaenge = behalten + neu
        }

        fun gueltig(): Boolean {
            val text = kopf.decodeToString(0, kopfLaenge)
            val jpeg = kopfLaenge >= 3 && kopf[0] == 0xff.toByte() && kopf[1] == 0xd8.toByte() &&
                kopf[2] == 0xff.toByte()
            val png = kopfLaenge >= 8 && PNG.indices.all { kopf[it] == PNG[it] }
            return !jpeg && !png && "%PDF-" in text && "%%EOF" in schluss.decodeToString(0, schlussLaenge)
        }
    }

    private val PNG = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
    private val LEERRAUM = setOf(0, 9, 10, 12, 13, 32)
}
