package de.dokumentenpilot.app

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.SecretKey

/** Fixed-size independently authenticated PDF blocks, suitable for streaming or seeking. */
internal object ArchivPdfBloecke {
    private val kennung = "DPPDF001".toByteArray(Charsets.US_ASCII)
    private const val SALZ = 16
    private const val KOPF = 8 + Int.SIZE_BYTES + SALZ
    const val BLOCK = 512 * 1024
    private const val MAX = 100 * 1024 * 1024
    private val zufall = SecureRandom()

    fun istBlockdatei(datei: File): Boolean =
        datei.isFile && datei.inputStream().use { it.read() == kennung[0].toInt() }

    fun dateilaenge(groesse: Int): Long {
        require(groesse in 1..MAX)
        val anzahl = (groesse - 1) / BLOCK + 1
        return KOPF.toLong() + groesse + anzahl * ArchivKryptografie.DATEI_OVERHEAD
    }

    private fun kopfLesen(datei: RandomAccessFile): Pair<ByteArray, Int> {
        val kopf = ByteArray(KOPF).also(datei::readFully)
        require(kopf.copyOf(kennung.size).contentEquals(kennung))
        val groesse = ByteBuffer.wrap(kopf, kennung.size, Int.SIZE_BYTES).int
        require(datei.length() == dateilaenge(groesse))
        return kopf to groesse
    }

    fun groesse(datei: File): Int = RandomAccessFile(datei, "r").use { kopfLesen(it).second }

    private fun aad(kopf: ByteArray, index: Int): ByteArray =
        ByteBuffer.allocate(KOPF + Int.SIZE_BYTES).put(kopf).putInt(index).array()

    fun schreiben(datei: File, groesse: Int, key: SecretKey, pruefen: () -> Unit, quelle: (OutputStream) -> Unit) {
        val laenge = dateilaenge(groesse)
        val kopf = ByteBuffer.allocate(KOPF).put(kennung).putInt(groesse)
            .put(ByteArray(SALZ).also(zufall::nextBytes)).array()
        val puffer = ByteArray(BLOCK)
        var bis = 0
        var position = 0
        var index = 0
        try {
            FileOutputStream(datei).use { aus ->
                aus.write(kopf)
                fun block() {
                    pruefen()
                    val klar = if (bis == BLOCK) puffer else puffer.copyOf(bis)
                    try { aus.write(ArchivKryptografie.verschluesseln(klar, key, aad(kopf, index++))) }
                    finally { if (klar !== puffer) klar.fill(0) }
                    bis = 0
                }
                quelle(object : OutputStream() {
                    override fun write(b: Int) { write(byteArrayOf(b.toByte()), 0, 1) }
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        require(off >= 0 && len in 0..(groesse - position) && off <= b.size - len)
                        var gelesen = 0
                        while (gelesen < len) {
                            pruefen()
                            val n = minOf(BLOCK - bis, len - gelesen)
                            b.copyInto(puffer, bis, off + gelesen, off + gelesen + n)
                            bis += n
                            gelesen += n
                            position += n
                            if (bis == BLOCK) block()
                        }
                    }
                })
                check(position == groesse)
                if (bis != 0) block()
                pruefen()
                aus.fd.sync()
            }
            check(datei.length() == laenge)
        } finally { puffer.fill(0) }
    }

    class Leser(datei: File, private val key: SecretKey) : AutoCloseable {
        private val ein = RandomAccessFile(datei, "r")
        private val kopf: ByteArray
        val groesse: Int
        private var letzterIndex = -1
        private var letzterBlock: ByteArray? = null

        init {
            val stand = try { kopfLesen(ein) } catch (e: Exception) { ein.close(); throw e }
            kopf = stand.first
            groesse = stand.second
        }

        @Synchronized
        fun lesen(offset: Long, ziel: ByteArray, laenge: Int, pruefen: () -> Unit): Int {
            require(offset >= 0 && laenge in 0..ziel.size)
            val gesamt = minOf(laenge.toLong(), (groesse - offset).coerceAtLeast(0)).toInt()
            var geschrieben = 0
            while (geschrieben < gesamt) {
                pruefen()
                val position = offset.toInt() + geschrieben
                val index = position / BLOCK
                if (index != letzterIndex) {
                    letzterBlock?.fill(0)
                    letzterBlock = null
                    letzterIndex = -1
                    ein.seek(KOPF.toLong() + index.toLong() * (BLOCK + ArchivKryptografie.DATEI_OVERHEAD))
                    val n = minOf(BLOCK, groesse - index * BLOCK)
                    val block = ByteArray(n + ArchivKryptografie.DATEI_OVERHEAD).also(ein::readFully)
                    letzterBlock = ArchivKryptografie.entschluesseln(block, key, aad(kopf, index))
                    letzterIndex = index
                }
                val klar = checkNotNull(letzterBlock)
                val innerhalb = position % BLOCK
                val n = minOf(klar.size - innerhalb, gesamt - geschrieben)
                pruefen()
                klar.copyInto(ziel, geschrieben, innerhalb, innerhalb + n)
                geschrieben += n
            }
            return geschrieben
        }

        @Synchronized
        override fun close() {
            letzterBlock?.fill(0)
            letzterBlock = null
            letzterIndex = -1
            ein.close()
        }
    }

    fun ausgeben(datei: File, groesse: Int, key: SecretKey, pruefen: () -> Unit, ziel: OutputStream) {
        val bytes = ByteArray(BLOCK)
        try {
            Leser(datei, key).use { leser ->
                require(leser.groesse == groesse)
                var n = 0
                while (n < groesse) {
                    val gelesen = leser.lesen(n.toLong(), bytes, bytes.size, pruefen)
                    check(gelesen > 0)
                    pruefen()
                    ziel.write(bytes, 0, gelesen)
                    n += gelesen
                }
                pruefen()
            }
        } finally { bytes.fill(0) }
    }
}
