package de.dokumentenpilot.app

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

internal object TemporaerePdfFreigabe {
    private val ordner = setOf("pdf_vorschau", "pdf_versand", "pdf_einzelversand")
    private const val DAUER_MS = 120_000L
    private var bereinigt = false

    /** Run once per process: abandoned plaintext from a killed process has no live session. */
    fun beimStart(context: Context) {
        if (bereinigt) return
        bereinigt = true
        for (name in ordner) {
            val wurzel = File(context.cacheDir, name)
            wurzel.walkBottomUp().filter { it.isFile }.forEach { entfernen(context, it) }
            wurzel.deleteRecursively()
        }
    }

    fun erstellen(context: Context, bereich: String, name: String, klartext: ByteArray): File {
        try {
            require(bereich in ordner)
            require(name.isNotBlank() && name !in setOf(".", "..") && name.none { it in "/\\" || it.isISOControl() })
            val mappe = File(File(context.cacheDir, bereich), UUID.randomUUID().toString())
            check(mappe.mkdirs())
            val datei = File(mappe, name)
            try {
                datei.writeBytes(klartext)
                val app = context.applicationContext
                Handler(Looper.getMainLooper()).postDelayed({ entfernen(app, datei) }, DAUER_MS)
                return datei
            } catch (e: Exception) {
                entfernen(context, datei)
                throw e
            }
        } finally { klartext.fill(0) }
    }

    private fun entfernen(context: Context, datei: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", datei)
            context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        datei.delete()
        datei.parentFile?.takeIf { it.name !in ordner }?.delete()
    }
}
