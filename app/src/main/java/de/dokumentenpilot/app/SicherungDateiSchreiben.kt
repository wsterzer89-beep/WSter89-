package de.dokumentenpilot.app

import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

/** Shared write and read-back verification for manual and scheduled saves. */
internal object SicherungDateiSchreiben {
    fun faellig(intervall: String?, letzterErfolg: String?, jetzt: Long): Boolean {
        val tage = intervall?.toLongOrNull() ?: return false
        if (tage !in setOf(1L, 7L, 30L)) return false
        val zuletzt = letzterErfolg?.toLongOrNull() ?: 0L
        return jetzt >= zuletzt && jetzt - zuletzt >= tage * 86_400_000L
    }

    fun schreiben(
        ausgabe: () -> OutputStream, eingabe: () -> InputStream,
        sichern: (OutputStream) -> Unit, pruefen: (InputStream) -> Unit
    ): Long {
        val original = MessageDigest.getInstance("SHA-256")
        var groesse = 0L
        DigestOutputStream(ausgabe(), original).use { digest ->
            val zaehler = object : FilterOutputStream(digest) {
                override fun write(b: Int) { out.write(b); groesse++ }
                override fun write(b: ByteArray, off: Int, len: Int) {
                    out.write(b, off, len)
                    groesse += len
                }
            }
            sichern(zaehler)
        }
        val kontrolle = MessageDigest.getInstance("SHA-256")
        DigestInputStream(eingabe(), kontrolle).use(pruefen)
        check(MessageDigest.isEqual(original.digest(), kontrolle.digest()))
        return groesse
    }
}
