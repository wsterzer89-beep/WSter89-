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
    private val anzeigen: (AlertDialog) -> Unit
) {
    private class Sitzung {
        val scope = FamilienTestLebenszyklus(3)
        val bestaetigung = CompletableFuture<Boolean>()
        val netzWache = Executors.newSingleThreadScheduledExecutor()
        var dialog: AlertDialog? = null
        var fortschritt: ProgressBar? = null
        var qr: Bitmap? = null

        fun beenden() {
            bestaetigung.complete(false)
            netzWache.shutdownNow()
            scope.close()
            dialog?.dismiss()
            qr?.recycle()
            qr = null
        }
    }

    private var sitzung: Sitzung? = null
    private var scanner: AlertDialog? = null
    private var biometrie: CancellationSignal? = null
    private var pinRolle: Boolean? = null
    private var nachRueckkehr: Pair<Boolean, Long>? = null
    private var kameraAngefragt = false

    fun menue() {
        if (!freigegeben()) return
        anzeigen(AlertDialog.Builder(app).setTitle(R.string.qr_move)
            .setMessage(R.string.qr_prototype)
            .setPositiveButton(R.string.qr_old) { _, _ -> authentifizieren(true) }
            .setNeutralButton(R.string.qr_new) { _, _ -> authentifizieren(false) }
            .setNegativeButton(android.R.string.cancel, null).create())
    }

    private fun meldung(text: Int) {
        if (freigegeben()) anzeigen(AlertDialog.Builder(app).setTitle(R.string.qr_move)
            .setMessage(text).setPositiveButton(android.R.string.ok, null).create())
    }

    private fun authentifizieren(alt: Boolean) {
        if (!freigegeben() || biometrie != null || pinRolle != null) return
        try {
            if (Build.VERSION.SDK_INT >= 30 && AppSperre.geraetGeschuetzt(app)) {
                val signal = CancellationSignal()
                biometrie = signal
                AppSperre.biometrischerDialog(app, signal, true, beiErfolg = {
                    if (biometrie === signal) {
                        biometrie = null
                        rolleStarten(alt)
                    }
                }, beiAbbruch = { if (biometrie === signal) biometrie = null })
            } else {
                val manager = app.getSystemService(KeyguardManager::class.java)
                val intent = manager?.createConfirmDeviceCredentialIntent(app.getString(R.string.qr_move), null)
                if (intent == null) meldung(R.string.lock_auth_unavailable)
                else {
                    pinRolle = alt
                    app.startActivityForResult(intent, PIN)
                }
            }
        } catch (_: Exception) {
            biometrie?.cancel()
            biometrie = null
            pinRolle = null
            meldung(R.string.lock_auth_unavailable)
        }
    }

    fun ergebnis(code: Int, result: Int): Boolean {
        if (code != PIN) return false
        val rolle = pinRolle
        pinRolle = null
        if (result == Activity.RESULT_OK && rolle != null) autorisiert(rolle)
        return true
    }

    private fun autorisiert(alt: Boolean) {
        nachRueckkehr = alt to SystemClock.elapsedRealtime()
        zurueck()
    }

    fun zurueck() {
        if (!freigegeben()) return
        val (rolle, zeit) = nachRueckkehr ?: return
        nachRueckkehr = null
        if (SystemClock.elapsedRealtime() - zeit in 0..30_000L) rolleStarten(rolle)
    }

    fun kamerarecht(code: Int) {
        if (code != KAMERA || !kameraAngefragt) return
        kameraAngefragt = false
        if (app.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) autorisiert(false)
        else meldung(R.string.qr_camera_failed)
    }

    private fun rolleStarten(alt: Boolean) {
        if (!freigegeben()) return
        if (alt) starten(null)
        else if (app.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) scannerZeigen()
        else {
            kameraAngefragt = true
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
        pinRolle = null
        nachRueckkehr = null
        kameraAngefragt = false
    }

    private fun scannerZeigen() {
        val view = SurfaceView(app)
        val container = LinearLayout(app).apply {
            addView(view, LinearLayout.LayoutParams(-1, (280 * app.resources.displayMetrics.density).toInt()))
        }
        val dialog = AlertDialog.Builder(app).setTitle(R.string.qr_scan)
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
                                        val einladung = GeraetewechselProtokoll.lesen(qr)
                                        dialog.dismiss()
                                        if (einladung == null) meldung(R.string.qr_failed) else starten(einladung)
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
        max = GeraetewechselProtokoll.BYTES
        s.fortschritt = this
    }

    private fun starten(gescannt: GeraetewechselProtokoll.Einladung?) {
        if (!freigegeben()) return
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
                    if (!s.scope.aktiv()) s.bestaetigung.complete(false)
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
                socket.soTimeout = 120_000
                GeraetewechselProtokoll.austausch(DataInputStream(socket.inputStream), DataOutputStream(socket.outputStream),
                    einladung, erlaubnis, { code ->
                        app.runOnUiThread { dialogZeigen(s, R.string.qr_compare, code = code) }
                        s.bestaetigung.get(120, TimeUnit.SECONDS)
                    }, {
                        check(s.scope.aktiv())
                        bindung.pruefen()
                    }, { bytes ->
                        if (bytes % (64 * 1024) == 0) app.runOnUiThread {
                            if (sitzung === s) s.fortschritt?.progress = bytes
                        }
                    })
            }.isSuccess
            app.runOnUiThread {
                if (sitzung === s) {
                    beenden()
                    meldung(if (ok) R.string.qr_success else R.string.qr_failed)
                }
            }
        }.start()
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
        private const val PIN = 6941
        private const val KAMERA = 6942
    }
}
