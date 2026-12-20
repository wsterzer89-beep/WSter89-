
package de.dokumentenpilot.app

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import android.app.LocaleManager
import java.util.Locale
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.content.IntentSender
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.WindowManager
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import androidx.core.content.FileProvider
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.SecretKey

class MainActivity : Activity() {

    private companion object {
        val scannerArbeiter = java.util.concurrent.ThreadPoolExecutor(
            1, 1, 0L, java.util.concurrent.TimeUnit.MILLISECONDS, java.util.concurrent.ArrayBlockingQueue(1)
        )
        val externerImportArbeiter = java.util.concurrent.ThreadPoolExecutor(
            1, 1, 0L, java.util.concurrent.TimeUnit.MILLISECONDS, java.util.concurrent.ArrayBlockingQueue(1)
        )
    }

    private val IMPORT_DATEIEN = 102
    private val IMPORT_SCAN = 103
    private val IMPORT_FOTO = 104
    private var kameraDatei: String? = null

    private fun importDiagnose(phase: String) {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) android.util.Log.i("DokumentenPilotImport", phase)
    }
    private data class ImportZiel(val kategorie: String?, val mappe: String?, val punkt: String? = null, val anforderung: Boolean = false)
    private var importZiel: ImportZiel? = null
    private val FAMILIEN_EXPORT = 111
    private var familienExport: ByteArray? = null
    private val archivAenderungen by lazy {
        getSharedPreferences(FamilienArchivDaten.AENDERUNGEN, MODE_PRIVATE)
    }
    private val archivAenderungsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        if (entsperrt && appImVordergrund) archivAenderungEinlesen()
    }
    private val mappenImportKategorie = MappenImportRegeln.KATEGORIE

    @Volatile private var entsperrt = false
    private var biometrieAnmeldung: android.os.CancellationSignal? = null
    private var pinAnmeldungLaeuft = false
    private var methodeNachBestaetigung: AppSperre.Methode? = null
    private var bestaetigteAnmeldung: (() -> Unit)? = null
    private var sperrHinweis: Int? = null
    private var automatischeAnmeldungVersucht = false
    private var anmeldungAenderung: AppSperre.Anmeldung? = null
    private var sperrfrist: Long? = null
    private val sperrHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val sperrAuftrag = Runnable {
        if (AppSperre.fristAbgelaufen(android.os.SystemClock.elapsedRealtime(), sperrfrist)) lokalesArchivSperren(pinErhalten = pinAnmeldungLaeuft)
    }
    private val bildschirmAus = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: Intent) {
            geraetewechsel.sperren()
            if (entsperrt && AppSperre.anmeldung(this@MainActivity).beiGeraetesperre) lokalesArchivSperren()
        }
    }
    @Volatile private var appImVordergrund = false
    private var ausstehendesErgebnis: Triple<Int, Int, Intent?>? = null

    // Unverändert: Schlüssel für bestehende Dokumente

    private val dokumente = mutableListOf<Pair<String, String>>()

    private val standardKategorien = listOf(
        "Allgemein",
        "Arbeit",
        "Bank & Kredite",
        "Wohnen",
        "Versicherungen",
        "Familie & Behörden"
    )

    private fun kategorieAnzeigename(kategorie: String): String {
        val id = when (kategorie) {
            MappenImportRegeln.OHNE_KATEGORIE, MappenImportRegeln.OHNE_KATEGORIE_PRIVAT -> R.string.document_category_none
            MappenImportRegeln.NUR_MAPPE -> R.string.folder_only_document
            "Allgemein" -> R.string.category_general
            "Arbeit" -> R.string.category_work
            "Bank & Kredite" -> R.string.category_banking
            "Wohnen" -> R.string.category_housing
            "Versicherungen" -> R.string.category_insurance
            "Familie & Behörden" -> R.string.category_family
            else -> return kategorie
        }
        return getString(id)
    }

    private val kategorien = mutableListOf<String>()

    private val dunklerModus: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    private val dunkelblau: Int
        get() = if (dunklerModus) Color.rgb(213, 226, 255) else Color.rgb(25, 55, 110)
    private val hellblau: Int
        get() = if (dunklerModus) Color.rgb(20, 27, 39) else Color.rgb(240, 245, 255)
    private val kartenFarbe: Int
        get() = if (dunklerModus) Color.rgb(35, 44, 59) else Color.WHITE
    private val sekundaerTextfarbe: Int
        get() = if (dunklerModus) Color.rgb(198, 207, 222) else Color.DKGRAY
    private val aktionsblau: Int
        get() = if (dunklerModus) Color.rgb(47, 75, 137) else Color.rgb(25, 55, 110)

    private lateinit var dokumentenListe: android.widget.ListView
    private lateinit var anzahlAnzeige: TextView
    private lateinit var suche: EditText
    private lateinit var ocrAnzeige: TextView
    private lateinit var ocrButton: Button

    private var aktiveKategorie = "Alle Kategorien"
    private var startseiteAktiv = true

    // OCR-Texte liegen nur während der Nutzung
    // entschlüsselt im Arbeitsspeicher.
    private val archivArbeiter = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val kategorieCache = mutableMapOf<String, String>()
    private val ocrBekannteIds = mutableSetOf<String>()
    private var ocrBedarfAktion: (() -> Unit)? = null
    private var archivVorbereitung = false
    private var archivRevision = 0

    private val ocrTexte = mutableMapOf<String, String>()
    private val ocrWarteschlange by lazy { OcrWarteschlange(this) }
    private val assistentFenster = AssistentFenster { entsperrt && appImVordergrund && !isDestroyed && !isFinishing }
    private fun assistentOcrAktion(): ((List<String>) -> Unit)? =
        if (ocrWarteschlange.modus == OcrWarteschlange.Modus.AUS) null else ::ocrManuellEinreihen
    private val ocrBeobachter: (OcrHintergrundDienst.Status, String?) -> Unit = { status, id ->
        if (entsperrt && appImVordergrund) {
            ocrStatusAktualisieren()
            val vorigeId = ocrAngezeigterAuftrag
            ocrAngezeigterAuftrag = status.id
            if (vorigeId != status.id) listOfNotNull(vorigeId, status.id).forEach(::ocrZeilenstatusAktualisieren)
            if (id != null) ocrEintragAktualisieren(id)
        }
    }
    private var ocrAngezeigterAuftrag: String? = null
    @Volatile private var ocrGeneration = 0
    private var ocrIndexLaedt = false
    private var ocrAkkuBeobachtet = false
    private val ocrAkkuBeobachter = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: Intent) {
            ocrNaechstenStarten()
        }
    }
    private var startseitenArbeitsanzeige: android.widget.ProgressBar? = null


    private fun startseitenArbeitsstatusAktualisieren() {
        startseitenArbeitsanzeige?.visibility = if (startseiteAktiv && entsperrt &&
            (externerImport?.aktiv == true || ocrIndexLaedt || OcrHintergrundDienst.status.id != null)) View.VISIBLE else View.GONE
    }

    private val einstellungen by lazy {
        getSharedPreferences(
            "dokument_kategorien",
            MODE_PRIVATE
        )
    }

    private val kategorieEinstellungen by lazy { ArchivEinstellungen(this, ArchivEinstellungen.EIGENE) }
    private val dokumentKategorien by lazy { ArchivEinstellungen(this, ArchivEinstellungen.KATEGORIEN) }

    override fun attachBaseContext(newBase: Context) {
        val einstellungen = newBase.getSharedPreferences(
            "app_sprache",
            Context.MODE_PRIVATE
        )
        val sprachcode = einstellungen.getString("sprachcode", "auto") ?: "auto"

        if (Build.VERSION.SDK_INT >= 33 || sprachcode == "auto") {
            super.attachBaseContext(newBase)
            return
        }

        val konfiguration = Configuration(newBase.resources.configuration)
        konfiguration.setLocale(Locale.forLanguageTag(sprachcode))
        konfiguration.setLayoutDirection(Locale.forLanguageTag(sprachcode))

        super.attachBaseContext(
            newBase.createConfigurationContext(konfiguration)
        )
    }

    private val familienArchivTestVerfuegbar: Boolean
        get() = FamilienLizenz.erlaubt(this)

    private val sitzungDialoge = java.util.Collections.newSetFromMap(
        java.util.WeakHashMap<android.app.Dialog, Boolean>())

    private fun android.app.Dialog.sitzungDialogAnzeigen() {
        if (!DemoProfil.aktiv) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        sitzungDialoge.add(this)
        show()
    }

    private fun AlertDialog.Builder.sitzungDialogAnzeigen(): AlertDialog =
        create().also { it.sitzungDialogAnzeigen() }

    private fun AlertDialog.Builder.familienSicherAnzeigen(): AlertDialog = create().familienSicherAnzeigen()

    private fun AlertDialog.familienSicherAnzeigen(): AlertDialog = apply {
        familienDialog = this
        sitzungDialogAnzeigen()
    }

    private var familienLinkAusstehend: String? = null
    @Volatile private var familienPilot: FamilienTestPilot? = null
    @Volatile private var familienEmpfang: FamilienTestPilot? = null
    @Volatile private var familienEmpfangPeer: String? = null
    private var familienSeite = false
    private var familienStatusAnzeige: TextView? = null
    private var einladungsAnzeige: TextView? = null
    private var einladungsStatus: String? = null

    private fun einladungsStatusSetzen(status: String) {
        einladungsStatus = status
        einladungsAnzeige?.apply {
            text = status
            visibility = View.VISIBLE
        }
    }
    private val familienLetzteVerbindung by lazy { getSharedPreferences("familien_letzte_verbindung", MODE_PRIVATE) }
    private var familienAktuellesArchiv: String? = null
    private var familienSuchtext = ""
    private var familienArchivNavigation: FamilienArchivNavigation? = null
    private var familienGeteiltSeite = false
    private var familienSuchbereich = 0
    private val familienZuletzt = mutableMapOf<String, MutableList<String>>()

    private fun familienPilotGueltig(pilot: FamilienTestPilot) =
        familienPilot === pilot || familienEmpfang === pilot

    private fun familienEmpfangBeenden() {
        familienEmpfang?.close()
        familienEmpfang = null
        familienEmpfangPeer = null
    }

    private fun familienBetroffeneSitzungenBeenden(peers: Set<String>) {
        FamilienHintergrundDienst.sitzungenBeenden(peers)
        if (familienEmpfangPeer in peers) {
            familienEmpfangBeenden()
            if (familienSeite) familienStatusAnzeige?.let(::familienEmpfangStarten)
        }
    }
    private var familienTeilen = false
    private var familienAktivierung: java.util.concurrent.CompletableFuture<Boolean>? = null
    private var familienDialog: AlertDialog? = null
    private var familienArchivAntwort: java.util.concurrent.CompletableFuture<FamilienArchivAustausch.Anfrage?>? = null

    private fun familienAbbrechen(grund: String = "CANCELLED", empfangBehalten: Boolean = false) {
        if (familienAktivierung != null) {
            einladungsStatusSetzen(getString(R.string.family_pair_failed, grund))
        }
        val pilot = familienPilot
        val empfangLaeuft = pilot != null && FamilienEmpfangDienst.aktiv?.pilot === pilot
        val behalten = empfangBehalten && empfangLaeuft
        familienVerbindungsversuch++
        familienVerbindet = false
        familienUebernahmeBeenden(empfangBehalten = behalten)
        familienEmpfangBeenden()
        familienTeilen = false
        familienAktivierung?.complete(false)
        familienAktivierung = null
        familienArchivAntwort?.complete(null)
        familienArchivAntwort = null
        familienArchivNavigation = null
        familienSuchtext = ""
        familienDialog?.dismiss()
        familienDialog = null
        if (!behalten) pilot?.close()
        familienPilot = null
    }

    private fun familienAktivierungAnzeigen(code: String? = null) {
        val antwort = familienAktivierung ?: return
        val pilot = familienPilot ?: return
        if (!entsperrt || !appImVordergrund || antwort.isDone || familienDialog?.isShowing == true) return
        if (!pilot.aktiv()) { familienAbbrechen(); meldung("Einladung abgelaufen oder WLAN gewechselt. Bitte neu erstellen."); return }
        val builder = AlertDialog.Builder(this)
            .setTitle(R.string.family_create_invite)
            .setMessage(R.string.family_pair_keep_open)
            .setPositiveButton(R.string.family_pair_activate) { _, _ ->
                antwort.complete(entsperrt && appImVordergrund && pilot.aktiv())
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> antwort.complete(false) }
            .setOnDismissListener { antwort.complete(false) }
        if (code != null) {
            val kopieren = Button(this).apply {
                setText(R.string.family_pair_copy)
                setOnClickListener {
                    val clip = android.content.ClipData.newPlainText(getString(R.string.family_create_invite), FamilienTestLink.erstellen(code))
                    clip.description.extras = android.os.PersistableBundle().apply {
                        putBoolean("android.content.extra.IS_SENSITIVE", true)
                    }
                    getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(clip)
                }
            }
            builder.setView(kopieren)
            builder.setNeutralButton(R.string.family_pair_share, null)
        }
        familienDialog = builder.sitzungDialogAnzeigen().apply {
            if (code != null) getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                familienTeilen = true
                try { startActivity(FamilienTestLink.teilen(code)) }
                catch (_: Exception) { familienTeilen = false }
            }
        }
    }

    private fun familienEinladungsQrAnzeigen(code: String, pilot: FamilienTestPilot) {
        val matrix = FamilienTestEinladungFormat.qrMatrix(code, 600)
        val pixel = IntArray(600 * 600) { if (matrix[it % 600, it / 600]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
        val bitmap = android.graphics.Bitmap.createBitmap(pixel, 600, 600, android.graphics.Bitmap.Config.ARGB_8888)
        val bild = android.widget.ImageView(this).apply {
            adjustViewBounds = true
            maxHeight = dp(280)
            contentDescription = getString(R.string.family_pair_show_qr)
            setImageBitmap(bitmap)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.family_pair_show_qr)
            .setMessage(R.string.family_pair_scan_hint)
            .setView(bild)
            .setNegativeButton(android.R.string.cancel) { _, _ ->
                if (familienPilot === pilot) familienAbbrechen()
            }
            .setOnCancelListener { if (familienPilot === pilot) familienAbbrechen() }
            .create()
        dialog.setOnDismissListener {
            bild.setImageDrawable(null)
            bitmap.recycle()
        }
        familienDialog = dialog.familienSicherAnzeigen()
    }

    private fun familienEinladungsQrScannen() {
        geraetewechsel.codeScannen(R.string.family_pair_scan_qr) { code ->
            if (!entsperrt || !appImVordergrund) return@codeScannen
            if (FamilienTestEinladungFormat.lesen(code) == null) {
                meldung(getString(R.string.family_pair_invalid_qr))
            } else {
                familienLinkAusstehend = code
                familienLinkAnzeigen()
            }
        }
    }

    private fun familienKopplungsfehler(pilot: FamilienTestPilot, fehler: Throwable?): String {
        val ursachen = generateSequence(fehler) { it.cause }.take(8).toList()
        val netzfehler = listOf("ECONNREFUSED", "ETIMEDOUT", "EHOSTUNREACH", "ENETUNREACH", "EACCES")
            .firstOrNull { code -> ursachen.any { code in it.message.orEmpty() } }
        val grund = if (fehler == null) "" else " / " + fehler.javaClass.simpleName +
            (netzfehler?.let { " / $it" } ?: "")
        return getString(R.string.family_pair_failed, pilot.kopplungsphase + grund)
    }

    private fun familienKopplungsfehlerAnzeigen(pilot: FamilienTestPilot, rolle: String, fehler: Throwable?) {
        val meldung = familienKopplungsfehler(pilot, fehler)
        val diagnose = pilot.diagnose(rolle, fehler, meldung)
        AlertDialog.Builder(this).setTitle(R.string.family_pair_diagnostic)
            .setMessage(diagnose)
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.family_pair_copy_diagnostic) { _, _ ->
                if (!entsperrt || !appImVordergrund) return@setNeutralButton
                val clip = android.content.ClipData.newPlainText(getString(R.string.family_pair_diagnostic), diagnose)
                getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(clip)
            }.sitzungDialogAnzeigen()
    }

    private fun familienAltfreigabenEntfernen(peer: String): Boolean {
        FamilienHintergrundDienst.geraetBeenden(peer)
        FamilienHintergrundDienst.sitzungenBeenden(setOf(peer))
        FamilienWlanEndpunkte.entfernen(peer)
        return FamilienSynchronbestand(this).entfernen(peer) &&
            FamilienArchivFreigaben(this).entfernen(peer) &&
            FamilienHintergrundRechte(this).entfernen(peer) &&
            FamilienGeraeteFreigaben(this).entfernen(peer) &&
            familienLetzteVerbindung.edit().remove(peer).commit()
    }

    private fun familienBestaetigen(pilot: FamilienTestPilot, lokal: String, partner: String): Boolean {
        val antwort = java.util.concurrent.CompletableFuture<Boolean>()
        runOnUiThread {
            if (!entsperrt || !appImVordergrund || familienPilot !== pilot || !pilot.aktiv()) {
                antwort.complete(false)
            } else {
                familienDialog?.dismiss()
                val erneut = FamilienGeraeteVertrauen(this).erneutKoppelbar(partner)
                familienDialog = AlertDialog.Builder(this)
                    .setTitle(if (erneut) getString(R.string.family_pair_reconnect) else "Testverbindung bestätigen")
                    .setMessage((if (erneut) getString(R.string.family_pair_reconnect_warning) + "\n\n" else "") + "Vergleiche beide vollständigen Fingerabdrücke persönlich oder über einen bereits vertrauenswürdigen Kanal. Dein Fingerabdruck muss auf dem anderen Handy als Partner erscheinen und umgekehrt.\n\nDieses Gerät:\n${lokal.chunked(8).joinToString(" ")}\n\nPartnergerät:\n${partner.chunked(8).joinToString(" ")}\n\nNur bei Übereinstimmung bestätigen. Der Archivzugriff ist nur verfügbar, wenn beide Seiten ihn für diese Sitzung ausdrücklich aktivieren.")
                    .setPositiveButton("Bestätigen") { _, _ -> antwort.complete(entsperrt && appImVordergrund && pilot.aktiv()) }
                    .setNegativeButton(android.R.string.cancel) { _, _ -> antwort.complete(false) }
                    .setOnDismissListener { antwort.complete(false) }
                    .sitzungDialogAnzeigen()
            }
        }
        return try { antwort.get(60, java.util.concurrent.TimeUnit.SECONDS) }
        catch (_: Exception) { false }
    }

    private fun familienPdfRendern(bytes: ByteArray, vorschauen: MutableList<android.graphics.Bitmap>) {
                    val datei = java.io.File.createTempFile("familien-test-", ".pdf", cacheDir)
                    try {
                        datei.writeBytes(bytes)
                        val fd = android.os.ParcelFileDescriptor.open(datei, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                        if (!datei.delete()) { fd.close(); error("Testdatei konnte nicht entfernt werden") }
                        val renderer = try { android.graphics.pdf.PdfRenderer(fd) } catch (e: Exception) { fd.close(); throw e }
                        renderer.use {
                            require(it.pageCount == 1)
                            it.openPage(0).use { page ->
                                val bitmap = android.graphics.Bitmap.createBitmap(595, 842, android.graphics.Bitmap.Config.ARGB_8888)
                                try {
                                    bitmap.eraseColor(android.graphics.Color.WHITE)
                                    page.render(bitmap, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    vorschauen.add(bitmap)
                                } catch (e: Exception) { bitmap.recycle(); throw e }
                            }
                        }
                    } finally { datei.delete() }
    }

    private fun familienPdfAnzeigen(vorschauen: MutableList<android.graphics.Bitmap>) {
                        val inhalt = android.widget.LinearLayout(this).apply {
                            orientation = android.widget.LinearLayout.VERTICAL
                            vorschauen.forEach { bitmap ->
                                addView(android.widget.ImageView(this@MainActivity).apply {
                                    adjustViewBounds = true
                                    setImageBitmap(bitmap)
                                })
                            }
                        }
                        val vorschauDialog = AlertDialog.Builder(this)
                            .setTitle("Empfangene Test-PDFs")
                            .setView(android.widget.ScrollView(this).apply { addView(inhalt) })
                            .setPositiveButton(R.string.ui_text_001, null)
                            .setOnDismissListener { inhalt.removeAllViews(); vorschauen.forEach { it.recycle() }; vorschauen.clear() }
                            .create()
                        if (!DemoProfil.aktiv) vorschauDialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        familienDialog = vorschauDialog
                        vorschauDialog.sitzungDialogAnzeigen()
    }

    private fun familienBeitreten(code: String, weitereAufnahme: Boolean = false) {
        if (DemoProfil.aktiv) return
        if (!entsperrt || !appImVordergrund) return
        if (!familienArchivTestVerfuegbar) return
        familienAbbrechen()
        val pilot = FamilienTestPilot(this)
        familienPilot = pilot
        Thread {
            val vorschauen = mutableListOf<android.graphics.Bitmap>()
            val austausch = runCatching {
                pilot.wlanUeberwachen(getSystemService(android.net.ConnectivityManager::class.java))
                pilot.beitreten(code, pdfEmpfangen = { _, bytes ->
                    familienPdfRendern(bytes, vorschauen)
                }, weitereAufnahme = weitereAufnahme, erneutAufnehmen = ::familienAltfreigabenEntfernen
                ) { lokal, partner -> familienBestaetigen(pilot, lokal, partner) }
            }
            val ergebnis = austausch.getOrNull()
            runOnUiThread {
                if (familienPilot === pilot) {
                    familienAbbrechen()
                    if (ergebnis != null && entsperrt && appImVordergrund) familienTestAnzeigen()
                    if (entsperrt && appImVordergrund && ergebnis != null && vorschauen.isNotEmpty()) {
                        familienPdfAnzeigen(vorschauen)
                        return@runOnUiThread
                    }
                    if (entsperrt && appImVordergrund) {
                        if (ergebnis != null) meldung("Einladung angenommen. Beide Geräte haben zugestimmt. Testdokument empfangen. Die Geräteidentität ist lokal gespeichert; die Sitzung ist beendet.\n\n$ergebnis")
                        else familienKopplungsfehlerAnzeigen(pilot, "client", austausch.exceptionOrNull())
                    }
                }
                vorschauen.forEach { it.recycle() }
                vorschauen.clear()
            }
        }.start()
    }

    private class ExterneImportSerie(val quellen: List<ExternerImport.Quelle>) {
        var position = 0
        var gespeichert = 0
        var doppelt = 0
        var uebersprungen = 0
        var fehler = 0
        var letzterFehler: Int? = null
        var aktiv = false
        val signal = android.os.CancellationSignal()
        var anhangKategorie: String? = null
        var anhangMappe: String? = null
        var checklistenZiel: ImportZiel? = null
        var anforderungId: String? = null
        var analysierteAnforderung: UnterlagenMappe? = null
        var kameraAufnahme: Boolean = false
        var anforderung = false
        var scanDiagnose: ScanDiagnose? = null
    }

    private data class AktiverScan(val ziel: ImportZiel, val quelle: ExternerImport.Quelle, val uebergabe: ScanUebergabe)
    private var aktiverScan: AktiverScan? = null
    private var scanFehler: String? = null

    private var externerImport: ExterneImportSerie? = null
    private var externerImportDialog: AlertDialog? = null
    private var externerImportFehler: Int? = null
    private var importArbeitsdialog: AlertDialog? = null
    private var emailExportId: String? = null
    private val emailExportAnfrage = 9013
    private val archivExternVeraendert = java.util.concurrent.atomic.AtomicBoolean()

    private fun externerIntentMerken(intent: Intent?): Boolean {
        if (intent == null || !ExternerImport.istDateiIntent(intent)) return false
        externenImportVerwerfen()
        val serie = runCatching {
            ExterneImportSerie(ExternerImport.quellen(intent, setOf("$packageName.fileprovider", "$packageName.familienkopie", "$packageName.kamera")))
        }.getOrNull()
        if (serie == null) externerImportFehler = R.string.external_import_invalid else externerImport = serie
        return true
    }

    private fun importArbeitBeenden() {
        importArbeitsdialog?.dismiss()
        importArbeitsdialog = null
    }

    private fun importArbeitAnzeigen(serie: ExterneImportSerie) {
        sperrHandler.postDelayed({
            if (externerImport !== serie || !serie.aktiv || !entsperrt || !appImVordergrund ||
                externerImportDialog != null || importArbeitsdialog != null) return@postDelayed
            val fortschritt = android.widget.ProgressBar(this).apply {
                isIndeterminate = true
                contentDescription = getString(R.string.import_working)
            }
            importArbeitsdialog = AlertDialog.Builder(this).setTitle(R.string.import_working)
                .setView(LinearLayout(this).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(24), dp(18), dp(24), dp(18))
                    addView(fortschritt, LinearLayout.LayoutParams(dp(40), dp(40)))
                })
                .setNegativeButton(android.R.string.cancel) { _, _ ->
                    externenImportVerwerfen()
                }
                .setOnCancelListener { externenImportVerwerfen() }
                .sitzungDialogAnzeigen()
        }, 350L)
    }

    private fun externenImportVerwerfen() {
        val serie = externerImport
        if (serie?.kameraAufnahme == true) kameraAufraeumen()
        externerImport = null
        importArbeitBeenden()
        externerImportFehler = null
        // Cancelling a remote provider call may wait on Binder.
        if (serie?.aktiv == true) Thread { serie.signal.cancel() }.start()
        externerImportDialog?.dismiss()
        externerImportDialog = null
        if (entsperrt && appImVordergrund && archivExternVeraendert.compareAndSet(true, false)) archivAenderungEinlesen()
    }

    private fun externenImportFortsetzen() {
        if (!entsperrt || !appImVordergrund || isFinishing || isDestroyed) return
        externerImportFehler?.let {
            externerImportFehler = null
            meldung(getString(it))
        }
        scanFehler?.let {
            scanFehler = null
            scanFehlerAnzeigen(it)
            return
        }
        val serie = externerImport ?: run { scanFortsetzen(); return }
        if (serie.aktiv) return
        if (serie.position == serie.quellen.size) {
            externenImportAbschliessen(serie)
            return
        }
        serie.aktiv = true
        importArbeitAnzeigen(serie)
        val quelle = serie.quellen[serie.position++]
        val context = applicationContext
        val standard = getString(R.string.external_import_default_name)
        val auftrag = Runnable {
            if (serie.signal.isCanceled) return@Runnable
            val mappen = runCatching { UnterlagenMappen(context).laden() }.getOrDefault(mutableListOf())
            val ergebnis = runCatching {
                ExternerImport.laden(context.contentResolver, quelle, serie.signal, standard, ::bildZuPdf,
                    { uris, signal -> scanSeitenZuPdf(uris, signal) }) { pdf ->
                    importVorschau(pdf, quelle.erwarteteSeiten)
                }
            }
            val datei = ergebnis.getOrNull()
            if (quelle.scan) importDiagnose(if (datei != null) "capture.preview_ready" else when (
                (ergebnis.exceptionOrNull() as? ExternerImport.Ungueltig)?.grund
            ) {
                ExternerImport.Grund.FORMAT -> "capture.format_rejected"
                ExternerImport.Grund.BESCHAEDIGT -> "capture.invalid_content"
                ExternerImport.Grund.ZU_GROSS -> "capture.size_limit"
                null -> "capture.read_failed"
            })
            runOnUiThread {
                if (externerImport !== serie || !entsperrt || !appImVordergrund || isFinishing || isDestroyed) {
                    datei?.freigeben()
                    return@runOnUiThread
                }
                if (serie.kameraAufnahme) kameraAufraeumen()
                importArbeitBeenden()
                when {
                    datei == null -> {
                        serie.fehler++
                        val problem = (ergebnis.exceptionOrNull() as? ExternerImport.Ungueltig)?.grund
                        serie.letzterFehler = when (problem) {
                            ExternerImport.Grund.FORMAT -> R.string.import_format_unsupported
                            ExternerImport.Grund.BESCHAEDIGT -> R.string.import_file_damaged
                            ExternerImport.Grund.ZU_GROSS -> R.string.import_file_too_large
                            null -> R.string.import_source_unavailable
                        }
                        serie.aktiv = false
                        externenImportFortsetzen()
                    }
                    else -> externenImportAnzeigen(serie, datei, standard, mappen)
                }
            }
        }
        try {
            externerImportArbeiter.execute(auftrag)
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            serie.fehler += serie.quellen.size - serie.position + 1
            externenImportAbschliessen(serie)
        }
    }

    private fun importVorschau(pdf: ByteArray, erwarteteSeiten: Int? = null): Bitmap = familienPdfRenderer(pdf).use { renderer ->
        require(renderer.pageCount in 1..500)
        require(erwarteteSeiten == null || renderer.pageCount == erwarteteSeiten)
        renderer.openPage(0).use(::importVorschaubild)
    }

    private fun importVorschaubild(seite: android.graphics.pdf.PdfRenderer.Page): Bitmap {
        val faktor = minOf(1f, 630f / maxOf(seite.width, seite.height).coerceAtLeast(1))
        return Bitmap.createBitmap((seite.width * faktor).toInt().coerceAtLeast(1),
            (seite.height * faktor).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { bitmap ->
            try {
                bitmap.eraseColor(Color.WHITE)
                val matrix = android.graphics.Matrix().apply { setScale(faktor, faktor) }
                seite.render(bitmap, null, matrix, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            } catch (e: Exception) {
                bitmap.recycle()
                throw e
            }
        }
    }

    private fun emailOriginalDatei(id: String): File {
        require(FamilienArchivAustausch.gueltig(id))
        return File(File(filesDir, "email_originale"), "$id.eml.gcm")
    }

    private fun emailOriginalAad(id: String) = "email-original-v1:$id".toByteArray()

    private val emailVerbindungen by lazy { ArchivEinstellungen(this, "email_verbindungen") }

    private fun emailDetailsAnzeigen(id: String) {
        val generation = ocrGeneration
        archivArbeiter.execute {
            val verbunden = runCatching { emailVerbindungen.lesen(id).orEmpty().split(',').toSet() }.getOrDefault(emptySet())
            val eml = emailOriginalDatei(id).isFile
            runOnUiThread {
                if (generation != ocrGeneration || !entsperrt || !appImVordergrund || dokumente.none { it.first == id }) return@runOnUiThread
                val anhaenge = dokumente.filter { it.first in verbunden }
                if (anhaenge.isEmpty() && !eml) {
                    meldung(getString(R.string.email_no_related))
                    return@runOnUiThread
                }
                val optionen = anhaenge.map { it.second } + if (eml) listOf(getString(R.string.email_export)) else emptyList()
                assistentFenster.zeigen(AlertDialog.Builder(this).setTitle(R.string.email_related)
                    .setItems(optionen.toTypedArray()) { _, index ->
                        if (!entsperrt || !appImVordergrund) return@setItems
                        val anhang = anhaenge.getOrNull(index)
                        if (anhang != null) dokumentOeffnen(anhang.first)
                        else {
                            emailExportId = id
                            runCatching {
                                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    type = "message/rfc822"
                                    putExtra(Intent.EXTRA_TITLE, "Original.eml")
                                }, emailExportAnfrage)
                            }.onFailure {
                                emailExportId = null
                                meldung(getString(R.string.email_export_failed))
                            }
                        }
                    }.setNegativeButton(android.R.string.cancel, null).create())
            }
        }
    }

    private fun emailOriginalExportieren(id: String, uri: android.net.Uri) {
        val generation = ocrGeneration
        archivArbeiter.execute {
            if (generation != ocrGeneration) return@execute
            val gespeichert = runCatching {
                val bytes = ArchivKryptografie.entschluesseln(
                    android.util.AtomicFile(emailOriginalDatei(id)).readFully(), schluesselHolen(false), emailOriginalAad(id))
                try {
                    check(generation == ocrGeneration)
                    checkNotNull(contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                } finally { bytes.fill(0) }
            }.isSuccess
            runOnUiThread {
                if (generation == ocrGeneration && entsperrt && appImVordergrund)
                    meldung(getString(if (gespeichert) R.string.email_exported else R.string.email_export_failed))
            }
        }
    }

    private fun gespeicherteImporteZuordnen(mappe: UnterlagenMappe, ids: List<String>, ziel: ImportZiel?) {
        val punkt = ziel?.punkt?.takeIf { ziel.mappe == mappe.id }
        if (punkt != null) check(mappe.checklistenpunkte().any { it.schluessel == punkt })
        for (id in ids) {
            if (punkt != null) mappe.nachweisHinzufuegen(punkt, id)
            else if (id !in mappe.dokumentIds) mappe.dokumentIds.add(id)
        }
    }

    private fun externenImportAbschliessen(serie: ExterneImportSerie) {
        if (externerImport !== serie) return
        importArbeitBeenden()
        externerImport = null
        if (archivExternVeraendert.compareAndSet(true, false)) archivAenderungEinlesen()
        serie.analysierteAnforderung?.let { mappe ->
            if (mappe.checklistenpunkte().isEmpty()) meldung(getString(R.string.request_no_requirements))
            mappenMitTextAnzeigen(mappe.id)
            return
        }
        AlertDialog.Builder(this).setTitle(R.string.external_import_title)
            .setMessage(getString(R.string.external_import_summary, serie.gespeichert,
                serie.doppelt, serie.fehler, serie.uebersprungen) +
                (serie.letzterFehler?.let { "\n\n" + getString(it) } ?: ""))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                serie.checklistenZiel?.mappe?.let { id ->
                    if (entsperrt && appImVordergrund) {
                        val quelle = serie.anforderungId
                        if (quelle != null) archivAnforderungAnalysieren(quelle, id)
                        else archivAenderungEinlesen { mappenMitTextAnzeigen(id) }
                    }
                }
            }.create().apply {
                externerImportDialog = this
                setOnDismissListener { if (externerImportDialog === this) externerImportDialog = null }
                if (!DemoProfil.aktiv) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                show()
            }
    }

    private fun externenImportAnzeigen(
        serie: ExterneImportSerie, datei: ExternerImport.Datei, standard: String, mappen: List<UnterlagenMappe>
    ) {
        val ordner = UnterlagenMappen(this)
        val ziele = kategorien.filter { it != mappenImportKategorie }.ifEmpty { listOf("Allgemein") }
        val vorschlag = DokumentTypErkennung.erkennen(datei.name)
        val vorgeschlagen = ziele.indexOfFirst { vorschlag != null && DokumentTypErkennung.erkennen(it) == vorschlag }
        val inhalt = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(12))
        }
        val vorschau = android.widget.ImageView(this).apply {
            setImageBitmap(datei.vorschau)
            contentDescription = getString(R.string.external_import_preview)
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        }
        inhalt.addView(vorschau, LinearLayout.LayoutParams(-1, dp(192)))
        val name = EditText(this).apply {
            hint = getString(R.string.external_import_name)
            setSingleLine(true)
            filters = arrayOf(android.text.InputFilter.LengthFilter(200))
            setText(datei.name)
        }
        inhalt.addView(name)
        fun picker(label: Int, werte: List<String>): android.widget.Spinner {
            val titel = TextView(this).apply { setText(label) }
            titel.id = View.generateViewId()
            inhalt.addView(titel)
            return android.widget.Spinner(this).apply {
                id = View.generateViewId()
                titel.labelFor = id
                minimumHeight = dp(48)
                adapter = android.widget.ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item, werte)
                    .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
                inhalt.addView(this)
            }
        }
        val kategorie = picker(R.string.external_import_category, ziele.map(::kategorieAnzeigename))
        kategorie.setSelection(ziele.indexOf(serie.anhangKategorie).takeIf { it >= 0 } ?:
            vorgeschlagen.takeIf { it >= 0 } ?: ziele.indexOf("Allgemein").coerceAtLeast(0))
        val gebundeneMappe = serie.checklistenZiel?.takeIf { serie.anforderung || it.punkt != null }?.mappe
        val mappe = picker(R.string.external_import_folder, listOf(getString(R.string.external_import_no_folder)) + mappen.map { it.name })
        mappe.setSelection(mappen.indexOfFirst { it.id == (gebundeneMappe ?: serie.anhangMappe) } + 1)
        if (gebundeneMappe != null) mappe.isEnabled = false
        val nurMappe = if (!serie.anforderung && serie.checklistenZiel?.mappe != null) {
            android.widget.CheckBox(this).apply {
                setText(R.string.folder_only_document)
                isChecked = serie.anhangKategorie == null
                kategorie.isEnabled = !isChecked
                setOnCheckedChangeListener { _, gewaehlt -> kategorie.isEnabled = !gewaehlt }
                inhalt.addView(this)
            }
        } else null
        val notiz = importNotizEingabe(inhalt)
        val archivieren = if (serie.anforderung) android.widget.CheckBox(this).apply {
            setText(R.string.request_keep_in_archive)
            kategorie.isEnabled = false
            notiz.isEnabled = false
            inhalt.addView(this, 0)
        } else null
        val analyseFortschritt = if (archivieren != null) AssistentArbeitsanzeige(this).also {
            it.layout.visibility = View.GONE
            inhalt.addView(it.layout, 1)
        } else null
        var weiter = false
        var speichert = false
        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.external_import_progress, serie.position, serie.quellen.size))
            .setView(ScrollView(this).apply { addView(inhalt) })
            .setNegativeButton(R.string.external_import_cancel, null)
            .setNeutralButton(R.string.external_import_skip) { _, _ -> serie.uebersprungen++; weiter = true }
            .setPositiveButton(if (archivieren == null) R.string.external_import_save else R.string.request_analyse, null)
            .create()
        externerImportDialog = dialog
        dialog.setOnDismissListener {
            if (externerImportDialog === dialog) externerImportDialog = null
            vorschau.setImageDrawable(null)
            if (speichert) return@setOnDismissListener
            datei.freigeben()
            if (externerImport === serie) {
                serie.aktiv = false
                if (weiter) externenImportFortsetzen() else {
                    serie.uebersprungen += serie.quellen.size - serie.position + 1
                    externenImportAbschliessen(serie)
                }
            }
        }
        if (!DemoProfil.aktiv) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.sitzungDialogAnzeigen()
        archivieren?.setOnCheckedChangeListener { _, gewaehlt ->
            kategorie.isEnabled = gewaehlt
            notiz.isEnabled = gewaehlt
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(
                if (gewaehlt) R.string.external_import_save else R.string.request_analyse)
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (!entsperrt || !appImVordergrund || externerImport !== serie) {
                dialog.dismiss()
                return@setOnClickListener
            }
            val eingabe = name.text.toString().trim()
            if (!FamilienArchivAustausch.gueltigerTitel(eingabe) ||
                eingabe.none { it.isLetterOrDigit() } ||
                eingabe.any { Character.getType(it) == Character.FORMAT.toInt() }) {
                name.error = getString(R.string.external_import_invalid_name)
                return@setOnClickListener
            }
            val zielMappe = gebundeneMappe ?: mappen.getOrNull(mappe.selectedItemPosition - 1)?.id
            val nurInMappeSpeichern = nurMappe?.isChecked == true
            if (nurInMappeSpeichern && zielMappe == null) {
                meldung(getString(R.string.folder_only_requires_folder))
                return@setOnClickListener
            }
            val zielKategorie = if (nurInMappeSpeichern) MappenImportRegeln.OHNE_KATEGORIE
                else ziele[kategorie.selectedItemPosition]
            val titel = ExternerImport.dateiname(eingabe, standard)
            val generation = ocrGeneration
            val notizText = notiz.text.toString().trim()
            val nurAnalyse = archivieren?.isChecked == false
            if (speichert) return@setOnClickListener
            speichert = true
            dialog.setCancelable(false)
            listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)
                .forEach { dialog.getButton(it).isEnabled = false }
            if (nurAnalyse) {
                analyseFortschritt?.layout?.visibility = View.VISIBLE
                analyseFortschritt?.phase(R.string.request_analyse)
            }
            duplikatArbeiter.execute {
                fun pruefen() {
                    serie.signal.throwIfCanceled()
                    check(generation == ocrGeneration && appImVordergrund)
                }
                var mappenFehler = false
                var wiederverwendet = false
                var analysierteMappe: UnterlagenMappe? = null
                val gespeichert = runCatching {
                    pruefen()
                    if (nurAnalyse) {
                        analysierteMappe = checkNotNull(Anforderungsschreiben.ausPdf(
                            this, checkNotNull(zielMappe), null, datei.pdf,
                            phase = { phase -> runOnUiThread {
                                if (dialog.isShowing && externerImport === serie && generation == ocrGeneration)
                                    analyseFortschritt?.phase(phase.anzeige())
                            } },
                            pruefen = ::pruefen))
                        return@runCatching null
                    }
                    val aktuell = if (zielMappe == null) emptyList() else ordner.laden()
                    val zuordnung = aktuell.firstOrNull { it.id == zielMappe }
                    check(zielMappe == null || zuordnung != null)
                    val id = archivImportSchreiben(titel, datei.pdf, zielKategorie, datei.id,
                        wiederverwendet = { wiederverwendet = true }, vorhandenesVerknuepfen = serie.checklistenZiel != null, pruefen = ::pruefen)
                    if (id != null) {
                        archivExternVeraendert.set(true)
                        if (!wiederverwendet && notizText.isNotEmpty()) runCatching { check(importNotizen.speichern(id, notizText)) }
                    }
                    if (id != null && zuordnung != null) mappenFehler = runCatching {
                        check(ordner.importZuordnen(zuordnung.id, { mappe ->
                            gespeicherteImporteZuordnen(mappe, listOf(id), serie.checklistenZiel)
                        }) {
                            // Persist an independent archive copy until the folder link has committed.
                            if (nurInMappeSpeichern && !wiederverwendet)
                                check(dokumentKategorien.speichern(id, MappenImportRegeln.NUR_MAPPE))
                        })
                    }.isFailure
                    id
                }
                runOnUiThread {
                    if (externerImport !== serie || !entsperrt || !appImVordergrund || !dialog.isShowing) {
                        datei.freigeben()
                        return@runOnUiThread
                    }
                    speichert = false
                    if (nurAnalyse) {
                        if (gespeichert.isSuccess) {
                            serie.analysierteAnforderung = analysierteMappe
                            weiter = true
                            dialog.dismiss()
                        } else {
                            analyseFortschritt?.fertig(if (gespeichert.exceptionOrNull() is Anforderungsschreiben.ArchivGeaendert)
                                R.string.ocr_loading_archive else R.string.request_read_failed)
                            dialog.setCancelable(true)
                            listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)
                                .forEach { dialog.getButton(it).isEnabled = true }
                        }
                        return@runOnUiThread
                    }
                    importDiagnose(if (gespeichert.isFailure) "capture.archive_failed" else if (gespeichert.getOrNull() == null) "capture.archive_declined" else "capture.archive_committed")
                    if (gespeichert.isFailure) {
                        dialog.setCancelable(true)
                        listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)
                            .forEach { dialog.getButton(it).isEnabled = true }
                        val diagnose = serie.scanDiagnose
                        if (diagnose != null) {
                            diagnose.phase = ScanDiagnose.Phase.ARCHIV
                            diagnose.archiv = "fehler"
                            diagnose.teil = ScanDiagnose.Teil.ARCHIVE_WRITE
                            scanFehlerAnzeigen(diagnose.bericht(gespeichert.exceptionOrNull()))
                        } else meldung(getString(R.string.import_save_failed_retry))
                        return@runOnUiThread
                    } else {
                        val id = gespeichert.getOrNull()
                        if (id == null) serie.doppelt++ else {
                            serie.gespeichert++
                            serie.scanDiagnose?.archiv = "ok"
                            if (serie.anforderung && !mappenFehler) serie.anforderungId = id
                            else if (!wiederverwendet && !ocrDatei(id).isFile) importOcrEinreihen(id)
                        }
                    }
                    if (mappenFehler) meldung(getString(R.string.external_import_folder_failed))
                    weiter = true
                    dialog.dismiss()
                }
            }
        }
    }

    private fun familienLinkMerken(eingang: android.content.Intent?) {
        if (eingang?.action != android.content.Intent.ACTION_VIEW) return
        familienLinkAusstehend = eingang.dataString?.let { FamilienTestLink.lesen(it) }
        eingang.data = null
    }

    private fun demoAnsicht(ziel: String) {
        if (!DemoProfil.aktiv || !entsperrt || !appImVordergrund) return
        sitzungDialoge.toList().forEach { it.dismiss() }
        assistentFenster.schliessen()
        startseiteAnzeigen(plusVorschau = ziel == "plus-start")
        when (ziel) {
            "archiv" -> dokumentenAnsichtAnzeigen("Alle Kategorien")
            "scan" -> importMenue()
            "suche" -> assistentStarten()
            "mappe" -> mappenMitTextAnzeigen(DemoProfil.MAPPE)
            "anforderung" -> unterlagenZusammenstellenStarten()
            "familie" -> familienTestAnzeigen()
            "eingang" -> familienGeteiltAnzeigen()
            "mitglieder" -> familienMehrgeraeteAnzeigen()
            "freigaben" -> familienFreigabenZentral()
            "regeln" -> familienNamen().keys.firstOrNull()?.let { peer ->
                val navigation = FamilienFreigabeAnzeige.Navigation()
                navigation.details[peer] = FamilienFreigabeAnzeige.Zustand().apply {
                    offeneRegeln.add(FamilienBerechtigungen.Bereich.KATEGORIE to "Immobilien")
                }
                familienArchivRegelnAnzeigen(peer, navigation = navigation)
            }
            "hintergrund" -> familienHintergrundAnzeigen()
            "plus" -> familienPlusAnzeigen()
            "sicherung" -> DemoProfil.sicherungAnzeigen(this)
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (DemoProfil.aktiv) {
            intent.getStringExtra("demo_screen")?.let(::demoAnsicht)
            return
        }
        if (externerIntentMerken(intent)) {
            if (entsperrt) externenImportFortsetzen() else sperrbildschirmAnzeigen()
        } else {
            familienLinkMerken(intent)
            familienLinkAnzeigen()
        }
    }

    private fun familienLinkAnzeigen() {
        if (!entsperrt || !appImVordergrund || familienLinkAusstehend == null) return
        val code = familienLinkAusstehend ?: return
        familienLinkAusstehend = null
        if (!familienArchivTestVerfuegbar) {
            familienPlusAnzeigen()
            return
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Familieneinladung erhalten")
            .setMessage("Nur im selben WLAN. Bei weiteren Familiengeräten auf beiden Seiten die Aufnahme bestätigen.")
            .setPositiveButton("Archiv verbinden") { _, _ -> familienBeitreten(code, weitereAufnahme = FamilienGeraeteVertrauen(this).bestaetigtePeers().isNotEmpty()) }
            .setNeutralButton("Weiteres Gerät aufnehmen") { _, _ ->
                familienBeitreten(code, weitereAufnahme = true)
            }
        dialog.setNegativeButton(android.R.string.cancel, null)
        familienDialog = dialog.familienSicherAnzeigen()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        importZiel?.let { ziel ->
            outState.putBundle("aufnahme_ziel", Bundle().apply {
                putString("kategorie", ziel.kategorie)
                putString("mappe", ziel.mappe)
                putString("punkt", ziel.punkt)
                putBoolean("anforderung", ziel.anforderung)
            })
        }
        outState.putString("aufnahme_datei", kameraDatei)
        sicherung.vorgemerkteWiederherstellung()?.let { outState.putString("sicherungsdatei_auswahl", it) }
    }

    override fun onRetainNonConfigurationInstance(): Any? = aktiverScan

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.getString("sicherungsdatei_auswahl")?.let { sicherung.vorgemerkteWiederherstellung(it) }
        aktiverScan = lastNonConfigurationInstance as? AktiverScan
        aktiverScan?.let(::scanBeobachten)
        importZiel = savedInstanceState?.getBundle("aufnahme_ziel")?.let {
            ImportZiel(it.getString("kategorie"), it.getString("mappe"), it.getString("punkt"), it.getBoolean("anforderung"))
        }
        kameraDatei = savedInstanceState?.getString("aufnahme_datei")?.takeIf(::gueltigeKameraDatei)
        File(cacheDir, "kamera").listFiles()?.filter { it.name != kameraDatei }?.forEach { it.delete() }
        TemporaerePdfFreigabe.beimStart(this)
        FamilienGrossTransfer.beimStart(this)
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                onBackPressed()
            }
        }
        cacheDir.listFiles()?.filter { it.isFile && it.name.startsWith("familien-test-") && it.name.endsWith(".pdf") }?.forEach { it.delete() }
        if (!DemoProfil.aktiv && savedInstanceState == null && !externerIntentMerken(intent)) familienLinkMerken(intent)
        Thread { OcrHilfe.alteTempDateienEntfernen(applicationContext) }.start()
        if (!DemoProfil.aktiv) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        androidx.core.content.ContextCompat.registerReceiver(this, bildschirmAus,
            android.content.IntentFilter(Intent.ACTION_SCREEN_OFF),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        archivAenderungen.registerOnSharedPreferenceChangeListener(archivAenderungsListener)
        sperrbildschirmAnzeigen()
    }

    override fun onDestroy() {
        if (familienGrossEmpfang != null) familienAbbrechen(empfangBehalten = true)
        mappenZipExport.schliessen()
        geraetewechsel.sperren()
        plusHintergrundPruefung?.close()
        plusHintergrundPruefung = null
        plusWerbung.freigeben(false)
        unregisterReceiver(bildschirmAus)
        sperrHandler.removeCallbacks(sperrAuftrag)
        assistentFenster.schliessen()
        OcrHintergrundDienst.lokal(this, false)
        if (OcrHintergrundDienst.beobachter === ocrBeobachter) {
            OcrHintergrundDienst.beobachter = null
            OcrHintergrundDienst.hinweis = null
        }
        externenImportVerwerfen()
        val anmeldung = biometrieAnmeldung
        biometrieAnmeldung = null
        anmeldung?.cancel()
        bestaetigteAnmeldung = null
        archivAenderungen.unregisterOnSharedPreferenceChangeListener(archivAenderungsListener)
        familienExport?.fill(0)
        familienExport = null
        if (!isChangingConfigurations) aktiverScan?.uebergabe?.schliessen()
        aktiverScan = null
        archivSucheAbbrechen()
        archivSuchArbeiter.shutdownNow()
        archivArbeiter.shutdownNow()
        duplikatArbeiter.shutdownNow()
        super.onDestroy()
    }

    private var plusHintergrundPruefung: PlusPlayPreis? = null
    private var plusZuletztGeprueft = -1L
    private var plusStartangebot: View? = null
    private var plusPreisStartseite: String? = null
    private val plusWerbung by lazy { PlusTestWerbung(this) }

    private fun plusPruefen() {
        if (FamilienLizenzBuild.geraetetestErlaubt(this) || plusHintergrundPruefung != null) return
        val jetzt = android.os.SystemClock.elapsedRealtime()
        val testanzeigen = resources.getBoolean(R.bool.dp_testanzeigen)
        if (!testanzeigen && plusZuletztGeprueft >= 0L && jetzt - plusZuletztGeprueft < 60_000L) return
        if (testanzeigen) plusWerbung.freigeben(false)
        if (!PlusPruefdienst(this).erneuerungFaellig()) {
            plusStartangebot?.visibility = View.GONE
            plusWerbung.freigeben(false)
            return
        }
        val play = PlusPlayPreis(this) { zustand ->
            if (zustand != PlusPlayPreis.Zustand.PRUEFT) {
                plusHintergrundPruefung?.close()
                plusHintergrundPruefung = null
                plusStartangebot?.visibility = if (familienArchivTestVerfuegbar) View.GONE else View.VISIBLE
                plusWerbung.freigeben(zustand == PlusPlayPreis.Zustand.FREI)
            }
        }
        if (!play.konfiguriert && !testanzeigen) {
            play.close()
            return
        }
        plusHintergrundPruefung = play
        plusZuletztGeprueft = jetzt
        if (play.konfiguriert) play.wiederherstellen() else play.testWerbungPruefen()
    }

    override fun onResume() {
        super.onResume()
        appImVordergrund = true
        FamilienEmpfangDienst.archivUi(this)
        if (DemoProfil.aktiv) {
            if (!entsperrt) anmeldungErfolgreich()
            return
        }
        plusPruefen()
        plusWerbung.imVordergrund(true)
        OcrHintergrundDienst.beobachter = ocrBeobachter
        OcrHintergrundDienst.hinweis = { if (entsperrt && appImVordergrund) meldung(getString(it)) }
        familienTeilen = false
        if (entsperrt && (AppSperre.fristAbgelaufen(android.os.SystemClock.elapsedRealtime(), sperrfrist) ||
                AppSperre.anmeldung(this).beiGeraetesperre && AppSperre.geraetGesperrt(this))) lokalesArchivSperren()
        sperrfrist = null
        sperrHandler.removeCallbacks(sperrAuftrag)
        familienAktivierungAnzeigen()
        familienLinkAnzeigen()
        if (entsperrt && archivExternVeraendert.compareAndSet(true, false)) archivAenderungEinlesen()
        if (!AppSperre.geraetGeschuetzt(this)) {
            bestaetigteAnmeldung = null
            FamilienHintergrundDienst.beenden(this)
            OcrHintergrundDienst.hintergrundBeenden()
            if (entsperrt) lokalesArchivSperren() else sperrbildschirmAnzeigen()
        } else if (!entsperrt && !pinAnmeldungLaeuft && biometrieAnmeldung == null) {
            sperrbildschirmAnzeigen()
            val aktion = bestaetigteAnmeldung
            bestaetigteAnmeldung = null
            if (aktion != null) aktion()
            else if (!automatischeAnmeldungVersucht && AppSperre.anmeldung(this).automatisch &&
                !AppSperre.geraetGesperrt(this)) anmeldungStarten(AppSperre.methode(this))
        }
        if (entsperrt) {
            val aktion = bestaetigteAnmeldung
            bestaetigteAnmeldung = null
            aktion?.invoke()
        }
        externenImportFortsetzen()
        if (!ocrAkkuBeobachtet) {
            val filter = android.content.IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            androidx.core.content.ContextCompat.registerReceiver(this, ocrAkkuBeobachter, filter,
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
            ocrAkkuBeobachtet = true
        }
        if (entsperrt && familienGeteiltSeite && familienPilot == null) familienGeteiltAnzeigen()
        ocrNaechstenStarten()
        sicherung.fortsetzen()
        geraetewechsel.zurueck()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        plusWerbung.fensterFokusGeaendert()
    }

    override fun onPause() {
        plusWerbung.imVordergrund(false)
        super.onPause()
    }

    override fun onStop() {
        mappenZipExport.archivVerlassen()
        geraetewechsel.beenden()
        super.onStop()
        if (familienGeteiltSeite && familienGrossEmpfang?.aktiv() != true) familienDialog?.dismiss()
        sicherung.unterbrechen()
        archivSucheAbbrechen()
        if (::archivSuchAnzeige.isInitialized && archivSuchAnzeige.visibility == View.VISIBLE) {
            archivSuchAnzeige.visibility = View.GONE
            anzahlAnzeige.setText(R.string.archiv_suche_abgebrochen)
        }
        if (!pinAnmeldungLaeuft && biometrieAnmeldung == null && !archivVorbereitung)
            automatischeAnmeldungVersucht = false
        appImVordergrund = false
        assistentFenster.schliessen()
        OcrHintergrundDienst.lokal(this, false)
        if (OcrHintergrundDienst.beobachter === ocrBeobachter) {
            OcrHintergrundDienst.beobachter = null
            OcrHintergrundDienst.hinweis = null
        }
        if (ocrAkkuBeobachtet) {
            unregisterReceiver(ocrAkkuBeobachter)
            ocrAkkuBeobachtet = false
        }
        if (externerImport?.aktiv == true || externerImportDialog != null) externenImportVerwerfen()
        familienSuchtext = ""
        familienArchivNavigation = null
        familienZuletzt.clear()
        familienEmpfangBeenden()
        if (!familienTeilen && familienGrossEmpfang?.aktiv() != true) familienAbbrechen("APP-BACKGROUND")

        if (entsperrt) {
            val minuten = AppSperre.anmeldung(this).minuten
            if (minuten == 0) lokalesArchivSperren(pinErhalten = pinAnmeldungLaeuft)
            else {
                sperrfrist = android.os.SystemClock.elapsedRealtime() + minuten * 60_000L
                sperrHandler.postDelayed(sperrAuftrag, minuten * 60_000L)
            }
        } else if (archivVorbereitung) {
            ++ocrGeneration
            archivVorbereitung = false
        }
    }

    private fun sperrbildschirmAnzeigen() {
        archivSucheAbbrechen()
        val dunkel = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val hintergrundFarbe = if (dunkel) 0xFF081A32.toInt() else 0xFFF0F7FA.toInt()
        val panel = if (dunkel) 0xFF102C49.toInt() else Color.WHITE
        val titelFarbe = if (dunkel) Color.WHITE else 0xFF0B2645.toInt()
        val textFarbe = if (dunkel) 0xFFC7DAEB.toInt() else 0xFF355673.toInt()
        val akzent = if (dunkel) 0xFF6DE7D6.toInt() else 0xFF076B65.toInt()
        val layout = grundLayout().apply {
            setBackgroundColor(hintergrundFarbe)
            gravity = Gravity.CENTER
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val rahmen = android.widget.FrameLayout(this).apply {
            setPadding(dp(4), dp(12), dp(4), dp(12))
        }
        val breite = minOf(dp(440), (resources.displayMetrics.widthPixels - dp(72)).coerceAtLeast(dp(192)))
        val karte = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = hintergrund(panel, 24f)
            setPadding(dp(20), dp(24), dp(20), dp(20))
        }
        rahmen.addView(karte, android.widget.FrameLayout.LayoutParams(breite, -2, Gravity.CENTER))
        scroll.addView(rahmen)
        layout.addView(scroll, LinearLayout.LayoutParams(-1, -1))

        fun text(res: Int, groesse: Float, farbe: Int, fett: Boolean = false, abstand: Int = 8) =
            TextView(this).apply {
                setText(res)
                textSize = groesse
                setTextColor(farbe)
                gravity = Gravity.CENTER
                if (fett) setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(abstand), 0, dp(4))
                karte.addView(this, LinearLayout.LayoutParams(-1, -2))
            }

        fun knopf(label: Int, primaer: Boolean, aktion: () -> Unit) {
            karte.addView(Button(this).apply {
                setText(label)
                isAllCaps = false
                textSize = 16f
                minimumHeight = dp(52)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setTextColor(if (primaer) 0xFF082337.toInt() else akzent)
                background = hintergrund(if (primaer) 0xFF6DE7D6.toInt() else panel, 14f)
                setOnClickListener { aktion() }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (primaer) 16 else 4) })
        }

        karte.addView(markensymbol(), LinearLayout.LayoutParams(dp(76), dp(76)))
        text(R.string.app_name, 25f, titelFarbe, fett = true)
        text(R.string.lock_tagline, 14f, textFarbe, abstand = 2)
        text(R.string.lock_protected_title, 21f, titelFarbe, fett = true, abstand = 18)
        if (!AppSperre.geraetGeschuetzt(this)) {
            text(R.string.lock_no_device_security, 16f, textFarbe)
            knopf(R.string.lock_configure_device, true) {
                runCatching { startActivity(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)) }
                    .onFailure { sperrHinweis = R.string.lock_open_settings_manually; sperrbildschirmAnzeigen() }
            }
        } else {
            val methode = AppSperre.methode(this)
            val biometrie = methode != AppSperre.Methode.GERAET && AppSperre.biometrieBereit(this)
            text(if (biometrie) R.string.lock_method_biometric_icon else R.string.lock_method_device_icon, 15f, akzent)
            knopf(R.string.lock_unlock, true) { anmeldungStarten(if (biometrie) methode else AppSperre.Methode.GERAET) }
            if (biometrie) knopf(R.string.lock_use_device, false) { anmeldungStarten(AppSperre.Methode.GERAET) }
        }
        if (externerImport != null) text(R.string.external_import_unlock, 14f, textFarbe)
        sperrHinweis?.let { text(it, 14f, textFarbe).accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        setContentView(layout)
    }

    private fun lokalesArchivSperren(pinErhalten: Boolean = false) {
        mappenZipExport.archivVerlassen()
        geraetewechsel.beenden()
        sicherung.unterbrechen()
        entsperrt = false
        val dialoge = sitzungDialoge.toList()
        sitzungDialoge.clear()
        dialoge.forEach { it.dismiss() }
        sperrHandler.removeCallbacks(sperrAuftrag)
        sperrfrist = null
        if (!pinErhalten) {
            anmeldungAenderung = null
            bestaetigteAnmeldung = null
            pinAnmeldungLaeuft = false
            methodeNachBestaetigung = null
        }
        val signal = biometrieAnmeldung
        biometrieAnmeldung = null
        signal?.cancel()
        assistentFenster.schliessen()
        OcrHintergrundDienst.lokal(this, false)
        externenImportVerwerfen()
        entsperrt = false
        startseiteAktiv = true
        familienSeite = false
        familienGeteiltSeite = false
        familienArchivNavigation = null
        familienSuchtext = ""
        familienZuletzt.clear()
        familienEmpfangBeenden()
        familienAbbrechen("APP-LOCKED", empfangBehalten = true)
        familienExport?.fill(0)
        familienExport = null
        ausstehendesErgebnis = null
        emailExportId = null
        ++ocrGeneration
        if (::dokumentenListe.isInitialized) dokumentenListe.adapter = null
        dokumente.clear()
        kategorien.clear()
        kategorieCache.clear()
        ocrBekannteIds.clear()
        ocrBedarfAktion = null
        ocrIndexLaedt = false
        archivVorbereitung = false
        ocrTexte.clear()
        sperrbildschirmAnzeigen()
    }

    private fun anmeldungStarten(methode: AppSperre.Methode, neueMethode: AppSperre.Methode? = null, aenderung: AppSperre.Anmeldung? = null) {
        if (!appImVordergrund || archivVorbereitung || pinAnmeldungLaeuft || biometrieAnmeldung != null ||
            entsperrt != (neueMethode != null || aenderung != null)) return
        automatischeAnmeldungVersucht = true
        sperrHinweis = null
        if (!AppSperre.geraetGeschuetzt(this)) {
            FamilienHintergrundDienst.beenden(this)
            lokalesArchivSperren()
            return
        }
        val gestartet = runCatching {
            if (methode != AppSperre.Methode.GERAET && Build.VERSION.SDK_INT >= 30 && AppSperre.biometrieBereit(this)) {
                val signal = android.os.CancellationSignal()
                biometrieAnmeldung = signal
                AppSperre.biometrischerDialog(this, signal, methode == AppSperre.Methode.STANDARD,
                    beiErfolg = {
                        if (biometrieAnmeldung === signal) {
                            biometrieAnmeldung = null
                            anmeldungErfolgreich()
                        }
                    },
                    beiAbbruch = {
                        if (biometrieAnmeldung === signal) {
                            biometrieAnmeldung = null
                            externenImportVerwerfen()
                            sperrHinweis = R.string.lock_auth_cancelled
                            if (appImVordergrund && !entsperrt) sperrbildschirmAnzeigen()
                        }
                    })
                true
            } else {
                pinAnmeldungLaeuft = true
                methodeNachBestaetigung = neueMethode
                anmeldungAenderung = aenderung
                AppSperre.geraeteDialog(this)
            }
        }.getOrDefault(false)
        if (!gestartet) {
            biometrieAnmeldung = null
            pinAnmeldungLaeuft = false
            methodeNachBestaetigung = null
            anmeldungAenderung = null
            sperrHinweis = R.string.lock_auth_unavailable
            if (entsperrt) meldung(getString(R.string.lock_auth_unavailable)) else sperrbildschirmAnzeigen()
        }
    }

    private fun anmeldungErfolgreich(neueMethode: AppSperre.Methode? = null, aenderung: AppSperre.Anmeldung? = null) {
        if (!appImVordergrund || !DemoProfil.aktiv && !AppSperre.geraetGeschuetzt(this)) return
        if (neueMethode != null || aenderung != null) {
            if (aenderung == null) entsperrungAnwenden(neueMethode)
            else {
                val gespeichert = AppSperre.speichern(this, aenderung)
                if (gespeichert) {
                    FamilienHintergrundDienst.beenden(this)
                    OcrHintergrundDienst.hintergrundBeenden()
                }
                sperrHinweis = if (gespeichert) R.string.lock_method_saved else R.string.lock_save_failed
                lokalesArchivSperren()
            }
            return
        }
        if (archivVorbereitung) return
        archivVorbereitung = true
        val generation = ocrGeneration
        sperrHinweis = R.string.ocr_loading_archive
        if (!entsperrt) sperrbildschirmAnzeigen()
        archivArbeiter.execute {
            val gelesen = runCatching {
                if (generation != ocrGeneration) return@execute
                if (verschluesselteArchivdateienVorhanden()) {
                    javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
                        .init(javax.crypto.Cipher.ENCRYPT_MODE, schluesselHolen(erzeugenErlaubt = false))
                }
                DemoProfil.vorbereiten(this)
                ArchivSicherung(this).apply {
                    rollback()
                    verwaisteVorbereitungEntfernen()
                }
                ArchivEinstellungen.migrieren(this)
                val kategorien = kategorienLesen()
                val dokumente = FamilienArchivDaten.indexLesen(this)
                if (generation != ocrGeneration) return@execute
                archivDateitransaktionenWiederherstellen(dokumente)
                UnterlagenMappen(this).laden()
                val zuordnungen = dokumentKategorien.alleLesen()
                val vorhanden = OcrIndexBestand.dokumenteVorhanden(this, dokumente)
                val indexierteIds = OcrIndexBestand.abgleichen(this, vorhanden, ocrWarteschlange)
                ArchivStand(vorhanden, kategorien, zuordnungen, indexierteIds)
            }
            runOnUiThread {
                if (generation != ocrGeneration || !appImVordergrund || isDestroyed || isFinishing) return@runOnUiThread
                archivVorbereitung = false
                val stand = gelesen.getOrNull()
                if (stand == null || !DemoProfil.aktiv && !AppSperre.geraetGeschuetzt(this)) {
                    FamilienHintergrundDienst.beenden(this)
                    OcrHintergrundDienst.hintergrundBeenden()
                    sperrHinweis = R.string.lock_key_unavailable
                    lokalesArchivSperren()
                    return@runOnUiThread
                }
                dokumente.clear()
                dokumente.addAll(stand.dokumente)
                kategorien.clear()
                kategorien.addAll(stand.kategorien)
                kategorieCache.clear()
                kategorieCache.putAll(stand.zuordnungen)
                ocrBekannteIds.clear()
                ocrBekannteIds.addAll(stand.ocr)
                entsperrungAnwenden(neueMethode)
            }
        }
    }

    private data class ArchivStand(val dokumente: List<Pair<String, String>>, val kategorien: List<String>,
                                   val zuordnungen: Map<String, String>, val ocr: Set<String>)

    private fun entsperrungAnwenden(neueMethode: AppSperre.Methode?) {
        sperrHinweis = null
        if (neueMethode != null) {
            if (neueMethode == AppSperre.Methode.BIOMETRIE && !AppSperre.biometrieBereit(this)) {
                sperrHinweis = R.string.lock_biometric_unavailable
            } else if (AppSperre.speichern(this, neueMethode)) {
                FamilienHintergrundDienst.beenden(this)
                OcrHintergrundDienst.hintergrundBeenden()
                sperrHinweis = R.string.lock_method_saved
            } else {
                sperrHinweis = R.string.lock_save_failed
            }
            lokalesArchivSperren()
            return
        }
        entsperrt = true
        automatischeAnmeldungVersucht = false
        familienAktivierungAnzeigen()
        familienLinkAnzeigen()
        ocrNaechstenStarten()
        if (familienSeite && familienPilot == null && familienDialog == null) familienTestAnzeigen()
        else if (startseiteAktiv) startseiteAnzeigen()
        else dokumentenAnsichtAnzeigen(aktiveKategorie)
        ausstehendesErgebnis?.let { ergebnis ->
            ausstehendesErgebnis = null
            ergebnisVerarbeiten(ergebnis.first, ergebnis.second, ergebnis.third)
        }
        externenImportFortsetzen()
        sicherung.fortsetzen()
        geraetewechsel.zurueck()
        geraetewechselErsteinrichtung()
    }

    private fun geraetewechselErsteinrichtung() {
        if (DemoProfil.aktiv || !entsperrt || dokumente.isNotEmpty() || !startseiteAktiv) return
        val prefs = getSharedPreferences("geraetewechsel_einrichtung", MODE_PRIVATE)
        if (prefs.getBoolean("gezeigt", false)) return
        val paket = packageManager.getPackageInfo(packageName, 0)
        if (!prefs.edit().putBoolean("gezeigt", true).commit() || paket.firstInstallTime != paket.lastUpdateTime) return
        AlertDialog.Builder(this).setTitle(R.string.qr_setup)
            .setItems(arrayOf(getString(R.string.qr_setup_empty), getString(R.string.qr_setup_move),
                getString(R.string.backup_restore_archive))) { _, index ->
                when (index) {
                    1 -> geraetewechsel.authentifizieren { geraetewechsel.empfangStarten() }
                    2 -> sicherung.wiederherstellungWaehlen()
                }
            }.setNegativeButton(android.R.string.cancel, null).sitzungDialogAnzeigen()
    }

    private fun dp(wert: Int): Int {
        return (wert * resources.displayMetrics.density).toInt()
    }

    private fun hintergrund(
        farbe: Int,
        radius: Float
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(farbe)
            cornerRadius = dp(radius.toInt()).toFloat()
        }
    }

    private fun grundLayout(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(14))
            setBackgroundColor(hellblau)
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
                val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout() or androidx.core.view.WindowInsetsCompat.Type.ime())
                view.setPadding(dp(16) + bars.left, dp(16) + bars.top, dp(16) + bars.right, dp(14) + bars.bottom)
                insets
            }
        }
    }

    private fun titelText(beschriftung: String): TextView {
        return TextView(this).apply {
            text = beschriftung
            textSize = 27f
            setTextColor(dunkelblau)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(4), dp(4), dp(4), dp(8))
        }
    }

    private fun suchLupenButton(aktion: () -> Unit): android.widget.ImageButton =
        android.widget.ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_search)
            setColorFilter(dunkelblau)
            background = hintergrund(kartenFarbe, 16f)
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = getString(R.string.home_search_hint)
            setOnClickListener { aktion() }
        }

    private fun dunkelblauerButton(
        beschriftung: String,
        aktion: () -> Unit
    ): Button {
        return Button(this).apply {
            text = beschriftung
            textSize = 13f
            setTextColor(Color.WHITE)
            backgroundTintList =
                ColorStateList.valueOf(aktionsblau)
            setOnClickListener { aktion() }
        }
    }

    private fun meldung(text: String) {
        Toast.makeText(
            this,
            text,
            Toast.LENGTH_SHORT
        ).show()
    }

    // KATEGORIEN

    private fun kategorienLesen(): List<String> {
        val gespeichert = kategorieEinstellungen.lesen("liste")
        val gelesen = gespeichert?.lines()?.filter { it.isNotBlank() }?.distinct() ?: standardKategorien.toList()
        val vollstaendig = if ("Allgemein" in gelesen) gelesen else listOf("Allgemein") + gelesen
        if (gespeichert == null || vollstaendig != gelesen)
            check(kategorieEinstellungen.speichern("liste", vollstaendig.joinToString("\n")))
        return vollstaendig
    }

    private fun kategorienSpeichern() {
        check(kategorieEinstellungen.speichern("liste", kategorien.joinToString("\n")))
    }

    private fun neueKategorieDialog() {
        val eingabe = EditText(this).apply {
            hint = getString(R.string.ui_text_017)
            setSingleLine(true)
            inputType =
                InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(eingabe)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.ui_text_016))
            .setView(container)
            .setPositiveButton(getString(R.string.ui_text_005), null)
            .setNegativeButton(getString(R.string.ui_text_000), null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(
                AlertDialog.BUTTON_POSITIVE
            ).setOnClickListener {
                val name = eingabe.text.toString().trim()

                when {
                    name.isBlank() -> {
                        eingabe.error = "Bitte Namen eingeben"
                    }

                    name.contains("\n") ||
                    name.contains("\r") -> {
                        eingabe.error = "Ungültiger Name"
                    }

                    name.equals(
                        "Alle Kategorien",
                        ignoreCase = true
                    ) -> {
                        eingabe.error = "Name ist reserviert"
                    }

                    kategorien.any {
                        it.equals(name, ignoreCase = true)
                    } -> {
                        eingabe.error =
                            "Kategorie existiert bereits"
                    }

                    else -> {
                        kategorien.add(name)
                        kategorienSpeichern()
                        dialog.dismiss()
                        startseiteAnzeigen()
                    }
                }
            }
        }

        dialog.sitzungDialogAnzeigen()
    }

    private fun kategorieOptionen(kategorie: String) {
        AlertDialog.Builder(this)
            .setTitle(kategorie)
            .setItems(
                arrayOf(
                    "Dokumente anzeigen",
                    "Kategorie umbenennen",
                    "Kategorie löschen"
                )
            ) { _, position ->
                when (position) {
                    0 -> dokumentenAnsichtAnzeigen(kategorie)
                    1 -> kategorieUmbenennen(kategorie)
                    2 -> kategorieLoeschenDialog(kategorie)
                }
            }
            .setNegativeButton(getString(R.string.ui_text_000), null)
            .sitzungDialogAnzeigen()
    }

    private fun kategorieUmbenennen(alt: String) {
        if (alt == "Allgemein") {
            meldung(getString(R.string.ui_text_018))
            return
        }

        val eingabe = EditText(this).apply {
            setText(alt)
            setSingleLine(true)
            selectAll()
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(eingabe)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.ui_text_019))
            .setView(container)
            .setPositiveButton(getString(R.string.ui_text_004), null)
            .setNegativeButton(getString(R.string.ui_text_000), null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(
                AlertDialog.BUTTON_POSITIVE
            ).setOnClickListener {
                val neu = eingabe.text.toString().trim()

                when {
                    neu.isBlank() ||
                    neu.contains("\n") ||
                    neu.contains("\r") -> {
                        eingabe.error = "Ungültiger Name"
                    }

                    neu.equals(
                        "Alle Kategorien",
                        ignoreCase = true
                    ) -> {
                        eingabe.error = "Name ist reserviert"
                    }

                    kategorien.any {
                        it != alt &&
                        it.equals(neu, ignoreCase = true)
                    } -> {
                        eingabe.error =
                            "Kategorie existiert bereits"
                    }

                    else -> {
                        val index = kategorien.indexOf(alt)

                        if (index >= 0) {
                            kategorien[index] = neu

                            dokumente.forEach { dokument ->
                                if (
                                    kategorieVon(
                                        dokument.first
                                    ) == alt
                                ) {
                                    kategorieSpeichern(
                                        dokument.first,
                                        neu
                                    )
                                }
                            }

                            kategorienSpeichern()
                            dialog.dismiss()
                            startseiteAnzeigen()
                        }
                    }
                }
            }
        }

        dialog.sitzungDialogAnzeigen()
    }

    private fun kategorieLoeschenDialog(
        kategorie: String
    ) {
        if (kategorie == "Allgemein") {
            meldung(getString(R.string.ui_text_020))
            return
        }

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.ui_text_021))
            .setMessage(
                "Die Kategorie \"$kategorie\" wird entfernt. " +
                "Alle Dokumente bleiben erhalten und werden " +
                "nach Allgemein verschoben."
            )
            .setPositiveButton(getString(R.string.ui_text_022)) { _, _ ->
                dokumente.forEach { dokument ->
                    if (
                        kategorieVon(dokument.first) ==
                        kategorie
                    ) {
                        kategorieSpeichern(
                            dokument.first,
                            "Allgemein"
                        )
                    }
                }

                kategorien.remove(kategorie)
                kategorienSpeichern()
                startseiteAnzeigen()
            }
            .setNegativeButton(getString(R.string.ui_text_000), null)
            .sitzungDialogAnzeigen()
    }

    private fun anzahlFuer(kategorie: String): Int {
        return dokumente.count {
            kategorieVon(it.first) == kategorie
        }
    }

    // STARTSEITE

    private val sprachEinstellungen by lazy {
        getSharedPreferences("app_sprache", MODE_PRIVATE)
    }

    private fun gespeicherteSprache(): String {
        return sprachEinstellungen.getString("sprachcode", "auto") ?: "auto"
    }

    private fun androidSpracheSetzen(sprachcode: String) {
        if (Build.VERSION.SDK_INT < 33) return

        val manager = getSystemService(LocaleManager::class.java)
        val sprachliste = if (sprachcode == "auto") {
            LocaleList.getEmptyLocaleList()
        } else {
            LocaleList.forLanguageTags(sprachcode)
        }

        manager.setApplicationLocales(sprachliste)
    }

    private fun spracheSpeichern(sprachcode: String) {
        sprachEinstellungen.edit()
            .putString("sprachcode", sprachcode)
            .apply()
    }

    private fun spracheAuswaehlen() {
        if (!entsperrt) return

        val sprachcodes = listOf(
            "auto", "de", "en", "tr", "ar",
            "es", "ru", "pl", "uk", "fr"
        )

        val sprachen = listOf(
            "Automatisch (Gerätesprache)",
            "Deutsch",
            "English",
            "Türkçe",
            "العربية",
            "Español",
            "Русский",
            "Polski",
            "Українська",
            "Français"
        )

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.settings_language))
            .setItems(sprachen.toTypedArray()) { _, position ->
                val sprachcode = sprachcodes[position]
                startseiteAktiv = true
                spracheSpeichern(sprachcode)
                androidSpracheSetzen(sprachcode)
                if (Build.VERSION.SDK_INT < 33) {
                    recreate()
                }
                android.widget.Toast.makeText(
                    this,
                    "Gespeichert: ${sprachen[position]}",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton(getString(R.string.settings_cancel), null)
            .sitzungDialogAnzeigen()
    }

    private val geraetewechsel by lazy {
        GeraetewechselOberflaeche(this,
            { entsperrt && appImVordergrund && !isDestroyed && !isFinishing && !DemoProfil.aktiv },
            { it.sitzungDialogAnzeigen() },
            { sprache ->
                archivExternVeraendert.set(true)
                anmeldungErfolgreich()
                if (sprache != null && sprache != gespeicherteSprache()) {
                    spracheSpeichern(sprache)
                    // Apply after the user leaves the result screen; never interrupt the commit.
                    window.decorView.post {
                        androidSpracheSetzen(sprache)
                        if (Build.VERSION.SDK_INT < 33) recreate()
                    }
                }
            },
            {
                if (Build.VERSION.SDK_INT >= 33)
                    getSystemService(LocaleManager::class.java).applicationLocales[0]?.language ?: "auto"
                else gespeicherteSprache()
            })
    }

    private val sicherung by lazy {
        SicherungOberflaeche(this, archivArbeiter,
            { entsperrt && appImVordergrund && !isDestroyed && !isFinishing && !DemoProfil.aktiv &&
                !archivVorbereitung && externerImport?.aktiv != true },
            { dialog -> dialog.sitzungDialogAnzeigen() }, ::meldung, ::dunkelblauerButton,
            { anmeldungErfolgreich() }, { geraetewechsel.menue() }, geraetewechsel)
    }

    private fun einstellungenAnzeigen() {
        if (!entsperrt) return

        startseiteAktiv = false

        val layout = grundLayout()

        layout.addView(titelText(getString(R.string.settings_title)))

        layout.addView(
            dunkelblauerButton("🌐 " + getString(R.string.settings_language)) {
                spracheAuswaehlen()
            }
        )

        layout.addView(dunkelblauerButton(getString(R.string.lock_security_settings)) {
            sicherheitAnzeigen()
        })

        layout.addView(dunkelblauerButton(getString(R.string.ocr_settings)) { ocrEinstellungenAnzeigen() })
        layout.addView(dunkelblauerButton(getString(R.string.backup_restore_title)) {
            if (DemoProfil.aktiv) DemoProfil.sicherungAnzeigen(this) else sicherung.menue()
        })
        if (packageName == "de.dokumentenpilot.app.play") {
            layout.addView(dunkelblauerButton(getString(R.string.operator_information)) {
                AlertDialog.Builder(this).setTitle(R.string.operator_information)
                    .setMessage(R.string.operator_details)
                    .setPositiveButton(android.R.string.ok, null).sitzungDialogAnzeigen()
            })
            layout.addView(dunkelblauerButton(getString(R.string.family_plus_title)) { familienPlusAnzeigen() })
        }
        if (plusWerbung.datenschutzVerfuegbar()) layout.addView(
            dunkelblauerButton(getString(R.string.plus_ads_privacy)) { plusWerbung.datenschutzAnzeigen() }
        )

        layout.addView(
            dunkelblauerButton("← " + getString(R.string.settings_back)) {
                startseiteAnzeigen()
            }
        )

        setContentView(layout)
    }

    private fun ocrEinstellungenAnzeigen() {
        if (!entsperrt || !appImVordergrund) return
        val modus = ocrWarteschlange.modus
        val modusTexte = listOf(R.string.ocr_automatic, R.string.ocr_manual, R.string.ocr_disabled)
        val offene = ocrWarteschlange.auftraege().size
        val hintergrund = OcrHintergrundDienst.status.hintergrund
        val aktionen = listOf(
            getString(R.string.ocr_mode, getString(modusTexte[modus.ordinal])),
            getString(if (ocrWarteschlange.nurLaden) R.string.ocr_charging_on else R.string.ocr_charging_off),
            getString(if (ocrWarteschlange.pausiert) R.string.ocr_resume else R.string.ocr_pause),
            getString(R.string.ocr_analyze_pending),
            getString(R.string.ocr_cancel),
            getString(if (OcrHintergrundDienst.status.hintergrund) R.string.ocr_background_stop else R.string.ocr_background_allow)
        )
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.ocr_settings_pending, offene) + "\n" +
                getString(if (hintergrund) R.string.ocr_aktiv_ausserhalb else R.string.ocr_nur_innerhalb))
            .setItems(aktionen.toTypedArray()) { _, auswahl ->
                if (!entsperrt || !appImVordergrund) return@setItems
                when (auswahl) {
                    0 -> AlertDialog.Builder(this).setTitle(R.string.ocr_settings)
                        .setSingleChoiceItems(modusTexte.map { getString(it) }.toTypedArray(), modus.ordinal) { dialog, index ->
                            dialog.dismiss()
                            if (!entsperrt || !appImVordergrund) return@setSingleChoiceItems
                            ocrWarteschlange.modus = OcrWarteschlange.Modus.entries[index]
                            ocrNaechstenStarten()
                        }.setNegativeButton(android.R.string.cancel, null).sitzungDialogAnzeigen()
                    1 -> {
                        ocrWarteschlange.nurLaden = !ocrWarteschlange.nurLaden
                                    ocrNaechstenStarten()
                    }
                    2 -> {
                        ocrWarteschlange.pausiert = !ocrWarteschlange.pausiert
                        ocrNaechstenStarten()
                    }
                    3 -> {
                        if (modus == OcrWarteschlange.Modus.AUS) meldung(getString(R.string.ocr_disabled))
                        else ocrManuellEinreihen(dokumente.map { it.first })
                    }
                    4 -> {
                        ocrWarteschlange.verwerfen()
                        OcrHintergrundDienst.hintergrundBeenden()
                        ocrNaechstenStarten()
                    }
                    5 -> if (OcrHintergrundDienst.status.hintergrund) OcrHintergrundDienst.hintergrundBeenden()
                         else ocrHintergrundAutorisieren()
                }
            }
            .setNegativeButton(android.R.string.cancel, null).sitzungDialogAnzeigen()
    }

    private fun ocrHintergrundAutorisieren() {
        if (!entsperrt || !appImVordergrund) return
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 113)
            return
        }
        if (!getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()) {
            meldung(getString(R.string.ocr_background_need_notification))
            return
        }
        if (ocrWarteschlange.modus == OcrWarteschlange.Modus.AUS) {
            meldung(getString(R.string.ocr_disabled))
            return
        }
        val ids = ocrWarteschlange.auftraege().filter {
            it.manuell || ocrWarteschlange.modus == OcrWarteschlange.Modus.AUTOMATISCH
        }.map { it.id }.toSet()
        if (ids.isEmpty()) {
            meldung(getString(R.string.ocr_background_no_jobs))
            return
        }
        val dauern = arrayOf(R.string.ocr_background_30, R.string.ocr_background_60, R.string.ocr_background_all)
        val werte = listOf(30 * 60_000L, 60 * 60_000L, null)
        AlertDialog.Builder(this).setTitle(R.string.ocr_background_allow)
            .setItems(dauern.map { getString(it) }.toTypedArray()) { _, position ->
                var nurBeimLaden = ocrWarteschlange.nurLaden
                val inhalt = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(12), dp(20), dp(12))
                    addView(TextView(this@MainActivity).apply {
                        text = getString(R.string.ocr_background_confirm, ids.size, getString(dauern[position]))
                    })
                    addView(android.widget.CheckBox(this@MainActivity).apply {
                        setText(R.string.ocr_background_charge_only)
                        isChecked = nurBeimLaden
                        setOnCheckedChangeListener { _, aktiv -> nurBeimLaden = aktiv }
                    })
                }
                assistentFenster.zeigen(AlertDialog.Builder(this).setTitle(R.string.ocr_background_allow)
                    .setView(inhalt).setPositiveButton(R.string.ocr_background_start) { _, _ ->
                        if (!entsperrt || !appImVordergrund) return@setPositiveButton
                        OcrHintergrundDienst.lokal(this, true)
                        if (!OcrHintergrundDienst.hintergrundStarten(this, ids, werte[position], nurBeimLaden)) {
                            meldung(getString(R.string.ocr_background_start_failed))
                        }
                    }.setNegativeButton(android.R.string.cancel, null).create())
            }.setNegativeButton(android.R.string.cancel, null).sitzungDialogAnzeigen()
    }

    private fun sicherheitAnzeigen() {
        if (!entsperrt || !appImVordergrund) return
        val aktuell = AppSperre.methode(this)
        val eintraege = buildList {
            add(AppSperre.Methode.STANDARD to R.string.lock_method_standard)
            add(AppSperre.Methode.GERAET to R.string.lock_method_device)
            if (AppSperre.biometrieBereit(this@MainActivity)) add(AppSperre.Methode.BIOMETRIE to R.string.lock_method_biometric)
        }
        val aktuellText = when (aktuell) {
            AppSperre.Methode.STANDARD -> R.string.lock_method_standard
            AppSperre.Methode.GERAET -> R.string.lock_method_device
            AppSperre.Methode.BIOMETRIE -> R.string.lock_method_biometric
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.lock_security_settings)
            .setItems((listOf(getString(R.string.lock_now), getString(R.string.lock_session_settings)) + eintraege.map { (methode, label) ->
                if (methode == aktuell) getString(R.string.lock_current_method, getString(label)) else getString(label)
            }).toTypedArray()) { _, position ->
                if (position == 0) {
                    sperrHinweis = null
                    automatischeAnmeldungVersucht = true
                    lokalesArchivSperren()
                } else if (position == 1) {
                    anmeldungEinstellungenAnzeigen()
                } else {
                    val (methode, label) = eintraege[position - 2]
                    if (methode != aktuell) AlertDialog.Builder(this)
                        .setTitle(R.string.lock_change_method)
                        .setMessage(getString(R.string.lock_confirm_change, getString(aktuellText), getString(label)))
                        .setPositiveButton(R.string.lock_confirm_device) { _, _ ->
                            anmeldungStarten(AppSperre.Methode.GERAET, methode)
                        }
                        .setNegativeButton(android.R.string.cancel, null).sitzungDialogAnzeigen()
                }
            }
            .setNegativeButton(android.R.string.cancel, null).sitzungDialogAnzeigen()
    }

    private fun anmeldungEinstellungenAnzeigen() {
        if (!entsperrt || !appImVordergrund) return
        val aktuell = AppSperre.anmeldung(this)
        val inhalt = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(10))
        }
        fun option(text: Int, aktiv: Boolean) = android.widget.CheckBox(this).apply {
            setText(text)
            isChecked = aktiv
            inhalt.addView(this)
        }
        val auto = option(R.string.lock_auto_prompt, aktuell.automatisch)
        val sofort = option(R.string.lock_on_screen_off, aktuell.beiGeraetesperre)
        inhalt.addView(TextView(this).apply { setText(R.string.lock_delay) })
        val minuten = android.widget.Spinner(this).apply {
            adapter = android.widget.ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                AppSperre.sperrMinuten.map { if (it == 0) getString(R.string.lock_delay_now)
                    else resources.getQuantityString(R.plurals.lock_delay_minutes, it, it) })
            setSelection(AppSperre.sperrMinuten.indexOf(aktuell.minuten))
            inhalt.addView(this)
        }
        assistentFenster.zeigen(AlertDialog.Builder(this).setTitle(R.string.lock_session_settings).setView(inhalt)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.lock_confirm_device) { _, _ ->
                val neu = AppSperre.Anmeldung(auto.isChecked, AppSperre.sperrMinuten[minuten.selectedItemPosition], sofort.isChecked)
                if (neu != aktuell) anmeldungStarten(AppSperre.Methode.GERAET, aenderung = neu)
            }.create())
    }

    private fun plusFunktionErlaubt(): Boolean {
        if (familienArchivTestVerfuegbar) return true
        familienPlusAnzeigen()
        return false
    }

    private fun assistentStarten() {
        if (!entsperrt || !plusFunktionErlaubt()) return
        ocrBeiBedarf(dokumente.map { it.first }, ::assistentStartenAnzeigen)
    }

    private fun assistentStartenAnzeigen() {
        if (!entsperrt || !appImVordergrund || !plusFunktionErlaubt()) return
        AssistentOberflaeche(
            this, dokumente.filter { kategorieVon(it.first) != mappenImportKategorie }, ocrTexte,
            { dokumentId -> dokumentOeffnen(dokumentId) },
            { ids -> mehrereDokumenteTeilen(ids) },
            assistentFenster, assistentOcrAktion(), { ocrBekannteIds.toSet() },
            { id -> OcrIndexBestand.validiertenTextLesen(this, id, ocrWarteschlange) }
        ).anzeigen()
    }

    private val mappenZipExport by lazy {
        MappenZipExport(this, assistentFenster, { id ->
            require(FamilienArchivAustausch.gueltig(id))
            File(File(filesDir, "dokumente"), id)
        }, { id, pruefen ->
            require(FamilienArchivAustausch.gueltig(id))
            SicherungPdf.eingabe(File(filesDir, "dokumente/$id"),
                schluesselHolen(erzeugenErlaubt = false), pruefen)
        })
    }

    private val mappenDarstellung = mutableMapOf<String, MappenOberflaeche.MappenDarstellung>()

    private fun mappenStarten() = mappenStartenAnzeigen()

    private fun mappenStartenAnzeigen(mappeId: String? = null) {
        if (!entsperrt || !appImVordergrund) return
        val geteilterUmfang = familienFreigabeUmfang()
        MappenOberflaeche(
            this, OcrIndexBestand.dokumenteVorhanden(this, dokumente), ocrTexte,
            { dokumentId -> dokumentOeffnen(dokumentId) },
            kategorien, { dokumentId -> kategorieVon(dokumentId) },
            { ids -> mehrereDokumenteTeilen(ids) },
            mappenZipExport::starten,
            { mappe, id, zurueck -> dokumentEntfernenDialog(id, mappe, zurueck) },
            ::mappeLoeschdialog,
            { entsperrt && appImVordergrund },
            familienfreigabe = if (familienArchivTestVerfuegbar) { id ->
                familienDirektFreigeben(FamilienBerechtigungen.Bereich.MAPPE, listOf(id))
            } else null,
            familienfreigabeVorhanden = { id ->
                (FamilienBerechtigungen.Bereich.MAPPE to id) in geteilterUmfang
            },
            geteiltMit = { id, zurueck -> familienGeteiltMit(FamilienBerechtigungen.Bereich.MAPPE, id, zurueck = zurueck) },
            fenster = assistentFenster,
            ocrStarten = assistentOcrAktion(),
            importieren = { mappe, punkt, archiv, zurueck ->
                importMenue(mappe = mappe.id, punkt = punkt, ausArchiv = archiv, zurueck = zurueck,
                    anforderungsmappe = mappe.anforderungsmappe)
            },
            ocrStatus = ::mappenOcrText,
            dokumentExtras = ::zusaetzlicheDokumentAktionen,
            texteLaden = ::ocrBeiBedarf,
            mappeNeuAnzeigen = { id -> archivAenderungEinlesen { mappenMitTextAnzeigen(id) } },
            darstellung = mappenDarstellung,
            automatischeZuordnungErlaubt = ::plusFunktionErlaubt
        ).anzeigen(mappeId)
    }

    private fun funktionsMenueAnzeigen() {
        if (!entsperrt) return
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        val scroll = ScrollView(this).apply { addView(content) }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.home_menu)
            .setView(scroll).setNegativeButton(R.string.home_cancel, null).create()
        fun action(label: Int, icon: String, target: () -> Unit): Button =
            dunkelblauerButton(icon + "  " + getString(label)) { dialog.dismiss(); target() }
        content.addView(action(R.string.home_show_all, "▤") { dokumentenAnsichtAnzeigen("Alle Kategorien") })
        content.addView(action(R.string.family_sharing_title, "♧") {
            familienTestAnzeigen()
        })
        content.addView(action(R.string.settings_title, "⚙") { einstellungenAnzeigen() })
        dialog.sitzungDialogAnzeigen()
    }

    private fun familienPlusAnzeigen() {
        val angebot = PlusAngebot(
            this, dunkelblau, sekundaerTextfarbe, kartenFarbe,
            { text, aktion -> dunkelblauerButton(text, aktion = aktion) }
        )
        val fenster = android.app.Dialog(this)
        val layout = grundLayout()
        fenster.setContentView(layout)
        layout.addView(angebot.inhalt(fenster::dismiss))
        if (DemoProfil.aktiv) {
            angebot.demoAnzeigen()
        } else {
            val play = PlusPlayPreis(this) { zustand ->
                if (zustand != PlusPlayPreis.Zustand.FREI) plusWerbung.freigeben(false)
                if (zustand == PlusPlayPreis.Zustand.AKTIV) plusStartangebot?.visibility = View.GONE
                angebot.statusAnzeigen(zustand)
            }
            angebot.kaufEinrichten(play.konfiguriert, {
                plusWerbung.freigeben(false)
                plusZuletztGeprueft = -1L
                play.kaufen(this)
            }, { play.wiederherstellen(interaktiv = true) })
            fenster.setOnDismissListener { play.close() }
            fenster.setOnShowListener { play.laden(danach = angebot::preisAnzeigen) }
        }
        fenster.sitzungDialogAnzeigen()
        fenster.window?.setLayout(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT
        )
    }

    private fun familienTestAnzeigen() {
        if (!entsperrt || !appImVordergrund) return
        if (!familienArchivTestVerfuegbar) {
            familienPlusAnzeigen()
            return
        }
        familienSeite = true
        familienGeteiltSeite = false
        startseiteAktiv = true
        val layout = grundLayout()
        val inhalt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(ScrollView(this).apply { addView(inhalt) })
        inhalt.addView(familienKopf(getString(R.string.family_home)) { onBackPressed() })
        val status = TextView(this).apply {
            setTextColor(sekundaerTextfarbe)
            setPadding(dp(4), dp(4), dp(4), dp(14))
        }
        inhalt.addView(status)
        familienStatusAnzeige = status
        einladungsAnzeige = TextView(this).apply {
            setTextColor(sekundaerTextfarbe)
            text = einladungsStatus.orEmpty()
            visibility = if (einladungsStatus == null) View.GONE else View.VISIBLE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(dp(4), 0, dp(4), dp(14))
        }.also { inhalt.addView(it) }
        fun karte(symbol: String, titel: String, info: String, oeffnen: () -> Unit) {
            val karte = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = dp(76)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(kartenFarbe)
                    cornerRadius = dp(14).toFloat()
                }
                isFocusable = true
                setOnClickListener { oeffnen() }
            }
            karte.addView(TextView(this).apply {
                text = "$symbol  $titel"
                textSize = 18f
                setTextColor(dunkelblau)
                setTypeface(null, Typeface.BOLD)
            })
            karte.addView(TextView(this).apply {
                text = info
                textSize = 14f
                setTextColor(sekundaerTextfarbe)
                setPadding(0, dp(4), 0, 0)
            })
            inhalt.addView(karte, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
        karte("▤", getString(R.string.family_my_archive), getString(R.string.family_my_archive_info)) {
            if (familienGrossEmpfang?.aktiv() != true) familienAbbrechen()
            familienSeite = false
            dokumentenAnsichtAnzeigen("Alle Kategorien")
        }
        karte("⇩", getString(R.string.family_incoming), getString(R.string.family_incoming_info)) {
            familienGeteiltAnzeigen()
        }
        karte("⇧", getString(R.string.family_outgoing), getString(R.string.family_outgoing_description)) {
            familienFreigabenZentral()
        }
        karte("♧", getString(R.string.family_members), getString(R.string.family_members_info)) {
            familienMehrgeraeteAnzeigen()
        }
        karte("+", getString(R.string.family_add_member), getString(R.string.family_add_member_info)) {
            val weitere = FamilienGeraeteVertrauen(this).bestaetigtePeers().isNotEmpty()
            AlertDialog.Builder(this).setTitle(getString(R.string.family_add_member))
                .setItems(arrayOf(
                    getString(R.string.family_pair_show_qr),
                    getString(R.string.family_pair_scan_qr),
                    getString(R.string.family_create_invite),
                    getString(R.string.family_paste_invite)
                )) { _, i ->
                    when (i) {
                        0 -> familienEinladen(weitereAufnahme = weitere, qr = true)
                        1 -> familienEinladungsQrScannen()
                        2 -> familienEinladen(weitereAufnahme = weitere)
                        3 -> familienLinkEingeben()
                    }
                }.setNegativeButton(android.R.string.cancel, null).sitzungDialogAnzeigen()
        }
        karte("⚙", getString(R.string.family_security), getString(R.string.family_security_info)) {
            AlertDialog.Builder(this).setTitle(getString(R.string.family_security))
                .setItems(arrayOf(getString(R.string.family_serve_archive_again), getString(R.string.family_background_access), getString(R.string.family_lock_all_devices))) { _, i ->
                    when (i) {
                        0 -> familienEmpfangStarten(status)
                        1 -> familienHintergrundAnzeigen()
                        2 -> familienGeraetWiderrufen()
                    }
                }.setNegativeButton("‹ " + getString(R.string.settings_back), null).familienSicherAnzeigen()
        }
        setContentView(layout)
        familienEmpfangStarten(status)
    }

    private fun familienKopf(titel: String, zurueck: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(Button(this@MainActivity).apply {
            text = "‹"
            textSize = 26f
            contentDescription = getString(R.string.settings_back)
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            setOnClickListener { zurueck() }
        }, LinearLayout.LayoutParams(dp(54), -2))
        addView(titelText(titel), LinearLayout.LayoutParams(0, -2, 1f))
    }

    private fun familienNamen(): Map<String, String> {
        val store = FamilienGeraeteVertrauen(this)
        val peers = store.bestaetigtePeers().sorted()
        return peers.zip(FamilienArchivNavigation.geraetenamen(peers.map(store::geraeteName))).toMap()
    }

    private fun familienName(peer: String) = familienNamen()[peer] ?: "Familiengerät"

    private fun familienGeteiltAnzeigen() {
        familienGeteiltSeite = true
        val layout = grundLayout()
        val inhalt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val status = TextView(this).apply {
            text = getString(R.string.family_pick_paired_device)
            setTextColor(sekundaerTextfarbe)
        }
        layout.addView(familienKopf(getString(R.string.family_incoming)) { onBackPressed() })
        layout.addView(status)
        val laufend = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = View.GONE
        }
        layout.addView(laufend, LinearLayout.LayoutParams(-1, dp(4)))
        layout.addView(ScrollView(this).apply { addView(inhalt) })
        val namen = familienNamen()
        if (namen.isEmpty()) status.text = getString(R.string.family_no_paired_device)
        val bestand = FamilienSynchronbestand(this)
        val zeilen = linkedMapOf<String, TextView>()
        val verbindungsstatus = linkedMapOf<String, TextView>()
        lateinit var archivOeffnen: (String) -> Unit
        val offlineDialoge = mutableMapOf<String, AlertDialog>()
        val generation = ocrGeneration
        fun sichtbar() = entsperrt && appImVordergrund && familienGeteiltSeite &&
            layout.isAttachedToWindow && generation == ocrGeneration
        fun anzeigen(peer: String, oeffnen: Boolean = false) {
            archivArbeiter.execute {
                val stand = bestand.lesen(peer)
                runOnUiThread {
                    if (!sichtbar()) return@runOnUiThread
                    val zeile = zeilen.getValue(peer)
                    if (stand == null || !bestand.autorisiert(peer)) {
                        offlineDialoge.remove(peer)?.dismiss()
                        zeile.text = getString(R.string.family_no_snapshot)
                        return@runOnUiThread
                    }
                    val datum = android.text.format.DateFormat.getMediumDateFormat(this).format(java.util.Date(stand.zeit))
                    val uhr = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(stand.zeit))
                    val kategorien = stand.dokumente.map { it.kategorie }.filter { it.isNotBlank() }.distinct().size
                    val mappen = stand.dokumente.flatMap { it.mappen }.distinct().size
                    val zusammenfassung = getString(R.string.family_last_snapshot, datum, uhr)
                    zeile.text = "$zusammenfassung\nDokumente ${stand.dokumente.size} · Kategorien $kategorien · Mappen $mappen"
                    if (oeffnen) {
                        val eintraege = stand.dokumente
                        val titel = eintraege.map { dokument ->
                            (listOf(dokument.kategorie) + dokument.mappen + dokument.titel)
                                .filter { it.isNotBlank() }.joinToString(" › ")
                        }.toTypedArray()
                        offlineDialoge.remove(peer)?.dismiss()
                        val dialog = AlertDialog.Builder(this).setTitle(zusammenfassung)
                            .setItems(titel) { _, _ ->
                                meldung(getString(R.string.family_document_offline))
                            }.setNeutralButton(getString(R.string.family_open_archive)) { _, _ ->
                                archivOeffnen(peer)
                            }.setNegativeButton(android.R.string.cancel, null).familienSicherAnzeigen()
                        offlineDialoge[peer] = dialog
                        dialog.setOnDismissListener { offlineDialoge.remove(peer, dialog) }
                    }
                }
            }
        }
        val wartend = ArrayDeque<String>()
        var aktuellerAbgleich: String? = null
        fun synchronisieren() {
            if (DemoProfil.aktiv || !sichtbar() || !familienArchivTestVerfuegbar ||
                familienPilot != null || familienVerbindet || wartend.isEmpty()) return
            val peer = wartend.removeFirst()
            aktuellerAbgleich = peer
            familienPartnerarchivOeffnen(peer, verbindungsstatus.getValue(peer), laufend, nurSynchronisieren = true) {
                aktuellerAbgleich = null
                if (it) offlineDialoge.remove(peer)?.dismiss()
                anzeigen(peer)
                layout.post { synchronisieren() }
            }
        }
        fun einplanen(peers: Collection<String>) {
            peers.filterNot { it == aktuellerAbgleich || it in wartend }.forEach(wartend::addLast)
            synchronisieren()
        }
        archivOeffnen = { peer ->
            aktuellerAbgleich?.let { laufenderPeer ->
                familienVerbindungsversuch++
                familienPilot?.close()
                familienPilot = null
                familienVerbindet = false
                aktuellerAbgleich = null
                verbindungsstatus.getValue(laufenderPeer).text = "Aktualisierung unterbrochen"
            }
            familienPartnerarchivOeffnen(peer, verbindungsstatus.getValue(peer), laufend) { verbunden ->
                anzeigen(peer, oeffnen = !verbunden)
                layout.post { synchronisieren() }
            }
        }
        for ((peer, name) in namen) {
            val karte = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = hintergrund(kartenFarbe, 14f)
                setPadding(dp(12), dp(8), dp(12), dp(8))
            }
            karte.addView(titelText(name))
            val verbindung = TextView(this).apply {
                setTextColor(sekundaerTextfarbe)
                text = if (DemoProfil.aktiv) "Simulierter Freigabebestand" else getString(R.string.family_connection_unchecked)
            }
            verbindungsstatus[peer] = verbindung
            karte.addView(verbindung)
            val zeile = TextView(this).apply { setTextColor(sekundaerTextfarbe) }
            zeilen[peer] = zeile
            karte.addView(zeile)
            karte.addView(dunkelblauerButton(getString(R.string.family_open_archive)) { if (DemoProfil.aktiv) anzeigen(peer, oeffnen = true) else archivOeffnen(peer) })
            karte.addView(dunkelblauerButton(getString(R.string.family_view_last_snapshot)) { anzeigen(peer, oeffnen = true) })
            inhalt.addView(karte, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
        if (namen.isNotEmpty()) inhalt.addView(dunkelblauerButton(getString(R.string.family_refresh_shares)) { einplanen(namen.keys) })
        if (namen.isNotEmpty()) {
            val cm = getSystemService(android.net.ConnectivityManager::class.java)
            val netzUpdate = Runnable { if (sichtbar()) einplanen(namen.keys) }
            val netzBeobachter = object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    layout.removeCallbacks(netzUpdate)
                    layout.postDelayed(netzUpdate, 500L)
                }
                override fun onLost(network: android.net.Network) = onAvailable(network)
            }
            layout.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) {
                    runCatching { cm.registerDefaultNetworkCallback(netzBeobachter) }
                }
                override fun onViewDetachedFromWindow(view: View) {
                    layout.removeCallbacks(netzUpdate)
                    val offen = offlineDialoge.values.toList()
                    offlineDialoge.clear()
                    offen.forEach { it.dismiss() }
                    runCatching { cm.unregisterNetworkCallback(netzBeobachter) }
                }
            })
        }
        setContentView(layout)
        namen.keys.forEach { anzeigen(it) }
        layout.post { einplanen(namen.keys) }
        val autorisierungPruefen = object : Runnable {
            override fun run() {
                if (!sichtbar()) return
                archivArbeiter.execute {
                    val unzulaessig = namen.keys.filterNot(bestand::autorisiert)
                    runOnUiThread {
                        if (!sichtbar()) return@runOnUiThread
                        unzulaessig.forEach { peer ->
                            offlineDialoge.remove(peer)?.dismiss()
                            zeilen.getValue(peer).text = getString(R.string.family_no_snapshot)
                        }
                        layout.postDelayed(this, 5_000L)
                    }
                }
            }
        }
        layout.postDelayed(autorisierungPruefen, 5_000L)
        layout.postDelayed(object : Runnable {
            override fun run() {
                if (!sichtbar()) return
                namen.keys.forEach { anzeigen(it) }
                einplanen(namen.keys)
                layout.postDelayed(this, 120_000L)
            }
        }, 120_000L)
    }

    private fun familienDauerTitel(dauer: FamilienFreigabedauer): String = getString(when (dauer) {
        FamilienFreigabedauer.AUS -> R.string.family_duration_off
        FamilienFreigabedauer.MINUTEN_30 -> R.string.ocr_background_30
        FamilienFreigabedauer.STUNDE -> R.string.family_duration_hour
        FamilienFreigabedauer.STUNDEN_4 -> R.string.family_duration_four
        FamilienFreigabedauer.STUNDEN_12 -> R.string.family_duration_twelve
        FamilienFreigabedauer.UNBEGRENZT -> R.string.family_duration_unlimited
    })

    private fun familienHintergrundStatus(peer: String, rechte: FamilienHintergrundRechte): String {
        val dauer = rechte.dauer(peer)
        if (DemoProfil.aktiv) return "Demo · ${familienDauerTitel(dauer)}"
        val rest = FamilienHintergrundDienst.rest(peer)
        return when {
            rest == 0L -> getString(R.string.family_access_inactive) + " · " + familienDauerTitel(dauer)
            else -> {
                val status = if (FamilienHintergrundDienst.erreichbar()) getString(R.string.family_access_active) else "WLAN-Dienst nicht verfügbar"
                if (rest == null) "$status · ${familienDauerTitel(dauer)}"
                else "$status · ${familienDauerTitel(dauer)} · noch ${(rest + 59_999) / 60_000} Min."
            }
        }
    }

    private fun familienHintergrundAnzeigen(nurPeer: String? = null) {
        if (!familienArchivTestVerfuegbar || !entsperrt || !appImVordergrund) return
        val rechte = FamilienHintergrundRechte(this)
        val namen = familienNamen()
        val zugriffe = familienFreigabeStand()?.zugriffe
        val inhalt = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        fun zeile(wert: String = "") = TextView(this).apply {
            text = wert
            setTextColor(sekundaerTextfarbe)
            setPadding(0, dp(4), 0, dp(4))
        }
        val gesamt = zeile().apply { setTypeface(null, Typeface.BOLD) }
        val anzahl = zeile()
        inhalt.addView(gesamt)
        inhalt.addView(anzahl)
        inhalt.addView(zeile(getString(R.string.family_same_wifi)))
        if (namen.isEmpty()) inhalt.addView(zeile("Noch kein Familienmitglied gekoppelt."))

        val scroll = ScrollView(this).apply { addView(inhalt) }
        val dialog = AlertDialog.Builder(this).setTitle(getString(R.string.family_background_access))
            .setView(scroll).setNegativeButton("‹ " + getString(R.string.settings_back), null)
            .setPositiveButton(getString(R.string.family_stop_background), null).familienSicherAnzeigen()
        val beenden = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        val dunkel = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val aktivFarbe = if (dunkel) 0xFF81C784.toInt() else 0xFF216637.toInt()
        data class Karte(val status: TextView, val schalter: android.widget.Switch, val dauer: Button)
        val karten = linkedMapOf<String, Karte>()

        fun aktualisieren() {
            if (!dialog.isShowing || !entsperrt || !appImVordergrund) return
            val erreichbar = DemoProfil.aktiv || FamilienHintergrundDienst.erreichbar()
            val rest = namen.keys.associateWith {
                if (DemoProfil.aktiv) rechte.dauer(it).minuten?.times(60_000L)
                else FamilienHintergrundDienst.rest(it)
            }
            val aktive = rest.values.count { it != 0L }
            val startet = namen.keys.any(FamilienHintergrundDienst::startAusstehend)
            gesamt.text = when {
                DemoProfil.aktiv -> "Demo · Simulierte Zugriffe"
                aktive > 0 && erreichbar -> getString(R.string.family_background_active)
                aktive > 0 -> "Autorisierung aktiv · WLAN-Dienst nicht erreichbar"
                startet -> getString(R.string.family_background_starting)
                else -> FamilienHintergrundDienst.letzteMeldung ?: getString(R.string.family_background_inactive)
            }
            anzahl.text = getString(R.string.family_background_enabled_count, aktive, namen.size)
            beenden.isEnabled = aktive > 0 || startet
            for ((peer, karte) in karten) {
                val uebrig = rest[peer]
                val an = uebrig != 0L
                val wartet = FamilienHintergrundDienst.startAusstehend(peer)
                karte.schalter.isChecked = an || wartet
                karte.status.setTextColor(if (an && erreichbar) aktivFarbe else sekundaerTextfarbe)
                val status = when {
                    wartet -> "Wird gestartet"
                    !an -> getString(R.string.family_access_inactive)
                    erreichbar -> getString(R.string.family_access_active)
                    else -> getString(R.string.family_access_service_unavailable)
                }
                val restText = when {
                    !an -> ""
                    uebrig == null -> " · " + getString(R.string.family_duration_unlimited)
                    else -> {
                        val sekunden = (uebrig + 999) / 1000
                        " · Noch " + if (sekunden < 60) "$sekunden Sek." else "${sekunden / 60} Min. ${sekunden % 60} Sek."
                    }
                }
                karte.status.text = status + restText
                val dauer = rechte.dauer(peer).takeUnless { it == FamilienFreigabedauer.AUS }
                    ?: FamilienFreigabedauer.MINUTEN_30
                karte.dauer.text = getString(R.string.family_access_duration, familienDauerTitel(dauer))
            }
        }

        for ((peer, name) in namen) {
            val karte = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = hintergrund(kartenFarbe, 14f)
                setPadding(dp(12), dp(8), dp(12), dp(8))
            }
            val schalter = android.widget.Switch(this).apply {
                text = getString(R.string.family_background_access)
                setTextColor(dunkelblau)
                minimumHeight = dp(48)
                contentDescription = getString(R.string.family_background_for, name)
            }
            val initialen = name.split(Regex("""\s+""")).mapNotNull { wort -> wort.firstOrNull { it.isLetter() } }
                .take(2).joinToString("").uppercase(Locale.getDefault())
            karte.addView(zeile(listOf(initialen, name).filter { it.isNotBlank() }.joinToString(" · ")).apply {
                textSize = 17f
                setTextColor(dunkelblau)
                setTypeface(null, Typeface.BOLD)
            })
            karte.addView(zeile(if (zugriffe == null) "Dokumentenfreigaben konnten nicht geladen werden."
                else "Dokumentenfreigaben · ${zugriffe[peer].orEmpty().size} zugängliche Dokumente"))
            val status = zeile()
            karte.addView(status)
            karte.addView(schalter)
            val dauerKnopf = Button(this).apply { isAllCaps = false; minimumHeight = dp(48) }
            karte.addView(dauerKnopf)
            karten[peer] = Karte(status, schalter, dauerKnopf)
            inhalt.addView(karte, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            schalter.setOnClickListener {
                if (DemoProfil.aktiv) {
                    rechte.speichern(peer, if (schalter.isChecked) FamilienFreigabedauer.STUNDE else FamilienFreigabedauer.AUS)
                    aktualisieren()
                    return@setOnClickListener
                }
                if (!entsperrt || !appImVordergrund) return@setOnClickListener
                if (FamilienHintergrundDienst.rest(peer) != 0L || FamilienHintergrundDienst.startAusstehend(peer)) {
                    FamilienHintergrundDienst.geraetBeenden(peer)
                    aktualisieren()
                } else {
                    val dauer = rechte.dauer(peer).takeUnless { it == FamilienFreigabedauer.AUS }
                        ?: FamilienFreigabedauer.MINUTEN_30
                    aktualisieren()
                    familienHintergrundAktivieren(peer, dauer, ::aktualisieren)
                }
            }
            dauerKnopf.setOnClickListener {
                val auswahl = FamilienFreigabedauer.entries.filter { it != FamilienFreigabedauer.AUS }
                val bisher = rechte.dauer(peer).takeUnless { it == FamilienFreigabedauer.AUS }
                    ?: FamilienFreigabedauer.MINUTEN_30
                AlertDialog.Builder(this).setTitle(getString(R.string.family_access_duration_for, name))
                    .setSingleChoiceItems(auswahl.map(::familienDauerTitel).toTypedArray(), auswahl.indexOf(bisher)) { fenster, i ->
                        if (!entsperrt || !appImVordergrund) return@setSingleChoiceItems
                        val neu = auswahl[i]
                        if (rechte.speichern(peer, neu)) FamilienHintergrundDienst.dauerAendern(peer, neu)
                        else meldung("Dauer konnte nicht gespeichert werden.")
                        fenster.dismiss()
                        aktualisieren()
                    }.setNegativeButton(android.R.string.cancel, null).sitzungDialogAnzeigen()
            }
            if (peer == nurPeer) scroll.post { scroll.smoothScrollTo(0, karte.top) }
        }
        beenden.setOnClickListener {
            if (!entsperrt || !appImVordergrund) return@setOnClickListener
            FamilienHintergrundDienst.beenden(this)
            aktualisieren()
        }
        val refresh = object : Runnable {
            override fun run() {
                if (!dialog.isShowing) return
                aktualisieren()
                inhalt.postDelayed(this, 1_000L)
            }
        }
        dialog.setOnDismissListener { inhalt.removeCallbacks(refresh) }
        refresh.run()
    }

    private fun familienHintergrundAktivieren(peer: String, dauer: FamilienFreigabedauer, aktualisieren: () -> Unit) {
        if (!entsperrt || !appImVordergrund) return
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 109)
            return
        }
        val manager = getSystemService(android.app.NotificationManager::class.java)
        if (!manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(FamilienHintergrundDienst.KANAL)?.importance == android.app.NotificationManager.IMPORTANCE_NONE) {
            meldung("Aktiviere zuerst die Benachrichtigungen für das Familienarchiv.")
            return
        }
        val genauerStandortFehlt = Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED
        val dialog = AlertDialog.Builder(this).setTitle("Hintergrundzugriff aktivieren?")
            .setMessage("${familienName(peer)} · ${dauer.titel}\n\nNur bereits freigegebene PDFs im aktuellen privaten WLAN. Die lokale App-Sperre bleibt aktiv." +
                if (genauerStandortFehlt) "\n\nFür die automatische Rückkehr zu diesem WLAN benötigt Android die Standortberechtigung. DokumentenPilot nutzt sie nur zur WLAN-Erkennung." else "")
            .setPositiveButton("Zugriff starten") { _, _ ->
                if (!entsperrt || !appImVordergrund) return@setPositiveButton
                val gestartet = runCatching {
                    val netz = FamilienTestWlan.erfassen(getSystemService(android.net.ConnectivityManager::class.java))
                    check(FamilienHintergrundDienst.netzErlaubt(netz))
                    check(FamilienHintergrundRechte(this).speichern(peer, dauer))
                    FamilienHintergrundDienst.starten(this, peer, netz.netz)
                }.isSuccess
                aktualisieren()
                if (!gestartet) meldung("Prüfe das ursprüngliche private WLAN oder beende zuerst die laufenden Hintergrundfreigaben.")
            }.setNegativeButton(android.R.string.cancel, null)
        if (genauerStandortFehlt) dialog.setNeutralButton("WLAN-Erkennung erlauben") { _, _ ->
            requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION,
                android.Manifest.permission.ACCESS_COARSE_LOCATION), 112)
        }
        dialog.sitzungDialogAnzeigen()
    }

    private fun familienEmpfangStarten(status: TextView) {
        if (DemoProfil.aktiv) return
        if (!familienArchivTestVerfuegbar || !entsperrt || !appImVordergrund || !familienSeite) return
        familienEmpfangBeenden()
        if (FamilienGeraeteVertrauen(this).bestaetigtePeers().isEmpty()) {
            status.text = getString(R.string.family_no_paired_device)
            return
        }
        val pilot = FamilienTestPilot(this)
        familienEmpfang = pilot
        status.text = getString(R.string.family_serving_archive)
        Thread {
            val cm = getSystemService(android.net.ConnectivityManager::class.java)
            val netz = runCatching { FamilienTestWlan.erfassen(cm) }.getOrNull()
            val bereit = netz != null && runCatching {
                pilot.wlanUeberwachen(cm)
                val archiv = familienArchivAustausch(pilot) {}
                runOnUiThread {
                    if (familienEmpfang === pilot) status.text = getString(R.string.family_archive_available)
                }
                pilot.archivBereitstellen(getSystemService(android.net.nsd.NsdManager::class.java), archiv) { peer ->
                    if (familienEmpfang === pilot) familienEmpfangPeer = peer
                    familienLetzteVerbindung.edit().putLong(peer, System.currentTimeMillis()).apply()
                }
            }.isSuccess
            pilot.close()
            runOnUiThread {
                if (familienEmpfang === pilot) {
                    familienEmpfang = null
                    familienEmpfangPeer = null
                    if (bereit && netz?.gueltig() == true && entsperrt && familienSeite && appImVordergrund) {
                        familienEmpfangStarten(status)
                    } else {
                        status.text = getString(R.string.family_archive_unavailable)
                    }
                }
            }
        }.start()
    }

    private var familienVerbindungsversuch = 0
    private var familienVerbindet = false

    private fun familienPartnerarchivOeffnen(
        peer: String, status: TextView, laufend: android.widget.ProgressBar,
        nurSynchronisieren: Boolean = false, danach: (Boolean) -> Unit = {}
    ) {
        if (DemoProfil.aktiv) return
        if (!familienArchivTestVerfuegbar || !entsperrt || !appImVordergrund || familienPilot != null || familienVerbindet) return
        val auftrag = ++familienVerbindungsversuch
        familienSuchtext = ""
        familienSuchbereich = 0
        familienArchivNavigation = FamilienArchivNavigation()
        val name = familienName(peer)
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        fun gueltig() = auftrag == familienVerbindungsversuch && entsperrt && appImVordergrund &&
            familienGeteiltSeite && status.isAttachedToWindow
        fun versuchen(nummer: Int) {
            if (!gueltig()) {
                familienVerbindet = false
                return
            }
            familienVerbindet = true
            laufend.visibility = View.VISIBLE
            status.text = if (nurSynchronisieren) "Freigaben werden aktualisiert …"
                else if (nummer == 0) "Archiv wird geöffnet …"
                else "$name · Verbindung wird wiederhergestellt …"
            val pilot = FamilienTestPilot(this)
            familienPilot = pilot
            var lokalesDokument: String? = null
            var authentifiziert = false
            Thread {
                val wlan = runCatching { FamilienTestWlan.erfassen(cm) }.isSuccess
                val verbunden = wlan && runCatching {
                    pilot.wlanUeberwachen(cm)
                    pilot.archivOeffnen(getSystemService(android.net.nsd.NsdManager::class.java), peer,
                        familienArchivAustausch(pilot, wiederverbinden = true, nurSynchronisieren = nurSynchronisieren) { lokalesDokument = it }, bearbeiten = !nurSynchronisieren) { geraet, hintergrund ->
                        authentifiziert = true
                        familienLetzteVerbindung.edit().putLong(geraet, System.currentTimeMillis()).apply {
                            if (!nurSynchronisieren) putString("letztes_archiv", geraet)
                        }.apply()
                        runOnUiThread {
                            if (familienPilot === pilot && gueltig()) {
                                laufend.visibility = View.GONE
                                status.text = if (hintergrund) "$name · Verbunden · Hintergrundzugriff autorisiert"
                                    else "$name · Verbunden"
                            }
                        }
                    }
                }.getOrDefault(false)
                pilot.close()
                FamilienEmpfangDienst.beenden(applicationContext, pilot, abbrechen = false)
                runOnUiThread {
                    if (familienPilot !== pilot) return@runOnUiThread
                    familienPilot = null
                    val uebernahmeUnterbrochen = familienUebernahme != null
                    familienUebernahmeBeenden()
                    if (!gueltig()) {
                        familienVerbindet = false
                        return@runOnUiThread
                    }
                    if (uebernahmeUnterbrochen) meldung("Dokument konnte nicht vollständig übernommen werden. Versuche es erneut.")
                    if (!verbunden && !authentifiziert && !nurSynchronisieren && nummer < 2) {
                        laufend.visibility = View.VISIBLE
                        status.text = "$name · Verbindung wird wiederhergestellt …"
                        sperrHandler.postDelayed({
                            if (gueltig()) versuchen(nummer + 1)
                        }, if (nummer == 0) 500L else 1_500L)
                        return@runOnUiThread
                    }
                    familienVerbindet = false
                    laufend.visibility = View.GONE
                    familienArchivNavigation = null
                    familienSuchtext = ""
                    status.text = when {
                        verbunden -> if (nurSynchronisieren) "Aktualisiert · Verbindung beendet" else "Archiv geschlossen"
                        authentifiziert -> getString(R.string.family_archive_unavailable)
                        !wlan -> "WLAN nicht verfügbar"
                        else -> "$name derzeit nicht erreichbar · Letzter bekannter Bestand bleibt verfügbar, solange gültig"
                    }
                    danach(verbunden || authentifiziert)
                    lokalesDokument?.let {
                        familienEmpfangBeenden()
                        familienSeite = false
                        familienGeteiltSeite = false
                        dokumentOeffnen(it)
                    }
                }
            }.start()
        }
        versuchen(0)
    }

    private fun familienArchivKatalog(owner: String) =
        FamilienArchivDaten.katalog(this, owner, dokumente, ::kategorieVon)

    private data class FamilienArchivPdf(val titel: String, val renderer: android.graphics.pdf.PdfRenderer)

    private fun familienArchivAustausch(
        pilot: FamilienTestPilot, wiederverbinden: Boolean = false, nurSynchronisieren: Boolean = false,
        lokalOeffnen: (String) -> Unit
    ): FamilienArchivAustausch {
        val owner = FamilienGeraeteIdentitaet.laden().fingerprint
        val store = FamilienArchivFreigaben(this)
        val trust = FamilienGeraeteVertrauen(this)
        fun katalog(id: String? = null): Pair<List<FamilienArchivDaten.Eintrag>, List<String>> {
            val antwort = java.util.concurrent.CompletableFuture<Pair<List<Pair<String, String>>, List<String>>>()
            runOnUiThread {
                if (!familienPilotGueltig(pilot) || !entsperrt || !appImVordergrund || !pilot.aktiv()) {
                    antwort.complete(emptyList<Pair<String, String>>() to emptyList())
                } else {
                    val titel = if (id == null) dokumente.toList() else dokumente.filter { it.first == id }
                    antwort.complete(titel to kategorien.filter { it != mappenImportKategorie })
                }
            }
            val (titel, ordner) = antwort.get(5, java.util.concurrent.TimeUnit.SECONDS)
            if (titel.isEmpty() || !pilot.aktiv()) return emptyList<FamilienArchivDaten.Eintrag>() to ordner
            return FamilienArchivDaten.katalog(this, owner, titel) {
                dokumentKategorien.lesen(it) ?: "Allgemein"
            } to ordner
        }
        fun zugriff(peer: String, id: String) = FamilienArchivZugriff(owner,
            bestaetigt = { trust.status(it) == FamilienGeraeteVertrauen.Status.BESTAETIGT },
            aktiv = pilot::aktiv,
            katalog = { katalog(id).first.map { it.dokument } },
            freigaben = { store.lesen(owner, peer)?.freigaben.orEmpty() },
            privat = { store.lesen(owner, peer)?.privat.orEmpty() },
            lesen = {
                require(FamilienArchivAustausch.gueltig(it))
                val datei = File(filesDir, "dokumente/$it")
                require(datei.length() in 1L..(FamilienArchivAustausch.MAX_PDF + 64L))
                dokumentEntschluesseln(it)
            },
            ausgeschlossen = { store.lesen(owner, peer)?.ausgeschlossen(it) ?: true })
        fun aendern(
            peer: String, id: String,
            anwenden: (FamilienArchivDaten.Eintrag, FamilienArchivFreigaben.Regeln) -> Boolean
        ): Boolean {
            val auftrag = java.util.concurrent.FutureTask {
                if (!entsperrt || !appImVordergrund || !familienPilotGueltig(pilot) || !pilot.aktiv()) {
                    return@FutureTask false
                }
                val eintrag = familienArchivKatalog(owner).singleOrNull { it.dokument.id == id }
                    ?: return@FutureTask false
                val regeln = store.lesen(owner, peer) ?: return@FutureTask false
                if (regeln.ausgeschlossen(eintrag.dokument) || !pilot.aktiv()) return@FutureTask false
                if (!anwenden(eintrag, regeln)) return@FutureTask false
                listeAktualisieren()
                true
            }
            runOnUiThread(auftrag)
            return try {
                auftrag.get()
            } catch (_: java.util.concurrent.ExecutionException) {
                false
            }
        }
        fun importErlaubt(peer: String, ziel: String, kategorien: List<String>): Boolean {
            val regeln = store.lesen(owner, peer) ?: return false
            return ziel in kategorien && ziel != mappenImportKategorie && ziel !in regeln.privateKategorien &&
                FamilienArchivRegeln.darfEinreichen(owner, peer, ziel, regeln.freigaben)
        }
        return FamilienArchivAustausch(
            katalog = { peer ->
                val regeln = store.lesen(owner, peer)
                val (eintraege, kategorien) = katalog()
                if (regeln == null) null
                else FamilienArchivDaten.neuesAngebot(peer, eintraege, kategorien, regeln, bearbeiten = true)
            },
            lesen = { peer, id, weitergeben ->
                FamilienGrossTransfer.legacyErlaubt(this, id) && zugriff(peer, id).ansehen(peer, id, weitergeben)
            },
            blockQuelle = { _, id -> FamilienGrossTransfer.quelle(this, id) },
            blockEmpfangen = { eintrag, anfrage, input, groesse, aktiv, verbunden ->
                familienBlockEmpfangen(pilot, eintrag, anfrage, input, groesse, aktiv, verbunden)
            },
            darfAnsehen = { peer, id -> zugriff(peer, id).darfAnsehen(peer, id) },
            darfKopie = { peer, id, kopie ->
                pilot.aktiv() && FamilienArchivDaten.darfKopie(peer, katalog(id).first, id, kopie, store.lesen(owner, peer))
            },
            kopieEmpfangen = { eintrag, anfrage, bytes, verbunden ->
                familienKopieEmpfangen(pilot, eintrag, anfrage, bytes, verbunden)
            },
            uebernahmeFortschritt = { position, gesamt ->
                val prozent = (position.toLong() * 100 / gesamt).toInt()
                familienUebernahme?.let { arbeit ->
                    runOnUiThread {
                        if (familienUebernahme === arbeit && familienPilot === pilot) {
                            arbeit.text.text = "Dokument wird übertragen … $prozent %"
                            arbeit.balken.isIndeterminate = false
                            arbeit.balken.progress = prozent
                        }
                    }
                }
            },
            katalogEmpfangen = { peer, eintraege, _ ->
                if (wiederverbinden && pilot.aktiv()) {
                    val gespeichert = FamilienSynchronbestand(this).speichern(peer, eintraege, pilot::aktiv)
                    if (nurSynchronisieren) check(gespeichert)
                }
            },
            auswaehlen = { peer, eintraege, importZiele, verbunden ->
                if (nurSynchronisieren) null
                else familienArchivDokumentWaehlen(pilot, peer, eintraege, importZiele, lokalOeffnen, verbunden, wiederverbinden)
            },
            einreichZiele = { peer -> katalog().second.let { liste ->
                liste.filter { importErlaubt(peer, it, liste) }
            } },
            darfEinreichen = { peer, ziel -> importErlaubt(peer, ziel, katalog().second) },
            lokalePdf = { id ->
                val eintrag = katalog().first.singleOrNull { it.dokument.id == id }
                val datei = File(filesDir, "dokumente/$id")
                if (eintrag == null || !pilot.aktiv() ||
                    !FamilienArchivAustausch.gueltigerTitel(eintrag.titel) ||
                    datei.length() !in 1L..(FamilienArchivAustausch.MAX_PDF + 64L)) null
                else FamilienArchivAustausch.LokalePdf(eintrag.titel, dokumentEntschluesseln(id))
            },
            pdfEinreichen = { peer, ziel, titel, bytes ->
                runCatching {
                    familienPdfRenderer(bytes).use { check(it.pageCount > 0) }
                    val importBytes = bytes.copyOf()
                    val generation = ocrGeneration
                    val auftrag = java.util.concurrent.FutureTask {
                        try {
                            if (ziel !in katalog().second) return@FutureTask false
                            val id = archivImportSchreiben(pdfDateiname(titel), importBytes, ziel) {
                                check(generation == ocrGeneration && appImVordergrund && familienPilotGueltig(pilot) &&
                                    pilot.aktiv() && importErlaubt(peer, ziel, listOf(ziel)))
                            } ?: return@FutureTask false
                            runOnUiThread {
                                if (entsperrt && appImVordergrund && generation == ocrGeneration) {
                                    archivAenderungEinlesen()
                                    importOcrEinreihen(id)
                                } else archivExternVeraendert.set(true)
                            }
                            true
                        } finally {
                            importBytes.fill(0)
                        }
                    }
                    duplikatArbeiter.execute(auftrag)
                    auftrag.get()
                }.getOrDefault(false)
            },
            umbenennen = { peer, id, alterTitel, titel ->
                aendern(peer, id) { eintrag, regeln ->
                    val doc = eintrag.dokument
                    if (eintrag.titel != alterTitel || !FamilienArchivAustausch.gueltigerTitel(titel) ||
                        !FamilienBerechtigungen.erlaubt(peer, doc, FamilienBerechtigungen.Aktion.ANSEHEN, regeln.freigaben) ||
                        !FamilienBerechtigungen.erlaubt(peer, doc, FamilienBerechtigungen.Aktion.UMBENENNEN, regeln.freigaben) ||
                        !pilot.aktiv()) return@aendern false
                    dokumentNamenSpeichern(id, pdfDateiname(titel))
                    true
                }
            },
            verschieben = { peer, id, quelle, ziel ->
                aendern(peer, id) { eintrag, regeln ->
                    val doc = eintrag.dokument
                    if (quelle != doc.kategorie || ziel == mappenImportKategorie || ziel !in kategorien ||
                        regeln.ausgeschlossen(doc.copy(kategorie = ziel)) ||
                        !FamilienArchivRegeln.darfVerschieben(peer, doc, ziel, regeln.freigaben) ||
                        !pilot.aktiv()) return@aendern false
                    val bisher = dokumentKategorien.lesen(id)
                    if (dokumentKategorien.speichern(id, ziel)) {
                        kategorieCache[id] = ziel
                        true
                    } else {
                        dokumentKategorien.speichern(id, bisher)
                        if (bisher == null) kategorieCache.remove(id) else kategorieCache[id] = bisher
                        false
                    }
                }
            },
            loeschen = { peer, angeboten ->
                val antwort = java.util.concurrent.CompletableFuture<Boolean>()
                val frist = android.os.SystemClock.elapsedRealtime() + 30_000
                val auftrag = Runnable {
                    fun aktuellerEintrag(): FamilienArchivDaten.Eintrag? {
                        if (!entsperrt || !appImVordergrund || !familienPilotGueltig(pilot) || !pilot.aktiv() ||
                            android.os.SystemClock.elapsedRealtime() >= frist || antwort.isDone) return null
                        val eintrag = familienArchivKatalog(owner).singleOrNull { it.dokument.id == angeboten.id }
                            ?: return null
                        val doc = eintrag.dokument
                        val regeln = store.lesen(owner, peer) ?: return null
                        return eintrag.takeIf {
                            eintrag.titel == angeboten.titel && doc.kategorie == angeboten.quellKategorie &&
                                !regeln.ausgeschlossen(doc) &&
                                FamilienBerechtigungen.erlaubt(peer, doc, FamilienBerechtigungen.Aktion.ANSEHEN, regeln.freigaben) &&
                                FamilienBerechtigungen.erlaubt(peer, doc, FamilienBerechtigungen.Aktion.LOESCHEN, regeln.freigaben)
                        }
                    }
                    val eintrag = runCatching { aktuellerEintrag() }.getOrNull()
                    if (eintrag == null) {
                        antwort.complete(false)
                        return@Runnable
                    }
                    val name = familienName(peer)
                    val dialog = AlertDialog.Builder(this)
                        .setTitle("Löschen im eigenen Archiv bestätigen")
                        .setMessage("$name möchte „${eintrag.titel}“ dauerhaft aus deinem Archiv löschen.")
                        .setPositiveButton("Dauerhaft löschen") { _, _ ->
                            val geloescht = runCatching {
                                val aktuell = aktuellerEintrag() ?: return@runCatching false
                                pilot.aktiv() && dokumentEntfernen(aktuell.dokument.id)
                            }.getOrDefault(false)
                            antwort.complete(geloescht)
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .setOnDismissListener { antwort.complete(false) }
                        .familienSicherAnzeigen()
                    antwort.whenComplete { _, _ -> runOnUiThread { dialog.dismiss() } }
                }
                runOnUiThread(auftrag)
                try {
                    antwort.get(35, java.util.concurrent.TimeUnit.SECONDS)
                } catch (_: java.util.concurrent.TimeoutException) {
                    antwort.complete(false)
                    false
                }
            },
            aenderungGemeldet = { gespeichert ->
                runOnUiThread {
                    if (familienPilotGueltig(pilot) && entsperrt && appImVordergrund) {
                        meldung(if (gespeichert) "Änderung im Partnerarchiv gespeichert." else "Das Partnerarchiv hat die Änderung abgelehnt.")
                    }
                }
            },
            empfangen = { eintrag, bytes, verlaengern ->
                if (wiederverbinden) runOnUiThread {
                    val peer = familienAktuellesArchiv
                    if (familienPilot === pilot && peer != null) {
                        val liste = familienZuletzt.getOrPut(peer) { mutableListOf() }
                        liste.remove(eintrag.id)
                        liste.add(0, eintrag.id)
                        if (liste.size > 50) liste.removeAt(liste.lastIndex)
                    }
                }
                val renderer = familienPdfRenderer(bytes)
                bytes.fill(0)
                familienArchivVorschau(pilot, FamilienArchivPdf(eintrag.titel, renderer), verlaengern)
            })
    }

    private fun familienPdfRenderer(bytes: ByteArray): android.graphics.pdf.PdfRenderer {
        val datei = File.createTempFile("familien-test-", ".pdf", cacheDir)
        return try {
            val fd = android.os.ParcelFileDescriptor.open(datei, android.os.ParcelFileDescriptor.MODE_READ_WRITE)
            try {
                check(datei.delete()) { "Temporäre PDF konnte nicht entkoppelt werden" }
                val schreibFd = android.os.ParcelFileDescriptor.dup(fd.fileDescriptor)
                android.os.ParcelFileDescriptor.AutoCloseOutputStream(schreibFd).use { it.write(bytes) }
                android.system.Os.lseek(fd.fileDescriptor, 0, android.system.OsConstants.SEEK_SET)
                android.graphics.pdf.PdfRenderer(fd)
            } catch (e: Exception) {
                fd.close()
                throw e
            }
        } finally {
            datei.delete()
        }
    }

    private val duplikatArbeiter = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val archivDuplikate by lazy { ArchivDuplikate(applicationContext) }

    private fun archivImportSchreiben(
        titel: String, pdf: ByteArray, kategorie: String, quelle: String? = null,
        text: String? = null, vorhandenesVerknuepfen: Boolean = false, wiederverwendet: () -> Unit = {},
        vorSchreiben: () -> Unit = {},
        pruefen: () -> Unit
    ): String? {
        check(android.os.Looper.myLooper() != mainLooper)
        pruefen()
        val hash = DokumentDuplikate.sha256(pdf)
        val treffer = archivDuplikate.finden(titel, pdf, hash, quelle, text, pruefen)
        if (treffer != null) {
            pruefen()
            val kategorieAlt = dokumentKategorien.lesen(treffer.id).orEmpty()
            val mappen = UnterlagenMappen(this).laden().filter { treffer.id in it.dokumentIds }.map { it.name }
            val verknuepfen = vorhandenesVerknuepfen && treffer.art == DokumentDuplikate.Art.IDENTISCH
            if (!duplikatEntscheidung(treffer, kategorieAlt, mappen, pruefen, verknuepfen)) return null
            pruefen()
            if (verknuepfen) { wiederverwendet(); return treffer.id }
        }
        pruefen()
        vorSchreiben()
        return archivPdfSchreiben("${UUID.randomUUID()}.dp", titel, pdf, kategorie, pruefen, hash, quelle)
    }

    private fun duplikatEntscheidung(
        treffer: ArchivDuplikate.Treffer, kategorie: String, mappen: List<String>, pruefen: () -> Unit, verknuepfen: Boolean
    ): Boolean {
        val antwort = java.util.concurrent.CompletableFuture<Boolean>()
        var dialog: AlertDialog? = null
        val generation = ocrGeneration
        runOnUiThread {
            if (antwort.isDone || !entsperrt || !appImVordergrund || generation != ocrGeneration || isDestroyed) {
                antwort.complete(false)
                return@runOnUiThread
            }
            importArbeitBeenden()
            val (titel, hinweis) = when (treffer.art) {
                DokumentDuplikate.Art.IDENTISCH -> R.string.duplicate_exact_title to R.string.duplicate_exact_message
                DokumentDuplikate.Art.TITEL -> R.string.duplicate_name_title to R.string.duplicate_name_message
                DokumentDuplikate.Art.MOEGLICH -> R.string.duplicate_possible_title to R.string.duplicate_possible_message
            }
            val infos = buildList {
                add(getString(if (verknuepfen) R.string.request_use_existing else hinweis))
                add(treffer.titel)
                add(getString(R.string.duplicate_category, kategorieAnzeigename(kategorie.ifBlank { "Allgemein" })))
                add(getString(R.string.duplicate_folders,
                    mappen.joinToString(", ").ifBlank { getString(R.string.external_import_no_folder) }))
            }
            dialog = AlertDialog.Builder(this).setTitle(titel).setMessage(infos.joinToString("\n\n"))
                .setPositiveButton(if (verknuepfen) R.string.request_use_existing_button else R.string.duplicate_yes) { _, _ -> antwort.complete(true) }
                .setNegativeButton(R.string.duplicate_no) { _, _ -> antwort.complete(false) }
                .setNeutralButton(R.string.duplicate_open, null)
                .setOnDismissListener { antwort.complete(false) }.sitzungDialogAnzeigen()
            dialog?.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                if (!antwort.isDone) duplikatVorschau(treffer, antwort, generation)
            }
        }
        try {
            val ende = android.os.SystemClock.elapsedRealtime() + 5 * 60_000L
            while (android.os.SystemClock.elapsedRealtime() < ende) {
                pruefen()
                try {
                    return antwort.get(200, java.util.concurrent.TimeUnit.MILLISECONDS)
                } catch (_: java.util.concurrent.TimeoutException) {
                    // Recheck authorization while waiting for a local decision.
                }
            }
            return false
        } finally {
            antwort.complete(false)
            runOnUiThread { dialog?.dismiss() }
        }
    }

    private fun duplikatVorschau(treffer: ArchivDuplikate.Treffer,
                                  antwort: java.util.concurrent.CompletableFuture<Boolean>, generation: Int) {
        var seite = 0
        var gesamt = 0
        var bitmap: Bitmap? = null
        val ansicht = android.widget.ImageView(this).apply { adjustViewBounds = true }
        val dialog = AlertDialog.Builder(this).setTitle(treffer.titel)
            .setView(android.widget.ScrollView(this).apply { addView(ansicht) })
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.duplicate_previous, null)
            .setNegativeButton(R.string.duplicate_next, null)
            .setOnDismissListener { ansicht.setImageDrawable(null); bitmap?.recycle(); bitmap = null }
            .sitzungDialogAnzeigen()
        val weiter = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
        val zurueck = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        fun seiteLaden(index: Int) {
            weiter.isEnabled = false
            zurueck.isEnabled = false
            archivArbeiter.execute {
                if (antwort.isDone || generation != ocrGeneration || !appImVordergrund) return@execute
                val bild = runCatching {
                    val bytes = dokumentEntschluesseln(treffer.id)
                    try {
                        familienPdfRenderer(bytes).use { renderer ->
                            renderer.pageCount to renderer.openPage(index).use(::importVorschaubild)
                        }
                    } finally { bytes.fill(0) }
                }.getOrNull()
                runOnUiThread {
                    if (antwort.isDone || generation != ocrGeneration || !appImVordergrund || !dialog.isShowing) {
                        bild?.second?.recycle()
                        dialog.dismiss()
                        return@runOnUiThread
                    }
                    if (bild == null) {
                        meldung(getString(R.string.ui_text_045))
                        dialog.dismiss()
                        return@runOnUiThread
                    }
                    gesamt = bild.first
                    seite = index
                    ansicht.setImageBitmap(bild.second)
                    bitmap?.recycle()
                    bitmap = bild.second
                    dialog.setTitle("${treffer.titel} · ${seite + 1}/$gesamt")
                    weiter.isEnabled = seite + 1 < gesamt
                    zurueck.isEnabled = seite > 0
                }
            }
        }
        weiter.setOnClickListener { if (seite + 1 < gesamt) seiteLaden(seite + 1) }
        zurueck.setOnClickListener { if (seite > 0) seiteLaden(seite - 1) }
        antwort.whenComplete { _, _ -> runOnUiThread { dialog.dismiss() } }
        seiteLaden(0)
    }

    @Synchronized
    private fun archivPdfSchreiben(id: String, titel: String, bytes: ByteArray, kategorie: String, pruefen: () -> Unit,
                                   hash: String? = null, quelle: String? = null): String? {
        return archivDateiSchreiben(id, titel, kategorie, hash ?: DokumentDuplikate.sha256(bytes), quelle, pruefen) { staging ->
            if (bytes.size in (FamilienArchivAustausch.MAX_PDF + 1)..SicherungFormat.MAX_PDF_DATEI) {
                FamilienGrossTransfer.platz(checkNotNull(staging.parentFile), ArchivPdfBloecke.dateilaenge(bytes.size))
                SicherungPdf.ablegen(staging, bytes.size, schluesselHolen(), pruefen, blockformat = true) { it.write(bytes) }
            } else {
                val verschluesselt = datenVerschluesseln(bytes)
                java.io.FileOutputStream(staging).use {
                    it.write(verschluesselt)
                    it.fd.sync()
                }
            }
        }
    }

    @Synchronized
    private fun archivDateiSchreiben(id: String, titel: String, kategorie: String, hash: String, quelle: String?,
                                     pruefen: () -> Unit, familienOcr: Boolean = false,
                                     ablegen: (File) -> Unit): String? {
        require(FamilienArchivAustausch.gueltig(id))
        val index = FamilienArchivDaten.indexLesen(this)
        val ordner = File(filesDir, "dokumente")
        if (!ordner.isDirectory) check(ordner.mkdirs())
        val staging = File(ordner, if (familienOcr) "$id.familien-einreichung" else "$id.einreichung")
        val datei = File(ordner, id)
        archivDateitransaktionenWiederherstellen(index)
        if (index.any { it.first == id }) {
            check(datei.isFile)
            return null
        }
        check(!datei.exists())
        try {
            ablegen(staging)
            pruefen()
            check(dokumentKategorien.speichern(id, kategorie))
            archivDuplikate.speichern(id, hash, quelle)
            pruefen()
            dokumentIndexSpeichern(index + (id to titel))
        } catch (e: Exception) {
            staging.delete()
            runCatching { archivDuplikate.entfernen(id) }
            runCatching { dokumentKategorien.speichern(id, null) }
            einstellungen.edit().remove(id).commit()
            throw e
        }
        // If the process stops before the rename, index loading completes the move.
        if (familienOcr) ocrWarteschlange.familienImportEinreihen(id)
        check(staging.renameTo(datei))
        return id
    }

    private data class FamilienUebernahme(
        val dialog: AlertDialog, val text: TextView, val balken: android.widget.ProgressBar,
        val generation: Int, val kategorie: String,
        val abgebrochen: java.util.concurrent.atomic.AtomicBoolean = java.util.concurrent.atomic.AtomicBoolean()
    )

    @Volatile private var familienUebernahme: FamilienUebernahme? = null
    private val familienGrossEmpfang: FamilienGrossTransfer.Empfang?
        get() = FamilienEmpfangDienst.aktiv?.takeIf { it.pilot === familienPilot }?.empfang

    private fun archivEmpfangVerfuegbar(): Boolean =
        entsperrt && appImVordergrund && !isDestroyed && !isFinishing &&
            getSystemService(android.os.PowerManager::class.java).isInteractive

    private fun familienBlockEmpfangen(
        pilot: FamilienTestPilot, eintrag: FamilienArchivAustausch.Eintrag,
        anfrage: FamilienArchivAustausch.Anfrage, input: java.io.DataInputStream,
        groesse: Int, verbundenLokal: () -> Boolean, freigabe: () -> Boolean
    ) {
        val auftrag = checkNotNull(FamilienEmpfangDienst.aktiv)
        check(auftrag.pilot === pilot && auftrag.dokument == eintrag.id)
        val job = auftrag.empfang
        val app = applicationContext

        fun pruefen() {
            check(FamilienEmpfangDienst.aktiv === auftrag &&
                job.darfEmpfangen(verbundenLokal(), auftrag.dienstAktiv))
        }
        val freigabeLock = Any()
        var letzteFreigabe = 0L
        fun pruefeFreigabe(sofort: Boolean = false) = synchronized(freigabeLock) {
            pruefen()
            val jetzt = android.os.SystemClock.elapsedRealtime()
            if (sofort || jetzt - letzteFreigabe >= 600) {
                check(freigabe())
                letzteFreigabe = jetzt
            }
        }
        fun warteAufArchiv(): MainActivity {
            while (true) {
                pruefeFreigabe()
                val ui = FamilienEmpfangDienst.archivUi()
                if (job.darfUebernehmen(ui?.archivEmpfangVerfuegbar() == true, verbundenLokal(), auftrag.dienstAktiv)) {
                    pruefeFreigabe(true)
                    return checkNotNull(ui)
                }
                Thread.sleep(100)
            }
        }

        var ablage: File? = null
        try {
            while (!auftrag.dienstAktiv) {
                check(FamilienEmpfangDienst.aktiv === auftrag && job.aktiv() && verbundenLokal())
                Thread.sleep(25)
            }
            pruefen()
            FamilienGrossTransfer.speicherPruefen(app, groesse, blockformat = true)
            val ordner = FamilienGrossTransfer.ablage(app)
            ablage = ordner
            var prozent = -1
            FamilienTransferStaging.empfangenMitNachweis(ordner, input, groesse,
                { FamilienTransferProtokoll.hashLesen(input) }, ::pruefen,
                { FamilienGrossTransfer.platz(ordner, it) }) { position ->
                job.blockEmpfangen()
                val neu = (position.toLong() * 100 / groesse).toInt()
                if (neu != prozent) {
                    prozent = neu
                    runOnUiThread {
                        val arbeit = familienUebernahme
                        if (FamilienEmpfangDienst.aktiv === auftrag && appImVordergrund && arbeit != null) {
                            arbeit.balken.isIndeterminate = false
                            arbeit.balken.progress = neu
                            arbeit.text.text = getString(R.string.family_large_progress, neu)
                        }
                    }
                }
            }.use { vorbereitet ->
                val ui = warteAufArchiv()
                val ergebnis = ui.familienBlockSpeichern(vorbereitet, eintrag, anfrage, auftrag.kategorie,
                    ordner, { pruefeFreigabe() }, { pruefeFreigabe(true) })
                val uebernommen = try {
                    var fertig: Pair<String, Boolean>?
                    while (true) {
                        try {
                            fertig = ergebnis.get(600, java.util.concurrent.TimeUnit.MILLISECONDS)
                            break
                        } catch (_: java.util.concurrent.TimeoutException) {
                            pruefeFreigabe()
                        }
                    }
                    fertig
                } catch (e: Exception) {
                    job.abbrechen()
                    ergebnis.cancel(true)
                    throw e
                }
                ui.runOnUiThread {
                    if (ui.archivEmpfangVerfuegbar()) {
                        if (uebernommen != null) {
                            if (ui.archivExternVeraendert.compareAndSet(true, false)) ui.archivAenderungEinlesen()
                            ui.ocrNaechstenStarten()
                        }
                        ui.meldung(ui.getString(when {
                            uebernommen == null -> R.string.family_large_duplicate
                            uebernommen.second -> R.string.family_large_saved
                            else -> R.string.external_import_folder_failed
                        }))
                    }
                }
            }
        } catch (e: Exception) {
            val ressourcen = generateSequence<Throwable>(e) { it.cause }.any { it is FamilienGrossTransfer.RessourcenFehlen }
            val ui = FamilienEmpfangDienst.archivUi()
            ui?.runOnUiThread {
                if (job.aktiv() && ui.archivEmpfangVerfuegbar())
                    ui.meldung(ui.getString(if (ressourcen) R.string.family_large_resources else R.string.family_large_failed))
            }
            throw e
        } finally {
            ablage?.deleteRecursively()
        }
    }

    private fun familienBlockSpeichern(
        vorbereitet: FamilienTransferStaging, eintrag: FamilienArchivAustausch.Eintrag,
        anfrage: FamilienArchivAustausch.Anfrage, kategorie: String, ordner: File,
        pruefeFreigabe: () -> Unit, erneuereFreigabe: () -> Unit
    ): java.util.concurrent.Future<Pair<String, Boolean>?> {
        val generation = ocrGeneration
        return duplikatArbeiter.submit<Pair<String, Boolean>?> {
            fun archivPruefen() {
                pruefeFreigabe()
                check(generation == ocrGeneration && archivEmpfangVerfuegbar())
            }
            archivPruefen()
            check(kategorie in kategorien && kategorie != mappenImportKategorie)
            val hash = vorbereitet.hash
            val groesse = vorbereitet.groesse
            if (archivDuplikate.findeGrossesPdf(hash, groesse, ::archivPruefen)) return@submit null
            val verwaltung = UnterlagenMappen(this)
            val mappeId = anfrage.eigeneMappe
            if (mappeId != null) check(verwaltung.laden().any { it.id == mappeId })
            FamilienGrossTransfer.platz(ordner, ArchivPdfBloecke.dateilaenge(groesse))
            val verschluesselt = File(ordner, "archiv.gcm")
            check(SicherungPdf.ablegen(verschluesselt, groesse, schluesselHolen(), ::archivPruefen, blockformat = true) { aus ->
                vorbereitet.ausgeben(aus, ::archivPruefen)
            } == hash)
            erneuereFreigabe()
            archivPruefen()
            val id = archivDateiSchreiben("${UUID.randomUUID()}.dp", pdfDateiname(eintrag.titel.take(196)),
                kategorie, hash, null, ::archivPruefen, familienOcr = true) { ziel ->
                check(verschluesselt.renameTo(ziel))
            } ?: return@submit null
            val mitMappe = runCatching {
                if (mappeId != null) {
                    checkNotNull(verwaltung.aendern(mappeId) { it.dokumentIds.add(id) })
                } else anfrage.neueMappe?.let { name ->
                    val (mappen, neu) = verwaltung.laden() to verwaltung.neueMappe(name)
                    neu.dokumentIds.add(id)
                    verwaltung.speichern(mappen + neu)
                }
            }.isSuccess
            archivExternVeraendert.set(true)
            id to mitMappe
        }
    }

    private fun familienUebernahmeAnzeigen(pilot: FamilienTestPilot, anfrage: FamilienArchivAustausch.Anfrage, blockKopie: Boolean): Boolean {
        if (familienUebernahme != null) return false
        val ziel = anfrage.eigeneKategorie?.takeIf { it in kategorien && it != mappenImportKategorie } ?: return false
        val text = TextView(this).apply {
            this.text = if (blockKopie) getString(R.string.family_large_progress, 0)
                else "Berechtigung wird überprüft …"
        }
        val balken = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = true
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(12))
            addView(text)
            addView(balken)
        }
        val builder = AlertDialog.Builder(this).setTitle(R.string.family_right_copy).setView(layout)
            .setNegativeButton(android.R.string.cancel, null)
        if (blockKopie) builder.setNeutralButton(R.string.family_large_continue, null)
        val dialog = builder.sitzungDialogAnzeigen()
        val arbeit = FamilienUebernahme(dialog, text, balken, ocrGeneration, ziel)
        familienUebernahme = arbeit
        if (blockKopie) {
            val job = FamilienEmpfangDienst.Auftrag(pilot, anfrage.id, ziel,
                FamilienGrossTransfer.Empfang(android.os.SystemClock::elapsedRealtime), resources.configuration.locales)
            if (!FamilienEmpfangDienst.starten(this, job)) {
                familienUebernahmeBeenden()
                meldung(getString(R.string.family_large_failed))
                return false
            }
        }
        fun abbrechen() {
            if (familienUebernahme === arbeit) {
                familienUebernahmeBeenden()
                pilot.close()
            }
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { abbrechen() }
        dialog.setOnCancelListener { abbrechen() }
        return true
    }

    private fun familienUebernahmeBeenden(empfangBehalten: Boolean = false) {
        if (!empfangBehalten) familienPilot?.let {
            FamilienEmpfangDienst.beenden(applicationContext, it, abbrechen = true)
        }
        val arbeit = familienUebernahme ?: return
        familienUebernahme = null
        arbeit.abgebrochen.set(true)
        arbeit.dialog.dismiss()
    }

    private fun familienUebernehmen(
        pilot: FamilienTestPilot, eintrag: FamilienArchivAustausch.Eintrag,
        anfrage: FamilienArchivAustausch.Anfrage, bytes: ByteArray, verbunden: () -> Boolean
    ) {
        val arbeit = familienUebernahme ?: return
        fun pruefen() {
            check(!arbeit.abgebrochen.get() && arbeit.generation == ocrGeneration && appImVordergrund &&
                familienPilot === pilot && pilot.aktiv())
        }
        fun phase(text: String) = runOnUiThread {
            if (familienUebernahme === arbeit) {
                arbeit.text.text = text
                arbeit.balken.isIndeterminate = true
            }
        }
        pruefen()
        // The socket thread keeps the authenticated lease alive while the existing import worker serializes writes.
        val kopie = bytes.copyOf()
        val ergebnis = java.util.concurrent.CompletableFuture<Result<Pair<String, Boolean>?>>()
        try {
            duplikatArbeiter.execute {
                val gespeichert = try {
                    runCatching {
                        pruefen()
                        phase("Dokument und Duplikate werden überprüft …")
                        familienPdfRenderer(kopie).use { check(it.pageCount > 0) }
                        val verwaltung = UnterlagenMappen(this)
                        val mappeId = anfrage.eigeneMappe
                        if (mappeId != null) check(verwaltung.laden().any { it.id == mappeId })
                        val id = archivImportSchreiben(pdfDateiname(eintrag.titel.take(196)), kopie,
                            arbeit.kategorie, vorSchreiben = { phase("Dokument wird verschlüsselt und abgelegt …") },
                            pruefen = ::pruefen) ?: return@runCatching null
                        archivExternVeraendert.set(true)
                        val mitMappe = runCatching {
                            if (mappeId != null) {
                                checkNotNull(verwaltung.aendern(mappeId) { it.dokumentIds.add(id) })
                            } else anfrage.neueMappe?.let { name ->
                                val mappen = verwaltung.laden()
                                val neu = verwaltung.neueMappe(name)
                                neu.dokumentIds.add(id)
                                verwaltung.speichern(mappen + neu)
                            }
                        }.isSuccess
                        id to mitMappe
                    }
                } finally { kopie.fill(0) }
                ergebnis.complete(gespeichert)
                runOnUiThread {
                    val aktuell = familienUebernahme === arbeit
                    if (aktuell) familienUebernahmeBeenden()
                    if (!entsperrt || !appImVordergrund || arbeit.generation != ocrGeneration) return@runOnUiThread
                    gespeichert.onSuccess { fertig ->
                        if (fertig != null) {
                            if (archivExternVeraendert.compareAndSet(true, false)) archivAenderungEinlesen()
                            importOcrEinreihen(fertig.first)
                            if (aktuell) meldung(if (fertig.second) "Dokument wurde ins eigene Archiv übernommen."
                                else getString(R.string.external_import_folder_failed))
                        }
                    }.onFailure {
                        if (aktuell) meldung("Dokument konnte nicht übernommen werden. Versuche es erneut.")
                    }
                }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            kopie.fill(0)
            throw e
        }
        try {
            while (true) {
                try {
                    ergebnis.get(600, java.util.concurrent.TimeUnit.MILLISECONDS)
                    return
                } catch (_: java.util.concurrent.TimeoutException) {
                    pruefen()
                    check(verbunden())
                }
            }
        } catch (e: Exception) {
            arbeit.abgebrochen.set(true)
            throw e
        }
    }

    private fun familienKopieEmpfangen(
        pilot: FamilienTestPilot, eintrag: FamilienArchivAustausch.Eintrag,
        anfrage: FamilienArchivAustausch.Anfrage, bytes: ByteArray, verbunden: () -> Boolean
    ) {
        if (anfrage.kopie == FamilienArchivAustausch.Kopie.UEBERNEHMEN) {
            familienUebernehmen(pilot, eintrag, anfrage, bytes, verbunden)
            return
        }
        val puffer = bytes.copyOf()
        runOnUiThread {
            var behalten = false
            try {
                if (!entsperrt || !appImVordergrund || familienPilot !== pilot) return@runOnUiThread
                val titel = pdfDateiname(eintrag.titel.take(196))
                when (anfrage.kopie) {
                    FamilienArchivAustausch.Kopie.UEBERNEHMEN -> Unit
                    FamilienArchivAustausch.Kopie.VERSENDEN -> {
                        val uri = FamilienKopieProvider.bereitstellen(this, titel, puffer)
                        behalten = true
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "application/pdf"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            clipData = android.content.ClipData.newUri(contentResolver, "PDF", uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(Intent.createChooser(send, "PDF versenden"))
                    }
                    FamilienArchivAustausch.Kopie.EXPORTIEREN -> {
                        familienExport?.fill(0)
                        familienExport = puffer
                        behalten = true
                        android.os.Handler(mainLooper).postDelayed({
                            if (familienExport === puffer) {
                                familienExport = null
                                puffer.fill(0)
                            }
                        }, 120_000L)
                        try {
                            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "application/pdf"
                                putExtra(Intent.EXTRA_TITLE, titel)
                            }, FAMILIEN_EXPORT)
                        } catch (e: Exception) {
                            familienExport = null
                            behalten = false
                            throw e
                        }
                    }
                    null -> Unit
                }
            } catch (_: Exception) {
                meldung("Die Kopie konnte nicht verarbeitet werden.")
            } finally {
                if (!behalten) puffer.fill(0)
            }
        }
    }

    private fun familienArchivDokumentWaehlen(
        pilot: FamilienTestPilot, peer: String, eintraege: List<FamilienArchivAustausch.Eintrag>,
        importZiele: List<String>, lokalOeffnen: (String) -> Unit, verbunden: () -> Boolean, wiederverbinden: Boolean
    ): FamilienArchivAustausch.Anfrage? {
        val antwort = java.util.concurrent.CompletableFuture<FamilienArchivAustausch.Anfrage?>()
        var auswahlDialog: AlertDialog? = null
        runOnUiThread {
            if (!entsperrt || !appImVordergrund || familienPilot !== pilot || !pilot.aktiv()) {
                antwort.complete(null)
                return@runOnUiThread
            }
            familienArchivAntwort = antwort
            if (wiederverbinden) {
                familienAktuellesArchiv = peer
            }
            val name = familienName(peer)
            val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            var assistentArbeit: Thread? = null
            val assistentAnzeige = AssistentArbeitsanzeige(this)
            val suche = EditText(this).apply {
                hint = "Dokumente suchen"
                if (wiederverbinden) setText(familienSuchtext)
                setSingleLine(true)
                filters = arrayOf(android.text.InputFilter.LengthFilter(250))
            }
            val assistent = Button(this).apply { setText(R.string.assistant_family_search) }
            val lokale = dokumente.filter { kategorieVon(it.first) != mappenImportKategorie }
            var texte = ocrTexte.toMap()
            val liste = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            layout.addView(suche)
            layout.addView(assistent)
            assistentAnzeige.layout.visibility = View.GONE
            layout.addView(assistentAnzeige.layout)
            fun assistentAbbrechen() {
                assistentArbeit?.interrupt()
                assistentArbeit = null
                assistent.setText(R.string.assistant_family_search)
                assistentAnzeige.layout.visibility = View.GONE
            }
            val suchbereich = Button(this)
            val sortieren = Button(this).apply { text = "A–Z" }
            val scroll = ScrollView(this).apply { addView(liste) }
            val navi = if (wiederverbinden) familienArchivNavigation ?: FamilienArchivNavigation() else FamilienArchivNavigation()
            lateinit var anzeigen: () -> Unit
            lateinit var dialog: AlertDialog
            fun zurueck() {
                if (wiederverbinden && navi.zurueck()) anzeigen()
                else dialog.dismiss()
            }
            val kopf = familienKopf(name, ::zurueck)
            layout.addView(kopf, 0)
            val werkzeuge = LinearLayout(this).apply {
                addView(suchbereich, LinearLayout.LayoutParams(0, -2, 1f))
                addView(sortieren, LinearLayout.LayoutParams(dp(70), -2))
            }
            if (wiederverbinden) layout.addView(werkzeuge)
            layout.addView(scroll, LinearLayout.LayoutParams(-1, dp(minOf(380, (resources.configuration.screenHeightDp - 245).coerceAtLeast(90)))))
            dialog = AlertDialog.Builder(this).setView(layout)
                .setOnDismissListener { assistentAbbrechen(); antwort.complete(null) }.create()
            if (Build.VERSION.SDK_INT >= 33) {
                dialog.onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                    zurueck()
                }
            }
            dialog.setOnKeyListener { _, key, event ->
                if (key == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP) {
                    zurueck()
                    true
                } else false
            }
            auswahlDialog = dialog
            if (importZiele.isNotEmpty() && lokale.isNotEmpty()) {
                val lokalArchiv = lokale.filter { FamilienArchivAustausch.gueltigerTitel(it.second) }.take(100)
                val einreichen = Button(this).apply { text = "PDF ins Partnerarchiv einreichen" }
                einreichen.isEnabled = lokalArchiv.isNotEmpty()
                layout.addView(einreichen, layout.childCount - 1)
                fun auswahl(titel: String, eintraege: List<String>, gewaehlt: (Int) -> Unit) {
                    val editor = AlertDialog.Builder(this).setTitle(titel)
                        .setItems(eintraege.toTypedArray()) { _, index -> gewaehlt(index) }
                        .setNegativeButton(android.R.string.cancel, null)
                        .create()
                    editor.setOnDismissListener {
                        if (!antwort.isDone && familienDialog === editor) familienDialog = dialog
                    }
                    antwort.whenComplete { _, _ ->
                        runOnUiThread {
                            editor.dismiss()
                            dialog.dismiss()
                        }
                    }
                    familienDialog = editor
                    if (!DemoProfil.aktiv) editor.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    editor.sitzungDialogAnzeigen()
                }
                einreichen.setOnClickListener {
                    auswahl("Freigegebene Zielkategorie", importZiele) { ziel ->
                        auswahl("Eigenes PDF zum Einreichen", lokalArchiv.map { it.second }) { wahl ->
                            if (familienPilot === pilot && entsperrt && appImVordergrund && pilot.aktiv()) {
                                antwort.complete(FamilienArchivAustausch.Anfrage(lokalArchiv[wahl].first,
                                    einreichKategorie = importZiele[ziel]))
                            }
                        }
                    }
                }
            }

            fun weiterhinAktiv() = !antwort.isDone && entsperrt && appImVordergrund &&
                familienPilot === pilot && pilot.aktiv()
            fun ausfuehren(anfrage: FamilienArchivAustausch.Anfrage) {
                if (!weiterhinAktiv()) return
                if (anfrage.kopie == FamilienArchivAustausch.Kopie.UEBERNEHMEN &&
                    !familienUebernahmeAnzeigen(pilot, anfrage,
                        eintraege.any { it.id == anfrage.id && it.blockKopie })) return
                navi.merken(scroll.scrollY)
                antwort.complete(anfrage)
                dialog.dismiss()
            }
            fun editor(builder: AlertDialog.Builder): AlertDialog {
                val fenster = builder.setNegativeButton(android.R.string.cancel, null).familienSicherAnzeigen()
                fenster.setOnDismissListener {
                    if (!antwort.isDone && familienDialog === fenster) familienDialog = dialog
                }
                antwort.whenComplete { _, _ -> runOnUiThread { fenster.dismiss() } }
                return fenster
            }
            fun kopierziel(eintrag: FamilienArchivAustausch.Eintrag) {
                val ziele = kategorien.filter { it != mappenImportKategorie }
                editor(AlertDialog.Builder(this).setTitle("Kategorie im eigenen Archiv")
                    .setItems(ziele.toTypedArray()) { _, kategorieIndex ->
                        val kategorie = ziele[kategorieIndex]
                        val mappen = UnterlagenMappen(this).laden()
                        fun anfrage(mappe: String? = null, neu: String? = null) =
                            FamilienArchivAustausch.Anfrage(eintrag.id, kopie = FamilienArchivAustausch.Kopie.UEBERNEHMEN,
                                eigeneKategorie = kategorie, eigeneMappe = mappe, neueMappe = neu)
                        val optionen = listOf("Ohne Mappe", "Neue Mappe anlegen") + mappen.map { it.name }
                        editor(AlertDialog.Builder(this).setTitle("Mappe im eigenen Archiv")
                            .setItems(optionen.toTypedArray()) { _, wahl ->
                                when (wahl) {
                                    0 -> ausfuehren(anfrage())
                                    1 -> {
                                        val name = EditText(this).apply {
                                            hint = "Name der neuen Mappe"
                                            setSingleLine()
                                            filters = arrayOf(android.text.InputFilter.LengthFilter(120))
                                        }
                                        val dialog = editor(AlertDialog.Builder(this).setTitle("Neue Mappe")
                                            .setView(name).setPositiveButton("Übernehmen", null))
                                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                                            val titel = name.text.toString().trim()
                                            if (titel.isBlank() || titel.any { it.isISOControl() }) name.error = "Bitte Namen eingeben"
                                            else ausfuehren(anfrage(neu = titel))
                                        }
                                    }
                                    else -> ausfuehren(anfrage(mappe = mappen[wahl - 2].id))
                                }
                            })
                    })
            }
            fun dokumentAktion(eintrag: FamilienArchivAustausch.Eintrag, aktion: String) {
                if (!weiterhinAktiv()) return
                when (aktion) {
                    "Dokument öffnen" -> ausfuehren(FamilienArchivAustausch.Anfrage(eintrag.id))
                    "Bearbeiten" -> {
                        val optionen = buildList {
                            if (eintrag.umbenennbar) add("Umbenennen")
                            if (eintrag.zielKategorien.isNotEmpty()) add("Verschieben")
                        }
                        if (optionen.size == 1) dokumentAktion(eintrag, optionen.first())
                        else if (optionen.isNotEmpty()) editor(AlertDialog.Builder(this).setTitle("Bearbeiten")
                            .setItems(optionen.toTypedArray()) { _, index -> dokumentAktion(eintrag, optionen[index]) })
                    }
                    "Umbenennen" -> {
                        val titel = EditText(this).apply {
                            setSingleLine(true)
                            setText(eintrag.titel)
                            filters = arrayOf(android.text.InputFilter.LengthFilter(200))
                        }
                        val eingabe = editor(AlertDialog.Builder(this).setTitle("Dokument umbenennen")
                            .setView(titel).setPositiveButton(R.string.ui_text_004, null))
                        eingabe.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                            val neu = titel.text.toString().trim()
                            if (!FamilienArchivAustausch.gueltigerTitel(neu)) titel.error = "Bitte gültigen Namen eingeben"
                            else ausfuehren(FamilienArchivAustausch.Anfrage(eintrag.id, neu))
                        }
                    }
                    "Verschieben" -> editor(AlertDialog.Builder(this).setTitle("Zielkategorie wählen")
                        .setItems(eintrag.zielKategorien.toTypedArray()) { _, index ->
                            ausfuehren(FamilienArchivAustausch.Anfrage(eintrag.id, zielKategorie = eintrag.zielKategorien[index]))
                        })
                    "Ins eigene Archiv übernehmen" -> kopierziel(eintrag)
                    "Versenden", "Exportieren" -> editor(AlertDialog.Builder(this)
                        .setTitle(if (aktion == "Versenden") "Kopie versenden?" else "Kopie exportieren?")
                        .setMessage("Die Kopie kann außerhalb von DokumentenPilot weiterverwendet werden. Der Eigentümer kann sie später nicht zurückrufen.")
                        .setPositiveButton(aktion) { _, _ ->
                            val kopie = if (aktion == "Versenden") FamilienArchivAustausch.Kopie.VERSENDEN
                                        else FamilienArchivAustausch.Kopie.EXPORTIEREN
                            ausfuehren(FamilienArchivAustausch.Anfrage(eintrag.id, kopie = kopie))
                        })
                    "Dokumenteninformationen" -> editor(AlertDialog.Builder(this).setTitle(eintrag.titel)
                        .setMessage((listOf("Eigentümer: $name") +
                            listOfNotNull(eintrag.quellKategorie.takeIf { it.isNotBlank() }?.let { "Kategorie: $it" }) +
                            eintrag.mappen.map { "Mappe: $it" }).joinToString("\n")))

                }
            }
            fun button(text: String, aktion: () -> Unit) {
                liste.addView(dunkelblauerButton(text) { if (weiterhinAktiv()) aktion() })
            }
            fun dokumenteAnzeigen(remote: List<FamilienArchivAustausch.Eintrag>, eigene: List<Pair<String, String>>) {
                if (remote.isEmpty() && eigene.isEmpty()) {
                    liste.addView(TextView(this).apply {
                        text = "Keine passenden freigegebenen Dokumente"
                        setTextColor(sekundaerTextfarbe)
                    })
                }
                for (eintrag in remote.distinctBy { it.id }) {
                    val zeile = LinearLayout(this).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        background = hintergrund(kartenFarbe, 12f)
                        setPadding(dp(10), dp(4), dp(4), dp(4))
                    }
                    val beschriftung = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        minimumHeight = dp(48)
                        gravity = Gravity.CENTER_VERTICAL
                        isFocusable = true
                        setOnClickListener { dokumentAktion(eintrag, "Dokument öffnen") }
                        addView(dokumentListenTitel(eintrag.titel))
                        val ausgewaehlt = navi.seite.name.takeIf {
                            navi.seite.bereich == FamilienArchivNavigation.Bereich.KATEGORIE
                        }
                        val details = listOfNotNull(name, eintrag.quellKategorie.takeIf {
                            DokumentListenStatus.kategorieZeigen(it, ausgewaehlt)
                        })
                        addView(dokumentListenDetail(details.joinToString(" · ")))
                    }
                    zeile.addView(beschriftung, LinearLayout.LayoutParams(0, -2, 1f))
                    val menu = Button(this).apply {
                        text = "⋮"
                        textSize = 23f
                        contentDescription = getString(R.string.document_actions_for, eintrag.titel)
                        minimumWidth = dp(48)
                        minimumHeight = dp(48)
                        setOnClickListener {
                            if (!weiterhinAktiv()) return@setOnClickListener
                            val aktionen = FamilienArchivNavigation.aktionen(eintrag)
                            editor(AlertDialog.Builder(this@MainActivity).setTitle(eintrag.titel)
                                .setItems(aktionen.toTypedArray()) { _, index -> dokumentAktion(eintrag, aktionen[index]) })
                        }
                    }
                    zeile.addView(menu, LinearLayout.LayoutParams(dp(54), -2))
                    liste.addView(zeile, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
                }
                for ((id, titel) in eigene.take(100)) {
                    button(titel + "\nMein Archiv") {
                        lokalOeffnen(id)
                        antwort.complete(null)
                        dialog.dismiss()
                    }
                }
            }

            val bereiche = listOf(getString(R.string.family_incoming), getString(R.string.family_my_archive), "Alle berechtigten Dokumente")
            val gruppierteMappen = FamilienArchivNavigation.gruppieren(eintraege, mappen = true)
            val gruppierteKategorien = FamilienArchivNavigation.gruppieren(eintraege, mappen = false)
            val archiv = FamilienArchivNavigation.Bereich.ARCHIV
            val mappen = FamilienArchivNavigation.Bereich.MAPPEN
            val kategorien = FamilienArchivNavigation.Bereich.KATEGORIEN
            fun oeffnen(bereich: FamilienArchivNavigation.Bereich, gruppenname: String = "") {
                navi.oeffnen(FamilienArchivNavigation.Seite(bereich, gruppenname), scroll.scrollY)
                anzeigen()
            }
            fun gefiltert() = when (navi.seite.bereich) {
                FamilienArchivNavigation.Bereich.MAPPE -> gruppierteMappen[navi.seite.name].orEmpty()
                FamilienArchivNavigation.Bereich.KATEGORIE -> gruppierteKategorien[navi.seite.name].orEmpty()
                FamilienArchivNavigation.Bereich.ZULETZT -> familienZuletzt[peer].orEmpty().mapNotNull { id -> eintraege.find { it.id == id } }
                else -> eintraege
            }
            fun lokaleSucheErlaubt() = !wiederverbinden || navi.seite.bereich == FamilienArchivNavigation.Bereich.ALLE
            fun aktualisieren(scrollAnwenden: Boolean = false) {
                assistentAbbrechen()
                val query = suche.text.toString().trim()
                if (wiederverbinden) familienSuchtext = suche.text.toString()
                val seite = navi.seite
                val dokumentansicht = !wiederverbinden || seite.bereich !in setOf(archiv, mappen, kategorien)
                suche.visibility = if (dokumentansicht) View.VISIBLE else View.GONE
                assistent.visibility = suche.visibility
                werkzeuge.visibility = if (dokumentansicht && wiederverbinden) View.VISIBLE else View.GONE
                suchbereich.visibility = if (lokaleSucheErlaubt()) View.VISIBLE else View.INVISIBLE
                sortieren.text = if (navi.titelAufsteigend) "A–Z" else "Z–A"
                sortieren.visibility = if (seite.bereich == FamilienArchivNavigation.Bereich.ZULETZT) View.GONE else View.VISIBLE
                suchbereich.text = bereiche[familienSuchbereich]
                (kopf.getChildAt(1) as TextView).text = when {
                    seite.name.isNotBlank() -> seite.name
                    seite.bereich == mappen -> "Mappen"
                    seite.bereich == kategorien -> "Kategorien"
                    seite.bereich == FamilienArchivNavigation.Bereich.ALLE -> "Freigegebene Dokumente"
                    seite.bereich == FamilienArchivNavigation.Bereich.ZULETZT -> "Zuletzt geöffnet"
                    else -> name
                }
                liste.removeAllViews()
                when {
                    dokumentansicht -> {
                        val passend = gefiltert().filter { query.isEmpty() || ArchivAnzeige.passt(it.suchbar, it.titel, "", query) }
                        val sortiert = if (seite.bereich == FamilienArchivNavigation.Bereich.ZULETZT) passend else {
                            val nachTitel = passend.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.titel })
                            if (navi.titelAufsteigend) nachTitel else nachTitel.asReversed()
                        }
                        val eigene = lokale.filter { (id, titel) -> ArchivAnzeige.passt(true, titel, texte[id].orEmpty(), query) }
                        dokumenteAnzeigen(sortiert.takeUnless { wiederverbinden && lokaleSucheErlaubt() && familienSuchbereich == 1 }.orEmpty(),
                            eigene.takeIf { if (wiederverbinden) lokaleSucheErlaubt() && familienSuchbereich != 0 else query.isNotEmpty() }.orEmpty())
                    }
                    seite.bereich == archiv -> {
                        button("Alle freigegebenen Dokumente (${eintraege.size})") { oeffnen(FamilienArchivNavigation.Bereich.ALLE) }
                        button("▣  Mappen (${gruppierteMappen.size})") { oeffnen(mappen) }
                        button("▤  Kategorien (${gruppierteKategorien.size})") { oeffnen(kategorien) }
                        button("Zuletzt geöffnet") { oeffnen(FamilienArchivNavigation.Bereich.ZULETZT) }
                    }
                    else -> {
                        val gruppen = if (seite.bereich == mappen) gruppierteMappen else gruppierteKategorien
                        if (gruppen.isEmpty()) liste.addView(TextView(this).apply {
                            text = if (seite.bereich == mappen) "Keine freigegebenen Mappen" else "Keine freigegebenen Kategorien"
                            setTextColor(sekundaerTextfarbe)
                        })
                        for ((gruppe, docs) in gruppen) {
                            button("$gruppe (${docs.size})") {
                                oeffnen(if (seite.bereich == mappen) FamilienArchivNavigation.Bereich.MAPPE
                                        else FamilienArchivNavigation.Bereich.KATEGORIE, gruppe)
                            }
                        }
                    }
                }
                if (scrollAnwenden) scroll.post { scroll.scrollTo(0, navi.scrollposition) }
            }
            anzeigen = { aktualisieren(scrollAnwenden = true) }
            sortieren.setOnClickListener {
                if (weiterhinAktiv()) {
                    navi.titelAufsteigend = !navi.titelAufsteigend
                    aktualisieren()
                }
            }
            suchbereich.setOnClickListener {
                editor(AlertDialog.Builder(this).setTitle("Suchbereich").setItems(bereiche.toTypedArray()) { _, index ->
                    if (weiterhinAktiv()) {
                        familienSuchbereich = index
                        aktualisieren()
                    }
                })
            }
            assistent.setOnClickListener {
                if (!weiterhinAktiv()) return@setOnClickListener
                if (assistentArbeit != null) {
                    assistentAbbrechen()
                    return@setOnClickListener
                }
                val frage = suche.text.toString()
                val remote = gefiltert().filter { it.assistent && (!wiederverbinden || !lokaleSucheErlaubt() || familienSuchbereich != 1) }
                    .associateBy { "remote:${it.id}" }
                val eigene = lokale.takeUnless { wiederverbinden && (!lokaleSucheErlaubt() || familienSuchbereich == 0) }.orEmpty()
                val kandidaten = eigene + remote.map { (id, eintrag) -> id to eintrag.titel }
                val fehlend = kandidaten.count { it.first !in texte }
                val arbeit = Thread {
                    val aktuell = Thread.currentThread()
                    val fortschritt = AssistentFortschritt(kandidaten.size, { phase, geprueft, gesamt, _ ->
                        runOnUiThread {
                            if (assistentArbeit === aktuell && weiterhinAktiv()) {
                                assistentAnzeige.phase(phase, geprueft.takeIf { it >= 0 }, gesamt.takeIf { it > 0 })
                            }
                        }
                    })
                    val ergebnis = runCatching {
                        val anfrage = AssistentErkennung.erkennen(frage) ?: return@runCatching null
                        fortschritt.phase(R.string.assistant_scan)
                        AssistentSuche.assistentTreffer(kandidaten, texte, anfrage, fortschritt::dokument)
                    }
                    runOnUiThread {
                        if (assistentArbeit !== aktuell || !weiterhinAktiv()) return@runOnUiThread
                        assistentArbeit = null
                        assistent.setText(R.string.assistant_family_search)
                        val treffer = ergebnis.getOrNull()
                        when {
                            ergebnis.isFailure -> assistentAnzeige.fertig(R.string.assistant_work_failed)
                            treffer == null -> assistentAnzeige.fertig(R.string.ui_text_070)
                            else -> {
                                assistentAnzeige.fertig(if (treffer.isNotEmpty()) R.string.assistant_search_done else
                                    if (fehlend == 0) R.string.assistant_not_found else R.string.assistant_no_verified_hit)
                                liste.removeAllViews()
                                dokumenteAnzeigen(treffer.mapNotNull { remote[it.first] }, treffer.filterNot { it.first in remote })
                            }
                        }
                    }
                }
                assistentArbeit = arbeit
                assistent.setText(R.string.assistant_stop_work)
                assistentAnzeige.layout.visibility = View.VISIBLE
                assistentAnzeige.fehlendeTexte(fehlend)
                assistentAnzeige.phase(R.string.assistant_question)
                arbeit.start()
            }
            suche.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = aktualisieren()
                override fun afterTextChanged(s: android.text.Editable?) = Unit
            })
            anzeigen()
            familienDialog = dialog
            if (!DemoProfil.aktiv) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            dialog.sitzungDialogAnzeigen()
            ocrBeiBedarf(lokale.map { it.first }) {
                if (dialog.isShowing && weiterhinAktiv()) texte = ocrTexte.toMap()
            }
        }
        try {
            repeat(if (wiederverbinden) 300 else 45) {
                try {
                    return antwort.get(1, java.util.concurrent.TimeUnit.SECONDS)
                } catch (_: java.util.concurrent.TimeoutException) {
                    check(verbunden())
                }
            }
            return null
        } finally {
            runOnUiThread {
                if (familienArchivAntwort === antwort) {
                    familienArchivAntwort = null
                    familienDialog?.dismiss()
                    auswahlDialog?.dismiss()
                    familienDialog = null
                }
            }
        }
    }

    private fun familienArchivVorschau(
        pilot: FamilienTestPilot, pdf: FamilienArchivPdf, verlaengern: () -> Boolean
    ) {
        val geschlossen = java.util.concurrent.CountDownLatch(1)
        runOnUiThread {
            if (familienPilot === pilot && entsperrt && appImVordergrund && pilot.aktiv() && geschlossen.count != 0L) {
                familienArchivPdfAnzeigen(pdf) { geschlossen.countDown() }
            } else {
                pdf.renderer.close()
                geschlossen.countDown()
            }
        }
        try {
            repeat(90) {
                if (geschlossen.await(1, java.util.concurrent.TimeUnit.SECONDS)) return
                check(verlaengern())
            }
        } finally {
            if (geschlossen.count != 0L) {
                geschlossen.countDown()
                runOnUiThread { if (familienPilot === pilot) familienDialog?.dismiss() }
            }
        }
    }

    private fun familienArchivPdfAnzeigen(pdf: FamilienArchivPdf, geschlossen: () -> Unit) {
        val bild = android.widget.ImageView(this).apply { adjustViewBounds = true }
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val nav = LinearLayout(this)
        val zurueck = Button(this)
        val weiter = Button(this)
        val status = TextView(this)
        zurueck.text = "Zurück"
        weiter.text = "Weiter"
        nav.addView(zurueck)
        nav.addView(status)
        nav.addView(weiter)
        layout.addView(nav)
        layout.addView(ScrollView(this).apply { addView(bild) })
        var bitmap: android.graphics.Bitmap? = null
        var index = 0
        val dialog = AlertDialog.Builder(this).setView(layout)
            .setPositiveButton(R.string.ui_text_001, null).setOnDismissListener {
                bild.setImageDrawable(null)
                bitmap?.recycle()
                pdf.renderer.close()
                geschlossen()
            }.create()
        layout.addView(familienKopf(pdf.titel) { dialog.dismiss() }, 0)
        fun anzeigen() {
            runCatching {
                pdf.renderer.openPage(index).use { page ->
                    val breite = 900
                    val hoehe = (breite.toLong() * page.height / page.width).coerceIn(1L, 1800L).toInt()
                    val neu = android.graphics.Bitmap.createBitmap(breite, hoehe, android.graphics.Bitmap.Config.ARGB_8888)
                    try {
                        neu.eraseColor(Color.WHITE)
                        page.render(neu, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bild.setImageBitmap(neu)
                        bitmap?.recycle()
                        bitmap = neu
                    } catch (e: Exception) {
                        neu.recycle()
                        throw e
                    }
                }
                status.text = "${index + 1} / ${pdf.renderer.pageCount}"
                zurueck.isEnabled = index > 0
                weiter.isEnabled = index + 1 < pdf.renderer.pageCount
            }.onFailure { dialog.dismiss(); meldung("PDF konnte nicht angezeigt werden.") }
        }
        zurueck.setOnClickListener { index--; anzeigen() }
        weiter.setOnClickListener { index++; anzeigen() }
        familienDialog = dialog
        if (!DemoProfil.aktiv) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.sitzungDialogAnzeigen()
        anzeigen()
    }

    private data class FamilienFreigabeStand(
        val katalog: List<FamilienArchivDaten.Eintrag>,
        val regeln: Map<String, FamilienArchivFreigaben.Regeln>,
        val zugriffe: Map<String, List<FamilienFreigabeUebersicht.Zugriff>>
    )

    private fun familienFreigabeStand(): FamilienFreigabeStand? {
        if (!entsperrt || !appImVordergrund || !familienArchivTestVerfuegbar) return null
        return familienFreigabeStandLaden(FamilienGeraeteVertrauen(this).bestaetigtePeers(),
            dokumente.toList(), kategorieCache.toMap(), kategorien.filter { it != mappenImportKategorie })
    }

    private fun familienFreigabeStandLaden(peers: Collection<String>, bestand: List<Pair<String, String>>,
                                          zuordnung: Map<String, String>, ziele: List<String>): FamilienFreigabeStand? {
        if (peers.isEmpty()) return null
        return runCatching {
            val owner = FamilienGeraeteIdentitaet.laden().fingerprint
            val katalog = FamilienArchivDaten.katalog(this, owner, bestand) { zuordnung[it] ?: "Allgemein" }
            val store = FamilienArchivFreigaben(this)
            val regeln = peers.mapNotNull { peer -> store.lesen(owner, peer)?.let { peer to it } }.toMap()
            val zugriffe = regeln.mapValues { (peer, rechte) ->
                FamilienFreigabeUebersicht.zugriffe(peer, katalog, rechte, ziele)
            }
            FamilienFreigabeStand(katalog, regeln, zugriffe)
        }.getOrNull()
    }

    private fun familienFreigabenLaden(peers: Collection<String>, danach: (FamilienFreigabeStand?) -> Unit) {
        if (!entsperrt || !appImVordergrund || !familienArchivTestVerfuegbar) return
        val bestand = dokumente.toList()
        val zuordnung = kategorieCache.toMap()
        val ziele = kategorien.filter { it != mappenImportKategorie }
        val generation = ocrGeneration
        familienDialog?.dismiss()
        val laden = AlertDialog.Builder(this).setTitle(R.string.family_outgoing)
            .setView(LinearLayout(this).apply {
                gravity = Gravity.CENTER
                setPadding(dp(24), dp(20), dp(24), dp(20))
                addView(android.widget.ProgressBar(this@MainActivity).apply {
                    contentDescription = getString(R.string.ocr_loading_archive)
                })
            }).setNegativeButton(android.R.string.cancel, null).familienSicherAnzeigen()
        archivArbeiter.execute {
            if (generation != ocrGeneration) return@execute
            val stand = familienFreigabeStandLaden(peers, bestand, zuordnung, ziele)
            runOnUiThread {
                if (!entsperrt || !appImVordergrund || generation != ocrGeneration ||
                    familienDialog !== laden || !laden.isShowing || isDestroyed) return@runOnUiThread
                laden.dismiss()
                danach(stand)
            }
        }
    }

    private fun familienRechteText(rechte: Set<FamilienBerechtigungen.Aktion>): String =
        rechte.sortedBy { it.ordinal }.joinToString(", ") {
            when (it) {
                FamilienBerechtigungen.Aktion.ANSEHEN -> "Ansehen"
                FamilienBerechtigungen.Aktion.SUCHEN -> "Suchen"
                FamilienBerechtigungen.Aktion.ASSISTENT -> "Assistent"
                FamilienBerechtigungen.Aktion.UMBENENNEN -> "Umbenennen"
                FamilienBerechtigungen.Aktion.VERSCHIEBEN -> "Verschieben"
                FamilienBerechtigungen.Aktion.LOESCHEN -> "Löschung anfragen"
                FamilienBerechtigungen.Aktion.IMPORTIEREN -> "PDFs einreichen"
                FamilienBerechtigungen.Aktion.UEBERNEHMEN -> "Ins eigene Archiv übernehmen"
                FamilienBerechtigungen.Aktion.WEITERGEBEN -> "Versenden"
                FamilienBerechtigungen.Aktion.EXPORTIEREN -> "Exportieren"
                else -> ""
            }
        }

    private fun familienFreigabeName(bereich: FamilienBerechtigungen.Bereich, id: String,
                                    katalog: List<FamilienArchivDaten.Eintrag>, mappen: Map<String, String>) =
        when (bereich) {
            FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV -> "Gesamtes Archiv"
            FamilienBerechtigungen.Bereich.KATEGORIE -> "Kategorie: $id"
            FamilienBerechtigungen.Bereich.MAPPE -> "Mappe: ${mappen[id] ?: "Nicht mehr vorhanden"}"
            FamilienBerechtigungen.Bereich.DOKUMENT ->
                "Dokument: ${katalog.firstOrNull { it.dokument.id == id }?.titel ?: "Nicht mehr vorhanden"}"
        }

    private fun familienFreigabeAnzeige() = FamilienFreigabeAnzeige(
        this, hellblau, kartenFarbe, dunkelblau, sekundaerTextfarbe,
        DokumentListenStatus.Ocr.VERFUEGBAR.farbe(dunklerModus)
    ) { entsperrt && appImVordergrund && familienArchivTestVerfuegbar }

    private fun familienFreigabenZentral(navigation: FamilienFreigabeAnzeige.Navigation = FamilienFreigabeAnzeige.Navigation()) {
        val namen = familienNamen()
        if (namen.isEmpty()) {
            meldung("Noch kein Familienmitglied gekoppelt.")
            return
        }
        familienFreigabenLaden(namen.keys) { stand ->
            if (stand == null) {
                meldung("Freigaben konnten nicht geladen werden.")
                return@familienFreigabenLaden
            }
            val rechte = FamilienHintergrundRechte(this)
            val mitglieder = namen.entries.sortedBy { it.value.lowercase(java.util.Locale.ROOT) }
                .map { (peer, name) ->
                    FamilienFreigabeAnzeige.Mitglied(peer, name,
                        stand.regeln[peer]?.freigaben?.count { !it.widerrufen } ?: 0,
                        stand.zugriffe[peer].orEmpty().size, familienHintergrundStatus(peer, rechte))
                }
            familienFreigabeAnzeige().mitglieder(mitglieder, navigation) { peer ->
                familienArchivRegelnAnzeigen(peer, navigation = navigation, anzeigeStand = stand)
            }.familienSicherAnzeigen()
        }
    }

    private fun familienGeteiltMit(
        bereich: FamilienBerechtigungen.Bereich, id: String, nurPeer: String? = null, zurueck: (() -> Unit)? = null
    ) {
        if (!entsperrt || !appImVordergrund) return
        val stand = familienFreigabeStand() ?: return
        val mappen = UnterlagenMappen(this).laden().associate { it.id to it.name }
        val titel = familienFreigabeName(bereich, id, stand.katalog, mappen)
        val inhalt = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(hellblau)
            setPadding(dp(12), dp(8), dp(12), dp(12))
        }
        fun zeile(text: String, fett: Boolean = false) = TextView(this).apply {
            this.text = text
            textSize = if (fett) 17f else 14f
            setTextColor(if (fett) dunkelblau else sekundaerTextfarbe)
            if (fett) setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(4))
        }
        inhalt.addView(zeile(titel, fett = true))
        val hintergrundRechte = FamilienHintergrundRechte(this)
        fun wiederOeffnen() = familienGeteiltMit(bereich, id, nurPeer, zurueck)
        val dialog = AlertDialog.Builder(this).setTitle("Geteilt mit")
            .setView(ScrollView(this).apply { addView(inhalt) })
            .setNegativeButton("‹ " + getString(R.string.settings_back)) { _, _ -> zurueck?.invoke() }
        if (bereich == FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV || bereich == FamilienBerechtigungen.Bereich.KATEGORIE) {
            dialog.setPositiveButton("Weitere Freigabe") { _, _ ->
                familienArchivFreigabeStarten(if (bereich == FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV) "Alle Kategorien" else id)
            }
        }
        for ((peer, name) in familienNamen()) {
            if (nurPeer != null && peer != nurPeer) continue
            val regeln = stand.regeln[peer] ?: continue
            val zugriffe = stand.zugriffe[peer].orEmpty().filter { FamilienFreigabeUebersicht.umfasst(it, bereich, id) }
            val regel = regeln.freigaben.firstOrNull { it.bereich == bereich && it.bereichId == id }
            val ausgeschlossen = when (bereich) {
                FamilienBerechtigungen.Bereich.DOKUMENT -> id in regeln.privat
                FamilienBerechtigungen.Bereich.MAPPE -> id in regeln.privateMappen
                FamilienBerechtigungen.Bereich.KATEGORIE -> id in regeln.privateKategorien
                FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV -> false
            }
            val karte = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = hintergrund(kartenFarbe, 14f)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            karte.addView(zeile("♧  $name", fett = true))
            karte.addView(zeile(when {
                ausgeschlossen -> "Privater Ausschluss"
                zugriffe.isNotEmpty() -> "Freigegeben · ${zugriffe.size} zugängliche Dokumente"
                else -> "Derzeit kein Dokumentenzugriff"
            }))
            karte.addView(zeile("Hintergrund: " + familienHintergrundStatus(peer, hintergrundRechte)))
            val rechte = zugriffe.map { it.rechte }.distinct()
            val gesamt = rechte.flatten().toMutableSet()
            val einreichen = FamilienBerechtigungen.Aktion.IMPORTIEREN
            val kannEinreichen = when (bereich) {
                FamilienBerechtigungen.Bereich.KATEGORIE ->
                    id !in regeln.privateKategorien && (regel?.erlaubteAktionen?.contains(einreichen) == true ||
                        regeln.freigaben.any { it.bereich == FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV && einreichen in it.erlaubteAktionen })
                FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV ->
                    regeln.freigaben.any { einreichen in it.erlaubteAktionen && it.bereichId !in regeln.privateKategorien }
                else -> false
            }
            if (kannEinreichen) gesamt.add(einreichen)
            if (gesamt.isNotEmpty()) karte.addView(zeile(familienRechteText(gesamt)))
            if (rechte.size > 1) karte.addView(zeile("Die Rechte unterscheiden sich je Dokument."))
            if (regel?.neueDokumenteAutomatisch == true) karte.addView(zeile("Regel umfasst zukünftige passende Dokumente."))

            fun aufklappen(label: String, fuellen: (LinearLayout) -> Unit) {
                val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
                val schalter = Button(this).apply {
                    text = "▸ $label"
                    setOnClickListener {
                        val offen = details.visibility == View.VISIBLE
                        if (!offen && details.childCount == 0) fuellen(details)
                        details.visibility = if (offen) View.GONE else View.VISIBLE
                        text = if (offen) "▸ $label" else "▾ $label"
                    }
                }
                karte.addView(schalter)
                karte.addView(details)
            }
            if (zugriffe.isNotEmpty()) {
                aufklappen("Dokumente (${zugriffe.size})") { details ->
                    if (rechte.size == 1) details.addView(zeile(zugriffe.joinToString("\n") { it.eintrag.titel }))
                    else for (zugriff in zugriffe) {
                        val knopf = Button(this).apply {
                            text = zugriff.eintrag.titel
                            setOnClickListener {
                                familienDialog?.dismiss()
                                AlertDialog.Builder(this@MainActivity).setTitle(zugriff.eintrag.titel)
                                    .setMessage(familienRechteText(zugriff.rechte))
                                    .setPositiveButton("‹ " + getString(R.string.settings_back)) { _, _ -> wiederOeffnen() }.familienSicherAnzeigen()
                            }
                        }
                        details.addView(knopf)
                    }
                }
                aufklappen("Herkunft der Berechtigungen") { details ->
                    zugriffe.flatMap { it.urspruenge }.distinct().forEach { ursprung ->
                        val anzahl = zugriffe.count { ursprung in it.urspruenge }
                        val quelle = if (ursprung.bereich == FamilienBerechtigungen.Bereich.DOKUMENT) "Direkt"
                            else "Geerbt über " + familienFreigabeName(ursprung.bereich, ursprung.bereichId, stand.katalog, mappen)
                        details.addView(zeile("$quelle · $anzahl Dokumente\n${familienRechteText(ursprung.erlaubteAktionen)}"))
                    }
                }
            }
            karte.addView(dunkelblauerButton("Freigabe bearbeiten") {
                familienDialog?.dismiss()
                familienArchivRegelnAnzeigen(peer, listOf(bereich to id), danach = ::wiederOeffnen)
            })
            if (zugriffe.isNotEmpty() || ausgeschlossen || regel != null || kannEinreichen) {
                karte.addView(Button(this).apply {
                    text = if (ausgeschlossen) "Ausschluss aufheben" else "Zugriff entziehen"
                    setOnClickListener {
                        familienDialog?.dismiss()
                        familienAusschlussBestaetigen(peer, bereich, id, ausgeschlossen, ::wiederOeffnen)
                    }
                })
            }
            inhalt.addView(karte, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
        dialog.familienSicherAnzeigen()
    }

    private fun familienAusschlussBestaetigen(
        peer: String, bereich: FamilienBerechtigungen.Bereich, id: String, aufheben: Boolean, danach: () -> Unit
    ) {
        if (!entsperrt || !appImVordergrund) return
        val name = familienName(peer)
        val archiv = bereich == FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV
        AlertDialog.Builder(this).setTitle(if (aufheben) "Privaten Ausschluss aufheben?" else "Zugriff vollständig entziehen?")
            .setMessage(when {
                aufheben -> "Die vorhandenen Freigaben für $name können danach wieder gelten. Andere private Ausnahmen bleiben wirksam."
                archiv -> "Alle Archivfreigaben für $name werden entfernt. Die Dokumente und die Freigaben anderer Geräte bleiben erhalten."
                else -> "$name verliert den Zugriff in diesem Umfang auch über geerbte Freigaben. Die Dokumente und die Freigaben anderer Geräte bleiben erhalten."
            }).setPositiveButton(if (aufheben) "Aufheben" else "Zugriff entziehen") { _, _ ->
                if (!entsperrt || !appImVordergrund) return@setPositiveButton
                val gespeichert = runCatching {
                    val owner = FamilienGeraeteIdentitaet.laden().fingerprint
                    val store = FamilienArchivFreigaben(this)
                    val alt = store.lesen(owner, peer) ?: return@runCatching false
                    val ok = store.speichern(owner, peer, alt.ausschluss(bereich, id, entziehen = !aufheben),
                        familienArchivKatalog(owner).map { it.dokument })
                    if (ok) familienBetroffeneSitzungenBeenden(setOf(peer))
                    ok
                }.getOrDefault(false)
                if (gespeichert) {
                    if (!startseiteAktiv) listeAktualisieren()
                    danach()
                } else meldung("Freigabe konnte nicht geändert werden.")
            }.setNegativeButton("‹ " + getString(R.string.settings_back)) { _, _ -> danach() }.familienSicherAnzeigen()
    }

    private fun familienArchivRegelnAnzeigen(
        peer: String, direkt: List<Pair<FamilienBerechtigungen.Bereich, String>> = emptyList(),
        weitereEmpfaenger: List<String> = emptyList(), danach: (() -> Unit)? = null,
        navigation: FamilienFreigabeAnzeige.Navigation = FamilienFreigabeAnzeige.Navigation(),
        anzeigeStand: FamilienFreigabeStand? = null
    ) {
        if (!entsperrt || !appImVordergrund || !familienArchivTestVerfuegbar) return
        if (direkt.isEmpty() && anzeigeStand == null) {
            familienFreigabenLaden(listOf(peer)) { stand ->
                if (stand == null) meldung("Archiv oder Freigaben konnten nicht geladen werden.")
                else familienArchivRegelnAnzeigen(peer, navigation = navigation, anzeigeStand = stand)
            }
            return
        }
        val owner = runCatching { FamilienGeraeteIdentitaet.laden().fingerprint }.getOrNull()
        val store = FamilienArchivFreigaben(this)
        val regeln = if (anzeigeStand == null) owner?.let { store.lesen(it, peer) } else anzeigeStand.regeln[peer]
        val katalog = anzeigeStand?.katalog ?: owner?.let { runCatching { familienArchivKatalog(it) }.getOrNull() }
        if (owner == null || regeln == null || katalog == null) {
            meldung("Archiv oder Freigaben konnten nicht geladen werden.")
            return
        }
        val dokumente = katalog.map { it.dokument }
        val umfang = FamilienBerechtigungen.Bereich.entries
        val empfaenger = listOf(peer) + weitereEmpfaenger
        fun detailsNeu() = familienArchivRegelnAnzeigen(peer, navigation = navigation)
        fun speichern(anpassen: (String, FamilienArchivFreigaben.Regeln) -> FamilienArchivFreigaben.Regeln) {
            if (!entsperrt || !appImVordergrund) return
            val aktuell = runCatching { familienArchivKatalog(owner).map { it.dokument } }.getOrNull()
            val gespeichert = if (aktuell == null) emptySet() else empfaenger.filterTo(mutableSetOf()) { ziel ->
                val alt = store.lesen(owner, ziel) ?: return@filterTo false
                store.speichern(owner, ziel, anpassen(ziel, alt), aktuell)
            }
            if (gespeichert.isNotEmpty()) familienBetroffeneSitzungenBeenden(gespeichert)
            if (gespeichert.size != empfaenger.size) meldung("Freigaben gespeichert für ${gespeichert.size} von ${empfaenger.size} Geräten.")
            else if (direkt.isEmpty()) detailsNeu()
            else {
                if (!startseiteAktiv) listeAktualisieren()
                if (danach != null) danach() else meldung("Familienfreigabe gespeichert.")
            }
        }
        val mappen = runCatching { UnterlagenMappen(this).laden() }.getOrNull() ?: return
        val mappennamen = mappen.associate { it.id to it.name }
        fun umfangName(bereich: FamilienBerechtigungen.Bereich, id: String) =
            familienFreigabeName(bereich, id, katalog, mappennamen)
        fun rechte(bereich: FamilienBerechtigungen.Bereich, id: String, weitereIds: List<String> = emptyList()) {
            val ids = listOf(id) + weitereIds
            val bisher = if (weitereIds.isEmpty() && weitereEmpfaenger.isEmpty()) regeln.freigaben.find { it.bereich == bereich && it.bereichId == id } else null
            val einzeln = bereich == FamilienBerechtigungen.Bereich.DOKUMENT
            val importMoeglich = bereich == FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV ||
                bereich == FamilienBerechtigungen.Bereich.KATEGORIE
            val optionen = mutableListOf("Lesen · Dokumente ansehen", "Lesen · In Suche anzeigen", "Lesen · Assistent verwenden",
                "Bearbeiten · Umbenennen", "Organisieren · Verschieben", "Erweitert · Löschung anfragen",
                "Kopie · Ins eigene Archiv übernehmen", "Kopie · Versenden", "Kopie · Exportieren")
            val aktionen = listOf(FamilienBerechtigungen.Aktion.ANSEHEN, FamilienBerechtigungen.Aktion.SUCHEN,
                FamilienBerechtigungen.Aktion.ASSISTENT, FamilienBerechtigungen.Aktion.UMBENENNEN,
                FamilienBerechtigungen.Aktion.VERSCHIEBEN, FamilienBerechtigungen.Aktion.LOESCHEN,
                FamilienBerechtigungen.Aktion.UEBERNEHMEN, FamilienBerechtigungen.Aktion.WEITERGEBEN,
                FamilienBerechtigungen.Aktion.EXPORTIEREN)
            val autoIndex = optionen.size
            if (!einzeln) optionen.add("Neue passende Dokumente automatisch freigeben")
            val importIndex = optionen.size
            if (importMoeglich) optionen.add("Hinzufügen · PDFs einreichen")
            val aktualisierenIndex = optionen.size
            val umfangAktualisierbar = !einzeln && bisher != null
            if (umfangAktualisierbar) optionen.add("Alle aktuell passenden Dokumente einschließen")
            val werte = BooleanArray(optionen.size)
            aktionen.forEachIndexed { index, aktion ->
                werte[index] = bisher?.erlaubteAktionen?.contains(aktion) ?: (index < 2)
            }
            if (!einzeln) werte[autoIndex] = bisher?.neueDokumenteAutomatisch ?: false
            if (importMoeglich) werte[importIndex] = bisher?.erlaubteAktionen?.contains(FamilienBerechtigungen.Aktion.IMPORTIEREN) ?: false
            AlertDialog.Builder(this).setTitle(if (ids.size == 1) umfangName(bereich, id) else "${ids.size} Dokumente freigeben")
                .setMultiChoiceItems(optionen.toTypedArray(), werte.copyOf()) { _, index, gewaehlt -> werte[index] = gewaehlt }
                .setPositiveButton(if (bisher != null) "Speichern" else "Freigeben") { _, _ ->
                    if (!werte[0] && !(importMoeglich && werte[importIndex])) {
                        meldung("Wähle Ansehen oder Einreichen.")
                        return@setPositiveButton
                    }
                    val erlaubt = buildSet {
                        aktionen.forEachIndexed { index, aktion -> if (werte[index]) add(aktion) }
                        if (importMoeglich && werte[importIndex]) add(FamilienBerechtigungen.Aktion.IMPORTIEREN)
                    }
                    val snapshot = if (einzeln) emptySet() else dokumente.filter {
                        when (bereich) {
                            FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV -> true
                            FamilienBerechtigungen.Bereich.KATEGORIE -> it.kategorie == id
                            FamilienBerechtigungen.Bereich.MAPPE -> id in it.mappenIds
                            FamilienBerechtigungen.Bereich.DOKUMENT -> false
                        }
                    }.map { it.id }.toSet()
                    fun anwenden() {
                        speichern { ziel, alt ->
                            val neu = ids.map { bereichId ->
                                val bisherigerUmfang = alt.freigaben.firstOrNull {
                                    it.bereich == bereich && it.bereichId == bereichId
                                }?.dokumentIdsBeiFreigabe
                                val aktuellFreigegeben = if (bisherigerUmfang == null || (umfangAktualisierbar && werte[aktualisierenIndex])) snapshot
                                    else bisherigerUmfang intersect snapshot
                                FamilienBerechtigungen.Freigabe(ziel, bereich, bereichId, erlaubt,
                                    aktuellFreigegeben, !einzeln && werte[autoIndex], archivEigentuemerId = owner)
                            }
                            alt.copy(freigaben = alt.freigaben.filterNot {
                                it.bereich == bereich && it.bereichId in ids
                            } + neu)
                        }
                    }
                    if (FamilienArchivAustausch.Kopie.entries.any { it.recht in erlaubt }) {
                        AlertDialog.Builder(this).setTitle("Dauerhafte Kopien erlauben?")
                            .setMessage("Bereits übernommene, versendete oder exportierte Kopien können auch nach einem Widerruf außerhalb deiner Kontrolle bleiben.")
                            .setPositiveButton("Freigabe bestätigen") { _, _ -> anwenden() }
                            .setNegativeButton(android.R.string.cancel, null).familienSicherAnzeigen()
                    } else anwenden()
                }
                .setNegativeButton(R.string.ui_text_002) { _, _ ->
                    if (direkt.isEmpty()) detailsNeu() else danach?.invoke()
                }.familienSicherAnzeigen()
        }
        if (direkt.isNotEmpty()) {
            val (bereich, id) = direkt.first()
            rechte(bereich, id, direkt.drop(1).map { it.second })
            return
        }
        val zugriffe = anzeigeStand?.zugriffe?.get(peer).orEmpty()
        fun hinzufuegen() {
            AlertDialog.Builder(this).setTitle("Freigabeumfang")
            .setItems(arrayOf("Ganzes Archiv", "Kategorie", "Mappe", "Dokument")) { _, i ->
                val bereich = umfang[i]
                val ids = when (bereich) {
                    FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV -> listOf("")
                    FamilienBerechtigungen.Bereich.KATEGORIE -> (kategorien + dokumente.map { it.kategorie }).distinct()
                    FamilienBerechtigungen.Bereich.MAPPE -> mappen.map { it.id }
                    FamilienBerechtigungen.Bereich.DOKUMENT -> dokumente.map { it.id }
                }
                if (ids.isEmpty()) { meldung("Keine Einträge verfügbar."); detailsNeu() }
                else if (bereich == FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV) rechte(bereich, "")
                else AlertDialog.Builder(this).setTitle("Eintrag auswählen")
                    .setItems(ids.map { id ->
                        umfangName(bereich, id) +
                            if (regeln.freigaben.any { it.bereich == bereich && it.bereichId == id }) " · Freigabe vorhanden" else ""
                    }.toTypedArray()) { _, wahl -> rechte(bereich, ids[wahl]) }
                    .setNegativeButton(android.R.string.cancel) { _, _ -> detailsNeu() }.familienSicherAnzeigen()
            }.setNegativeButton(android.R.string.cancel) { _, _ -> detailsNeu() }.familienSicherAnzeigen()
        }
        fun privatVerwalten() {
            val privat = regeln.privat.toMutableSet()
            AlertDialog.Builder(this).setTitle("Private Dokumente für dieses Gerät")
                .setMultiChoiceItems(katalog.map { it.titel }.toTypedArray(),
                    BooleanArray(katalog.size) { katalog[it].dokument.id in privat }) { _, i, gewaehlt ->
                    val id = katalog[i].dokument.id
                    if (gewaehlt) privat.add(id) else privat.remove(id)
                }.setPositiveButton(R.string.ui_text_004) { _, _ -> speichern { _, alt -> alt.copy(privat = privat) } }
                .setNegativeButton(android.R.string.cancel) { _, _ -> detailsNeu() }.familienSicherAnzeigen()
        }
        fun widerrufen(regel: FamilienBerechtigungen.Freigabe) {
            val nachher = FamilienFreigabeUebersicht.zugriffe(peer, katalog,
                regeln.copy(freigaben = regeln.freigaben - regel), kategorien)
            val folgen = FamilienFreigabeUebersicht.auswirkung(zugriffe, nachher, regel)
            AlertDialog.Builder(this).setTitle("Freigabe widerrufen?")
                .setMessage("Danach nicht mehr zugänglich: ${folgen.entfallen}.\n" +
                    "Über andere Regeln weiterhin zugänglich: ${folgen.weiterhin}.\n" +
                    "Davon mit geänderten Rechten: ${folgen.rechteGeaendert}." +
                    if (FamilienBerechtigungen.Aktion.IMPORTIEREN in regel.erlaubteAktionen)
                        "\nDie Einreichfreigabe dieser Regel entfällt. Andere Einreichregeln bleiben gültig." else "")
                .setPositiveButton("Widerruf bestätigen") { _, _ ->
                    speichern { _, alt -> alt.copy(freigaben = alt.freigaben - regel) }
                }.setNegativeButton(android.R.string.cancel) { _, _ -> detailsNeu() }.familienSicherAnzeigen()
        }
        val zustand = navigation.details.getOrPut(peer) { FamilienFreigabeAnzeige.Zustand() }
        val sichtbareRegeln = regeln.freigaben.filterNot { it.widerrufen }
        val ausnahmen = FamilienDokumentAnzeige.ausnahmen(katalog, regeln)
        familienDialog?.dismiss()
        familienDialog = familienFreigabeAnzeige().details(
            name = familienName(peer), hintergrundStatus = familienHintergrundStatus(peer, FamilienHintergrundRechte(this)),
            zustand = zustand, regeln = sichtbareRegeln, zugriffe = zugriffe, privat = ausnahmen,
            umfangName = { umfangName(it.bereich, it.bereichId) }, kategorieName = ::kategorieAnzeigename,
            hinzufuegen = ::hinzufuegen, privatVerwalten = ::privatVerwalten,
            geteiltMit = { familienGeteiltMit(FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV, "", peer, ::detailsNeu) },
            bearbeiten = { rechte(it.bereich, it.bereichId) }, widerrufen = ::widerrufen,
            dokumentDetails = { zugriff, uebersicht ->
                val herkunft = zugriff.urspruenge.joinToString("\n") { umfangName(it.bereich, it.bereichId) }
                val dialog = AlertDialog.Builder(this).setTitle(zugriff.eintrag.titel)
                    .setMessage(listOf(familienRechteText(zugriff.rechte), herkunft).filter { it.isNotBlank() }.joinToString("\n\n"))
                    .setNegativeButton(R.string.ui_text_002, null).create()
                dialog.setOnDismissListener {
                    if (!entsperrt || !appImVordergrund) uebersicht.dismiss()
                    if (familienDialog === dialog) familienDialog = uebersicht.takeIf { it.isShowing }
                }
                dialog.familienSicherAnzeigen()
            },
            dokumentVerwalten = { zugriff ->
                familienGeteiltMit(FamilienBerechtigungen.Bereich.DOKUMENT, zugriff.eintrag.dokument.id, peer, ::detailsNeu)
            },
            zurueck = { familienFreigabenZentral(navigation) }
        ).familienSicherAnzeigen()
    }

    private fun familienFreigabeUmfang(): Set<Pair<FamilienBerechtigungen.Bereich, String>> {
        val stand = familienFreigabeStand() ?: return emptySet()
        return buildSet {
            stand.zugriffe.values.flatten().forEach { zugriff ->
                val doc = zugriff.eintrag.dokument
                add(FamilienBerechtigungen.Bereich.DOKUMENT to doc.id)
                add(FamilienBerechtigungen.Bereich.KATEGORIE to doc.kategorie)
                add(FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV to "")
                doc.mappenIds.forEach { add(FamilienBerechtigungen.Bereich.MAPPE to it) }
            }
            stand.regeln.values.forEach {
                it.privat.forEach { id -> add(FamilienBerechtigungen.Bereich.DOKUMENT to id) }
                it.privateMappen.forEach { id -> add(FamilienBerechtigungen.Bereich.MAPPE to id) }
                it.privateKategorien.forEach { id -> add(FamilienBerechtigungen.Bereich.KATEGORIE to id) }
            }
            stand.regeln.values.flatMap { it.freigaben }.forEach {
                if (it.neueDokumenteAutomatisch || FamilienBerechtigungen.Aktion.IMPORTIEREN in it.erlaubteAktionen)
                    add(it.bereich to it.bereichId)
            }
        }
    }

    private fun familienDirektFreigeben(bereich: FamilienBerechtigungen.Bereich, ids: List<String>) {
        if (ids.isEmpty()) return
        val store = FamilienGeraeteVertrauen(this)
        val peers = store.bestaetigtePeers().sorted()
        val umfang = ids.map { bereich to it }
        when (peers.size) {
            0 -> meldung("Kein bestätigtes Familiengerät.")
            1 -> familienArchivRegelnAnzeigen(peers.single(), umfang)
            else -> {
                val auswahl = BooleanArray(peers.size)
                val namen = familienNamen().values.toList()
                AlertDialog.Builder(this).setTitle("Empfänger für diese Freigabe")
                    .setMultiChoiceItems(namen.toTypedArray(), auswahl) { _, i, checked -> auswahl[i] = checked }
                    .setPositiveButton("Berechtigungen wählen") { _, _ ->
                        val gewaehlt = peers.filterIndexed { i, _ -> auswahl[i] }
                        if (gewaehlt.isEmpty()) meldung("Wähle mindestens ein Familiengerät.")
                        else familienArchivRegelnAnzeigen(gewaehlt.first(), umfang, gewaehlt.drop(1))
                    }.setNegativeButton(android.R.string.cancel, null).familienSicherAnzeigen()
            }
        }
    }

    private fun familienArchivFreigabeStarten(kategorie: String) {
        val ganz = kategorie == "Alle Kategorien"
        val dokumente = dokumente.filter { (id, _) ->
            kategorieVon(id) != mappenImportKategorie && (ganz || kategorieVon(id) == kategorie)
        }
        val mappen = UnterlagenMappen(this).laden()
        AlertDialog.Builder(this).setTitle(getString(R.string.family_share_document))
            .setItems(arrayOf(if (ganz) "Gesamtes Archiv" else "Diese Kategorie", "Dokumente auswählen", "Mappe auswählen")) { _, index ->
                when (index) {
                    0 -> if (ganz) familienDirektFreigeben(FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV, listOf(""))
                         else familienDirektFreigeben(FamilienBerechtigungen.Bereich.KATEGORIE, listOf(kategorie))
                    1 -> {
                        if (dokumente.isEmpty()) { meldung("Keine Dokumente verfügbar."); return@setItems }
                        val gewaehlt = BooleanArray(dokumente.size)
                        AlertDialog.Builder(this).setTitle("Dokumente auswählen")
                            .setMultiChoiceItems(dokumente.map { it.second }.toTypedArray(), gewaehlt) { _, i, checked -> gewaehlt[i] = checked }
                            .setPositiveButton(R.string.home_next) { _, _ ->
                                val ids = dokumente.filterIndexed { i, _ -> gewaehlt[i] }.map { it.first }
                                if (ids.isEmpty()) meldung("Wähle mindestens ein Dokument.")
                                else familienDirektFreigeben(FamilienBerechtigungen.Bereich.DOKUMENT, ids)
                            }.setNegativeButton(android.R.string.cancel, null).familienSicherAnzeigen()
                    }
                    2 -> if (mappen.isEmpty()) meldung("Keine Mappen verfügbar.")
                         else AlertDialog.Builder(this).setTitle("Mappe auswählen")
                            .setItems(mappen.map { it.name }.toTypedArray()) { _, i ->
                                familienDirektFreigeben(FamilienBerechtigungen.Bereich.MAPPE, listOf(mappen[i].id))
                            }.setNegativeButton(android.R.string.cancel, null).familienSicherAnzeigen()
                }
            }.setNegativeButton(android.R.string.cancel, null).familienSicherAnzeigen()
    }

    private fun familienPeerAuswaehlen(aktion: (String) -> Unit) {
        if (!entsperrt || !appImVordergrund) return
        val store = FamilienGeraeteVertrauen(this)
        val peers = store.bestaetigtePeers().sorted()
        if (peers.isEmpty()) { meldung("Kein bestätigtes Familiengerät."); return }
        if (peers.size == 1) { aktion(peers.first()); return }
        AlertDialog.Builder(this).setTitle("Familiengerät für Freigaben auswählen")
            .setItems(peers.map(::familienName).toTypedArray()) { _, index ->
                if (entsperrt && appImVordergrund && store.status(peers[index]) == FamilienGeraeteVertrauen.Status.BESTAETIGT) aktion(peers[index])
            }.setNegativeButton(android.R.string.cancel, null).sitzungDialogAnzeigen()
    }

    private fun familienGeraetBenennen(peer: String) {
        if (!entsperrt || !appImVordergrund) return
        val store = FamilienGeraeteVertrauen(this)
        val eingabe = EditText(this).apply {
            setSingleLine(true)
            filters = arrayOf(android.text.InputFilter.LengthFilter(60))
            setText(store.geraeteName(peer).orEmpty())
        }
        AlertDialog.Builder(this).setTitle("Familiengerät benennen").setView(eingabe)
            .setPositiveButton(R.string.ui_text_004) { _, _ ->
                if (entsperrt && appImVordergrund) meldung(if (store.geraeteNameSpeichern(peer, eingabe.text.toString())) "Name gespeichert." else "Name konnte nicht gespeichert werden.")
            }.setNegativeButton(android.R.string.cancel, null).sitzungDialogAnzeigen()
    }

    private fun familienMehrgeraeteAnzeigen() {
        if (!entsperrt || !appImVordergrund) return
        val store = FamilienGeraeteVertrauen(this)
        val peers = store.bestaetigtePeers().sorted()
        if (peers.isEmpty()) { meldung(getString(R.string.family_no_confirmed_devices)); return }
        AlertDialog.Builder(this).setTitle(getString(R.string.family_confirmed_devices))
            .setItems(peers.map(::familienName).toTypedArray()) { _, index ->
                if (!entsperrt || !appImVordergrund) return@setItems
                val peer = peers[index]
                val name = familienName(peer)
                val zuletzt = familienLetzteVerbindung.getLong(peer, 0L)
                val datum = if (zuletzt == 0L) getString(R.string.family_no_archive_connection)
                    else java.text.DateFormat.getDateTimeInstance().format(java.util.Date(zuletzt))
                val owner = runCatching { FamilienGeraeteIdentitaet.laden().fingerprint }.getOrNull()
                val gesendet = owner?.let { FamilienArchivFreigaben(this).lesen(it, peer)?.freigaben?.size } ?: 0
                AlertDialog.Builder(this).setTitle(name)
                    .setItems(arrayOf(getString(R.string.family_rename_device), getString(R.string.family_background_line, familienHintergrundStatus(peer, FamilienHintergrundRechte(this))),
                        getString(R.string.family_device_security))) { _, i ->
                        when (i) {
                            0 -> familienGeraetBenennen(peer)
                            1 -> familienHintergrundAnzeigen(peer)
                            2 -> familienGeraetSicherheit(peer, name, datum, gesendet)
                        }
                    }.setNegativeButton("‹ " + getString(R.string.settings_back)) { _, _ -> familienMehrgeraeteAnzeigen() }.familienSicherAnzeigen()
            }.setNegativeButton("‹ " + getString(R.string.settings_back), null).familienSicherAnzeigen()
    }

    private fun familienGeraetSicherheit(peer: String, name: String, datum: String, gesendet: Int) {
        val store = FamilienGeraeteVertrauen(this)
        AlertDialog.Builder(this).setTitle(getString(R.string.family_device_security))
            .setMessage("$name\nGerät gekoppelt\nLetzte Archivverbindung: $datum\nErteilte Freigaben: $gesendet\n\nFingerabdruck\n" +
                peer.chunked(8).joinToString(" "))
            .setNeutralButton("Gerät sperren") { _, _ ->
                        AlertDialog.Builder(this).setTitle("Gerät dauerhaft sperren?")
                            .setMessage("$name verliert den Zugriff auf dein Archiv.")
                            .setPositiveButton("Dauerhaft sperren") { _, _ ->
                                if (entsperrt && appImVordergrund) {
                                    familienAbbrechen()
                                    val ok = store.geraetWiderrufen(peer)
                                    FamilienHintergrundDienst.sitzungenBeenden()
                                    if (ok) {
                                        FamilienWlanEndpunkte.entfernen(peer)
                                        archivArbeiter.execute { FamilienSynchronbestand(this).entfernen(peer) }
                                        familienLetzteVerbindung.edit().remove(peer).apply()
                                    }
                                    if (familienSeite) familienTestAnzeigen()
                                    meldung(if (ok) "Gerät gesperrt." else "Sperrung fehlgeschlagen.")
                                }
                            }.setNegativeButton(android.R.string.cancel, null).familienSicherAnzeigen()
            }.setNegativeButton("‹ " + getString(R.string.settings_back)) { _, _ -> familienMehrgeraeteAnzeigen() }.familienSicherAnzeigen()
    }

    private fun familienWirksameFreigabenAnzeigen(ausgewaehlt: String? = null) {
        if (!entsperrt || !appImVordergrund) return
        if (ausgewaehlt == null) { familienPeerAuswaehlen { familienWirksameFreigabenAnzeigen(it) }; return }
        val peer = ausgewaehlt.takeIf { FamilienGeraeteVertrauen(this).status(it) == FamilienGeraeteVertrauen.Status.BESTAETIGT }
        if (peer == null) { meldung("Kein bestätigtes Familiengerät. Kein Dokumentenzugriff."); return }
        val store = FamilienGeraeteFreigaben(this)
        val sichtbar = store.sichtbareTestdokumente(peer).map { it.id }.toSet()
        val ausnahmen = store.ausnahmen(peer)
        val zeilen = listOf("demo-1", "demo-2").mapIndexed { i, id ->
            "Beispieldokument ${i + 1}: " + when {
                id in ausnahmen -> "Privat – ausdrücklich gesperrt"
                id in sichtbar -> "Ansehen und Suchen erlaubt"
                else -> "Kein Zugriff"
            }
        }
        AlertDialog.Builder(this)
            .setTitle("Wirksame Testfreigaben: ${sichtbar.size} von 2")
            .setMessage(zeilen.joinToString("\n\n") + "\n\nLokale Vorschau. Keine Übertragung privater Dokumente.")
            .setPositiveButton(R.string.ui_text_001, null).sitzungDialogAnzeigen()
    }

    private fun familienAusnahmenAnzeigen(ausgewaehlt: String? = null) {
        if (!entsperrt || !appImVordergrund) return
        if (ausgewaehlt == null) { familienPeerAuswaehlen { familienAusnahmenAnzeigen(it) }; return }
        val peer = ausgewaehlt.takeIf { FamilienGeraeteVertrauen(this).status(it) == FamilienGeraeteVertrauen.Status.BESTAETIGT }
        if (peer == null) { meldung("Zuerst ein Testgerät koppeln."); return }
        val store = FamilienGeraeteFreigaben(this)
        val ids = arrayOf("demo-1", "demo-2")
        val bisher = store.ausnahmen(peer)
        val auswahl = BooleanArray(ids.size) { ids[it] in bisher }
        AlertDialog.Builder(this)
            .setTitle("Private Ausnahmen – markierte Testdokumente bleiben gesperrt")
            .setMultiChoiceItems(arrayOf("Beispieldokument 1", "Beispieldokument 2"), auswahl) { _, i, checked -> auswahl[i] = checked }
            .setPositiveButton(R.string.ui_text_004) { _, _ ->
                if (entsperrt && appImVordergrund) {
                    val ok = store.ausnahmenSpeichern(peer, ids.filterIndexed { i, _ -> auswahl[i] }.toSet())
                    meldung(if (ok) "Private Testausnahmen gespeichert." else "Ausnahmen konnten nicht gespeichert werden.")
                }
            }.setNegativeButton(R.string.settings_cancel, null).sitzungDialogAnzeigen()
    }

    private fun familienUmfangAnzeigen(ausgewaehlt: String? = null) {
        if (!entsperrt || !appImVordergrund) return
        if (ausgewaehlt == null) { familienPeerAuswaehlen { familienUmfangAnzeigen(it) }; return }
        val peer = ausgewaehlt.takeIf { FamilienGeraeteVertrauen(this).status(it) == FamilienGeraeteVertrauen.Status.BESTAETIGT }
        if (peer == null) { meldung("Zuerst ein Testgerät koppeln."); return }
        val store = FamilienGeraeteFreigaben(this)
        val bereiche = listOf(
            Triple(FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV, "", setOf("demo-1", "demo-2")),
            Triple(FamilienBerechtigungen.Bereich.MAPPE, "familie", setOf("demo-1")),
            Triple(FamilienBerechtigungen.Bereich.KATEGORIE, "Demo", setOf("demo-1")),
            Triple(FamilienBerechtigungen.Bereich.KATEGORIE, "Privat", setOf("demo-2"))
        )
        val namen = arrayOf("Gesamtes Testarchiv", "Testmappe Familie", "Testkategorie Demo", "Testkategorie Privat")
        val regeln = store.lesen(peer)
        val beschriftungen = namen.mapIndexed { i, name ->
            val (bereich, id, _) = bereiche[i]
            val regel = regeln.firstOrNull { it.bereich == bereich && it.bereichId == id }
            name + when {
                regel == null -> " – keine eigene Freigabe"
                regel.neueDokumenteAutomatisch -> " – inklusive zukünftiger Dokumente"
                else -> " – ${regel.dokumentIdsBeiFreigabe.size} vorhandene Dokumente"
            }
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Freigabeumfang – nur Testdaten")
            .setItems(beschriftungen) { _, i ->
                if (!entsperrt || !appImVordergrund) return@setItems
                val (bereich, id, dokumente) = bereiche[i]
                AlertDialog.Builder(this).setTitle(namen[i])
                    .setItems(arrayOf("Aktuelle Dokumente freigeben", "Auch zukünftige Dokumente freigeben", "Diese Freigabe entfernen")) { _, option ->
                        if (entsperrt && appImVordergrund) {
                            val ok = store.umfangSpeichern(peer, bereich, id, dokumente, option == 1, option != 2)
                            meldung(if (ok) "Lokale Testfreigabe aktualisiert. Andere Freigaben bleiben bestehen." else "Freigabe konnte nicht gespeichert werden.")
                        }
                    }
                    .setNegativeButton(R.string.settings_cancel, null).sitzungDialogAnzeigen()
            }.setNegativeButton(R.string.ui_text_001, null).sitzungDialogAnzeigen()
    }

    private fun familienGeraeteFreigabenAnzeigen(ausgewaehlt: String? = null) {
        if (!entsperrt || !appImVordergrund) return
        if (ausgewaehlt == null) { familienPeerAuswaehlen { familienGeraeteFreigabenAnzeigen(it) }; return }
        val peer = ausgewaehlt.takeIf { FamilienGeraeteVertrauen(this).status(it) == FamilienGeraeteVertrauen.Status.BESTAETIGT }
        if (peer == null) {
            meldung("Zuerst ein Testgerät koppeln. Gesperrte Geräte erhalten keine Freigaben.")
            return
        }
        val store = FamilienGeraeteFreigaben(this)
        val ids = arrayOf("demo-1", "demo-2")
        val vorhandene = store.lesen(peer).map { it.bereichId }.toSet()
        val auswahl = BooleanArray(ids.size) { ids[it] in vorhandene }
        AlertDialog.Builder(this)
            .setTitle("Testdokumente – lokale Freigaben")
            .setMultiChoiceItems(arrayOf("Beispieldokument 1", "Beispieldokument 2"), auswahl) { _, i, checked ->
                auswahl[i] = checked
            }
            .setPositiveButton(R.string.ui_text_004) { _, _ ->
                if (entsperrt && appImVordergrund) {
                    val ok = ids.indices.map { store.speichern(peer, ids[it], auswahl[it]) }.all { it }
                    meldung(if (ok) "Lokale Testfreigaben gespeichert. Noch keine Dokumentenübertragung." else "Nicht alle Freigaben konnten gespeichert werden. Bitte erneut prüfen.")
                }
            }
            .setNegativeButton(android.R.string.cancel, null).sitzungDialogAnzeigen()
    }

    private fun familienGeraetWiderrufen() {
        if (!entsperrt || !appImVordergrund) return
        AlertDialog.Builder(this)
            .setTitle("Alle Familiengeräte dauerhaft sperren?")
            .setMessage("Die WLAN-Testverbindung wird beendet. Weitere Geräteverbindungen werden in dieser Installation gesperrt. Lokale Testprofile und das Archiv bleiben unverändert. Eine erneute Kopplung erfordert eine neue Einladung und eine Bestätigung auf beiden Geräten.")
            .setPositiveButton("Dauerhaft sperren") { _, _ ->
                if (entsperrt && appImVordergrund) {
                    familienAbbrechen()
                    val vertrauen = FamilienGeraeteVertrauen(this)
                    val peers = vertrauen.bestaetigtePeers()
                    val ok = runCatching { vertrauen.widerrufen() }.getOrDefault(false)
                    if (ok) {
                        peers.forEach(FamilienWlanEndpunkte::entfernen)
                        archivArbeiter.execute { peers.forEach { FamilienSynchronbestand(this).entfernen(it) } }
                    }
                    FamilienHintergrundDienst.beenden(this)
                    meldung(if (ok) "Geräteverbindungen dauerhaft gesperrt." else "Sperre konnte nicht gespeichert werden.")
                }
            }
            .setNegativeButton(android.R.string.cancel, null).sitzungDialogAnzeigen()
    }

    private fun familienEinladen(weitereAufnahme: Boolean = false, qr: Boolean = false) {
        if (DemoProfil.aktiv) return
        if (!entsperrt || !appImVordergrund) return
        if (!familienArchivTestVerfuegbar) return
        if (android.os.Build.VERSION.SDK_INT < 29) {
            meldung("Der Geräte-Test benötigt Android 10 oder neuer.")
            return
        }
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        val netz = cm.activeNetwork
        val caps = cm.getNetworkCapabilities(netz)
        val adresse = if (caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true)
            cm.getLinkProperties(netz)?.linkAddresses?.map { it.address }
                ?.filterIsInstance<java.net.Inet4Address>()?.firstOrNull { it.isSiteLocalAddress }?.hostAddress
            else null
        if (adresse == null) {
            meldung("Bitte mit einem privaten WLAN verbinden.")
            return
        }
        familienAbbrechen()
        val pilot = FamilienTestPilot(this)
        familienPilot = pilot
        val aktivierung = java.util.concurrent.CompletableFuture<Boolean>()
        familienAktivierung = aktivierung
        einladungsStatusSetzen(getString(R.string.family_pair_status, "INVITE"))
        Thread {
            val vorschauen = mutableListOf<android.graphics.Bitmap>()
            val austausch = runCatching {
                pilot.wlanUeberwachen(cm)
                pilot.einladen(adresse, { code ->
                    runOnUiThread {
                        if (familienPilot === pilot && pilot.aktiv() && entsperrt && appImVordergrund) {
                            if (qr) {
                                try {
                                    familienEinladungsQrAnzeigen(code, pilot)
                                    aktivierung.complete(true)
                                } catch (_: Exception) {
                                    aktivierung.complete(false)
                                }
                            } else familienAktivierungAnzeigen(code)
                        } else pilot.close()
                    }
                }, aktivieren = {
                    try { aktivierung.get(90, java.util.concurrent.TimeUnit.SECONDS) }
                    catch (_: Exception) { false }
                }, pdfEmpfangen = { _, bytes -> familienPdfRendern(bytes, vorschauen) }, weitereAufnahme = weitereAufnahme, status = { phase ->
                    runOnUiThread {
                        if (familienPilot === pilot) {
                            einladungsStatusSetzen(if (phase == "WAIT-TCP") getString(R.string.family_pair_listening)
                                else getString(R.string.family_pair_status, phase))
                        }
                    }
                }, erneutAufnehmen = ::familienAltfreigabenEntfernen
                ) { lokal, partner -> familienBestaetigen(pilot, lokal, partner) }
            }
            val erfolg = austausch.getOrDefault(false)
            runOnUiThread {
                if (familienPilot === pilot) {
                    familienAktivierung = null
                    familienAbbrechen()
                    einladungsStatusSetzen(if (erfolg) getString(R.string.family_pair_status, "OK")
                        else familienKopplungsfehler(pilot, austausch.exceptionOrNull()))
                    if (erfolg && entsperrt && appImVordergrund) familienTestAnzeigen()
                    if (entsperrt && appImVordergrund && erfolg && vorschauen.isNotEmpty()) {
                        familienPdfAnzeigen(vorschauen)
                        return@runOnUiThread
                    }
                    if (entsperrt && appImVordergrund) {
                        if (erfolg) meldung("Beide Geräte haben zugestimmt. Testdokument gesendet und Empfang vom Partner bestätigt. Die Geräteidentität ist lokal gespeichert; die Sitzung ist beendet.")
                        else familienKopplungsfehlerAnzeigen(pilot, "host", austausch.exceptionOrNull())
                    }
                }
                vorschauen.forEach { it.recycle() }
                vorschauen.clear()
            }
        }.start()
    }

    private fun familienLinkEingeben() {
        if (!entsperrt || !appImVordergrund) return
        val eingabe = EditText(this).apply {
            hint = "Einladungslink"
            setSingleLine(true)
            filters = arrayOf(android.text.InputFilter.LengthFilter(256))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.family_paste_invite))
            .setView(eingabe)
            .setPositiveButton("Prüfen") { _, _ ->
                if (entsperrt && appImVordergrund) {
                    familienLinkAusstehend = FamilienTestLink.lesen(eingabe.text.toString().trim())
                    eingabe.text.clear()
                    if (familienLinkAusstehend == null) meldung("Ungültiger Einladungslink")
                    else familienLinkAnzeigen()
                }
            }
            .setNegativeButton(android.R.string.cancel, null).sitzungDialogAnzeigen()
    }

    private fun familienSimulationAnzeigen() {
        if (!entsperrt) return
        val demo = FamilienBerechtigungen.Dokument("demo-1", "demo-owner", "Demo")
        val privat = FamilienBerechtigungen.Dokument("demo-2", "demo-owner", "Privat")
        val profile = FamilienTestProfile(this)
        var freigaben = profile.freigaben()
        var einladung: FamilienEinladung.Einladung? = if (profile.vorhanden())
            FamilienEinladung.Einladung("local-demo-profile", "demo-owner", "demo-member", 0L, FamilienEinladung.Status.ANGENOMMEN)
        else null
        fun anzeigen() {
            if (!entsperrt) return
            val sichtbar = FamilienBerechtigungen.sichtbareDokumente("demo-member", listOf(demo, privat), freigaben)
            val status = einladung?.status?.let {
                when (it) {
                    FamilienEinladung.Status.OFFEN -> "Offen"
                    FamilienEinladung.Status.ANGENOMMEN -> "Angenommen"
                    FamilienEinladung.Status.WIDERRUFEN -> "Widerrufen"
                }
            } ?: "Keine Einladung"
            val optionen = mutableListOf<Pair<String, () -> Unit>>()
            if (einladung == null || einladung?.status == FamilienEinladung.Status.WIDERRUFEN) {
                optionen.add("Test-Familienmitglied einladen" to {
                    einladung = FamilienEinladung.Einladung(java.util.UUID.randomUUID().toString(), "demo-owner", "demo-member", System.currentTimeMillis() + 600000)
                })
            }
            if (einladung?.status == FamilienEinladung.Status.OFFEN) {
                optionen.add("Als Testmitglied Einladung annehmen" to {
                    einladung?.let { FamilienEinladung.annehmen(it, "demo-member", System.currentTimeMillis()) }?.let {
                        if (profile.speichern()) einladung = it
                        else meldung("Testprofil konnte nicht gespeichert werden.")
                    }
                })
            }
            if (einladung?.status == FamilienEinladung.Status.ANGENOMMEN) {
                listOf(demo, privat).forEach { dokument ->
                    val regel = freigaben.firstOrNull { it.bereichId == dokument.id }
                    optionen.add("${dokument.kategorie}: Berechtigungen festlegen" to {
                        val aktionen = listOf(FamilienBerechtigungen.Aktion.ANSEHEN, FamilienBerechtigungen.Aktion.SUCHEN,
                            FamilienBerechtigungen.Aktion.EXPORTIEREN, FamilienBerechtigungen.Aktion.BEARBEITEN,
                            FamilienBerechtigungen.Aktion.LOESCHEN)
                        val namen = arrayOf("Ansehen", "Suchen", "Exportieren", "Bearbeiten", "Löschen")
                        val gewaehlt = BooleanArray(aktionen.size) { aktionen[it] in (regel?.erlaubteAktionen ?: emptySet()) }
                        AlertDialog.Builder(this)
                            .setTitle("Testrechte: ${dokument.kategorie}")
                            .setMultiChoiceItems(namen, gewaehlt) { _, index, aktiv -> gewaehlt[index] = aktiv }
                            .setPositiveButton(R.string.ui_text_004) { _, _ ->
                                if (entsperrt && appImVordergrund && einladung?.status == FamilienEinladung.Status.ANGENOMMEN) {
                                    val rechte = aktionen.filterIndexed { index, _ -> gewaehlt[index] }.toSet()
                                    if (!profile.rechteSpeichern(dokument.id, rechte))
                                        meldung("Testrechte konnten nicht gespeichert werden.")
                                    freigaben = profile.freigaben()
                                    anzeigen()
                                }
                            }
                            .setNegativeButton(android.R.string.cancel) { _, _ -> anzeigen() }
                            .sitzungDialogAnzeigen()
                    })
                    if (regel != null) optionen.add("${dokument.kategorie}: Freigabe widerrufen" to {
                        if (!profile.rechteSpeichern(dokument.id, emptySet()))
                            meldung("Testrechte konnten nicht entfernt werden.")
                        freigaben = profile.freigaben()
                    })
                }
            }
            if (einladung != null && einladung?.status != FamilienEinladung.Status.WIDERRUFEN) {
                optionen.add("Einladung und Freigabe widerrufen" to {
                    if (profile.entfernen()) {
                        freigaben = emptyList()
                        einladung?.let { FamilienEinladung.widerrufen(it, "demo-owner") }?.let { einladung = it }
                    } else meldung("Testprofil konnte nicht entfernt werden.")
                })
            }
            AlertDialog.Builder(this)
                .setTitle("Familien-Testmodus (nur lokal)\nEinladung: $status\nSichtbare Beispieldokumente: ${sichtbar.size} / 2")
                .setItems(optionen.map { it.first }.toTypedArray()) { _, index ->
                    if (entsperrt) {
                        optionen[index].second()
                        if (!optionen[index].first.endsWith(": Berechtigungen festlegen")) anzeigen()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null).sitzungDialogAnzeigen()
        }
        anzeigen()
    }

    private fun unterlagenZusammenstellenStarten() {
        if (!entsperrt || externerImport?.aktiv == true || !plusFunktionErlaubt()) return
        val nameEingabe = EditText(this).apply {
            hint = getString(R.string.home_folder_hint)
            setSingleLine(true)
        }

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.home_new_folder))
            .setView(nameEingabe)
            .setPositiveButton(getString(R.string.home_next)) { _, _ ->
                val name = nameEingabe.text.toString().trim()
                if (name.isBlank()) {
                    meldung(getString(R.string.home_folder_required))
                } else {
                    val verwaltung = UnterlagenMappen(this)
                    val mappen = verwaltung.laden()
                    val neueMappe = verwaltung.neueMappe(name).copy(anforderungsmappe = true)
                    mappen.add(neueMappe)
                    verwaltung.speichern(mappen)

                    unterlagenImportAuswahl(
                        R.string.home_choose_request,
                        ImportZiel(mappenImportKategorie, neueMappe.id, anforderung = true),
                        ausArchiv = { anforderungAusArchiv(neueMappe.id) }
                    )
                }
            }
            .setNegativeButton(getString(R.string.home_cancel), null)
            .sitzungDialogAnzeigen()
    }

    private fun mappenMitTextAnzeigen(id: String) {
        val zugeordnet = UnterlagenMappen(this).laden().firstOrNull { it.id == id }
            ?.manuelleNachweise?.values?.flatten().orEmpty()
        ocrBeiBedarf(zugeordnet) { mappenStartenAnzeigen(id) }
    }

    private fun anforderungAusArchiv(mappeId: String) {
        val ordner = UnterlagenMappen(this).laden()
        val mappenProDokument = ordner.flatMap { mappe -> mappe.dokumentIds.map { it to mappe.name } }
            .groupBy({ it.first }, { it.second })
        val eintraege = dokumente.distinctBy { it.first }.map { (id, titel) ->
            val kontext = (listOf(kategorieAnzeigename(kategorieVon(id))) + mappenProDokument[id].orEmpty()).joinToString(" · ")
            id to "$titel\n$kontext"
        }
        val inhalt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val suche = EditText(this).apply { setHint(R.string.checklist_filter); setSingleLine() }
        val liste = android.widget.ListView(this)
        inhalt.addView(suche)
        inhalt.addView(liste, LinearLayout.LayoutParams(-1, dp(320)))
        val dialog = AlertDialog.Builder(this).setTitle(R.string.request_choose_archive).setView(inhalt)
            .setNegativeButton(android.R.string.cancel) { _, _ -> mappenMitTextAnzeigen(mappeId) }.create()
        var gefiltert = eintraege
        fun filtern(anfrage: String) {
            gefiltert = eintraege.filter { it.second.contains(anfrage, ignoreCase = true) }
            liste.adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_list_item_1, gefiltert.map { it.second })
        }
        suche.doAfterTextChanged { filtern(it.toString().trim()) }
        liste.setOnItemClickListener { _, _, position, _ ->
            val (id, titel) = gefiltert[position]
            val generation = ocrGeneration
            archivArbeiter.execute {
                val vorschau = runCatching {
                    val pdf = dokumentEntschluesseln(id)
                    try { importVorschau(pdf) } finally { pdf.fill(0) }
                }.getOrNull()
                runOnUiThread {
                    if (!dialog.isShowing || !assistentFenster.erlaubt() || generation != ocrGeneration) {
                        vorschau?.recycle()
                        return@runOnUiThread
                    }
                    val bild = android.widget.ImageView(this).apply {
                        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                        setImageBitmap(vorschau)
                        minimumHeight = dp(180)
                    }
                    val bestaetigen = AlertDialog.Builder(this).setTitle(titel.substringBefore('\n'))
                        .setView(bild).setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.request_analyse) { _, _ ->
                            dialog.dismiss()
                            archivAnforderungAnalysieren(id, mappeId)
                        }.create()
                    bestaetigen.setOnDismissListener { bild.setImageDrawable(null); vorschau?.recycle() }
                    assistentFenster.zeigen(bestaetigen)
                }
            }
        }
        filtern("")
        assistentFenster.zeigen(dialog)
    }

    private fun Anforderungsschreiben.Phase.anzeige(): Int = when (this) {
        Anforderungsschreiben.Phase.LESEN -> R.string.assistant_request
        Anforderungsschreiben.Phase.ANFORDERUNGEN -> R.string.assistant_required
        Anforderungsschreiben.Phase.ARCHIV -> R.string.assistant_scan
        Anforderungsschreiben.Phase.ZUORDNUNG -> R.string.assistant_assign
        Anforderungsschreiben.Phase.PRUEFUNG -> R.string.assistant_list
    }

    private fun archivAnforderungAnalysieren(id: String, mappeId: String) {
        val generation = ocrGeneration
        val arbeit = AssistentArbeitsanzeige(this)
        arbeit.phase(R.string.assistant_request)
        val dialog = AlertDialog.Builder(this).setTitle(R.string.request_analyse).setView(arbeit.layout)
            .setNegativeButton(android.R.string.cancel) { _, _ -> mappenMitTextAnzeigen(mappeId) }.create()
        val abgebrochen = java.util.concurrent.atomic.AtomicBoolean()
        dialog.setOnDismissListener { abgebrochen.set(true) }
        assistentFenster.zeigen(dialog)
        archivArbeiter.execute {
            fun pruefen() { if (abgebrochen.get() || generation != ocrGeneration || !appImVordergrund)
                throw InterruptedException() }
            val ergebnis = runCatching {
                pruefen()
                val pdf = dokumentEntschluesseln(id)
                try {
                    Anforderungsschreiben.ausPdf(this, mappeId, id, pdf,
                        phase = { phase -> runOnUiThread {
                            if (dialog.isShowing && generation == ocrGeneration) arbeit.phase(phase.anzeige())
                        } },
                        pruefen = ::pruefen)
                } finally { pdf.fill(0) }
            }
            runOnUiThread {
                if (!dialog.isShowing || !assistentFenster.erlaubt() || generation != ocrGeneration) return@runOnUiThread
                dialog.dismiss()
                val mappe = ergebnis.getOrNull()
                if (mappe == null) {
                    AlertDialog.Builder(this).setMessage(if (ergebnis.exceptionOrNull() is Anforderungsschreiben.ArchivGeaendert)
                        R.string.ocr_loading_archive else R.string.request_read_failed)
                        .setPositiveButton(R.string.assistant_retry) { _, _ -> archivAnforderungAnalysieren(id, mappeId) }
                        .setNegativeButton(android.R.string.cancel) { _, _ -> archivAenderungEinlesen { mappenMitTextAnzeigen(mappeId) } }
                        .sitzungDialogAnzeigen()
                } else {
                    if (mappe.checklistenpunkte().isEmpty()) meldung(getString(R.string.request_no_requirements))
                    archivAenderungEinlesen { mappenMitTextAnzeigen(mappeId) }
                }
            }
        }
    }

    private fun markensymbol() = android.widget.ImageView(this).apply {
        setImageResource(R.drawable.dokumentenpilot_logo)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun plusHinweis(): View {
        val karte = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = hintergrund(kartenFarbe, 16f)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            isFocusable = true
            setOnClickListener { familienPlusAnzeigen() }
        }
        plusStartangebot = karte
        karte.addView(TextView(this).apply {
            setText(R.string.family_plus_title)
            setTextColor(dunkelblau)
            setTypeface(null, Typeface.BOLD)
            textSize = 17f
        })
        karte.addView(TextView(this).apply {
            setText(R.string.plus_home_benefits)
            setTextColor(sekundaerTextfarbe)
            textSize = 14f
        })
        val preis = TextView(this).apply {
            setTextColor(sekundaerTextfarbe)
            textSize = 14f
        }
        karte.addView(preis)
        fun anzeigen(wert: String?) {
            preis.text = wert?.let { getString(R.string.family_plus_price, it) }
                ?: getString(R.string.family_plus_price_unknown)
        }
        anzeigen(plusPreisStartseite)
        karte.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            private var play: PlusPlayPreis? = null

            override fun onViewAttachedToWindow(view: View) {
                if (plusPreisStartseite != null || familienArchivTestVerfuegbar) return
                play = PlusPlayPreis(this@MainActivity) {}.also { client ->
                    client.laden(bestandPruefen = false) { wert ->
                        if (!view.isAttachedToWindow) return@laden
                        plusPreisStartseite = wert
                        anzeigen(wert)
                        client.close()
                        play = null
                    }
                }
            }

            override fun onViewDetachedFromWindow(view: View) {
                play?.close()
                play = null
            }
        })
        return karte
    }

    private fun startseiteAnzeigen(plusVorschau: Boolean = false) {
        if (!entsperrt) return
        archivSucheAbbrechen()
        if (familienSeite && familienPilot == null) {
            familienEmpfangBeenden()
            familienSeite = false
        }
        startseiteAktiv = true

        val layout = grundLayout()
        if (DemoProfil.aktiv) layout.addView(TextView(this).apply {
            text = "DEMO · SYNTHETISCHES ARCHIV"
            setTextColor(sekundaerTextfarbe)
            setPadding(0, 0, 0, dp(4))
        })

        val kopfzeile = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        kopfzeile.addView(markensymbol(), LinearLayout.LayoutParams(dp(38), dp(38)).apply {
            marginEnd = dp(8)
        })

        kopfzeile.addView(
            titelText("DokumentenPilot").apply {
                maxLines = 1
                setAutoSizeTextTypeUniformWithConfiguration(16, 27, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        kopfzeile.addView(Button(this).apply {
            text = "☰"
            contentDescription = getString(R.string.home_menu)
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            setOnClickListener { funktionsMenueAnzeigen() }
        })

        layout.addView(kopfzeile)
        startseitenArbeitsanzeige = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            contentDescription = getString(R.string.ui_text_032)
            visibility = View.GONE
        }
        layout.addView(startseitenArbeitsanzeige, LinearLayout.LayoutParams(-1, dp(8)))
        startseitenArbeitsstatusAktualisieren()

        val scroll = ScrollView(this).apply {
            isFillViewport = true
        }

        val inhalt = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(35))
        }

        val playStartseite = packageName == "de.dokumentenpilot.app.play"
        val bedienung = if (playStartseite || DemoProfil.aktiv) inhalt else layout

        bedienung.addView(
            TextView(this).apply {
                text = getString(R.string.home_subtitle)
                textSize = 14f
                setTextColor(sekundaerTextfarbe)
                setPadding(dp(4), 0, 0, dp(4))
            }
        )

        bedienung.addView(TextView(this).apply {
            text = getString(R.string.home_archive_total, dokumente.count { kategorieVon(it.first) != mappenImportKategorie })
            textSize = 14f
            setTextColor(sekundaerTextfarbe)
            setPadding(dp(4), 0, dp(4), dp(10))
        })

        val startSuche = EditText(this).apply {
            hint = getString(R.string.home_search_hint)
            contentDescription = getString(R.string.home_search_hint)
            textSize = 16f
            setSingleLine(true)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = hintergrund(kartenFarbe, 16f)
            minimumHeight = dp(52)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                    val anfrage = text.toString()
                    dokumentenAnsichtAnzeigen("Alle Kategorien", anfrage)
                    true
                } else false
            }
        }
        bedienung.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(startSuche, LinearLayout.LayoutParams(0, -2, 1f))
            addView(suchLupenButton() {
                dokumentenAnsichtAnzeigen("Alle Kategorien", startSuche.text.toString())
            }.apply { contentDescription = getString(R.string.home_search_hint) },
                LinearLayout.LayoutParams(dp(56), -1))
        })

        bedienung.addView(dunkelblauerButton(getString(R.string.import_add)) { importMenue() })

        bedienung.addView(dunkelblauerButton(getString(R.string.home_folders)) { mappenStarten() })

        bedienung.addView(
            TextView(this).apply {
                text = getString(R.string.home_categories)
                textSize = 21f
                setTextColor(dunkelblau)
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(4), dp(8), 0, dp(6))
            }
        )

        val symbole = mapOf(
            "Arbeit" to "💼",
            "Bank & Kredite" to "🏦",
            "Wohnen" to "🏠",
            "Versicherungen" to "🛡️",
            "Allgemein" to "📁",
            "Familie & Behörden" to "🏛️"
        )

        val eintraege = kategorien.map {
            (symbole[it] ?: "📂") to it
        }

        val geteilteKategorien = familienFreigabeUmfang()
        eintraege.chunked(if (resources.configuration.screenWidthDp >= 600) 3 else 2).forEach { paar ->
            val zeile = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            paar.forEach { eintrag ->
                val kategorie = eintrag.second
                val geteilt = (FamilienBerechtigungen.Bereich.KATEGORIE to kategorie) in geteilteKategorien

                val anzahl = anzahlFuer(kategorie)
                val dokumentenzahl = resources.getQuantityString(R.plurals.archive_document_count, anzahl, anzahl)
                val karte = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(
                        dp(8),
                        dp(14),
                        dp(8),
                        dp(14)
                    )
                    val kachelfarben = if (dunklerModus) listOf(
                        Color.rgb(37, 49, 71), Color.rgb(41, 55, 57),
                        Color.rgb(56, 49, 67), Color.rgb(52, 53, 41)
                    ) else listOf(
                        Color.rgb(231, 240, 255), Color.rgb(231, 246, 240),
                        Color.rgb(242, 236, 255), Color.rgb(252, 244, 231)
                    )
                    background = hintergrund(
                        kachelfarben[kategorien.indexOf(kategorie).coerceAtLeast(0) %
                            kachelfarben.size], 18f
                    )
                    minimumHeight = dp(100)
                    contentDescription = "${kategorieAnzeigename(kategorie)}, $dokumentenzahl"
                    elevation = dp(3).toFloat()
                    isClickable = true
                    isFocusable = true

                    setOnClickListener {
                        dokumentenAnsichtAnzeigen(kategorie)
                    }

                    setOnLongClickListener {
                        kategorieOptionen(kategorie)
                        true
                    }
                }

                karte.addView(
                    TextView(this).apply {
                        text = eintrag.first
                        textSize = 24f
                        gravity = Gravity.CENTER
                    }
                )

                karte.addView(
                    TextView(this).apply {
                        text = kategorieAnzeigename(kategorie) + if (geteilt) "  ♧" else ""
                        textSize = 14f
                        setTextColor(dunkelblau)
                        setTypeface(null, Typeface.BOLD)
                        gravity = Gravity.CENTER
                        setPadding(
                            0,
                            dp(8),
                            0,
                            dp(5)
                        )
                    }
                )

                karte.addView(
                    TextView(this).apply {
                        text = dokumentenzahl
                        textSize = 12f
                        setTextColor(sekundaerTextfarbe)
                        gravity = Gravity.CENTER
                    }
                )

                zeile.addView(
                    karte,
                    LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f
                    ).apply {
                        setMargins(
                            dp(4),
                            dp(4),
                            dp(8),
                            dp(10)
                        )
                    }
                )
            }

            inhalt.addView(zeile)
        }

        inhalt.addView(dunkelblauerButton(getString(R.string.home_new_category)) { neueKategorieDialog() })
        plusStartangebot = null
        if (DemoProfil.aktiv && plusVorschau ||
            playStartseite && !familienArchivTestVerfuegbar) {
            inhalt.addView(plusHinweis())
        }
        val anzeigenplatz = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (playStartseite) inhalt.addView(anzeigenplatz)
        scroll.addView(inhalt)

        layout.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        layout.addView(LinearLayout(this).apply {
            gravity = Gravity.END
            addView(dunkelblauerButton(getString(R.string.menu_assistants)) {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(R.string.menu_assistants)
                    .setItems(arrayOf(getString(R.string.home_assistant), getString(R.string.home_collect))) { _, index ->
                        if (index == 0) assistentStarten() else unterlagenZusammenstellenStarten()
                    }
                    .setNegativeButton(R.string.home_cancel, null).sitzungDialogAnzeigen()
            })
        })
        if (playStartseite) plusWerbung.aufStartseite(anzeigenplatz, scroll)
        setContentView(layout)
    }

    // SCANNER

    private fun gueltigeKameraDatei(name: String) = Regex("[0-9a-f-]{36}[.]jpg").matches(name)

    private fun kameraUri(name: String): Uri = FileProvider.getUriForFile(this, "$packageName.kamera",
        File(cacheDir, "kamera/$name"))

    private fun kameraAufraeumen() {
        val name = kameraDatei ?: return
        kameraDatei = null
        revokeUriPermission(kameraUri(name), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        File(cacheDir, "kamera/$name").delete()
    }

    private fun kameraStarten(ziel: ImportZiel) {
        if (DemoProfil.aktiv) {
            meldung("In dieser Demo werden ausschließlich synthetische Dokumente verwendet.")
            return
        }

        kameraAufraeumen()
        val name = "${UUID.randomUUID()}.jpg"
        kameraDatei = name
        importZiel = ziel
        try {
            val ordner = File(cacheDir, "kamera").apply { mkdirs() }
            check(File(ordner, name).createNewFile())
            val uri = kameraUri(name)
            importDiagnose("camera.launch")
            startActivityForResult(Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
                clipData = android.content.ClipData.newRawUri("capture", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }, IMPORT_FOTO)
        } catch (_: Exception) {
            kameraAufraeumen()
            importZiel = null
            importDiagnose("camera.launch_failed")
            meldung(getString(R.string.scan_result_missing))
        }
    }

    private fun scanDiagnose(status: String, seiten: Int? = null, pdf: Boolean? = null) =
        ScanDiagnose(packageManager.getPackageInfo(packageName, 0).versionName.orEmpty(), Build.VERSION.SDK_INT,
            status, seiten, pdf)

    private fun scanFehlerAnzeigen(bericht: String, foto: (() -> Unit)? = null) {
        if (!entsperrt || !appImVordergrund || isDestroyed || isFinishing) return
        AlertDialog.Builder(this).setTitle(R.string.scan_diagnosis_title)
            .setMessage(getString(R.string.scan_diagnosis_message) + "\n\n" + bericht)
            .setPositiveButton(R.string.scan_diagnosis_copy) { _, _ ->
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("DokumentenPilot", bericht))
            }.setNegativeButton(android.R.string.cancel, null)
            .apply { if (foto != null) setNeutralButton(R.string.import_photo) { _, _ -> foto() } }
            .sitzungDialogAnzeigen()
    }

    private fun scannerErgebnis(resultCode: Int, data: Intent?, ziel: ImportZiel?) {
        if (resultCode == RESULT_CANCELED) {
            importDiagnose("scanner.cancelled")
            return
        }
        val diagnose = scanDiagnose(if (resultCode == RESULT_OK) "OK" else "OTHER")
        val ergebnis = runCatching {
            diagnose.teil = ScanDiagnose.Teil.TARGET
            require(resultCode == RESULT_OK && ziel != null)
            diagnose.teil = ScanDiagnose.Teil.RESULT_OBJECT
            val parsed = runCatching { GmsDocumentScanningResult.fromActivityResultIntent(data) }
            val scan = parsed.getOrNull()
            diagnose.teil = ScanDiagnose.Teil.PDF_URI
            val pdf = scan?.pdf
            val pdfUri = pdf?.uri
            val seitenzahl = pdf?.pageCount
            diagnose.pdfUri = pdfUri != null
            diagnose.teil = ScanDiagnose.Teil.PAGE_URIS
            val bilder = scan?.pages.orEmpty().map { it.imageUri }
            val clips = data?.clipData?.takeIf { pdf == null && bilder.isEmpty() }?.let { clip ->
                require(clip.itemCount <= 30)
                (0 until clip.itemCount).map { checkNotNull(clip.getItemAt(it).uri) }
            }.orEmpty()
            diagnose.seiten = seitenzahl ?: bilder.size.takeIf { it > 0 } ?: clips.size.takeIf { it > 0 }
            try {
                ExternerImport.scanQuelle(pdfUri, data?.data, bilder, packageName, clips, seitenzahl,
                    gmsCache = cacheDir, diagnose = diagnose)
            } catch (e: Exception) {
                val parseFehler = parsed.exceptionOrNull()
                if (parseFehler != null) {
                    diagnose.teil = ScanDiagnose.Teil.RESULT_OBJECT
                    throw parseFehler
                }
                throw e
            }
        }
        val quelle = ergebnis.getOrNull()
        if (quelle == null || ziel == null) {
            scanFehler = diagnose.bericht(ergebnis.exceptionOrNull())
            window.decorView.post { externenImportFortsetzen() }
            return
        }
        aktiverScan?.uebergabe?.schliessen()
        val uebergabe = ScanUebergabe(diagnose)
        val scan = AktiverScan(ziel, quelle, uebergabe)
        aktiverScan = scan
        scanBeobachten(scan)
        val resolver = applicationContext.contentResolver
        val standard = getString(R.string.external_import_default_name)
        try {
            // Read the original URI as soon as the result is delivered, before re-authentication.
            scannerArbeiter.execute {
                val erfasst = runCatching {
                    val datei = ExternerImport.laden(resolver, quelle, uebergabe.signal, standard,
                        { daten -> ScanPdf.erstellen(1, exif = true) { daten } },
                        { uris, signal -> scanSeitenZuPdf(uris, signal, diagnose) }, diagnose) { pdf -> importVorschau(pdf, quelle.erwarteteSeiten) }
                    diagnose.phase = ScanDiagnose.Phase.PUFFER
                    diagnose.teil = null
                    ScanUebergabe.Versiegelt.erstellen(datei)
                }
                erfasst.fold(uebergabe.fertig::complete, uebergabe.fertig::completeExceptionally)
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            diagnose.phase = ScanDiagnose.Phase.PUFFER
            uebergabe.fertig.completeExceptionally(e)
        }
    }

    private fun scanBeobachten(scan: AktiverScan) {
        scan.uebergabe.fertig.whenComplete { _, _ -> runOnUiThread { scanFortsetzen() } }
        android.os.Handler(mainLooper).postDelayed({
            if (aktiverScan !== scan) return@postDelayed
            aktiverScan = null
            scan.uebergabe.schliessen()
            scan.uebergabe.diagnose.phase = ScanDiagnose.Phase.ABGELAUFEN
            scanFehler = scan.uebergabe.diagnose.bericht(null)
            externenImportFortsetzen()
        }, (scan.uebergabe.verfuegbarBis - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0))
    }

    private fun scanFortsetzen() {
        val scan = aktiverScan ?: return
        if (!entsperrt || !appImVordergrund || isFinishing || isDestroyed || externerImport != null ||
            !scan.uebergabe.fertig.isDone) return
        aktiverScan = null
        val diagnose = scan.uebergabe.diagnose
        val versiegelt = try { scan.uebergabe.fertig.join() }
        catch (e: java.util.concurrent.CompletionException) {
            scanFehlerAnzeigen(diagnose.bericht(e.cause ?: e))
            return
        }
        val ziel = scan.ziel
        val serie = ExterneImportSerie(listOf(scan.quelle)).apply {
            anhangKategorie = ziel.kategorie
            anhangMappe = ziel.mappe
            checklistenZiel = ziel.takeIf { it.mappe != null }
            anforderung = ziel.anforderung
            scanDiagnose = diagnose
            aktiv = true
            position = 1
        }
        externerImport = serie
        importArbeitAnzeigen(serie)
        try {
            scannerArbeiter.execute {
                val ergebnis = runCatching {
                    if (serie.signal.isCanceled) throw android.os.OperationCanceledException()
                    diagnose.phase = ScanDiagnose.Phase.VORSCHAU
                    versiegelt.oeffnen { importVorschau(it, scan.quelle.erwarteteSeiten) }
                }
                versiegelt.schliessen()
                val datei = ergebnis.getOrNull()
                val mappen = runCatching { UnterlagenMappen(applicationContext).laden() }.getOrDefault(mutableListOf())
                runOnUiThread {
                    if (externerImport !== serie || !entsperrt || !appImVordergrund || isFinishing || isDestroyed) {
                        datei?.freigeben()
                    } else {
                        importArbeitBeenden()
                        if (datei != null) externenImportAnzeigen(serie, datei,
                            getString(R.string.external_import_default_name), mappen)
                        else {
                            externerImport = null
                            scanFehlerAnzeigen(diagnose.bericht(ergebnis.exceptionOrNull()))
                        }
                    }
                }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            versiegelt.schliessen()
            externerImport = null
            importArbeitBeenden()
            scanFehlerAnzeigen(diagnose.bericht(e))
        }
    }

    private fun scannerStarten(ziel: ImportZiel, einzelFoto: Boolean = false) {
        if (DemoProfil.aktiv) {
            meldung("In dieser Demo werden ausschließlich synthetische Dokumente verwendet.")
            return
        }

        if (!entsperrt || externerImport?.aktiv == true || aktiverScan != null || importZiel != null) return
        if (einzelFoto) {
            kameraStarten(ziel)
            return
        }
        importDiagnose("scanner.request")
        val generation = ocrGeneration
        val optionen = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(30)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()

        val scanner =
            GmsDocumentScanning.getClient(optionen)

        scanner.getStartScanIntent(this)
            .addOnSuccessListener { intentSender ->
                if (!entsperrt || !appImVordergrund || generation != ocrGeneration) return@addOnSuccessListener
                importZiel = ziel
                try {
                    startIntentSenderForResult(
                        intentSender,
                        IMPORT_SCAN,
                        null,
                        0,
                        0,
                        0
                    )
                } catch (
                    e: IntentSender.SendIntentException
                ) {
                    importZiel = null
                    val diagnose = scanDiagnose("START_FAILED").apply { phase = ScanDiagnose.Phase.START }
                    scanFehlerAnzeigen(diagnose.bericht(e)) { kameraStarten(ziel) }
                }
            }
            .addOnFailureListener { fehler ->
                importDiagnose("scanner.unavailable")
                if (entsperrt && appImVordergrund && generation == ocrGeneration) {
                    val diagnose = scanDiagnose("GMS_UNAVAILABLE").apply { phase = ScanDiagnose.Phase.START }
                    scanFehlerAnzeigen(diagnose.bericht(fehler)) { kameraStarten(ziel) }
                }
            }
    }

    // DOKUMENTENANSICHT

    private fun dokumentenAnsichtAnzeigen(
        kategorie: String,
        suchanfrage: String = ""
    ) {
        if (!entsperrt) return
        startseiteAktiv = false
        aktiveKategorie = kategorie

        val layout = grundLayout()

        layout.addView(
            titelText(
                if (kategorie == "Alle Kategorien") {
                    getString(R.string.family_all_documents)
                } else {
                    kategorie
                }
            )
        )

        layout.addView(
            dunkelblauerButton(
                getString(R.string.import_add)
            ) {
                importMenue(kategorie.takeUnless { it == "Alle Kategorien" })
            }
        )

        if (familienArchivTestVerfuegbar) layout.addView(Button(this).apply {
            val scope = if (kategorie == "Alle Kategorien") FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV to ""
                else FamilienBerechtigungen.Bereich.KATEGORIE to kategorie
            val geteilt = scope in familienFreigabeUmfang()
            text = if (geteilt) "♧ " + getString(R.string.family_shared_with) else getString(R.string.family_share_document)
            setOnClickListener {
                if (geteilt) familienGeteiltMit(scope.first, scope.second)
                else familienArchivFreigabeStarten(kategorie)
            }
            setOnLongClickListener { familienArchivFreigabeStarten(kategorie); true }
        })

        // NEU: OCR starten

        ocrButton = dunkelblauerButton(
            getString(R.string.archive_recognize_pdf_text)
        ) {
            ocrFuerAlleStarten(kategorie)
        }

        layout.addView(ocrButton)

        ocrAnzeige = TextView(this).apply {
            text = getString(R.string.ui_text_027)
            textSize = 12f
            setTextColor(sekundaerTextfarbe)
            setPadding(dp(4), dp(6), 0, dp(8))
        }

        layout.addView(ocrAnzeige)

        layout.addView(
            TextView(this).apply {
                text = getString(R.string.ui_text_028)
                textSize = 16f
                setTextColor(dunkelblau)
                setTypeface(null, Typeface.BOLD)
                setPadding(
                    dp(4),
                    dp(12),
                    0,
                    dp(6)
                )
            }
        )

        suche = EditText(this).apply {
            hint = getString(R.string.ui_text_029)
            textSize = 15f
            setSingleLine(true)
            setPadding(
                dp(14),
                dp(10),
                dp(14),
                dp(10)
            )
            background = hintergrund(
                kartenFarbe,
                14f
            )

            setText(suchanfrage)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                    listeAktualisieren()
                    true
                } else false
            }
        }

        layout.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(suche, LinearLayout.LayoutParams(0, -2, 1f))
            addView(suchLupenButton() { listeAktualisieren() }.apply {
                contentDescription = getString(R.string.home_search_hint)
            }, LinearLayout.LayoutParams(dp(56), -1))
        })

        anzahlAnzeige = TextView(this).apply {
            textSize = 18f
            setTextColor(dunkelblau)
            setTypeface(null, Typeface.BOLD)
            setPadding(
                dp(4),
                dp(18),
                0,
                dp(12)
            )
        }

        layout.addView(anzahlAnzeige)
        archivSuchAnzeige = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = View.GONE
        }
        layout.addView(archivSuchAnzeige, LinearLayout.LayoutParams(-1, dp(4)))
        suche.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                archivSucheAbbrechen()
                dokumentenListe.adapter = null
                if (s.isNullOrBlank()) listeAktualisieren() else {
                    archivSuchAnzeige.visibility = View.VISIBLE
                    anzahlAnzeige.setText(R.string.archiv_suche_laeuft)
                    sperrHandler.postDelayed(archivSuchAuftrag, 300L)
                }
            }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })

        dokumentenListe = android.widget.ListView(this).apply {
            divider = null
            setPadding(
                dp(3),
                dp(3),
                dp(3),
                dp(10)
            )
        }

        layout.addView(
            dokumentenListe,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        layout.addView(dunkelblauerButton(getString(R.string.home_back_full)) { startseiteAnzeigen() })
        setContentView(layout)

        ocrStatusAktualisieren()
        listeAktualisieren()
    }

    private fun importNotizEingabe(inhalt: LinearLayout) = EditText(this).apply {
        hint = getString(R.string.import_notes)
        filters = arrayOf(android.text.InputFilter.LengthFilter(4000))
        maxLines = 4
        inhalt.addView(this)
    }

    private val importNotizen by lazy { ArchivEinstellungen(this, "import_notizen") }

    private fun importNotizAnzeigen(id: String) {
        val generation = ocrGeneration
        archivArbeiter.execute {
            val notiz = runCatching { importNotizen.lesen(id) }.getOrNull()
            runOnUiThread {
                if (notiz != null && generation == ocrGeneration && entsperrt && appImVordergrund &&
                    dokumente.any { it.first == id }) {
                    AlertDialog.Builder(this).setTitle(R.string.import_notes).setMessage(notiz)
                        .setPositiveButton(android.R.string.ok, null).sitzungDialogAnzeigen()
                }
            }
        }
    }

    private data class ImportOption(val symbol: String, val titel: Int, val beschreibung: Int, val aktion: () -> Unit)

    private fun importAuswahl(titel: Int, optionen: List<ImportOption>, zurueck: () -> Unit = {}) {
        if (!entsperrt || !appImVordergrund || externerImport?.aktiv == true) return
        val inhalt = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(12))
        }
        val dialog = AlertDialog.Builder(this).setTitle(titel)
            .setView(ScrollView(this).apply { addView(inhalt) })
            .setNegativeButton(android.R.string.cancel) { _, _ -> zurueck() }
            .setOnCancelListener { zurueck() }.create()
        for (option in optionen) {
            inhalt.addView(dunkelblauerButton(option.symbol + "  " + getString(option.titel) + "\n" +
                getString(option.beschreibung)) {
                dialog.dismiss()
                if (entsperrt && appImVordergrund) option.aktion()
            }.apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                setPadding(dp(12), dp(8), dp(12), dp(8))
                minimumHeight = dp(60)
                textSize = 15f
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
        dialog.sitzungDialogAnzeigen()
    }

    private fun importMenue(
        kategorie: String? = null, mappe: String? = null, punkt: String? = null,
        ausArchiv: (() -> Unit)? = null, zurueck: () -> Unit = {}, anforderungsmappe: Boolean = false
    ) {
        val ziel = ImportZiel(kategorie, mappe, punkt)
        if (anforderungsmappe && ausArchiv != null) {
            unterlagenImportAuswahl(R.string.import_add, ziel, ausArchiv, zurueck)
            return
        }
        importAuswahl(R.string.import_add, buildList {
            if (ausArchiv != null) add(ImportOption("▤", R.string.import_from_archive,
                R.string.checklist_archive_description, ausArchiv))
            add(ImportOption("▤", R.string.import_scan, R.string.import_scan_description) { scannerStarten(ziel) })
            add(ImportOption("▧", R.string.import_file, R.string.import_file_description) {
                importDateiWaehlen(ziel, arrayOf("application/pdf", "image/jpeg", "image/png"))
            })
            add(ImportOption("📷", R.string.import_photo, R.string.import_photo_description) { scannerStarten(ziel, einzelFoto = true) })
            add(ImportOption("▣", R.string.import_gallery, R.string.import_gallery_description) {
                importDateiWaehlen(ziel, arrayOf("image/jpeg", "image/png"), "image/*")
            })
        }, zurueck)
    }

    private fun unterlagenImportAuswahl(
        titel: Int, ziel: ImportZiel, ausArchiv: () -> Unit, zurueck: () -> Unit = {}
    ) {
        importAuswahl(titel, listOf(
            ImportOption("▤", R.string.request_source_archive, R.string.checklist_archive_description, ausArchiv),
            ImportOption("▧", R.string.home_upload_file, R.string.import_file_description) {
                importDateiWaehlen(ziel, arrayOf("application/pdf", "image/jpeg", "image/png"), mehrfach = !ziel.anforderung)
            },
            ImportOption("▤", R.string.request_source_scan, R.string.import_scan_description) { scannerStarten(ziel) }
        ), zurueck)
    }

    private fun importDateiWaehlen(ziel: ImportZiel, mime: Array<String>, basis: String = "*/*", mehrfach: Boolean = true) {
        if (DemoProfil.aktiv) {
            meldung("In dieser Demo werden ausschließlich synthetische Dokumente verwendet.")
            return
        }

        importZiel = ziel
        runCatching {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = basis
                putExtra(Intent.EXTRA_MIME_TYPES, mime)
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, mehrfach)
            }, IMPORT_DATEIEN)
        }.onFailure {
            importZiel = null
            meldung(getString(R.string.ui_text_030))
        }
    }

    private fun importQuelleUebernehmen(requestCode: Int, data: Intent?, ziel: ImportZiel) {
        val quellen = runCatching {
            if (requestCode == IMPORT_FOTO) {
                val name = checkNotNull(kameraDatei)
                val uri = kameraUri(name)
                revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                listOf(ExternerImport.Quelle(uri, null, scan = true))
            } else {
                val clip = data?.clipData
                val anzahl = clip?.itemCount ?: 0
                require(anzahl <= ExternerImport.MAX_DATEIEN)
                val uris = (listOfNotNull(data?.data) + (0 until anzahl).mapNotNull { clip?.getItemAt(it)?.uri }).distinct()
                require(uris.size in 1..ExternerImport.MAX_DATEIEN)
                require(uris.all { it.scheme == "content" && !it.authority.isNullOrBlank() &&
                    it.authority !in setOf("$packageName.fileprovider", "$packageName.familienkopie", "$packageName.kamera") })
                uris.map { ExternerImport.Quelle(it, null) }
            }
        }.getOrNull()
        externenImportVerwerfen()
        if (quellen == null) {
            importDiagnose("capture.source_missing")
            if (requestCode == IMPORT_FOTO) kameraAufraeumen()
            externerImportFehler = if (requestCode == IMPORT_FOTO)
                R.string.scan_result_missing else R.string.import_source_unavailable
        }
        else externerImport = ExterneImportSerie(quellen).apply {
            anhangKategorie = ziel.kategorie
            anhangMappe = ziel.mappe
            checklistenZiel = ziel.takeIf { it.mappe != null }
            anforderung = ziel.anforderung
            kameraAufnahme = requestCode == IMPORT_FOTO
        }
        // Android may deliver the picker result before the activity has resumed.
        window.decorView.post { externenImportFortsetzen() }
    }

    private fun kategorieVon(
        dateiName: String
    ): String {
        return kategorieCache[dateiName] ?: "Allgemein"
    }

    private fun kategorieSpeichern(
        dateiName: String,
        kategorie: String
    ) {
        check(dokumentKategorien.speichern(dateiName, kategorie))
        kategorieCache[dateiName] = kategorie
    }

    private fun kategorieAendern(
        dateiName: String
    ) {
        val aktuell = kategorieVon(dateiName)

        val position =
            kategorien.indexOf(aktuell)
                .coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.ui_text_031))
            .setSingleChoiceItems(
                kategorien.toTypedArray(),
                position
            ) { dialog, auswahl ->
                kategorieSpeichern(
                    dateiName,
                    kategorien[auswahl]
                )
                dialog.dismiss()
                listeAktualisieren()
            }
            .setNegativeButton(getString(R.string.ui_text_000), null)
            .sitzungDialogAnzeigen()
    }

    // VERSCHLÜSSELUNG
    // Schlüsselname und Dateiformat bleiben unverändert.

    private fun verschluesselteArchivdateienVorhanden() = ArchivSchluessel.datenVorhanden(this)

    private fun schluesselHolen(erzeugenErlaubt: Boolean = true): SecretKey =
        ArchivSchluessel.holen(this, erzeugenErlaubt)

    private fun datenVerschluesseln(daten: ByteArray): ByteArray =
        ArchivKryptografie.verschluesseln(daten, schluesselHolen())

    private fun datenEntschluesseln(daten: ByteArray): ByteArray =
        ArchivKryptografie.entschluesseln(daten, schluesselHolen(erzeugenErlaubt = false))

    private fun bildZuPdf(daten: ByteArray): ByteArray = ScanPdf.erstellen(1) { daten }

    private fun scanSeitenZuPdf(uris: List<Uri>, signal: android.os.CancellationSignal, diagnose: ScanDiagnose? = null): ByteArray =
        ScanPdf.erstellen(uris.size, loeschen = true, exif = true) { index ->
            signal.throwIfCanceled()
            ExternerImport.rohdaten(contentResolver, ExternerImport.Quelle(uris[index], "image/jpeg", scan = true),
                signal, ExternerImport.MAX_BYTES, diagnose).daten
        }

    private fun dokumenteLaden() {
        val geladen = FamilienArchivDaten.indexLesen(this)
        dokumente.clear()
        dokumente.addAll(geladen)
        archivRevision++
        archivDateitransaktionenWiederherstellen(geladen)
    }

    private fun archivAenderungEinlesen(fertig: () -> Unit = {}) {
        val generation = ocrGeneration
        val revision = ++archivRevision
        archivArbeiter.execute {
            val neu = runCatching { OcrIndexBestand.dokumenteVorhanden(this, FamilienArchivDaten.indexLesen(this)) to dokumentKategorien.alleLesen() }.getOrNull()
            runOnUiThread {
                if (neu != null && entsperrt && appImVordergrund && generation == ocrGeneration && revision == archivRevision) {
                    dokumente.clear()
                    dokumente.addAll(neu.first)
                    val vorhandeneIds = dokumente.mapTo(hashSetOf()) { it.first }
                    ocrBekannteIds.retainAll(vorhandeneIds)
                    ocrTexte.keys.retainAll(vorhandeneIds)
                    kategorieCache.clear()
                    kategorieCache.putAll(neu.second)
                    if (startseiteAktiv && !familienSeite) startseiteAnzeigen() else listeAktualisieren()
                    ocrStatusAktualisieren()
                    fertig()
                }
            }
        }
    }

    @Synchronized
    private fun archivDateitransaktionenWiederherstellen(eintraege: List<Pair<String, String>>) {
        val ordner = File(filesDir, "dokumente")
        val indexIds = eintraege.map { it.first }.toSet()
        for (datei in ordner.listFiles().orEmpty()) {
            val familie = datei.name.endsWith(".familien-einreichung")
            if (familie || datei.name.endsWith(".einreichung")) {
                val id = datei.name.removeSuffix(if (familie) ".familien-einreichung" else ".einreichung")
                if (!FamilienArchivAustausch.gueltig(id)) continue
                if (id in indexIds) {
                    val original = File(ordner, id)
                    if (familie && !runCatching { ocrWarteschlange.familienImportEinreihen(id) }.isSuccess) continue
                    if (!original.exists()) datei.renameTo(original)
                } else {
                    if (runCatching {
                        check(dokumentKategorien.speichern(id, null))
                        archivDuplikate.entfernen(id)
                        einstellungen.edit().remove(id).apply()
                    }.isSuccess) datei.delete()
                }
                continue
            }
            if (!datei.name.endsWith(".loeschung")) continue
            val id = datei.name.removeSuffix(".loeschung")
            if (!FamilienArchivAustausch.gueltig(id)) continue
            if (id in indexIds) {
                val original = File(ordner, id)
                if (!original.exists()) datei.renameTo(original)
            } else {
                if (!runCatching { geloeschteDokumentdatenEntfernen(id) }.isSuccess) continue
                datei.delete()
            }
        }
    }

    private fun dokumentEntschluesseln(
        dateiName: String
    ): ByteArray {
        require(FamilienArchivAustausch.gueltig(dateiName))
        val datei = File(
            File(filesDir, "dokumente"),
            dateiName
        )

        return SicherungPdf.dateiBytes(datei, schluesselHolen(erzeugenErlaubt = false))
    }

    // OCR-SUCHE
    // Die OCR-Dateien werden mit demselben
    // AndroidKeyStore-Schlüssel verschlüsselt.
    // Bestehende PDF-Dateien bleiben unverändert.

    private fun ocrDatei(id: String): File = OcrHintergrundDienst.ocrDatei(this, id)

    private fun importOcrEinreihen(id: String, mappe: String? = null) {
        if (!ocrDatei(id).isFile) ocrWarteschlange.einreihen(listOf(OcrWarteschlange.Auftrag(id, mappe, mappe != null)))
        ocrNaechstenStarten()
    }

    private fun ocrNaechstenStarten() {
        OcrHintergrundDienst.lokal(this, entsperrt && appImVordergrund && !isDestroyed && !isFinishing)
        ocrStatusAktualisieren()
    }

    private fun ocrEintragAktualisieren(id: String) {
        if (ocrWarteschlange.keinText(id) || ocrDatei(id).length() <= ArchivKryptografie.DATEI_OVERHEAD)
            ocrBekannteIds.remove(id)
        else ocrBekannteIds.add(id)
        ocrTexte.remove(id)
        ocrZeilenstatusAktualisieren(id)
        ocrStatusAktualisieren()
        if (!startseiteAktiv && ::suche.isInitialized && suche.text.isNotBlank()) listeAktualisieren()
    }

    private val sichtbareMappenOcrTexte = mutableMapOf<TextView, String>()

    private fun mappenOcrText(id: String) = dokumentOcrStatus(id).apply {
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                sichtbareMappenOcrTexte[this@apply] = id
                dokumentOcrStatusAnwenden(id, this@apply)
            }

            override fun onViewDetachedFromWindow(view: View) {
                sichtbareMappenOcrTexte.remove(this@apply)
            }
        })
    }

    private fun ocrZeilenstatusAktualisieren(id: String) {
        sichtbareMappenOcrTexte.forEach { (ansicht, dokumentId) ->
            if (dokumentId == id) dokumentOcrStatusAnwenden(id, ansicht)
        }
        if (startseiteAktiv || !::dokumentenListe.isInitialized) return
        for (position in 0 until dokumentenListe.childCount) {
            val zeile = dokumentenListe.getChildAt(position)
            val bindung = zeile.tag as? DokumentStatusBindung ?: continue
            if (bindung.id == id) dokumentOcrStatusAnwenden(id, bindung.status)
        }
    }

    private data class DokumentStatusBindung(val id: String, val status: TextView)

    private fun ocrStatusAktualisieren() {
        startseitenArbeitsstatusAktualisieren()
        if (!entsperrt || startseiteAktiv || !::ocrAnzeige.isInitialized || !::ocrButton.isInitialized) return
        val (indexiert, gesamt) = OcrIndexBestand.anzahl(dokumente, ocrBekannteIds)
        val status = OcrHintergrundDienst.status
        val text = when {
            ocrIndexLaedt -> getString(R.string.ocr_loading)
            status.id != null && status.seiten > 0 -> getString(R.string.ocr_progress, status.seite, status.seiten)
            status.id != null -> getString(R.string.ocr_running)
            else -> getString(R.string.ocr_indexed, indexiert, gesamt)
        }
        val modus = getString(if (status.hintergrund) R.string.ocr_aktiv_ausserhalb else R.string.ocr_nur_innerhalb)
        val angezeigt = "$modus · $text"
        if (ocrAnzeige.text != angezeigt) ocrAnzeige.text = angezeigt
        ocrButton.isEnabled = ocrWarteschlange.modus != OcrWarteschlange.Modus.AUS && !ocrIndexLaedt
    }

    private fun ocrBeiBedarf(ids: List<String>, aktion: () -> Unit) {
        val offen = ids.filter { it in ocrBekannteIds && it !in ocrTexte }
        if (offen.isEmpty()) {
            aktion()
            return
        }
        if (ocrIndexLaedt) {
            ocrBedarfAktion = { ocrBeiBedarf(ids, aktion) }
            return
        }
        val generation = ocrGeneration
        ocrIndexLaedt = true
        ocrStatusAktualisieren()
        archivArbeiter.execute {
            val geladeneTexte = mutableMapOf<String, String>()
            val fehlend = mutableSetOf<String>()
            for (id in offen) {
                if (generation != ocrGeneration) return@execute
                val text = runCatching { OcrIndexBestand.validiertenTextLesen(applicationContext, id, ocrWarteschlange) }.getOrNull()
                if (text.isNullOrBlank()) fehlend.add(id) else geladeneTexte[id] = text
            }
            runOnUiThread {
                if (!entsperrt || !appImVordergrund || generation != ocrGeneration || isDestroyed) return@runOnUiThread
                ocrIndexLaedt = false
                ocrTexte.putAll(geladeneTexte)
                ocrBekannteIds.removeAll(fehlend)
                fehlend.forEach(::ocrZeilenstatusAktualisieren)
                ocrStatusAktualisieren()
                val danach = ocrBedarfAktion ?: aktion
                ocrBedarfAktion = null
                danach()
            }
        }
    }

    private fun ocrFuerAlleStarten(kategorie: String) {
        if (!entsperrt || ocrWarteschlange.modus == OcrWarteschlange.Modus.AUS) return
        val ids = dokumente.filter {
            val zuordnung = kategorieVon(it.first)
            zuordnung != mappenImportKategorie && (kategorie == "Alle Kategorien" || zuordnung == kategorie)
        }.map { it.first }
        ocrManuellEinreihen(ids)
    }

    private fun ocrManuellEinreihen(ids: List<String>) {
        if (!entsperrt || !appImVordergrund || ocrWarteschlange.modus == OcrWarteschlange.Modus.AUS) return
        val neu = ids.filter { it !in ocrBekannteIds || ocrWarteschlange.unvollstaendig(it) }.map { OcrWarteschlange.Auftrag(it, null, true) }
        if (neu.isEmpty()) {
            meldung(getString(R.string.ocr_no_pending))
            return
        }
        ocrWarteschlange.einreihen(neu)
        listeAktualisieren()
        ocrNaechstenStarten()
    }

    // DOKUMENT UMBENENNEN

    private fun dokumentUmbenennen(
        dateiName: String
    ) {
        val dokument = dokumente.find {
            it.first == dateiName
        } ?: return

        val eingabe = EditText(this).apply {
            setText(dokument.second)
            setSingleLine(true)
            selectAll()
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(eingabe)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.ui_text_034))
            .setView(container)
            .setPositiveButton(getString(R.string.ui_text_004), null)
            .setNegativeButton(getString(R.string.ui_text_000), null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(
                AlertDialog.BUTTON_POSITIVE
            ).setOnClickListener {
                val eingabeName =
                    eingabe.text.toString().trim()

                if (
                    eingabeName.isBlank() ||
                    eingabeName.contains("|") ||
                    eingabeName.contains("\n") ||
                    eingabeName.contains("\r")
                ) {
                    eingabe.error =
                        "Bitte gültigen Namen eingeben"
                    return@setOnClickListener
                }

                try {
                    dokumentNamenSpeichern(dateiName, pdfDateiname(eingabeName))
                    dialog.dismiss()
                    listeAktualisieren()
                    meldung(getString(R.string.ui_text_035))

                } catch (e: Exception) {
                    meldung(
                        "Umbenennen fehlgeschlagen"
                    )
                }
            }
        }

        dialog.sitzungDialogAnzeigen()
    }

    private fun pdfDateiname(name: String): String =
        if (name.endsWith(".pdf", ignoreCase = true)) name else "$name.pdf"

    @Synchronized
    private fun dokumentNamenSpeichern(id: String, neuerName: String) {
        dokumenteLaden()
        check(dokumente.count { it.first == id } == 1)
        dokumentIndexSpeichern(dokumente.map { (dateiname, titel) ->
            dateiname to if (dateiname == id) neuerName else titel
        })
        dokumenteLaden()
    }

    @Synchronized
    private fun dokumentIndexSpeichern(eintraege: List<Pair<String, String>>) =
        FamilienArchivDaten.indexSpeichern(this, eintraege)

    // PDF-VORSCHAU UND TEILEN

    private fun vorschauDateiErstellen(dateiName: String, pruefen: () -> Unit): File {
        require(FamilienArchivAustausch.gueltig(dateiName))
        pruefen()
        val datei = File(filesDir, "dokumente/$dateiName")
        if (!ArchivPdfBloecke.istBlockdatei(datei)) return TemporaerePdfFreigabe.erstellen(
            this, "pdf_vorschau", "vorschau.pdf", dokumentEntschluesseln(dateiName))
        val laenge = SicherungPdf.groesse(datei)
        FamilienGrossTransfer.platz(cacheDir, laenge.toLong())
        return TemporaerePdfFreigabe.erstellen(this, "pdf_vorschau", "vorschau.pdf") { aus ->
            SicherungPdf.lesen(datei, laenge, schluesselHolen(erzeugenErlaubt = false), pruefen, aus)
        }
    }

    private fun mehrereDokumenteTeilen(dateiNamen: List<String>) {
        if (dateiNamen.isEmpty()) return

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.ui_text_036))
            .setMessage(
                "Die ausgewählten PDFs werden zum Teilen " +
                "vorübergehend entschlüsselt. Die empfangende " +
                "App erhält unverschlüsselte Kopien.\\n\\n" +
                "Möchtest du fortfahren?"
            )
            .setPositiveButton(getString(R.string.ui_text_003)) { _, _ ->
                try {
                    val uris = ArrayList<android.net.Uri>()

                    dateiNamen.distinct().forEachIndexed { index, name ->
                        val originalName = dokumente.find {
                                    it.first == name
                                }?.second ?: name

                                val sichererName = originalName
                                    .substringAfterLast('/')
                                    .substringAfterLast('\\')
                                    .replace(Regex("""[\\/:*?"<>|]"""), "_")
                                    .ifBlank { "Dokument_${index + 1}" }

                                val pdfName = if (
                                    sichererName.endsWith(".pdf", ignoreCase = true)
                                ) {
                                    sichererName
                                } else {
                                    "$sichererName.pdf"
                                }

                                val datei = TemporaerePdfFreigabe.erstellen(this, "pdf_versand",
                                    "${index + 1}_${pdfName.take(180)}", dokumentEntschluesseln(name))

                        uris.add(
                            FileProvider.getUriForFile(
                                this,
                                "$packageName.fileprovider",
                                datei
                            )
                        )
                    }

                    val intent = Intent(
                        if (uris.size == 1)
                            Intent.ACTION_SEND
                        else
                            Intent.ACTION_SEND_MULTIPLE
                    ).apply {
                        type = "application/pdf"
                        if (uris.size == 1) {
                            putExtra(Intent.EXTRA_STREAM, uris[0])
                        } else {
                            putParcelableArrayListExtra(
                                Intent.EXTRA_STREAM,
                                uris
                            )
                        }
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

                        val clips = android.content.ClipData.newUri(
                            contentResolver,
                            (if (uris.size == 1) "Dokument" else "${uris.size} Dokumente"),
                                        uris[0]
                        )
                        uris.drop(1).forEach { clips.addItem(android.content.ClipData.Item(it)) }
                        clipData = clips
                    }

                    startActivity(
                        Intent.createChooser(intent, "Unterlagen teilen mit")
                    )
                } catch (e: Exception) {
                    Toast.makeText(
                        this,
                        "Unterlagen konnten nicht geteilt werden",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            .setNegativeButton(getString(R.string.ui_text_000), null)
            .sitzungDialogAnzeigen()
    }

    private fun dokumentTeilen(
        dateiName: String
    ) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.ui_text_037))
            .setMessage(
                "Beim Teilen wird eine entschlüsselte " +
                "Kopie der PDF an die ausgewählte App " +
                "weitergegeben. Dort ist sie nicht mehr " +
                "durch DokumentenPilot geschützt.\n\n" +
                "Möchtest du fortfahren?"
            )
            .setPositiveButton(getString(R.string.ui_text_003)) { _, _ ->
                try {
                    val pdfDatei =
                        run {
                                                val originalName = dokumente.find {
                                                    it.first == dateiName
                                                }?.second ?: "Dokument"

                                                val sichererName = originalName
                                                    .substringAfterLast('/')
                                                    .substringAfterLast('\\')
                                                    .replace(Regex("""[\\/:*?"<>|]"""), "_")
                                                    .ifBlank { "Dokument" }

                                                val pdfName = if (
                                                    sichererName.endsWith(".pdf", ignoreCase = true)
                                                ) sichererName else "$sichererName.pdf"

                                                TemporaerePdfFreigabe.erstellen(this, "pdf_einzelversand",
                                                    pdfName.take(180), dokumentEntschluesseln(dateiName))
                                            }

                    val uri = FileProvider.getUriForFile(
                        this,
                        "$packageName.fileprovider",
                        pdfDatei
                    )

                    val intent = Intent(
                        Intent.ACTION_SEND
                    ).apply {
                        type = "application/pdf"
                        putExtra(
                            Intent.EXTRA_STREAM,
                            uri
                        )
                        addFlags(
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                        clipData =
                            android.content.ClipData.newUri(
                                contentResolver,
                                "PDF",
                                uri
                            )
                    }

                    startActivity(
                        Intent.createChooser(
                            intent,
                            "PDF teilen mit"
                        )
                    )

                } catch (e: Exception) {
                    meldung(
                        "PDF konnte nicht geteilt werden"
                    )
                }
            }
            .setNegativeButton(getString(R.string.ui_text_000), null)
            .sitzungDialogAnzeigen()
    }

    // DOKUMENTENLISTE MIT OCR-SUCHE

    private var archivSuchGeneration = 0
    private val archivSuchArbeiter = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var archivSuchArbeit: java.util.concurrent.Future<*>? = null
    private val archivSuchAuftrag = Runnable { listeAktualisieren() }
    private lateinit var archivSuchAnzeige: android.widget.ProgressBar

    private fun archivSucheAbbrechen() {
        ++archivSuchGeneration
        sperrHandler.removeCallbacks(archivSuchAuftrag)
        archivSuchArbeit?.cancel(true)
        archivSuchArbeit = null
    }

    private fun listeAktualisieren() {
        if (!entsperrt || !appImVordergrund || startseiteAktiv || !::dokumentenListe.isInitialized ||
            !::anzahlAnzeige.isInitialized || !::suche.isInitialized) return

        archivSucheAbbrechen()
        val generation = archivSuchGeneration
        val liste = dokumentenListe
        val suchtext = suche.text.toString().trim()
        val kandidaten = dokumente.filter {
            val kategorie = kategorieVon(it.first)
            kategorie != mappenImportKategorie &&
                (aktiveKategorie == "Alle Kategorien" || kategorie == aktiveKategorie)
        }
        if (suchtext.isEmpty()) {
            archivSuchAnzeige.visibility = View.GONE
            archivErgebnisAnzeigen(kandidaten)
            return
        }
        val texte = ocrTexte.toMap()
        val indexIds = ocrBekannteIds.toSet()
        val sicherheitsGeneration = ocrGeneration
        val context = applicationContext
        fun aktuell() = generation == archivSuchGeneration && sicherheitsGeneration == ocrGeneration &&
            entsperrt && appImVordergrund && !startseiteAktiv && !isFinishing && !isDestroyed &&
            dokumentenListe === liste && liste.isAttachedToWindow

        archivSuchAnzeige.visibility = View.VISIBLE
        anzahlAnzeige.setText(R.string.archiv_suche_laeuft)
        archivSuchArbeit = archivSuchArbeiter.submit {
            val ergebnis = runCatching {
                val anfrage = AssistentSuche.Suchanfrage(suchtext)
                val titelTreffer = kandidaten.filter {
                    AssistentFortschritt.abbruchPruefen()
                    anfrage.titelPasst(it.second)
                }
                if (titelTreffer.isNotEmpty()) runOnUiThread {
                    if (aktuell()) archivErgebnisAnzeigen(titelTreffer, sucheLaeuft = true)
                }
                val titelIds = titelTreffer.mapTo(hashSetOf()) { it.first }
                val gelesen = mutableMapOf<String, String>()
                val nichtLesbar = mutableSetOf<String>()
                var zuletztGemeldet = android.os.SystemClock.elapsedRealtime()
                val weitere = kandidaten.filterIndexed { position, (id, titel) ->
                    AssistentFortschritt.abbruchPruefen()
                    val passt = if (id in titelIds) false else {
                        val text = texte[id] ?: if (id in indexIds) {
                            OcrIndexBestand.validiertenTextLesen(context, id, ocrWarteschlange)
                                ?.also { gelesen[id] = it } ?: "".also { nichtLesbar.add(id) }
                        } else ""
                        anfrage.restPasst(titel, text)
                    }
                    val jetzt = android.os.SystemClock.elapsedRealtime()
                    if (jetzt - zuletztGemeldet >= 180L) {
                        zuletztGemeldet = jetzt
                        runOnUiThread {
                            if (aktuell()) anzahlAnzeige.text = getString(R.string.archiv_suche_laeuft) + "\n" +
                                getString(R.string.assistant_documents_checked, position + 1, kandidaten.size)
                        }
                    }
                    passt
                }
                Triple(titelTreffer + weitere, gelesen, nichtLesbar)
            }
            if (!Thread.currentThread().isInterrupted) runOnUiThread {
                if (!aktuell()) return@runOnUiThread
                archivSuchArbeit = null
                archivSuchAnzeige.visibility = View.GONE
                ergebnis.onSuccess { (treffer, gelesen, nichtLesbar) ->
                    gelesen.forEach { (id, text) -> if (id in ocrBekannteIds) ocrTexte.putIfAbsent(id, text) }
                    archivErgebnisAnzeigen(treffer)
                    if (nichtLesbar.isNotEmpty()) {
                        ocrBekannteIds.removeAll(nichtLesbar)
                        nichtLesbar.forEach(::ocrZeilenstatusAktualisieren)
                        ocrStatusAktualisieren()
                        anzahlAnzeige.text = getString(R.string.archiv_suche_unvollstaendig, treffer.size)
                    }
                }.onFailure {
                    anzahlAnzeige.setText(R.string.assistant_work_failed)
                }
            }
        }
    }

    private fun archivErgebnisAnzeigen(sichtbareDokumente: List<Pair<String, String>>, sucheLaeuft: Boolean = false) {
        anzahlAnzeige.text = if (sucheLaeuft) getString(R.string.archiv_suche_laeuft)
            else if (sichtbareDokumente.isEmpty()) getString(R.string.ui_text_038)
            else getString(R.string.ocr_visible_documents, sichtbareDokumente.size)
        val familienUmfang = familienFreigabeUmfang()
        val ausgewaehlt = aktiveKategorie.takeUnless { it == "Alle Kategorien" }
        dokumentenListe.adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = sichtbareDokumente.size
            override fun getItem(position: Int) = sichtbareDokumente[position]
            override fun getItemId(position: Int) = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
            val (id, titel) = getItem(position)
            val kategorie = kategorieVon(id)
            val geteilt = (FamilienBerechtigungen.Bereich.DOKUMENT to id) in familienUmfang
            val karte = LinearLayout(this@MainActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = hintergrund(kartenFarbe, 12f)
                setPadding(dp(12), dp(5), dp(4), dp(5))
            }
            val status = dokumentOcrStatus(id)
            val beschriftung = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                isFocusable = true
                setOnClickListener { dokumentOeffnen(id) }
                addView(dokumentListenTitel(titel))
                val details = buildList {
                    if (DokumentListenStatus.kategorieZeigen(kategorie, ausgewaehlt)) add(kategorieAnzeigename(kategorie))
                    if (geteilt) add(getString(R.string.document_shared_indicator))
                }
                if (details.isNotEmpty()) addView(dokumentListenDetail(details.joinToString(" · ")))
                addView(status)
            }
            karte.addView(beschriftung, LinearLayout.LayoutParams(0, -2, 1f))
            val menu = Button(this@MainActivity).apply {
                text = "⋮"
                textSize = 23f
                contentDescription = getString(R.string.document_actions_for, titel)
                minimumWidth = dp(48)
                minimumHeight = dp(48)
                setOnClickListener {
                    if (!entsperrt || !appImVordergrund) return@setOnClickListener
                    if (!dokumente.any { it.first == id }) return@setOnClickListener
                    val optionen = buildList<Pair<String, () -> Unit>> {
                        add(getString(R.string.ui_text_012) to { dokumentOeffnen(id) })
                        add(getString(R.string.ui_text_013) to { dokumentUmbenennen(id) })
                        add(getString(R.string.ui_text_015) to { kategorieAendern(id) })
                        zusaetzlicheDokumentAktionen(id).forEach { (label, aktion) -> add(getString(label) to aktion) }
                        if (familienArchivTestVerfuegbar) {
                            val label = if (geteilt) R.string.document_shared_with else R.string.document_share_family
                            add(getString(label) to {
                                if (geteilt) familienGeteiltMit(FamilienBerechtigungen.Bereich.DOKUMENT, id)
                                else familienDirektFreigeben(FamilienBerechtigungen.Bereich.DOKUMENT, listOf(id))
                            })
                        }
                        add(getString(R.string.ui_text_006) to { dokumentEntfernenDialog(id) })
                    }
                    assistentFenster.zeigen(AlertDialog.Builder(this@MainActivity).setTitle(titel)
                        .setItems(optionen.map { it.first }.toTypedArray()) { _, position ->
                            if (entsperrt && appImVordergrund) optionen[position].second()
                        }.create())
                }
            }
            karte.addView(menu, LinearLayout.LayoutParams(dp(52), -2))
            return LinearLayout(this@MainActivity).apply {
                tag = DokumentStatusBindung(id, status)
                setPadding(0, 0, 0, dp(6))
                addView(karte, LinearLayout.LayoutParams(-1, -2))
            }
            }
        }
    }

    private fun zusaetzlicheDokumentAktionen(id: String): List<Pair<Int, () -> Unit>> = buildList {
        add(R.string.ui_text_014 to { dokumentTeilen(id) })
        if (importNotizen.vorhanden(id)) add(R.string.import_notes to { importNotizAnzeigen(id) })
        if (emailVerbindungen.vorhanden(id)) add(R.string.email_related to { emailDetailsAnzeigen(id) })
        if ((id !in ocrBekannteIds || ocrWarteschlange.unvollstaendig(id)) && !ocrIndexLaedt &&
            !ocrWarteschlange.manuellVorgemerkt(id) && OcrHintergrundDienst.status.id != id &&
            ocrWarteschlange.modus != OcrWarteschlange.Modus.AUS) {
            add(R.string.ocr_analyze_one to { ocrManuellEinreihen(listOf(id)) })
        }
    }

    private fun dokumentListenTitel(titel: String) = TextView(this).apply {
        text = titel
        textSize = 16f
        setTypeface(null, Typeface.BOLD)
        setTextColor(dunkelblau)
    }

    private fun dokumentListenDetail(detail: String) = TextView(this).apply {
        text = detail
        textSize = 13f
        setTextColor(sekundaerTextfarbe)
    }

    private fun dokumentOcrStatus(id: String): TextView = TextView(this).apply {
        textSize = 12f
        dokumentOcrStatusAnwenden(id, this)
    }

    private fun dokumentOcrZustand(id: String) = DokumentListenStatus.ocr(id in ocrBekannteIds, ocrWarteschlange.unvollstaendig(id),
            false, OcrHintergrundDienst.status.id == id, ocrWarteschlange.fehlgeschlagen(id),
            ocrWarteschlange.modus == OcrWarteschlange.Modus.AUS, ocrWarteschlange.keinText(id))

    private fun dokumentOcrStatusAnwenden(id: String, ansicht: TextView) {
        val status = dokumentOcrZustand(id)
        ansicht.setText(status.label)
        ansicht.setTextColor(status.farbe(dunklerModus))
    }

    private fun dokumentOeffnen(dateiName: String) {
        if (!entsperrt || !appImVordergrund) return
        val generation = ocrGeneration
        archivArbeiter.execute {
            if (generation != ocrGeneration) return@execute
            val datei = runCatching {
                vorschauDateiErstellen(dateiName) {
                    check(entsperrt && appImVordergrund && generation == ocrGeneration)
                }
            }.getOrNull()
            runOnUiThread {
                if (!entsperrt || !appImVordergrund || generation != ocrGeneration || isDestroyed) {
                    datei?.let { TemporaerePdfFreigabe.verwerfen(this, it) }
                    return@runOnUiThread
                }
                try {
                    val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", checkNotNull(datei))
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/pdf")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(intent, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(componentName)))
                } catch (_: Exception) {
                    meldung(getString(R.string.ui_text_045))
                }
            }
        }
    }

    // IMPORT UND SCAN-ERGEBNIS

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        geraetewechsel.kamerarecht(requestCode)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(
            requestCode,
            resultCode,
            data
        )

        if (entsperrt && AppSperre.fristAbgelaufen(android.os.SystemClock.elapsedRealtime(), sperrfrist)) lokalesArchivSperren(pinErhalten = requestCode == AppSperre.PIN_ANFRAGE && pinAnmeldungLaeuft)

        if (geraetewechsel.ergebnis(requestCode, resultCode)) return
        if (mappenZipExport.ergebnis(requestCode, resultCode, data)) return
        if (sicherung.ergebnis(requestCode, resultCode, data)) return

        if (requestCode == AppSperre.PIN_ANFRAGE) {
            val erwartet = pinAnmeldungLaeuft
            val aenderung = anmeldungAenderung
            anmeldungAenderung = null
            val neueMethode = methodeNachBestaetigung
            methodeNachBestaetigung = null
            pinAnmeldungLaeuft = false
            if (erwartet && resultCode == RESULT_OK) {
                if (appImVordergrund) anmeldungErfolgreich(neueMethode, aenderung)
                else bestaetigteAnmeldung = { anmeldungErfolgreich(neueMethode, aenderung) }
            } else if (erwartet) {
                externenImportVerwerfen()
                sperrHinweis = R.string.lock_auth_cancelled
                if (appImVordergrund && !entsperrt) sperrbildschirmAnzeigen()
            }
            return
        }

        if (requestCode == emailExportAnfrage) {
            val id = emailExportId
            emailExportId = null
            val uri = data?.data
            if (entsperrt && id != null && resultCode == RESULT_OK && uri?.scheme == "content")
                emailOriginalExportieren(id, uri)
            return
        }

        if (requestCode == IMPORT_SCAN) {
            val ziel = importZiel
            importZiel = null
            scannerErgebnis(resultCode, data, ziel)
            return
        }
        if (requestCode == IMPORT_DATEIEN || requestCode == IMPORT_FOTO) {
            val ziel = importZiel
            importZiel = null
            importDiagnose(when {
                resultCode != RESULT_OK -> "capture.cancelled"
                ziel == null -> "capture.destination_missing"
                else -> "capture.result_received"
            })
            if (resultCode == RESULT_OK && ziel != null) importQuelleUebernehmen(requestCode, data, ziel)
            else if (requestCode == IMPORT_FOTO) kameraAufraeumen()
            else if (ziel?.anforderung == false) ziel.mappe?.let { id ->
                window.decorView.post { mappenStartenAnzeigen(id) }
            }
            return
        }

        if (requestCode == FAMILIEN_EXPORT && resultCode != RESULT_OK) {
            familienExport?.fill(0)
            familienExport = null
            return
        }
        if (!entsperrt) {
            if (resultCode == RESULT_OK) {
                ausstehendesErgebnis = Triple(requestCode, resultCode, data)
            } else {
                ausstehendesErgebnis = null
            }
            return
        }
        ergebnisVerarbeiten(requestCode, resultCode, data)
    }

    private fun ergebnisVerarbeiten(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        if (!entsperrt || resultCode != RESULT_OK) return

        if (requestCode == FAMILIEN_EXPORT) {
            val bytes = familienExport
            familienExport = null
            if (bytes == null) { meldung("Die Exportfreigabe ist abgelaufen. Starte den Export erneut."); return }
            val uri = data?.data
            Thread {
                val gespeichert = runCatching {
                    checkNotNull(contentResolver.openOutputStream(checkNotNull(uri), "w")).use { it.write(bytes) }
                }.isSuccess
                bytes.fill(0)
                runOnUiThread {
                    if (entsperrt && appImVordergrund) meldung(if (gespeichert) "PDF exportiert." else "PDF konnte nicht exportiert werden.")
                }
            }.start()
            return
        }

    }

    // DOKUMENT LÖSCHEN

    private fun dokumentEntfernenDialog(id: String, mappeId: String? = null, zurueck: () -> Unit = {}) {
        if (!entsperrt || !appImVordergrund) return
        val titel = dokumente.firstOrNull { it.first == id }?.second ?: return
        val mappen = UnterlagenMappen(this).laden().filter { id in it.dokumentIds }
        val kategorie = kategorieVon(id)
        val zuordnungen = buildList {
            if (MappenImportRegeln.hatKategorie(kategorie)) add(kategorieAnzeigename(kategorie))
            addAll(mappen.map { it.name })
        }.joinToString("\n") { "• $it" }
        val hinweis = getString(R.string.document_delete_confirm) +
            if (zuordnungen.isEmpty()) "" else "\n\n" + getString(R.string.document_delete_locations, zuordnungen)
        fun bestaetigen() {
            assistentFenster.zeigen(AlertDialog.Builder(this).setTitle(R.string.document_delete_everywhere)
                .setMessage(hinweis)
                .setPositiveButton(R.string.ui_text_006) { _, _ ->
                    if (entsperrt && appImVordergrund) {
                        val geloescht = runCatching { dokumentEntfernen(id) }.getOrDefault(false)
                        meldung(getString(if (geloescht) R.string.ui_text_046 else R.string.ui_text_047))
                        if (mappeId != null) mappenStartenAnzeigen(mappeId)
                    }
                }
                .setNegativeButton(android.R.string.cancel) { _, _ -> zurueck() }
                .setOnCancelListener { zurueck() }.create())
        }
        val nurKategorie = mappeId == null && mappen.isNotEmpty() && MappenImportRegeln.hatKategorie(kategorie)
        if (!nurKategorie && mappeId == null) {
            bestaetigen()
            return
        }
        val optionen = intArrayOf(
            if (nurKategorie) R.string.document_remove_category_only else R.string.document_remove_folder_only,
            R.string.document_delete_everywhere
        ).map { getString(it) }.toTypedArray()
        val optionIds = IntArray(optionen.size) { View.generateViewId() }
        val optionenAnsicht = android.widget.RadioGroup(this).apply {
            orientation = LinearLayout.VERTICAL
            optionen.forEachIndexed { index, label ->
                addView(android.widget.RadioButton(this@MainActivity).apply {
                    this.id = optionIds[index]
                    text = label
                    minimumHeight = dp(48)
                    if (index == 1) setTextColor(DokumentListenStatus.Ocr.FEHLER.farbe(dunklerModus))
                })
            }
            check(optionIds.first())
        }
        val inhalt = ScrollView(this).apply {
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), dp(12), dp(24), dp(8))
                if (zuordnungen.isNotEmpty()) addView(dokumentListenDetail(
                    getString(R.string.document_delete_locations, zuordnungen)))
                addView(optionenAnsicht)
            })
        }
        assistentFenster.zeigen(AlertDialog.Builder(this).setTitle(titel)
            .setView(inhalt)
            .setPositiveButton(R.string.ui_text_008) { _, _ ->
                if (!entsperrt || !appImVordergrund) return@setPositiveButton
                if (optionenAnsicht.checkedRadioButtonId == optionIds.last()) bestaetigen()
                else {
                    val ok = runCatching {
                        if (mappeId == null) {
                            check(kategorieVon(id) == kategorie)
                            schuetzePrivateZuordnungen(id, kategorieEntfernen = true)
                            kategorieSpeichern(id, MappenImportRegeln.OHNE_KATEGORIE)
                        } else {
                            UnterlagenMappen(this).aendern(mappeId) { mappe ->
                                schuetzePrivateZuordnungen(id, mappeId = mappeId)
                                privatesMappendokumentErhalten(id, mappeId)
                                mappe.dokumentEntfernen(id)
                            }
                        }
                    }.isSuccess
                    if (!ok) meldung(getString(R.string.ui_text_047))
                    if (mappeId == null) listeAktualisieren() else if (ok) mappenStartenAnzeigen(mappeId) else zurueck()
                }
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> zurueck() }
            .setOnCancelListener { zurueck() }.create())
    }

    private fun privatesMappendokumentErhalten(id: String, mappeId: String) {
        val bisher = kategorieVon(id)
        if (MappenImportRegeln.nurMappe(bisher) && dokumente.any { it.first == id } &&
            UnterlagenMappen(this).laden().none { it.id != mappeId && id in it.dokumentIds }) {
            kategorieSpeichern(id, if (bisher == mappenImportKategorie) MappenImportRegeln.OHNE_KATEGORIE_PRIVAT
                else MappenImportRegeln.OHNE_KATEGORIE)
        }
    }

    private fun mappeLoeschdialog(mappeId: String) {
        if (!entsperrt || !appImVordergrund) return
        val (name, plan) = runCatching {
            val mappen = UnterlagenMappen(this).laden()
            val mappe = mappen.single { it.id == mappeId }
            val bestand = OcrIndexBestand.dokumenteVorhanden(this, FamilienArchivDaten.indexLesen(this))
            mappe.name to MappenImportRegeln.loeschplan(mappe, mappen, bestand, dokumentKategorien.alleLesen())
        }.getOrElse {
            meldung(getString(R.string.ui_text_047))
            return
        }
        val inhalt = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(12))
            addView(dokumentListenDetail(getString(R.string.folder_delete_count, plan.loeschen.size, plan.behalten.size)))
            if (plan.loeschen.isNotEmpty())
                addView(dokumentListenDetail(getString(R.string.folder_delete_irreversible)))
            if (plan.loeschen.isNotEmpty() || plan.behalten.isNotEmpty()) {
                val titel = dokumentListenDetail(buildString {
                    if (plan.loeschen.isNotEmpty()) {
                        appendLine(getString(R.string.document_delete_everywhere))
                        plan.loeschen.forEach { appendLine("• ${it.second}") }
                    }
                    if (plan.behalten.isNotEmpty()) {
                        appendLine(getString(R.string.folder_delete_keep_documents))
                        plan.behalten.forEach { appendLine("• ${it.second}") }
                    }
                }).apply { visibility = View.GONE }
                addView(android.widget.CheckBox(this@MainActivity).apply {
                    setText(R.string.folder_delete_show_documents)
                    setOnCheckedChangeListener { _, offen -> titel.visibility = if (offen) View.VISIBLE else View.GONE }
                })
                addView(titel)
            }
        }
        assistentFenster.zeigen(AlertDialog.Builder(this).setTitle(getString(R.string.folder_delete_confirm, name))
            .setView(ScrollView(this).apply { addView(inhalt) })
            .setNegativeButton(android.R.string.cancel) { _, _ -> mappenStartenAnzeigen(mappeId) }
            .setOnCancelListener { mappenStartenAnzeigen(mappeId) }
            .setPositiveButton(R.string.folder_delete_action) { _, _ ->
                if (!entsperrt || !appImVordergrund) return@setPositiveButton
                val generation = ocrGeneration
                val fortschritt = assistentFenster.zeigen(AlertDialog.Builder(this).setTitle(R.string.folder_delete_action)
                    .setView(LinearLayout(this).apply {
                        gravity = Gravity.CENTER
                        setPadding(dp(24), dp(16), dp(24), dp(16))
                        addView(android.widget.ProgressBar(this@MainActivity))
                    }).setCancelable(false).create())
                archivArbeiter.execute {
                    val erfolg = runCatching {
                        check(generation == ocrGeneration)
                        mappeEntfernen(mappeId, plan)
                    }
                    if (erfolg.getOrNull() != false) archivExternVeraendert.set(true)
                    runOnUiThread {
                        fortschritt.dismiss()
                        if (!entsperrt || !appImVordergrund || generation != ocrGeneration || isDestroyed) return@runOnUiThread
                        if (erfolg.getOrNull() == false) {
                            mappeLoeschdialog(mappeId)
                            return@runOnUiThread
                        }
                        if (erfolg.isFailure) meldung(getString(R.string.ui_text_047))
                        archivAenderungEinlesen {
                            archivExternVeraendert.set(false)
                            mappenDarstellung.remove(mappeId)
                            mappenStartenAnzeigen()
                        }
                    }
                }
            }.create())
    }

    @Synchronized
    private fun mappeEntfernen(mappeId: String, bestaetigt: MappenImportRegeln.Loeschplan): Boolean {
        var planGeaendert = false
        val verwaltung = UnterlagenMappen(this)
        try {
            verwaltung.mappeEntfernen(mappeId) pruefung@{ mappe, mappen ->
                val index = FamilienArchivDaten.indexLesen(this)
                val bestand = OcrIndexBestand.dokumenteVorhanden(this, index)
                val plan = MappenImportRegeln.loeschplan(mappe, mappen, bestand, dokumentKategorien.alleLesen())
                if (plan != bestaetigt) {
                    planGeaendert = true
                    return@pruefung false
                }
                plan.behalten.forEach { (id, _) -> schuetzePrivateZuordnungen(id, mappeId = mappeId) }
                dokumenteZumLoeschenVormerken(index, plan.loeschen.mapTo(hashSetOf()) { it.first })
                true
            }
            if (planGeaendert) return false
            val peers = FamilienGeraeteVertrauen(this).bestaetigtePeers()
            if (peers.isNotEmpty()) {
                val owner = FamilienGeraeteIdentitaet.laden().fingerprint
                val regeln = FamilienArchivFreigaben(this)
                peers.forEach { check(regeln.mappeEntfernen(owner, it, mappeId)) }
            }
        } finally {
            if (!planGeaendert) {
                archivDateitransaktionenWiederherstellen(FamilienArchivDaten.indexLesen(this))
            }
        }
        check(bestaetigt.loeschen.none { File(filesDir, "dokumente/${it.first}.loeschung").exists() })
        return true
    }

    // Removing a private category or folder must not unmask an inherited family grant.
    private fun schuetzePrivateZuordnungen(id: String, mappeId: String? = null, kategorieEntfernen: Boolean = false) {
        val peers = FamilienGeraeteVertrauen(this).bestaetigtePeers()
        if (peers.isEmpty()) return
        val owner = FamilienGeraeteIdentitaet.laden().fingerprint
        val doc = FamilienArchivDaten.vomDatentraeger(this, owner, id).singleOrNull()?.dokument ?: return
        val danach = doc.copy(
            kategorie = if (kategorieEntfernen) MappenImportRegeln.OHNE_KATEGORIE else doc.kategorie,
            mappenIds = if (mappeId == null) doc.mappenIds else doc.mappenIds - mappeId
        )
        val store = FamilienArchivFreigaben(this)
        for (peer in peers) {
            val regeln = checkNotNull(store.lesen(owner, peer))
            if (regeln.ausgeschlossen(doc) && !regeln.ausgeschlossen(danach)) {
                check(store.speichern(owner, peer, regeln.copy(privat = regeln.privat + id), listOf(doc)))
            }
        }
    }

    @Synchronized
    private fun dokumentEntfernen(id: String): Boolean {
        if (!FamilienArchivAustausch.gueltig(id)) return false
        dokumenteLaden()
        if (dokumente.none { it.first == id } || !File(filesDir, "dokumente/$id").isFile) return false
        dokumenteZumLoeschenVormerken(dokumente.toList(), setOf(id))
        dokumenteLaden()
        geloeschteDokumenteAnzeigen(listOf(id))
        return !File(filesDir, "dokumente/$id.loeschung").exists()
    }

    private fun dokumenteZumLoeschenVormerken(index: List<Pair<String, String>>, ids: Set<String>) {
        if (ids.isEmpty()) return
        val ordner = File(filesDir, "dokumente")
        try {
            for (id in ids) {
                require(FamilienArchivAustausch.gueltig(id))
                val original = File(ordner, id)
                val zwischenstand = File(ordner, "$id.loeschung")
                check(original.isFile && !zwischenstand.exists() && original.renameTo(zwischenstand))
            }
            dokumentIndexSpeichern(index.filterNot { it.first in ids })
        } catch (e: Exception) {
            // Recover from the authoritative index, including an atomic write that committed before read-back failed.
            archivDateitransaktionenWiederherstellen(FamilienArchivDaten.indexLesen(this))
            throw e
        }
    }

    private fun geloeschteDokumenteAnzeigen(ids: List<String>) {
        ids.forEach { id ->
            ocrBekannteIds.remove(id)
            ocrTexte.remove(id)
            kategorieCache.remove(id)
        }
        if (startseiteAktiv && entsperrt && appImVordergrund) startseiteAnzeigen() else listeAktualisieren()
        ocrStatusAktualisieren()
    }

    private fun geloeschteDokumentdatenEntfernen(id: String) {
        UnterlagenMappen(this).dokumentEntfernen(id)
        val peers = FamilienGeraeteVertrauen(this).bestaetigtePeers()
        if (peers.isNotEmpty()) {
            val owner = FamilienGeraeteIdentitaet.laden().fingerprint
            val store = FamilienArchivFreigaben(this)
            peers.forEach { check(store.dokumentEntfernen(owner, it, id)) }
        }
        check(dokumentKategorien.speichern(id, null))
        ocrDatei(id).delete()
        android.util.AtomicFile(emailOriginalDatei(id)).delete()
        emailVerbindungen.speichern(id, null)
        importNotizen.speichern(id, null)
        archivDuplikate.entfernen(id)
        OcrZwischenstand.ordner(this, id).deleteRecursively()
        OcrHintergrundDienst.dokumentEntfernt(id)
        ocrWarteschlange.abschliessen(id)
        einstellungen.edit().remove(id).apply()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!entsperrt) {
            finish()
            return
        }
        if (familienGrossEmpfang?.aktiv() == true && (familienGeteiltSeite || familienSeite)) {
            familienGeteiltSeite = false
            familienSeite = false
            startseiteAnzeigen()
            return
        }
        if (familienGeteiltSeite) {
            familienAbbrechen()
            familienArchivNavigation = null
            familienTestAnzeigen()
        } else if (familienSeite) {
            familienAbbrechen()
            familienSeite = false
            startseiteAnzeigen()
        } else if (!startseiteAktiv) {
            startseiteAnzeigen()
        } else {
            super.onBackPressed()
        }
    }
}
