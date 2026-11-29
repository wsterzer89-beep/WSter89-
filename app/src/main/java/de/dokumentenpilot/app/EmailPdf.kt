package de.dokumentenpilot.app

import android.content.Context
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.text.Html
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.ByteArrayOutputStream

internal object EmailPdf {
    fun htmlText(html: String): String {
        val ohneAktiveInhalte = html.replace(Regex("(?is)<(script|style)\\b[^>]*>.*?</\\1\\s*>"), "")
            .replace(Regex("(?is)<img\\b[^>]*>"), "")
        return Html.fromHtml(ohneAktiveInhalte, Html.FROM_HTML_MODE_LEGACY).toString()
    }

    fun text(context: Context, mail: EmailImport.Nachricht): String = buildList {
        mail.betreff?.let { add(context.getString(R.string.email_subject, it)) }
        mail.absender?.let { add(context.getString(R.string.email_sender, it)) }
        mail.empfaenger?.let { add(context.getString(R.string.email_recipient, it)) }
        mail.datum?.let { add(context.getString(R.string.email_date, it)) }
        if (mail.text.isNotBlank()) add("\n" + mail.text)
    }.joinToString("\n")

    fun erstellen(text: String): ByteArray {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length,
            TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 11f
                color = Color.BLACK
            }, 510).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        val dokument = PdfDocument()
        try {
            var zeile = 0
            var seiten = 0
            while (zeile < layout.lineCount) {
                val oberkante = layout.getLineTop(zeile)
                var ende = zeile + 1
                while (ende < layout.lineCount && layout.getLineTop(ende + 1) - oberkante <= 748) ende++
                check(++seiten <= 100)
                val seite = dokument.startPage(PdfDocument.PageInfo.Builder(594, 842, seiten).create())
                seite.canvas.apply {
                    clipRect(42, 42, 552, 42 + layout.getLineTop(ende) - oberkante)
                    translate(42f, 42f - oberkante)
                    layout.draw(this)
                }
                dokument.finishPage(seite)
                zeile = ende
            }
            return ByteArrayOutputStream().use { dokument.writeTo(it); it.toByteArray() }
        } finally { dokument.close() }
    }

}
