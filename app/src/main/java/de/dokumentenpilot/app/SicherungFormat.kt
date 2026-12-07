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

    private val kennung = "DPBACK01".toByteArray(Charsets.US_ASCII)
    private val zufall = SecureRandom()
    const val ENDE = 0
    const val METADATEN = 1
    const val PDF = 2
    const val OCR = 3
    const val MAX_PDF = 64 * 1024 * 1024
    private const val MAX_METADATEN = 32 * 1024 * 1024

    private fun grenze(typ: Int) = when (typ) {
        PDF -> MAX_PDF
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

    class Schreiber(ausgabe: OutputStream, code: String) {
        private val aus = DataOutputStream(ausgabe)
        private val key = schluessel(code)
        private val kopf = kennung + ByteArray(16).also(zufall::nextBytes)
        private var nummer = 0
        private var fertig = false
        init { aus.write(kopf) }

        fun schreiben(typ: Int, daten: ByteArray) {
            require(!fertig && typ in ENDE..OCR && daten.size <= grenze(typ))
            val block = ArchivKryptografie.verschluesseln(daten, key, aad(kopf, nummer++, typ))
            aus.writeByte(typ)
            aus.writeInt(block.size)
            aus.write(block)
            fertig = typ == ENDE
        }

        fun beenden() {
            schreiben(ENDE, ByteArray(0))
            aus.flush()
        }
    }

    class Leser(eingabe: InputStream, code: String) {
        private val ein = DataInputStream(eingabe)
        private val key = schluessel(code)
        private val kopf = ByteArray(kennung.size + 16).also(ein::readFully)
        private var nummer = 0
        private var fertig = false
        init {
            if (!kopf.copyOf(kennung.size).contentEquals(kennung)) throw Fehler(Problem.DATEIFORMAT)
        }

        fun lesen(erwartet: Int): ByteArray {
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
