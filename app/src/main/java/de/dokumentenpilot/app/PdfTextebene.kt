package de.dokumentenpilot.app

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.Writer

internal object PdfTextebene {
    private const val MAX_TEXT = 2_000_000
    private val wort = Regex("[\\p{L}\\p{N}]{2,}")

    fun nutzbar(text: String): Boolean =
        text.length <= MAX_TEXT && text.count { it.isLetter() } >= 36 &&
            wort.findAll(text).take(4).count() == 4 &&
            text.count { it == '\uFFFD' || (it.isISOControl() && !it.isWhitespace()) } <= text.length / 20

    fun gedrehtenTextKorrigieren(text: String): String {
        if (text.isBlank() || (nutzbar(text) && text.length > 256)) return text
        val original = SynonymKatalog.erkannteArten(text).size
        val umgedreht = text.lineSequence().joinToString("\n") { it.reversed() }
        return if (SynonymKatalog.erkannteArten(umgedreht).size > original) umgedreht else text
    }

    /** PDFBox runs entirely in memory. Parse only once and keep the page separators. */
    fun aeltereAndroidVersionen(context: Context, bytes: ByteArray, seiten: Int): Map<Int, String> {
        if (bytes.size > 20 * 1024 * 1024 || seiten > 500) return emptyMap()
        return try {
            PDFBoxResourceLoader.init(context.applicationContext)
            PDDocument.load(bytes.inputStream(), MemoryUsageSetting.setupMainMemoryOnly(48L * 1024 * 1024)).use { doc ->
                if (doc.numberOfPages != seiten) return emptyMap()
                val ausgabe = begrenzterText()
                val trennzeichen = "\u000C"
                PDFTextStripper().apply {
                    sortByPosition = true
                    pageEnd = trennzeichen
                }.writeText(doc, ausgabe)
                val teile = ausgabe.toString().split(trennzeichen)
                if (teile.size != seiten + 1 || teile.last().isNotBlank()) return emptyMap()
                teile.dropLast(1).mapIndexed { index, text -> index to text.trim() }.toMap()
            }
        } catch (e: InterruptedException) {
            throw e
        } catch (_: Exception) {
            emptyMap()
        }
    }

    internal fun fuerDuplikatpruefung(context: Context, bytes: ByteArray): String {
        if (bytes.size > 20 * 1024 * 1024) return ""
        return runCatching {
            PDFBoxResourceLoader.init(context.applicationContext)
            PDDocument.load(bytes.inputStream(), MemoryUsageSetting.setupMainMemoryOnly(48L * 1024 * 1024)).use { doc ->
                val ausgabe = begrenzterText()
                PDFTextStripper().apply { endPage = minOf(doc.numberOfPages, 10) }.writeText(doc, ausgabe)
                ausgabe.toString()
            }
        }.getOrDefault("")
    }

    private fun begrenzterText(): Writer = object : Writer() {
        private val text = StringBuilder()
        override fun write(cbuf: CharArray, off: Int, len: Int) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            require(len <= MAX_TEXT - text.length)
            text.append(cbuf, off, len)
        }
        override fun flush() = Unit
        override fun close() = Unit
        override fun toString() = text.toString()
    }
}
