package de.dokumentenpilot.app

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.spec.SecretKeySpec

/** v1: authenticated header and ordered, bounded records, with a mandatory authenticated terminator. */
internal object SicherungFormat {
    enum class Problem { SCHLUESSELFORMAT, DATEIFORMAT, ERSTER_NACHWEIS, INTEGRITAET }
    class Fehler(val problem: Problem, cause: Throwable? = null) : IllegalArgumentException(null, cause)

    private fun kennung(version: Int) = "DPBACK0$version".toByteArray(Charsets.US_ASCII)
    private const val KENNUNGSLAENGE = 8
    private val zufall = SecureRandom()
    const val ENDE = 0
    const val METADATEN = 1
    const val PDF = 2
    const val OCR = 3
    // Keep MAX_PDF as the legacy single-record and QR transfer limit.
    const val MAX_PDF = 64 * 1024 * 1024
    const val MAX_PDF_DATEI = 100 * 1024 * 1024
    internal const val PDF_BLOCK = 128 * 1024
    private const val PDF_GROESSE = 4
    private const val PDF_TEIL = 5
    private const val MAX_METADATEN = 32 * 1024 * 1024

    private fun grenze(typ: Int) = when (typ) {
        PDF -> MAX_PDF
        PDF_GROESSE -> Int.SIZE_BYTES
        PDF_TEIL -> PDF_BLOCK
        ENDE -> 0
        else -> MAX_METADATEN
    }

    fun neuerSchluessel(): String = ByteArray(32).let {
        zufall.nextBytes(it)
        try { Base64.getUrlEncoder().withoutPadding().encodeToString(it) } finally { it.fill(0) }
    }

    private fun schluessel(wert: String): SecretKeySpec {
        val bytes = try {
            Base64.getUrlDecoder().decode(wert.trim())
        } catch (e: IllegalArgumentException) {
            throw Fehler(Problem.SCHLUESSELFORMAT, e)
        }
        return try {
            if (bytes.size != 32) throw Fehler(Problem.SCHLUESSELFORMAT)
            SecretKeySpec(bytes, "AES")
        } finally { bytes.fill(0) }
    }

    private fun aad(kopf: ByteArray, nummer: Int, typ: Int): ByteArray =
        ByteBuffer.allocate(kopf.size + 5).put(kopf).putInt(nummer).put(typ.toByte()).array()

    class Schreiber(ausgabe: OutputStream, code: String, val blockformat: Boolean = false) {
        private val aus = DataOutputStream(ausgabe)
        private val key = schluessel(code)
        private val kopf = kennung(if (blockformat) 3 else 1) + ByteArray(16).also(zufall::nextBytes)
        private var nummer = 0
        private var fertig = false
        init { aus.write(kopf) }

        fun schreiben(typ: Int, daten: ByteArray) {
            require(!fertig && typ in ENDE..OCR && (!blockformat || typ != PDF))
            datensatz(typ, daten)
        }

        private fun datensatz(typ: Int, daten: ByteArray) {
            require(!fertig && daten.size <= grenze(typ))
            val block = ArchivKryptografie.verschluesseln(daten, key, aad(kopf, nummer++, typ))
            aus.writeByte(typ)
            aus.writeInt(block.size)
            aus.write(block)
            fertig = typ == ENDE
        }

        fun pdfSchreiben(groesse: Int, pruefen: () -> Unit, quelle: (OutputStream) -> Unit) {
            require(blockformat && groesse in 1..MAX_PDF_DATEI)
            datensatz(PDF_GROESSE, ByteBuffer.allocate(Int.SIZE_BYTES).putInt(groesse).array())
            val puffer = ByteArray(PDF_BLOCK)
            var bis = 0
            var gesamt = 0
            fun blockAbgeben() {
                pruefen()
                val block = if (bis == puffer.size) puffer else puffer.copyOf(bis)
                try { datensatz(PDF_TEIL, block) } finally { if (block !== puffer) block.fill(0) }
                bis = 0
            }
            try {
                quelle(object : OutputStream() {
                    override fun write(b: Int) { write(byteArrayOf(b.toByte()), 0, 1) }

                    override fun write(b: ByteArray, off: Int, len: Int) {
                        require(off >= 0 && len >= 0 && off <= b.size - len && len <= groesse - gesamt)
                        var position = off
                        while (position < off + len) {
                            pruefen()
                            val n = minOf(puffer.size - bis, off + len - position)
                            b.copyInto(puffer, bis, position, position + n)
                            bis += n
                            gesamt += n
                            position += n
                            if (bis == puffer.size) blockAbgeben()
                        }
                    }
                })
                require(gesamt == groesse)
                if (bis != 0) blockAbgeben()
                pruefen()
            } finally { puffer.fill(0) }
        }

        fun beenden() {
            schreiben(ENDE, ByteArray(0))
            aus.flush()
        }
    }

    class Leser(eingabe: InputStream, code: String) {
        private val ein = DataInputStream(eingabe)
        private val kopf = ByteArray(KENNUNGSLAENGE + 16).also(ein::readFully)
        private val key: SecretKeySpec
        val blockformat: Boolean
        private var nummer = 0
        private var fertig = false
        init {
            val kopfKennung = kopf.copyOf(KENNUNGSLAENGE)
            blockformat = kopfKennung.contentEquals(kennung(3))
            if (!blockformat && !kopfKennung.contentEquals(kennung(1))) throw Fehler(Problem.DATEIFORMAT)
            key = schluessel(code)
        }

        fun lesen(erwartet: Int): ByteArray {
            require(erwartet in ENDE..OCR && (!blockformat || erwartet != PDF))
            return datensatz(erwartet)
        }

        fun pdfLesen(pruefen: () -> Unit, ziel: (Int, (OutputStream) -> Unit) -> Unit) {
            pruefen()
            if (!blockformat) {
                val pdf = lesen(PDF)
                try { ziel(pdf.size) { it.write(pdf) } } finally { pdf.fill(0) }
                return
            }
            val kopf = datensatz(PDF_GROESSE)
            if (kopf.size != Int.SIZE_BYTES) throw Fehler(Problem.INTEGRITAET)
            val groesse = ByteBuffer.wrap(kopf).int
            if (groesse !in 1..MAX_PDF_DATEI) throw Fehler(Problem.INTEGRITAET)
            var kopiert = false
            ziel(groesse) { aus ->
                check(!kopiert)
                for (offset in 0 until groesse step PDF_BLOCK) {
                    pruefen()
                    val block = datensatz(PDF_TEIL)
                    try {
                        if (block.size != minOf(PDF_BLOCK, groesse - offset)) throw Fehler(Problem.INTEGRITAET)
                        aus.write(block)
                    } finally { block.fill(0) }
                }
                kopiert = true
            }
            check(kopiert)
            pruefen()
        }

        private fun datensatz(erwartet: Int): ByteArray {
            check(!fertig)
            val typ = ein.readUnsignedByte()
            if (typ != erwartet) throw Fehler(Problem.INTEGRITAET)
            val groesse = ein.readInt()
            if (groesse !in ArchivKryptografie.DATEI_OVERHEAD..grenze(typ) + ArchivKryptografie.DATEI_OVERHEAD)
                throw Fehler(Problem.INTEGRITAET)
            val block = ByteArray(groesse).also(ein::readFully)
            val daten = try {
                ArchivKryptografie.entschluesseln(block, key, aad(kopf, nummer, typ))
            } catch (e: javax.crypto.AEADBadTagException) {
                throw Fehler(if (nummer == 0) Problem.ERSTER_NACHWEIS else Problem.INTEGRITAET, e)
            } catch (e: IllegalArgumentException) {
                throw Fehler(Problem.INTEGRITAET, e)
            }
            nummer++
            if (typ == ENDE) {
                if (daten.isNotEmpty() || ein.read() != -1) throw Fehler(Problem.INTEGRITAET)
                fertig = true
            }
            return daten
        }
    }
}
