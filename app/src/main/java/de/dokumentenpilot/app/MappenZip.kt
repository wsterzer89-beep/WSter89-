package de.dokumentenpilot.app

import java.io.InputStream
import java.io.OutputStream
import java.text.Normalizer
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Writes a flat, portable ZIP to a destination owned by the caller. */
internal object MappenZip {
    data class Dokument(val titel: String, val oeffnen: () -> InputStream)

    fun schreiben(
        ziel: OutputStream,
        dokumente: List<Dokument>,
        pruefen: () -> Unit,
        fortschritt: (Int, Long) -> Unit
    ) {
        require(dokumente.isNotEmpty())
        val namen = HashSet<String>()
        val puffer = ByteArray(64 * 1024)
        var bytes = 0L
        try {
            ZipOutputStream(ziel).use { zip ->
                dokumente.forEachIndexed { index, dokument ->
                    pruefen()
                    zip.putNextEntry(ZipEntry(eintragsname(dokument.titel, namen)))
                    dokument.oeffnen().use { quelle ->
                        while (true) {
                            pruefen()
                            val gelesen = quelle.read(puffer)
                            if (gelesen == -1) break
                            pruefen()
                            zip.write(puffer, 0, gelesen)
                            bytes += gelesen
                            fortschritt(index, bytes)
                        }
                    }
                    zip.closeEntry()
                    fortschritt(index + 1, bytes)
                }
                pruefen()
                zip.finish()
                pruefen()
            }
        } finally {
            puffer.fill(0)
        }
    }

    /** Copy the completed private ZIP without opening any archive document again. */
    fun kopieren(
        quelle: InputStream,
        ziel: OutputStream,
        erwartet: Long,
        pruefen: () -> Unit,
        fortschritt: (Long) -> Unit
    ) {
        require(erwartet > 0)
        val puffer = ByteArray(64 * 1024)
        var bytes = 0L
        try {
            while (true) {
                pruefen()
                val gelesen = quelle.read(puffer)
                if (gelesen == -1) break
                pruefen()
                check(gelesen.toLong() <= erwartet - bytes)
                ziel.write(puffer, 0, gelesen)
                bytes += gelesen
                fortschritt(bytes)
            }
            check(bytes == erwartet)
            pruefen()
        } finally {
            puffer.fill(0)
        }
    }

    private fun eintragsname(titel: String, namen: MutableSet<String>): String {
        val stamm = dateistamm(titel, ".pdf", "PDF")
        var nummer = 1
        var name = "$stamm.pdf"
        while (!namen.add(name.lowercase(Locale.ROOT))) {
            nummer++
            name = "$stamm ($nummer).pdf"
        }
        return name
    }

    fun dateiname(mappe: String, fallback: String): String =
        dateistamm(mappe, ".zip", fallback.removeSuffix(".zip")) + ".zip"

    private fun dateistamm(titel: String, endung: String, fallback: String): String {
        val bereinigt = Normalizer.normalize(titel, Normalizer.Form.NFC)
            .replace(UNSICHER, "_")
            .trim(' ', '.')
        val ohneEndung = if (bereinigt.endsWith(endung, ignoreCase = true))
            bereinigt.dropLast(endung.length) else bereinigt
        val ende = ohneEndung.offsetByCodePoints(0, minOf(60, ohneEndung.codePointCount(0, ohneEndung.length)))
        val basis = ohneEndung.substring(0, ende).trim(' ', '.').ifEmpty { fallback }
        return if (basis.substringBefore('.').matches(RESERVIERT)) "_$basis" else basis
    }

    private val UNSICHER = Regex("""[\\/:*?"<>|\p{C}]""")
    private val RESERVIERT = Regex("CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³]", RegexOption.IGNORE_CASE)
}
