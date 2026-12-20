package de.dokumentenpilot.app

import android.app.ActivityManager
import android.content.Context
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Admission reserves budget for the old single-tag AndroidKeyStore decrypt operation. */
internal object FamilienGrossTransfer {
    class RessourcenFehlen : java.io.IOException()
    const val EMPFANG_MS = 5 * 60_000L
    const val EMPFANG_MAX_MS = 15 * 60_000L
    private const val MIB = 1024L * 1024
    private var reserviert = 0L
    private val bereinigt = AtomicBoolean()

    internal fun budget(groesse: Int, blockformat: Boolean = false): Long {
        require(groesse in (FamilienArchivAustausch.MAX_PDF + 1)..FamilienTransferStaging.STREAM_MAX)
        return if (blockformat) 24 * MIB else 32 * MIB + 4L * groesse
    }

    internal fun reicht(bedarf: Long, reserviert: Long, heapFrei: Long, systemFrei: Long): Boolean =
        bedarf > 0 && reserviert >= 0 && heapFrei >= reserviert && systemFrei >= reserviert &&
            bedarf <= heapFrei - reserviert && bedarf <= systemFrei - reserviert

    fun speicherPruefen(context: Context, groesse: Int, blockformat: Boolean = false) = synchronized(this) {
        val vm = Runtime.getRuntime()
        val heap = vm.maxMemory() - (vm.totalMemory() - vm.freeMemory())
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        if (info.lowMemory || !reicht(budget(groesse, blockformat), reserviert, heap, info.availMem - info.threshold))
            throw RessourcenFehlen()
    }

    fun <T> mitSpeicher(context: Context, groesse: Int, blockformat: Boolean = false, lesen: () -> T): T {
        val reservierung = budget(groesse, blockformat)
        synchronized(this) {
            speicherPruefen(context, groesse, blockformat)
            reserviert += reservierung
        }
        try {
            return lesen()
        } catch (_: OutOfMemoryError) {
            throw RessourcenFehlen()
        } finally {
            synchronized(this) { reserviert -= reservierung }
        }
    }

    fun legacyErlaubt(context: Context, id: String): Boolean {
        if (!FamilienArchivAustausch.gueltig(id)) return false
        val datei = File(context.filesDir, "dokumente/$id")
        return runCatching { SicherungPdf.groesse(datei) <= FamilienArchivAustausch.MAX_PDF }.getOrDefault(false)
    }

    fun quelle(context: Context, id: String): FamilienArchivAustausch.BlockPdf? {
        if (!FamilienArchivAustausch.gueltig(id)) return null
        val datei = File(context.filesDir, "dokumente/$id")
        val n = runCatching { SicherungPdf.groesse(datei) }.getOrNull() ?: return null
        if (n <= FamilienArchivAustausch.MAX_PDF) return null
        return FamilienArchivAustausch.BlockPdf(n) { erlaubt, ziel ->
            erlaubt()
            mitSpeicher(context, n, ArchivPdfBloecke.istBlockdatei(datei)) {
                SicherungPdf.lesen(datei, n, ArchivSchluessel.holen(context, erzeugen = false), erlaubt, ziel,
                    authentifiziertVorAusgabe = true)
            }
        }
    }

    fun platz(ordner: File, benoetigt: Long) {
        if (benoetigt < 0 || ordner.usableSpace - 16 * MIB < benoetigt) throw RessourcenFehlen()
    }

    fun ablage(context: Context): File {
        val wurzel = File(context.cacheDir, "familien-grosstransfer")
        if (bereinigt.compareAndSet(false, true)) wurzel.deleteRecursively()
        return File(wurzel, UUID.randomUUID().toString()).apply { check(mkdirs()) }
    }

    fun beimStart(context: Context) {
        if (bereinigt.compareAndSet(false, true)) File(context.cacheDir, "familien-grosstransfer").deleteRecursively()
    }

    /** In-memory only. A stopped activity may receive ciphertext but must never commit unobserved. */
    class Empfang(private val jetzt: () -> Long) {
        private val beginn = jetzt()
        private val abbruch = AtomicBoolean()
        @Volatile private var letzterBlock = beginn

        fun restzeit(): Long {
            val letzterGueltigerBlock = letzterBlock
            val zeit = jetzt()
            val seitStart = zeit - beginn
            val seitBlock = zeit - letzterGueltigerBlock
            return if (!abbruch.get() && seitStart in 0 until EMPFANG_MAX_MS && seitBlock in 0 until EMPFANG_MS)
                minOf(EMPFANG_MAX_MS - seitStart, EMPFANG_MS - seitBlock) else 0
        }

        fun blockEmpfangen() {
            check(aktiv())
            letzterBlock = jetzt()
        }

        fun aktiv() = restzeit() > 0
        fun darfEmpfangen(entsperrt: Boolean, verbunden: Boolean) = entsperrt && verbunden && aktiv()
        fun darfUebernehmen(entsperrt: Boolean, verbunden: Boolean, vordergrund: Boolean, interaktiv: Boolean) =
            vordergrund && interaktiv && darfEmpfangen(entsperrt, verbunden)
        fun abbrechen() { abbruch.set(true) }
    }
}
