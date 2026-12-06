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
    private val keys by lazy {
        app.getString(R.string.plus_pruef_schluessel).split(',').take(3).mapNotNull { encoded ->
            runCatching { KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(
                Base64.getDecoder().decode(encoded))) }.getOrNull()
        }
    }
    private val test by lazy { app.resources.getBoolean(R.bool.plus_test_nachweis) }
    val konfiguriert get() = url != null && keys.isNotEmpty()

    private fun pruefeNachweis(wert: String, fingerprint: String, jetzt: Long): PlusNachweis.Gueltigkeit? =
        keys.firstNotNullOfOrNull { PlusNachweis.pruefen(wert, it, app.packageName, fingerprint, jetzt, test) }

    enum class Ergebnis { PLUS, WIDERRUFEN, NICHT_VERFUEGBAR }

    private data class VerifizierterStand(val wert: String, val zeit: Long, val ende: Long)
    fun nachweis(): String? = verifizierterStand()?.wert

    fun erneuerungFaellig(): Boolean =
        verifizierterStand()?.let { it.ende - it.zeit <= PlusNachweis.ERNEUERUNGSFENSTER } ?: true

    private fun verifizierterStand(): VerifizierterStand? {
        if (keys.isEmpty()) return null
        return runCatching {
            val stand = JSONObject(speicher.lesen("plus") ?: return null)
            val boot = boot()
            val zeit = SystemClock.elapsedRealtime()
            val zuletzt = stand.getLong("monoton")
            if (boot < 0 || stand.getInt("boot") != boot || zeit < zuletzt) return null
            val lokalesGeraet = FamilienGeraeteIdentitaet.laden().fingerprint
            val wert = stand.getString("nachweis")
            val jetzt = maxOf(System.currentTimeMillis(), stand.getLong("zeit") + (zeit - zuletzt))
            val gueltigkeit = pruefeNachweis(wert, lokalesGeraet, jetzt) ?: return null
            VerifizierterStand(wert, jetzt, gueltigkeit.ende)
        }.getOrNull()
    }

    fun sitzungPruefung(wert: String, peer: String): (() -> Boolean)? {
        if (keys.isEmpty()) return null
        val lokal = verifizierterStand() ?: return null
        val gegenstelle = pruefeNachweis(wert, peer, lokal.zeit) ?: return null
        return { verifizierterStand()?.zeit?.let { it in gegenstelle.ausgestellt until gegenstelle.ende } == true }
    }

    fun widerrufen(): Boolean = runCatching { speicher.speichern("plus", null) }.getOrDefault(false)

    fun vorbereiten(token: String, konto: PlusKaufbindung.Konto): PlusKaufbindung.Anfrage =
        PlusKaufbindung.vorbereiten(token, konto, app.packageName, FamilienGeraeteIdentitaet.laden())

    fun pruefen(token: String, konto: PlusKaufbindung.Konto, anfrage: PlusKaufbindung.Anfrage,
                 integrity: String): Ergebnis {
        val ziel = url ?: return Ergebnis.NICHT_VERFUEGBAR
        if (keys.isEmpty()) return Ergebnis.NICHT_VERFUEGBAR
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
                    .put("timeMillis", anfrage.zeit).put("deviceProof", anfrage.signatur)
                    .put("googleIdToken", konto.idToken).put("integrityToken", integrity)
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
                        require(pruefeNachweis(wert, geraet.fingerprint, jetzt) != null)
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
