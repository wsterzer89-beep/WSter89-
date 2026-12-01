package de.dokumentenpilot.app

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException

/** Test APK exposes only the synthetic fixtures listed below. */
class SynthetischeImportQuelle : ContentProvider() {
    private val pdf by lazy {
        val dokument = PdfDocument()
        try {
            for (i in 1..2) {
                val seite = dokument.startPage(PdfDocument.PageInfo.Builder(100, 100, i).create())
                seite.canvas.drawLine(20f, 20f, 80f, 80f, Paint().apply {
                    color = Color.BLACK
                    strokeWidth = 2f
                })
                dokument.finishPage(seite)
            }
            ByteArrayOutputStream().use { dokument.writeTo(it); it.toByteArray() }
        } finally { dokument.close() }
    }

    override fun onCreate() = true
    override fun getType(uri: Uri): String = if (uri.path == "/scan") "application/x-generated" else "application/pdf"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        if (uri.path == "/scan") throw UnsupportedOperationException()
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
            addRow(arrayOf("Synthetischer geteilter Scan.pdf", pdf.size))
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r" || uri.path !in listOf("/pdf", "/scan")) throw FileNotFoundException()
        val (lesen, schreiben) = ParcelFileDescriptor.createPipe()
        Thread {
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(schreiben).use { ausgabe ->
                    if (uri.path == "/scan") {
                        val original = pdf.toString(Charsets.ISO_8859_1)
                        val verweis = Regex("""startxref\s+(\d+)""").findAll(original).last()
                        val xref = verweis.groupValues[1].toInt()
                        val polster = ByteArray(1024 * 1024) { 32 }
                        val groesse = 21 * polster.size
                        ausgabe.write(pdf, 0, xref)
                        repeat(21) { ausgabe.write(polster) }
                        ausgabe.write(pdf, xref, verweis.range.first - xref)
                        ausgabe.write("startxref\n${xref + groesse}".toByteArray(Charsets.US_ASCII))
                        val rest = verweis.range.last + 1
                        ausgabe.write(pdf, rest, pdf.size - rest)
                    } else ausgabe.write(pdf)
                }
            }
        }.start()
        return lesen
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) =
        throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) =
        throw UnsupportedOperationException()
}
