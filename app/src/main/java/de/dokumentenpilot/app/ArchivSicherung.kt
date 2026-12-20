package de.dokumentenpilot.app

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

internal class ArchivSicherung(
    private val context: Context,
    private val quellSchluessel: () -> javax.crypto.SecretKey = { ArchivSchluessel.holen(context) }
) {
    class ZielSchluesselFehler(cause: Throwable) : IllegalStateException(cause)
    class PlatzFehlt : java.io.IOException()

    private val mappen = UnterlagenMappen(context)
    private val kategorien = ArchivEinstellungen(context, ArchivEinstellungen.KATEGORIEN)
    private val eigene = ArchivEinstellungen(context, ArchivEinstellungen.EIGENE)
    private val notizen = ArchivEinstellungen(context, "import_notizen")
    private val ocrPrefs = context.getSharedPreferences("ocr_warteschlange", Context.MODE_PRIVATE)
    private val duplikate = ArchivEinstellungen(context, "archiv_duplikate_dateien_v1")
    private val journal = AtomicFile(File(context.filesDir, "sicherung-rollback.gcm"))
    private val journalAad = "DokumentenPilot.Sicherung.Rollback.v1".toByteArray()

    data class Dokument(val id: String, val titel: String, val kategorie: String?, val notiz: String?)
    data class Neu(val id: String, val quelle: Dokument, val hash: String, val ocr: Boolean)
    data class Plan(
        val ablage: File, val neu: List<Neu>, val duplikate: Int, val vorher: List<Pair<String, String>>,
        val neueMappen: List<UnterlagenMappe>, val eigeneKategorien: List<String>,
        val ocrEinstellungen: JSONObject?
    ) : AutoCloseable {
        override fun close() { ablage.deleteRecursively() }
    }

    private fun JSONArray.texte() = (0 until length()).map(::getString)
    private fun index() = FamilienArchivDaten.indexLesen(context)
    private fun ordner() = File(context.filesDir, "dokumente").apply { mkdirs() }
    private fun JSONObject.textOderNull(name: String) = if (isNull(name)) null else getString(name)

    // The local scanner accepts larger files than the family transfer protocol.
    private fun eigenesPdf(id: String, key: javax.crypto.SecretKey): ByteArray {
        require(FamilienArchivAustausch.gueltig(id))
        val datei = File(ordner(), id)
        require(SicherungPdf.groesse(datei) <= SicherungFormat.MAX_PDF)
        return SicherungPdf.dateiBytes(datei, key)
    }

    private fun ocrEinstellungen(): JSONObject = JSONObject()
        .put("modus", ocrPrefs.getString("modus", null) ?: JSONObject.NULL)
        .put("nur_laden", if (ocrPrefs.contains("nur_laden")) ocrPrefs.getBoolean("nur_laden", false) else JSONObject.NULL)
        .put("pausiert", if (ocrPrefs.contains("pausiert")) ocrPrefs.getBoolean("pausiert", false) else JSONObject.NULL)

    private fun ocrPruefen(daten: JSONObject) {
        val modus = daten.textOderNull("modus")
        require(modus == null || OcrWarteschlange.Modus.entries.any { it.name == modus })
        for (name in listOf("nur_laden", "pausiert")) {
            require(daten.isNull(name) || daten.get(name) is Boolean)
        }
    }

    private fun ocrSpeichern(daten: JSONObject) {
        ocrPruefen(daten)
        val modus = daten.textOderNull("modus")
        val editor = ocrPrefs.edit().putString("modus", modus)
        for (name in listOf("nur_laden", "pausiert")) {
            if (daten.isNull(name)) editor.remove(name)
            else editor.putBoolean(name, daten.getBoolean(name))
        }
        check(editor.commit())
    }

    fun sichern(aus: OutputStream, code: String, pruefen: (Int, Int) -> Unit) {
        val stand = index()
        require(stand.size <= MAX_DOKUMENTE)
        val zuordnungen = kategorien.alleLesen()
        val notizStand = notizen.alleLesen()
        val eigeneKategorien = FamilienArchivDaten.kategorien(context)
        val mappenStand = mappen.laden()
        val meta = JSONObject().put("kategorien", JSONArray(eigeneKategorien))
            .put("ocrEinstellungen", ocrEinstellungen())
            .put("mappen", JSONArray(mappen.kodieren(mappenStand)))
            .put("dokumente", JSONArray().apply {
                stand.forEach { (id, titel) ->
                    put(JSONObject().put("id", id).put("titel", titel)
                        .put("kategorie", zuordnungen[id] ?: JSONObject.NULL)
                        .put("notiz", notizStand[id] ?: JSONObject.NULL))
                }
            })
        val quellen = stand.map { (id, _) ->
            require(FamilienArchivAustausch.gueltig(id))
            val datei = File(ordner(), id)
            Triple(datei, SicherungPdf.groesse(datei), datei.lastModified())
        }
        val blockformat = quellen.any { it.second > SicherungFormat.MAX_PDF }
        val schreiber = SicherungFormat.Schreiber(aus, code, blockformat)
        val metaBytes = meta.toString().toByteArray()
        try { schreiber.schreiben(SicherungFormat.METADATEN, metaBytes) } finally { metaBytes.fill(0) }
        val oberflaechenKey = if (stand.isEmpty()) null else quellSchluessel()
        stand.forEachIndexed { i, (id, _) ->
            pruefen(i, stand.size)
            val key = checkNotNull(oberflaechenKey)
            if (blockformat) {
                val (datei, groesse, _) = quellen[i]
                val aktiv = { pruefen(i, stand.size) }
                schreiber.pdfSchreiben(groesse, aktiv) { ziel ->
                    if (groesse > FamilienArchivAustausch.MAX_PDF && !ArchivPdfBloecke.istBlockdatei(datei))
                        FamilienGrossTransfer.mitSpeicher(context, groesse) {
                            SicherungPdf.lesen(datei, groesse, key, aktiv, ziel)
                        }
                    else SicherungPdf.lesen(datei, groesse, key, aktiv, ziel)
                }
            } else {
                val pdf = eigenesPdf(id, key)
                try { schreiber.schreiben(SicherungFormat.PDF, pdf) } finally { pdf.fill(0) }
            }
            val ocr = OcrIndexBestand.textFuerMomentaufnahme(context, id) { key }
                ?.toByteArray() ?: ByteArray(0)
            try { schreiber.schreiben(SicherungFormat.OCR, ocr) } finally { ocr.fill(0) }
        }
        check(index() == stand && kategorien.alleLesen() == zuordnungen &&
            notizen.alleLesen() == notizStand && mappen.laden() == mappenStand &&
            FamilienArchivDaten.kategorien(context) == eigeneKategorien)
        check(quellen.all { (datei, groesse, zeit) -> SicherungPdf.groesse(datei) == groesse && datei.lastModified() == zeit })
        pruefen(stand.size, stand.size)
        schreiber.beenden()
    }

    private fun metadaten(leser: SicherungFormat.Leser): JSONObject {
        val daten = leser.lesen(SicherungFormat.METADATEN)
        return try { JSONObject(daten.toString(Charsets.UTF_8)) } finally { daten.fill(0) }
    }

    fun pruefen(ein: InputStream, code: String, fortschritt: (Int, Int) -> Unit) {
        val leser = SicherungFormat.Leser(ein, code)
        val n = metadaten(leser).getJSONArray("dokumente").length()
        require(n <= MAX_DOKUMENTE)
        repeat(n) { i ->
            fortschritt(i, n)
            leser.pdfLesen({ fortschritt(i, n) }) { _, lesen ->
                lesen(object : OutputStream() {
                    override fun write(b: Int) = Unit
                    override fun write(b: ByteArray, off: Int, len: Int) = Unit
                })
            }
            leser.lesen(SicherungFormat.OCR).fill(0)
        }
        leser.lesen(SicherungFormat.ENDE)
        fortschritt(n, n)
    }

    fun vorbereiten(ein: InputStream, code: String, pruefen: (Int, Int) -> Unit): Plan {
        check(FamilienGeraeteVertrauen(context).bestaetigtePeers().isEmpty())
        val vorher = index()
        val leser = SicherungFormat.Leser(ein, code)
        val meta = metadaten(leser)
        val liste = meta.getJSONArray("dokumente")
        require(liste.length() <= MAX_DOKUMENTE)
        val quelle = (0 until liste.length()).map {
            val o = liste.getJSONObject(it)
            Dokument(o.getString("id"), o.getString("titel"), o.textOderNull("kategorie"), o.textOderNull("notiz"))
        }
        require(quelle.map { it.id }.toSet().size == quelle.size && quelle.all {
            FamilienArchivAustausch.gueltig(it.id) && it.titel.isNotBlank() &&
                it.titel.none { zeichen -> zeichen == '\n' || zeichen == '\r' }
        })
        val kategorienListe = meta.getJSONArray("kategorien").texte()
        require(kategorienListe.none { it.isBlank() || '\n' in it || '\r' in it })
        val mappenListe = mappen.lesen(meta.getJSONArray("mappen").toString())
        val ocrStand = meta.optJSONObject("ocrEinstellungen")?.also(::ocrPruefen)
        val ablage = File(context.cacheDir, "sicherung-import-${UUID.randomUUID()}")
        check(ablage.mkdir())
        try {
            val zielKey = try {
                ArchivSchluessel.holen(context, erzeugen = true)
            } catch (e: Exception) {
                throw ZielSchluesselFehler(e)
            }
            val hashes = mutableMapOf<String, String>()
            vorher.forEachIndexed { i, (id, _) ->
                pruefen(i, vorher.size + quelle.size)
                val datei = File(ordner(), id)
                if (SicherungPdf.groesse(datei) > SicherungFormat.MAX_PDF) {
                    val hash = FamilienGrossTransfer.mitSpeicher(context, SicherungPdf.groesse(datei),
                        ArchivPdfBloecke.istBlockdatei(datei)) {
                        SicherungPdf.hash(datei, zielKey) { pruefen(i, vorher.size + quelle.size) }
                    }
                    hashes.putIfAbsent(hash, id)
                } else {
                    val pdf = eigenesPdf(id, zielKey)
                    try { hashes.putIfAbsent(DokumentDuplikate.sha256(pdf), id) } finally { pdf.fill(0) }
                }
            }
            val idMap = mutableMapOf<String, String>()
            val neu = mutableListOf<Neu>()
            quelle.forEachIndexed { i, doc ->
                pruefen(vorher.size + i, vorher.size + quelle.size)
                val pdf = if (leser.blockformat) null else leser.lesen(SicherungFormat.PDF)
                var ocr = ByteArray(0)
                val id = "${UUID.randomUUID()}.dp"
                val zwischen = File(ablage, id)
                try {
                    val aktiv = { pruefen(vorher.size + i, vorher.size + quelle.size) }
                    val hash = if (pdf == null) {
                        var nachweis: String? = null
                        leser.pdfLesen(aktiv) { laenge, lesen ->
                            val blockformat = laenge > FamilienArchivAustausch.MAX_PDF
                            val bedarf = if (blockformat) ArchivPdfBloecke.dateilaenge(laenge)
                                else laenge.toLong() + ArchivKryptografie.DATEI_OVERHEAD
                            if (ablage.usableSpace < bedarf) throw PlatzFehlt()
                            nachweis = SicherungPdf.ablegen(zwischen, laenge, zielKey, aktiv, blockformat, lesen)
                        }
                        checkNotNull(nachweis)
                    } else {
                        require(ExternerImport.format(pdf) == ExternerImport.Format.PDF)
                        DokumentDuplikate.sha256(pdf)
                    }
                    ocr = leser.lesen(SicherungFormat.OCR)
                    val vorhanden = hashes[hash]
                    if (vorhanden != null) {
                        idMap[doc.id] = vorhanden
                        if (pdf == null) check(zwischen.delete())
                    } else {
                        idMap[doc.id] = id
                        if (pdf != null) {
                            if (pdf.size > FamilienArchivAustausch.MAX_PDF) {
                                if (ablage.usableSpace < ArchivPdfBloecke.dateilaenge(pdf.size)) throw PlatzFehlt()
                                SicherungPdf.ablegen(zwischen, pdf.size, zielKey, aktiv, blockformat = true) { it.write(pdf) }
                            } else ablegen(zwischen, ArchivKryptografie.verschluesseln(pdf, zielKey))
                        }
                        if (ocr.isNotEmpty()) ablegen(File(ablage, "$id.ocr"), ArchivKryptografie.verschluesseln(ocr, zielKey))
                        neu.add(Neu(id, doc, hash, ocr.isNotEmpty()))
                    }
                } finally {
                    pdf?.fill(0)
                    ocr.fill(0)
                }
            }
            leser.lesen(SicherungFormat.ENDE)
            pruefen(vorher.size + quelle.size, vorher.size + quelle.size)
            fun ids(werte: List<String>) = werte.mapNotNull(idMap::get).distinct().toMutableList()
            val neueMappen = mappenListe.map { mappe ->
                mappe.copy(id = UUID.randomUUID().toString(), dokumentIds = ids(mappe.dokumentIds),
                    manuelleNachweise = mappe.manuelleNachweise.mapValues { ids(it.value) }.toMutableMap(),
                    offeneNachweise = mappe.offeneNachweise.mapValues { ids(it.value) }.toMutableMap(),
                    ausgeschlosseneNachweise = mappe.ausgeschlosseneNachweise.mapValues { ids(it.value) }.toMutableMap(),
                    anforderungsQuelle = mappe.anforderungsQuelle?.let(idMap::get))
            }
            val schonDa = mappen.laden().map { it.copy(id = "") }.toHashSet()
            return Plan(ablage, neu, quelle.size - neu.size, vorher,
                neueMappen.filter { it.copy(id = "") !in schonDa }, kategorienListe,
                ocrStand)
        } catch (e: Exception) {
            ablage.deleteRecursively()
            throw e
        }
    }

    fun uebernehmen(plan: Plan, fortschritt: ((Int, Int) -> Unit)? = null, erlaubt: () -> Unit) = synchronized(sperre) {
        erlaubt()
        check(FamilienGeraeteVertrauen(context).bestaetigtePeers().isEmpty())
        check(plan.vorher == index())
        val bisherigeMappen = mappen.laden()
        val alteKategorien = eigene.lesen("liste")
        val ids = plan.neu.map { it.id }
        check(ids.none { File(ordner(), it).exists() || OcrHintergrundDienst.ocrDatei(context, it).exists() })
        val ocrUebernehmen = plan.vorher.isEmpty() && bisherigeMappen.isEmpty() && plan.ocrEinstellungen != null
        val daten = JSONObject().put("mappen", mappen.kodieren(bisherigeMappen))
            .put("ocrEinstellungen", if (ocrUebernehmen) ocrEinstellungen() else JSONObject.NULL)
            .put("kategorien", alteKategorien ?: JSONObject.NULL).put("neu", JSONArray(ids))
            .put("index", JSONArray(plan.vorher.map { JSONArray(listOf(it.first, it.second)) }))
        val klar = daten.toString().toByteArray()
        val verschluesselt = try {
            ArchivKryptografie.verschluesseln(klar, ArchivSchluessel.holen(context), journalAad)
        } finally { klar.fill(0) }
        val out = journal.startWrite()
        try {
            out.write(verschluesselt)
            journal.finishWrite(out)
        } catch (e: Exception) {
            journal.failWrite(out)
            throw e
        }
        // A provider or full disk may prevent a durable AtomicFile commit.
        check(java.security.MessageDigest.isEqual(journal.readFully(), verschluesselt))
        try {
            plan.neu.forEachIndexed { index, neu ->
                erlaubt()
                fortschritt?.invoke(index, plan.neu.size + 1)
                check(File(plan.ablage, neu.id).renameTo(File(ordner(), neu.id)))
                if (neu.ocr) check(File(plan.ablage, "${neu.id}.ocr")
                    .renameTo(OcrHintergrundDienst.ocrDatei(context, neu.id)))
            }
            fortschritt?.invoke(plan.neu.size, plan.neu.size + 1)
            check(kategorien.mehrereSpeichern(plan.neu.associate { it.id to it.quelle.kategorie }))
            check(notizen.mehrereSpeichern(plan.neu.associate { it.id to it.quelle.notiz }))
            check(duplikate.mehrereSpeichern(plan.neu.associate { it.id to "${it.hash}:" }))
            val kategorienListe = (FamilienArchivDaten.kategorien(context) + plan.eigeneKategorien).distinct()
            if (kategorienListe.isNotEmpty()) check(eigene.speichern("liste", kategorienListe.joinToString("\n")))
            mappen.speichern(bisherigeMappen + plan.neueMappen)
            if (ocrUebernehmen) ocrSpeichern(checkNotNull(plan.ocrEinstellungen))
            erlaubt()
            FamilienArchivDaten.indexSpeichern(context, plan.vorher + plan.neu.map { it.id to it.quelle.titel })
            journal.delete()
            check(!journal.baseFile.exists())
        } catch (e: Exception) {
            rollback()
            throw e
        }
    }

    fun rollback(): Unit = synchronized(sperre) {
        if (!journal.baseFile.exists() && !File(journal.baseFile.path + ".bak").exists()) return@synchronized
        val klar = ArchivKryptografie.entschluesseln(journal.readFully(), ArchivSchluessel.holen(context), journalAad)
        val daten = try { JSONObject(klar.toString(Charsets.UTF_8)) } finally { klar.fill(0) }
        val ids = daten.getJSONArray("neu").texte()
        require(ids.all { FamilienArchivAustausch.gueltig(it) })
        val eintraege = daten.getJSONArray("index")
        // Free the space held by the failed import before replaying the old metadata.
        ids.forEach {
            val doc = File(ordner(), it)
            check(!doc.exists() || doc.delete())
            AtomicFile(OcrHintergrundDienst.ocrDatei(context, it)).delete()
        }
        FamilienArchivDaten.indexSpeichern(context, (0 until eintraege.length()).map {
            eintraege.getJSONArray(it).let { paar -> paar.getString(0) to paar.getString(1) }
        })
        mappen.speichern(mappen.lesen(daten.getString("mappen")))
        check(eigene.speichern("liste", daten.textOderNull("kategorien")))
        val entfernen = ids.associateWith { null }
        check(kategorien.mehrereSpeichern(entfernen))
        check(notizen.mehrereSpeichern(entfernen))
        check(duplikate.mehrereSpeichern(entfernen))
        daten.optJSONObject("ocrEinstellungen")?.let(::ocrSpeichern)
        journal.delete()
    }

    fun verwaisteVorbereitungEntfernen() {
        context.cacheDir.listFiles()?.filter {
            it.isDirectory && it.name.matches(Regex("sicherung-import-[0-9a-f-]{36}")) &&
                System.currentTimeMillis() - it.lastModified() >= 24 * 60 * 60 * 1000L
        }?.forEach { it.deleteRecursively() }
    }

    private fun ablegen(datei: File, daten: ByteArray) {
        FileOutputStream(datei).use { it.write(daten); it.fd.sync() }
    }

    companion object {
        private val sperre = Any()
        private const val MAX_DOKUMENTE = 20_000
    }
}
