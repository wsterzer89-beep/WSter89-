package de.dokumentenpilot.app

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

/** Length-prefixed transport for an authenticated backup stream. Zero is its logical EOF. */
internal object GeraetewechselDaten {
    private const val BLOCK = 64 * 1024

    class Ausgabe(private val aus: DataOutputStream, private val pruefen: (Long) -> Unit) : OutputStream() {
        var bytes = 0L
            private set
        private var beendet = false

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            require(off >= 0 && len >= 0 && off <= b.size - len)
            check(!beendet)
            var position = off
            while (position < off + len) {
                pruefen(bytes)
                val n = minOf(BLOCK, off + len - position)
                aus.writeInt(n)
                aus.write(b, position, n)
                position += n
                bytes += n
            }
        }

        override fun flush() = aus.flush()

        fun abschliessen() {
            check(!beendet)
            pruefen(bytes)
            beendet = true
            aus.writeInt(0)
            aus.flush()
        }
    }

    class Eingabe(private val ein: DataInputStream, private val pruefen: (Long) -> Unit) : InputStream() {
        var bytes = 0L
            private set
        private var uebrig = 0
        private var ende = false

        override fun read(): Int {
            val b = ByteArray(1)
            return if (read(b, 0, 1) == -1) -1 else b[0].toInt() and 255
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            require(off >= 0 && len >= 0 && off <= b.size - len)
            if (len == 0) return 0
            if (ende) return -1
            pruefen(bytes)
            if (uebrig == 0) {
                uebrig = ein.readInt()
                require(uebrig in 0..BLOCK)
                if (uebrig == 0) {
                    ende = true
                    return -1
                }
            }
            val n = minOf(uebrig, len)
            ein.readFully(b, off, n)
            uebrig -= n
            bytes += n
            return n
        }
    }
}
