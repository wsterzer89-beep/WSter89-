package de.dokumentenpilot.app

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import org.json.JSONObject
import java.net.URI
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.net.ssl.HttpsURLConnection

internal class PlusPruefdienst(context: Context) {
    private val app = context.applicationContext
    private val speicher = ArchivEinstellungen(app, "plus_nachweis_v1")
    private val url = runCatching {
        URI(app.getString(R.string.plus_pruef_url)).also {
            require(it.scheme == "https" && it.host != null && it.userInfo == null && it.fragment == null && it.query == null)
        }.toURL()
    }.getOrNull()
    private val key by lazy {
        runCatching {
            KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(
                Base64.getDecoder().decode(app.getString(R.string.plus_pruef_schluessel))))
        }.getOrNull()
    }
    val konfiguriert get() = url != null && key != null

    enum class Ergebnis { PLUS, WIDERRUFEN, NICHT_VERFUEGBAR }

    fun nachweis(): String? {
        val pruefKey = key ?: return null
        return runCatching {
            val stand = JSONObject(speicher.lesen("plus") ?: return null)
            val boot = boot()
            val zeit = SystemClock.elapsedRealtime()
            val zuletzt = stand.getLong("monoton")
            if (boot < 0 || stand.getInt("boot") != boot || zeit < zuletzt) return null
            val lokalesGeraet = FamilienGeraeteIdentitaet.laden().fingerprint
            val wert = stand.getString("nachweis")
            val jetzt = maxOf(System.currentTimeMillis(), stand.getLong("zeit") + (zeit - zuletzt))
            wert.takeIf { PlusNachweis.pruefen(it, pruefKey, app.packageName, lokalesGeraet, jetzt) != null }
        }.getOrNull()
    }

    fun gegenstelleGueltig(wert: String, peer: String): Boolean =
        key?.let { PlusNachweis.pruefen(wert, it, app.packageName, peer, System.currentTimeMillis()) } != null

    fun widerrufen(): Boolean = runCatching { speicher.speichern("plus", null) }.getOrDefault(false)

    fun pruefen(token: String): Ergebnis {
        val ziel = url ?: return Ergebnis.NICHT_VERFUEGBAR
        val pruefKey = key ?: return Ergebnis.NICHT_VERFUEGBAR
        return runCatching {
            val geraet = FamilienGeraeteIdentitaet.laden()
            val verbindung = ziel.openConnection() as HttpsURLConnection
            try {
                verbindung.instanceFollowRedirects = false
                verbindung.connectTimeout = 8_000
                verbindung.readTimeout = 8_000
                verbindung.requestMethod = "POST"
                verbindung.doOutput = true
                verbindung.setRequestProperty("Content-Type", "application/json")
                val daten = JSONObject().put("packageName", app.packageName).put("productId", FamilienLizenz.PLUS_PRODUKT)
                    .put("purchaseToken", token).put("devicePublicKey", Base64.getEncoder().encodeToString(geraet.publicKey))
                verbindung.outputStream.use { it.write(daten.toString().toByteArray(Charsets.UTF_8)) }
                when (verbindung.responseCode) {
                    410 -> {
                        speicher.speichern("plus", null)
                        Ergebnis.WIDERRUFEN
                    }
                    200 -> {
                        val antwort = verbindung.inputStream.bufferedReader(Charsets.UTF_8).use { eingabe ->
                            val zeichen = CharArray(4097)
                            var laenge = 0
                            while (laenge < zeichen.size) {
                                val gelesen = eingabe.read(zeichen, laenge, zeichen.size - laenge)
                                if (gelesen < 0) break
                                laenge += gelesen
                            }
                            require(laenge <= 4096)
                            String(zeichen, 0, laenge)
                        }
                        val wert = JSONObject(antwort).getString("entitlement")
                        val jetzt = System.currentTimeMillis()
                        require(PlusNachweis.pruefen(wert, pruefKey, app.packageName, geraet.fingerprint, jetzt) != null)
                        val boot = boot()
                        require(boot >= 0)
                        check(speicher.speichern("plus", JSONObject().put("nachweis", wert)
                            .put("boot", boot).put("monoton", SystemClock.elapsedRealtime())
                            .put("zeit", jetzt).toString()))
                        Ergebnis.PLUS
                    }
                    else -> Ergebnis.NICHT_VERFUEGBAR
                }
            } finally { verbindung.disconnect() }
        }.getOrDefault(Ergebnis.NICHT_VERFUEGBAR)
    }

    private fun boot() = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, -1)
}
