package de.dokumentenpilot.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.Camera
import android.net.ConnectivityManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import com.google.zxing.BinaryBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket

@Suppress("DEPRECATION")
internal class GeraetewechselOberflaeche(
    private val app: Activity,
    private val freigegeben: () -> Boolean,
    private val anzeigen: (AlertDialog) -> Unit,
    private val archivAktualisieren: (String?) -> Unit,
    private val spracheLesen: () -> String
) {
    private class Sitzung {
        val scope = FamilienTestLebenszyklus(120)
        val bestaetigung = CompletableFuture<Boolean>()
        val importBestaetigung = CompletableFuture<Boolean>()
        @Volatile var abgeschlossen = false
        var importSprache: String? = null
        val netzWache = Executors.newSingleThreadScheduledExecutor()
        var dialog: AlertDialog? = null
        var fortschritt: ProgressBar? = null
        var qr: Bitmap? = null

        fun beenden() {
            bestaetigung.complete(false)
            importBestaetigung.complete(false)
            netzWache.shutdownNow()
            scope.close()
            dialog?.dismiss()
            qr?.recycle()
            qr = null
        }
    }

    @Volatile private var sitzung: Sitzung? = null
    private var scanner: AlertDialog? = null
    private var biometrie: CancellationSignal? = null
    private var pinAktion: (() -> Unit)? = null
    private var nachRueckkehr: Pair<() -> Unit, Long>? = null
    private var kameraAktion: Pair<Int, (String) -> Unit>? = null

    fun empfangStarten() {
        if (!freigegeben()) return
        if (FamilienGeraeteVertrauen(app).bestaetigtePeers().isNotEmpty()) {
            meldung(R.string.qr_family_blocked)
            return
        }
        codeScannen { qr ->
            val einladung = GeraetewechselProtokoll.lesen(qr)
            if (einladung == null) meldung(R.string.qr_failed) else starten(einladung)
        }
    }

    fun menue() {
        if (!freigegeben()) return
        anzeigen(AlertDialog.Builder(app).setTitle(R.string.qr_move)
            .setMessage(R.string.qr_prototype)
            .setPositiveButton(R.string.qr_old) { _, _ -> authentifizieren { starten(null) } }
            .setNeutralButton(R.string.qr_new) { _, _ -> authentifizieren { empfangStarten() } }
            .setNegativeButton(android.R.string.cancel, null).create())
    }

    private fun meldung(text: Int, danach: (() -> Unit)? = null) {
        if (freigegeben()) anzeigen(AlertDialog.Builder(app).setTitle(R.string.qr_move)
            .setMessage(text).setPositiveButton(android.R.string.ok) { _, _ -> danach?.invoke() }.create())
    }

    fun authentifizieren(aktion: () -> Unit) {
        if (!freigegeben() || biometrie != null || pinAktion != null) return
        try {
            if (Build.VERSION.SDK_INT >= 30 && AppSperre.geraetGeschuetzt(app)) {
                val signal = CancellationSignal()
                biometrie = signal
                AppSperre.biometrischerDialog(app, signal, true, beiErfolg = {
                    if (biometrie === signal) {
                        biometrie = null
                        autorisiert(aktion)
                    }
                }, beiAbbruch = { if (biometrie === signal) biometrie = null })
            } else {
                val manager = app.getSystemService(KeyguardManager::class.java)
                val intent = manager?.createConfirmDeviceCredentialIntent(app.getString(R.string.qr_move), null)
                if (intent == null) meldung(R.string.lock_auth_unavailable)
                else {
                    pinAktion = aktion
                    app.startActivityForResult(intent, PIN)
                }
            }
        } catch (_: Exception) {
            biometrie?.cancel()
            biometrie = null
            pinAktion = null
            meldung(R.string.lock_auth_unavailable)
        }
    }

    fun ergebnis(code: Int, result: Int): Boolean {
        if (code != PIN) return false
        val rolle = pinAktion
        pinAktion = null
        if (result == Activity.RESULT_OK && rolle != null) autorisiert(rolle)
        return true
    }

    private fun autorisiert(aktion: () -> Unit) {
        nachRueckkehr = aktion to SystemClock.elapsedRealtime()
        zurueck()
    }

    fun zurueck() {
        if (!freigegeben()) return
        val (rolle, zeit) = nachRueckkehr ?: return
        nachRueckkehr = null
        if (SystemClock.elapsedRealtime() - zeit in 0..30_000L) rolle()
    }

    fun kamerarecht(code: Int) {
        if (code != KAMERA) return
        val (titel, aktion) = kameraAktion ?: return
        kameraAktion = null
        if (app.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            autorisiert { scannerZeigen(titel, aktion) }
        else meldung(R.string.qr_camera_failed)
    }

    fun codeScannen(titel: Int = R.string.qr_scan, aktion: (String) -> Unit) {
        if (!freigegeben()) return
        if (app.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            scannerZeigen(titel, aktion)
        else {
            kameraAktion = titel to aktion
            app.requestPermissions(arrayOf(Manifest.permission.CAMERA), KAMERA)
        }
    }

    fun beenden() {
        val alt = sitzung
        sitzung = null
        alt?.beenden()
        scanner?.dismiss()
    }

    fun sperren() {
        beenden()
        val alt = biometrie
        biometrie = null
        alt?.cancel()
        pinAktion = null
        nachRueckkehr = null
        kameraAktion = null
    }

    private fun scannerZeigen(titel: Int, aktion: (String) -> Unit) {
        val view = SurfaceView(app)
        val container = LinearLayout(app).apply {
            addView(view, LinearLayout.LayoutParams(-1, (280 * app.resources.displayMetrics.density).toInt()))
        }
        val dialog = AlertDialog.Builder(app).setTitle(titel)
            .setView(container).setNegativeButton(android.R.string.cancel, null).create()
        scanner = dialog
        var kamera: Camera? = null
        fun freigeben() {
            val alt = kamera
            kamera = null
            runCatching { alt?.stopPreview() }
            runCatching { alt?.release() }
        }
        dialog.setOnDismissListener {
            if (scanner === dialog) scanner = null
            freigeben()
        }
        view.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                if (app.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    dialog.dismiss()
                    meldung(R.string.qr_camera_failed)
                    return
                }
                try {
                    val cam = Camera.open()
                    kamera = cam
                    val parameter = cam.parameters
                    if (Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE in parameter.supportedFocusModes.orEmpty()) {
                        parameter.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
                        cam.parameters = parameter
                    }
                    val groesse = cam.parameters.previewSize
                    cam.setDisplayOrientation(90)
                    cam.setPreviewDisplay(holder)
                    val worker = Executors.newSingleThreadExecutor()
                    dialog.setOnDismissListener {
                        if (scanner === dialog) scanner = null
                        freigeben()
                        worker.shutdownNow()
                    }
                    fun naechstesBild() {
                        if (kamera !== cam || scanner !== dialog) return
                        cam.setOneShotPreviewCallback { daten, _ ->
                            if (daten == null || kamera !== cam || worker.isShutdown) return@setOneShotPreviewCallback
                            worker.execute {
                                val qr = runCatching {
                                    val bild = PlanarYUVLuminanceSource(daten, groesse.width, groesse.height,
                                        0, 0, groesse.width, groesse.height, false)
                                    QRCodeReader().decode(BinaryBitmap(HybridBinarizer(bild))).text
                                }.getOrNull()
                                app.runOnUiThread {
                                    if (scanner !== dialog) return@runOnUiThread
                                    if (qr == null) {
                                        view.postDelayed({ naechstesBild() }, 100)
                                    } else {
                                        dialog.dismiss()
                                        if (freigegeben()) aktion(qr)
                                    }
                                }
                            }
                        }
                    }
                    cam.startPreview()
                    naechstesBild()
                } catch (_: Exception) {
                    dialog.dismiss()
                    meldung(R.string.qr_camera_failed)
                }
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) = freigeben()
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
        })
        sicherAnzeigen(dialog)
    }

    fun schluesselQrAnzeigen(code: String) {
        if (!freigegeben()) return
        val matrix = QRCodeWriter().encode(Sicherungsschluessel.qr(code), BarcodeFormat.QR_CODE, 600, 600)
        val pixel = IntArray(600 * 600) { if (matrix[it % 600, it / 600]) 0xff000000.toInt() else -1 }
        val bitmap = Bitmap.createBitmap(pixel, 600, 600, Bitmap.Config.ARGB_8888)
        val bild = ImageView(app).apply {
            adjustViewBounds = true
            maxHeight = (300 * app.resources.displayMetrics.density).toInt()
            setImageBitmap(bitmap)
        }
        val dialog = AlertDialog.Builder(app).setTitle(R.string.backup_recovery_key)
            .setMessage(R.string.qr_key_warning).setView(bild)
            .setPositiveButton(android.R.string.ok, null).create()
        dialog.setOnDismissListener { bild.setImageDrawable(null); bitmap.recycle() }
        sicherAnzeigen(dialog)
    }

    private fun sicherAnzeigen(dialog: AlertDialog) {
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        anzeigen(dialog)
    }

    private fun dialogZeigen(s: Sitzung, text: Int, view: android.view.View? = null, code: String? = null) {
        if (sitzung !== s || !freigegeben() || !s.scope.aktiv()) return
        s.dialog?.setOnDismissListener(null)
        s.dialog?.dismiss()
        val bau = AlertDialog.Builder(app).setTitle(R.string.qr_move)
            .setMessage(if (code == null) app.getString(text) else app.getString(text, code))
            .setNegativeButton(android.R.string.cancel) { _, _ -> beenden() }
        if (view != null) bau.setView(view)
        if (code != null) bau.setPositiveButton(R.string.qr_confirm) { _, _ ->
            dialogZeigen(s, R.string.qr_transfer, balken(s))
            s.bestaetigung.complete(true)
        }
        val dialog = bau.create()
        s.dialog = dialog
        dialog.setOnCancelListener { if (sitzung === s) beenden() }
        sicherAnzeigen(dialog)
    }

    private fun balken(s: Sitzung) = ProgressBar(app, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 100
        isIndeterminate = true
        s.fortschritt = this
    }

    private fun starten(gescannt: GeraetewechselProtokoll.Einladung?) {
        if (!freigegeben()) return
        val akku = app.getSystemService(android.os.BatteryManager::class.java)
            .getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (akku in 0..9) { meldung(R.string.qr_low_battery); return }
        if (gescannt != null && app.cacheDir.usableSpace < RESERVE) {
            meldung(R.string.qr_low_space)
            return
        }
        val sprache = spracheLesen()
        beenden()
        val s = Sitzung()
        sitzung = s
        dialogZeigen(s, R.string.qr_connect)
        Thread {
            val ok = runCatching {
                val bindung = FamilienTestWlan.erfassen(app.getSystemService(ConnectivityManager::class.java))
                val erlaubnis = if (gescannt == null) GeraetewechselProtokoll.Autorisierung(SystemClock::elapsedRealtime) else null
                s.netzWache.scheduleAtFixedRate({
                    if (!runCatching { bindung.gueltig() }.getOrDefault(false) ||
                        erlaubnis?.ausstehendAbgelaufen() == true) s.scope.close()
                    if (!s.scope.aktiv()) {
                        s.bestaetigung.complete(false)
                        s.importBestaetigung.complete(false)
                    }
                }, 0, 150, TimeUnit.MILLISECONDS)
                val einladung: GeraetewechselProtokoll.Einladung
                val socket: SSLSocket
                if (gescannt == null) {
                    val identitaet = s.scope.registrieren(FamilienTestIdentitaet.erstellen(3))
                    val server = s.scope.registrieren(FamilienTestServer(identitaet, bindung))
                    einladung = GeraetewechselProtokoll.einladen(bindung.ip, server.port, identitaet.fingerprint)
                    val matrix = QRCodeWriter().encode(einladung.qr(), BarcodeFormat.QR_CODE, 600, 600)
                    val pixel = IntArray(600 * 600) { if (matrix[it % 600, it / 600]) 0xff000000.toInt() else -1 }
                    app.runOnUiThread {
                        if (sitzung === s && s.scope.aktiv()) {
                            val bild = Bitmap.createBitmap(pixel, 600, 600, Bitmap.Config.ARGB_8888)
                            s.qr = bild
                            dialogZeigen(s, R.string.qr_show, ImageView(app).apply {
                                adjustViewBounds = true
                                maxHeight = (300 * app.resources.displayMetrics.density).toInt()
                                setImageBitmap(bild)
                            })
                        }
                    }
                    fun warten(): SSLSocket {
                        while (s.scope.aktiv() && checkNotNull(erlaubnis).offen()) {
                            try { return server.annehmen(s.scope) } catch (_: java.net.SocketTimeoutException) { }
                        }
                        error("Einladung abgelaufen")
                    }
                    socket = warten()
                    server.close()
                } else {
                    einladung = gescannt
                    socket = verbinden(s, einladung, bindung)
                }
                check(s.scope.aktiv())
                // Confirmation is bounded by the original invitation and by the session timeout.
                socket.soTimeout = 360_000
                fun aktiv() {
                    check(s.scope.aktiv() && sitzung === s)
                    bindung.pruefen()
                }
                GeraetewechselProtokoll.austausch(DataInputStream(socket.inputStream), DataOutputStream(socket.outputStream),
                    einladung, erlaubnis, { code ->
                        app.runOnUiThread { dialogZeigen(s, R.string.qr_compare, code = code) }
                        s.bestaetigung.get(120, TimeUnit.SECONDS)
                    }, ::aktiv) { quelle, ein, aus ->
                        archivAustauschen(s, quelle, ein, aus, sprache, ::aktiv)
                    }
            }.isSuccess
            app.runOnUiThread {
                if (sitzung === s) {
                    beenden()
                    if (s.abgeschlossen) {
                        meldung(R.string.qr_success) { s.importSprache?.let(archivAktualisieren) }
                    } else meldung(if (ok) R.string.qr_success else R.string.qr_failed)
                }
            }
        }.start()
    }

    private fun archivAustauschen(
        s: Sitzung, quelle: Boolean, ein: DataInputStream, aus: DataOutputStream,
        sprache: String, aktiv: () -> Unit
    ) {
        val archiv = ArchivSicherung(app)
        fun status(phase: Int) = app.runOnUiThread {
            if (sitzung === s) dialogZeigen(s, phase, balken(s))
        }
        fun fortschritt(n: Int, gesamt: Int, bytes: Long) = app.runOnUiThread {
            if (sitzung === s) {
                val prozent = if (gesamt > 0) n * 100 / gesamt else 0
                s.fortschritt?.apply { isIndeterminate = gesamt == 0; progress = prozent }
                s.dialog?.setMessage(app.getString(R.string.qr_progress, n, gesamt,
                    android.text.format.Formatter.formatFileSize(app, bytes), prozent))
            }
        }
        aktiv()
        status(R.string.qr_prepare)
        var erledigt = 0
        var insgesamt = 0
        var zuletzt = 0L
        fun bytesFortschritt(bytes: Long) {
            val jetzt = SystemClock.elapsedRealtime()
            if (insgesamt > 0 && jetzt - zuletzt >= 300) {
                zuletzt = jetzt
                fortschritt(erledigt, insgesamt, bytes)
            }
        }
        if (quelle) {
            aus.writeLong(archiv.transferPlatzbedarf())
            aus.flush()
            check(ein.readUnsignedByte() == 1)
            val schluessel = SicherungFormat.neuerSchluessel()
            aus.writeUTF(schluessel)
            aus.flush()
            val strom = GeraetewechselDaten.Ausgabe(aus) { bytes -> aktiv(); bytesFortschritt(bytes) }
            archiv.sichern(strom, schluessel, sprache) { n, gesamt ->
                aktiv()
                erledigt = n
                insgesamt = gesamt
                fortschritt(n, gesamt, strom.bytes)
            }
            strom.abschliessen()
            status(R.string.qr_verify)
            check(ein.readUnsignedByte() == 2)
            aktiv()
            aus.writeByte(2)
            aus.flush()
            check(ein.readUnsignedByte() == 3)
        } else {
            check(FamilienGeraeteVertrauen(app).bestaetigtePeers().isEmpty())
            val platzbedarf = ein.readLong()
            require(platzbedarf >= 0 && app.cacheDir.usableSpace - RESERVE >= platzbedarf)
            aus.writeByte(1)
            aus.flush()
            // The producer sends a fixed-size URL-safe Base64 key within the pinned TLS session.
            val schluessel = ein.readUTF()
            require(schluessel.length == 43 && schluessel.matches(Regex("[A-Za-z0-9_-]{43}")))
            val strom = GeraetewechselDaten.Eingabe(ein) { bytes ->
                aktiv()
                check(app.cacheDir.usableSpace >= RESERVE)
                bytesFortschritt(bytes)
            }
            archiv.vorbereiten(strom, schluessel, geraetewechsel = true, empfangen = { n, gesamt ->
                erledigt = n
                insgesamt = gesamt
                fortschritt(n, gesamt, strom.bytes)
            }) { _, _ -> aktiv() }.use { plan ->
                aktiv()
                app.runOnUiThread { importVorschau(s, plan) }
                check(s.importBestaetigung.get(300, TimeUnit.SECONDS))
                aktiv()
                aus.writeByte(2)
                aus.flush()
                check(ein.readUnsignedByte() == 2)
                status(R.string.backup_restoring)
                archiv.uebernehmen(plan, { n, gesamt -> fortschritt(n, gesamt, strom.bytes) }, aktiv)
                s.importSprache = plan.sprache
                s.abgeschlossen = true
                app.runOnUiThread { archivAktualisieren(null) }
                // The durable local commit, not the remote acknowledgement, determines target success.
                aus.writeByte(3)
                aus.flush()
            }
        }
    }

    private fun importVorschau(s: Sitzung, plan: ArchivSicherung.Plan) {
        if (sitzung !== s || !freigegeben()) return
        s.dialog?.dismiss()
        val dialog = AlertDialog.Builder(app).setTitle(R.string.backup_confirm_restore)
            .setMessage(app.getString(R.string.qr_preview, plan.neu.size, plan.neueMappen.size,
                plan.duplikate, plan.ocrErgaenzungen.size))
            .setPositiveButton(R.string.backup_add_to_archive) { _, _ ->
                dialogZeigen(s, R.string.backup_restoring, balken(s))
                s.importBestaetigung.complete(true)
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> beenden() }
            .setOnCancelListener { beenden() }.create()
        s.dialog = dialog
        sicherAnzeigen(dialog)
    }

    private fun verbinden(s: Sitzung, einladung: GeraetewechselProtokoll.Einladung,
                          bindung: FamilienTestWlan.Bindung): SSLSocket {
        val ziel = einladung.transport
        val ip = InetAddress.getByName(ziel.host)
        bindung.peerPruefen(ip)
        val raw = s.scope.registrieren(Socket())
        bindung.netz.bindSocket(raw)
        raw.connect(InetSocketAddress(ip, ziel.port), 5000)
        raw.soTimeout = 5000
        val tls = GeraetewechselProtokoll.tlsClient(einladung)
        return s.scope.registrieren(tls.socketFactory.createSocket(raw, ziel.host, ziel.port, true) as SSLSocket).apply {
            enabledProtocols = arrayOf("TLSv1.3")
            startHandshake()
            check(session.protocol == "TLSv1.3")
            bindung.pruefen()
        }
    }

    companion object {
        private const val RESERVE = 32L * 1024 * 1024
        private const val PIN = 6941
        private const val KAMERA = 6942
    }
}
