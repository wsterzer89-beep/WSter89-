package de.dokumentenpilot.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.provider.DocumentsContract
import android.text.InputType
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.io.FilterOutputStream
import java.io.InterruptedIOException
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

internal class SicherungOberflaeche(
    private val app: Activity,
    private val worker: Executor,
    private val entsperrt: () -> Boolean,
    private val anzeigen: (AlertDialog) -> Unit,
    private val meldung: (String) -> Unit,
    private val button: (String, () -> Unit) -> android.widget.Button,
    private val aktualisieren: () -> Unit,
    private val geraetewechsel: (() -> Unit)? = null,
    private val schluesselTransport: GeraetewechselOberflaeche? = null
) {
    private val daten = ArchivSicherung(app)
    private val prefs = ArchivEinstellungen(app, "eigene_sicherung_v1")
    private val resolver = app.contentResolver
    private var lauf: AtomicBoolean? = null
    private var plan: ArchivSicherung.Plan? = null
    private var auswahl: Pair<Int, Intent>? = null
    private var automaticRetryAt = 0L
    private var wiederherstellungsUri: Uri? = null
    private var schluesselDialog: AlertDialog? = null
    private var schluesselExport: String? = null
    private var schluesselDatei: Pair<Int, Uri>? = null

    fun vorgemerkteWiederherstellung(): String? = wiederherstellungsUri?.toString()

    fun vorgemerkteWiederherstellung(wert: String) {
        wiederherstellungsUri = Uri.parse(wert).takeIf { it.scheme == "content" }
    }

    private fun dialog(builder: AlertDialog.Builder) {
        val dialog = builder.create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        anzeigen(dialog)
    }

    fun menue() {
        if (!entsperrt() || lauf != null) return
        val status = prefs.lesen("erfolg")?.split('|')
        val datum = status?.getOrNull(0)?.toLongOrNull()?.let { DateFormat.getDateTimeInstance(DateFormat.DEFAULT, DateFormat.DEFAULT, app.resources.configuration.locales[0]).format(Date(it)) } ?: "–"
        val bytes = status?.getOrNull(1)?.toLongOrNull()?.let { android.text.format.Formatter.formatFileSize(app, it) } ?: "–"
        val auto = when (prefs.lesen("intervall")) {
            "1" -> app.getString(R.string.backup_daily)
            "7" -> app.getString(R.string.backup_weekly)
            "30" -> app.getString(R.string.backup_monthly)
            else -> app.getString(R.string.backup_off)
        }
        val text = app.getString(R.string.backup_status, datum, bytes, auto) +
            if (prefs.lesen("fehler") == "1") "\n" + app.getString(R.string.backup_last_failed) else ""
        val layout = LinearLayout(app).apply {
            orientation = LinearLayout.VERTICAL
            val rand = (20 * resources.displayMetrics.density).toInt()
            setPadding(rand, rand / 2, rand, rand / 2)
            addView(TextView(app).apply { this.text = text })
        }
        val fenster = AlertDialog.Builder(app).setTitle(app.getString(R.string.backup_restore_title)).setView(layout)
            .setNegativeButton(android.R.string.cancel, null).create()
        fun aktion(text: String, block: () -> Unit) {
            layout.addView(button(text) { fenster.dismiss(); block() })
        }
        aktion(app.getString(R.string.backup_create)) { mitSchluessel {
            app.startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/octet-stream"
                putExtra(Intent.EXTRA_TITLE, dateiname())
            }, MANUELL)
        } }
        aktion(app.getString(R.string.backup_automatic)) { automatischeEinstellungen() }
        aktion(app.getString(R.string.backup_restore_archive)) { wiederherstellungWaehlen() }
        aktion(app.getString(R.string.backup_manage_key)) { mitSchluessel(wechselErlaubt = true) {} }
        geraetewechsel?.let { aktion(app.getString(R.string.qr_move), it) }
        fenster.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        anzeigen(fenster)
    }

    fun wiederherstellungWaehlen() {
        if (!entsperrt() || lauf != null) return
        if (FamilienGeraeteVertrauen(app).bestaetigtePeers().isNotEmpty()) {
            meldung(app.getString(R.string.qr_family_blocked))
            return
        }
        app.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, WIEDERHERSTELLEN)
    }

    private fun mitSchluessel(wechselErlaubt: Boolean = false, danach: () -> Unit) {
        val transport = schluesselTransport
        if (transport == null) schluesselAnzeigen(wechselErlaubt, danach = danach)
        else transport.authentifizieren { schluesselAnzeigen(wechselErlaubt, danach = danach) }
    }

    private fun schluesselAnzeigen(wechselErlaubt: Boolean, kandidat: String? = null, danach: () -> Unit) {
        val vorhanden = prefs.lesen("schluessel")
        val code = kandidat ?: vorhanden ?: Sicherungsschluessel.neu()
        val neuSpeichern = kandidat != null || vorhanden == null
        val fenster = AlertDialog.Builder(app).setTitle(app.getString(R.string.backup_recovery_key))
            .setMessage("$code\n\n" + app.getString(R.string.backup_key_instructions))
            .setNeutralButton(app.getString(R.string.qr_key_options), null)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(if (neuSpeichern) app.getString(R.string.backup_saved_separately) else app.getString(R.string.home_next)) { _, _ ->
                if (!entsperrt()) return@setPositiveButton
                if (neuSpeichern && !prefs.speichern("schluessel", code)) meldung(app.getString(R.string.backup_key_save_failed))
                else danach()
            }.create()
        fenster.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        anzeigen(fenster)
        fenster.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            if (!entsperrt()) return@setOnClickListener
            val transport = schluesselTransport ?: return@setOnClickListener
            val optionen = buildList {
                addAll(listOf(R.string.backup_copy_key, R.string.qr_key_show, R.string.qr_key_save))
                if (wechselErlaubt && !neuSpeichern && Sicherungsschluessel.version(code) == 1) add(R.string.qr_key_rotate)
            }
            dialog(AlertDialog.Builder(app).setTitle(R.string.qr_key_options)
                .setItems(optionen.map(app::getString).toTypedArray()) { _, i ->
                    transport.authentifizieren {
                        when (optionen[i]) {
                            R.string.backup_copy_key -> schluesselKopieren(code)
                            R.string.qr_key_show -> transport.schluesselQrAnzeigen(code)
                            R.string.qr_key_rotate -> dialog(AlertDialog.Builder(app).setTitle(R.string.qr_key_rotate)
                                .setMessage(R.string.qr_key_rotate_warning)
                                .setNegativeButton(android.R.string.cancel, null)
                                .setPositiveButton(R.string.home_next) { _, _ ->
                                    fenster.dismiss()
                                    schluesselAnzeigen(false, Sicherungsschluessel.neu(), danach)
                                })
                            R.string.qr_key_save -> {
                                schluesselExport = Sicherungsschluessel.qr(code)
                                app.startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    type = "application/octet-stream"
                                    putExtra(Intent.EXTRA_TITLE, "DokumentenPilot.dpkey")
                                }, SCHLUESSEL_SCHREIBEN)
                            }
                        }
                    }
                })
        }
    }

    private fun schluesselKopieren(code: String) {
        val clipboard = app.getSystemService(android.content.ClipboardManager::class.java)
        val clip = android.content.ClipData.newPlainText(app.getString(R.string.backup_recovery_key), code)
        clip.description.extras = android.os.PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        clipboard.setPrimaryClip(clip)
        if (android.os.Build.VERSION.SDK_INT < 33) meldung(app.getString(R.string.backup_key_copied))
    }

    private fun automatischeEinstellungen() {
        mitSchluessel {
            val layout = LinearLayout(app).apply { orientation = LinearLayout.VERTICAL }
            val wlan = CheckBox(app).apply { text = app.getString(R.string.backup_wifi_only); isChecked = prefs.lesen("wlan") == "1" }
            val laden = CheckBox(app).apply { text = app.getString(R.string.backup_charging_only); isChecked = prefs.lesen("laden") == "1" }
            val intervalle = listOf(app.getString(R.string.backup_off), app.getString(R.string.backup_daily), app.getString(R.string.backup_weekly), app.getString(R.string.backup_monthly))
            val tage = listOf("0", "1", "7", "30")
            val wahl = android.widget.Spinner(app).apply {
                adapter = android.widget.ArrayAdapter(app, android.R.layout.simple_spinner_dropdown_item, intervalle)
                setSelection(tage.indexOf(prefs.lesen("intervall")).coerceAtLeast(0))
            }
            layout.addView(TextView(app).apply {
                text = "Fällige Sicherungen starten beim Öffnen der entsperrten App. Wähle dafür einen Ordner mit dauerhaftem Lese- und Schreibzugriff."
            })
            layout.addView(wahl)
            layout.addView(wlan)
            layout.addView(laden)
            dialog(AlertDialog.Builder(app).setTitle(app.getString(R.string.backup_automatic)).setView(layout)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.ui_text_004) { _, _ ->
                    val tageWahl = tage[wahl.selectedItemPosition]
                    if (tageWahl == "0") {
                        val alt = prefs.lesen("ordner")?.let(Uri::parse)
                        if (pruefeSpeichern(mapOf("intervall" to null, "ordner" to null))) zugriffFreigeben(alt)
                    } else {
                        val konfiguration = listOf(tageWahl, if (wlan.isChecked) "1" else "0",
                            if (laden.isChecked) "1" else "0").joinToString("|")
                        if (pruefeSpeichern(mapOf("auswahl" to konfiguration))) ordnerAuswahl(AUTOMATISCH)
                    }
                })
        }
    }

    private fun pruefeSpeichern(werte: Map<String, String?>): Boolean =
        runCatching { check(prefs.mehrereSpeichern(werte)) }.isSuccess.also {
            if (!it) meldung("Sicherungseinstellungen konnten nicht gespeichert werden.")
        }

    private fun ordnerAuswahl(code: Int) {
        app.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), code)
    }

    fun ergebnis(code: Int, result: Int, intent: Intent?): Boolean {
        if (code == SCHLUESSEL_SCHREIBEN || code == SCHLUESSEL_LESEN) {
            val uri = intent?.data
            if (result == Activity.RESULT_OK && uri?.scheme == "content") {
                schluesselDatei = code to uri
                fortsetzen()
            } else if (code == SCHLUESSEL_SCHREIBEN) schluesselExport = null
            return true
        }
        if (code !in MANUELL..WIEDERHERSTELLEN) return false
        if (result == Activity.RESULT_OK) {
            val uri = intent?.data
            if (uri?.scheme != "content") {
                if (entsperrt()) meldung("Die Dateiauswahl hat keine lesbare Sicherungsdatei zurückgegeben.")
            } else {
                if (code == WIEDERHERSTELLEN) wiederherstellungsUri = uri
                else auswahl = code to intent
                fortsetzen()
            }
        }
        return true
    }

    fun fortsetzen() {
        if (!entsperrt() || lauf != null) return
        schluesselDatei?.let { (aktion, uri) ->
            schluesselDatei = null
            val export = schluesselExport
            schluesselExport = null
            if (aktion == SCHLUESSEL_SCHREIBEN) {
                if (export == null) return
                arbeiten(app.getString(R.string.qr_key_save), { pruefen ->
                    pruefen(0, 0)
                    checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(export.toByteArray(Charsets.US_ASCII)) }
                }, { app.getString(R.string.qr_key_invalid) }) { meldung(app.getString(R.string.qr_key_saved)) }
            } else {
                val backup = wiederherstellungsUri ?: return
                val alt = schluesselDialog
                alt?.dismiss()
                wiederherstellungsUri = backup
                arbeiten(app.getString(R.string.qr_key_open), { pruefen ->
                    pruefen(0, 0)
                    val text = checkNotNull(resolver.openInputStream(uri)).buffered().use { ein ->
                        buildString {
                            repeat(81) {
                                val zeichen = ein.read()
                                if (zeichen < 0) return@buildString
                                append(zeichen.toChar())
                            }
                        }
                    }
                    checkNotNull(Sicherungsschluessel.ausQr(text.trim()))
                }, {
                    wiederherstellungsUri = null
                    app.getString(R.string.qr_key_invalid)
                }) { schluesselEingeben(backup, it) }
            }
            return
        }
        val wiederherstellung = wiederherstellungsUri
        if (wiederherstellung != null) {
            // Activity results can arrive before onResume or before archive authentication completes.
            app.window.decorView.post {
                if (entsperrt() && lauf == null && schluesselDialog == null && wiederherstellungsUri == wiederherstellung) {
                    schluesselEingeben(wiederherstellung)
                }
            }
            return
        }
        val (code, intent) = auswahl ?: run { automatisch(); return }
        auswahl = null
        val uri = intent.data ?: return
        when (code) {
            MANUELL -> exportieren(uri, automatisch = false)
            AUTOMATISCH -> {
                val teile = prefs.lesen("auswahl")?.split('|') ?: return
                if (teile.size != 3) return
                val alt = prefs.lesen("ordner")?.let(Uri::parse)
                arbeiten("Sicherungsordner wird geprüft", { pruefen ->
                    val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    check(intent.flags and flags == flags && DocumentsContract.isTreeUri(uri))
                    val ordner = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
                    val flagSpalte = DocumentsContract.Document.COLUMN_FLAGS
                    val kannAnlegen = resolver.query(ordner, arrayOf(flagSpalte), null, null, null)?.use {
                        it.moveToFirst() && it.getInt(0) and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE != 0
                    } == true
                    check(kannAnlegen)
                    pruefen(0, 0)
                    resolver.takePersistableUriPermission(uri, flags)
                    try {
                        check(resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission })
                        pruefen(0, 0)
                        check(prefs.mehrereSpeichern(mapOf("intervall" to teile[0], "wlan" to teile[1], "laden" to teile[2],
                            "ordner" to uri.toString(), "auswahl" to null)))
                    } catch (e: Exception) {
                        if (uri != alt) zugriffFreigeben(uri)
                        throw e
                    }
                    if (alt != uri) zugriffFreigeben(alt)
                }) { automatisch() }
            }
        }
    }

    private fun zugriffFreigeben(uri: Uri?) {
        if (uri != null) runCatching {
            resolver.releasePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
    }

    private fun automatisch() {
        if (plan != null || android.os.SystemClock.elapsedRealtime() < automaticRetryAt) return
        val tage = prefs.lesen("intervall")?.toLongOrNull()?.takeIf { it in listOf(1L, 7L, 30L) } ?: return
        val zuletzt = prefs.lesen("autoErfolg")?.toLongOrNull() ?: 0L
        if (System.currentTimeMillis() - zuletzt < tage * 86_400_000L) return
        val uri = prefs.lesen("ordner")?.let(Uri::parse) ?: return
        if (!resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }) return
        if (!automatikBedingungen()) return
        automaticRetryAt = android.os.SystemClock.elapsedRealtime() + 15 * 60_000
        exportieren(uri, automatisch = true)
    }

    private fun automatikBedingungen(): Boolean {
        if (prefs.lesen("wlan") == "1") {
            val netz = app.getSystemService(ConnectivityManager::class.java)
            if (netz.getNetworkCapabilities(netz.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) return false
        }
        if (prefs.lesen("laden") == "1") {
            val akku = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if ((akku?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) == 0) return false
        }
        return true
    }

    private fun dateiname(): String {
        val zeit = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        return "DokumentenPilot-$zeit-${UUID.randomUUID().toString().take(8)}.dpbackup"
    }

    private fun exportieren(basis: Uri, automatisch: Boolean) {
        val code = prefs.lesen("schluessel") ?: return
        arbeiten(app.getString(R.string.backup_writing), { pruefen ->
            var neu: Uri? = null
            try {
                val statusPruefen: (Int, Int) -> Unit = { erledigt, gesamt ->
                    pruefen(erledigt, gesamt)
                    if (automatisch && !automatikBedingungen()) throw InterruptedIOException()
                }
                statusPruefen(0, 0)
                val ziel = if (automatisch) {
                    val ordner = DocumentsContract.buildDocumentUriUsingTree(basis, DocumentsContract.getTreeDocumentId(basis))
                    checkNotNull(DocumentsContract.createDocument(resolver, ordner, "application/octet-stream", dateiname()))
                } else basis
                neu = ziel
                val sha = MessageDigest.getInstance("SHA-256")
                var groesse = 0L
                val aus = checkNotNull(resolver.openOutputStream(ziel, "w"))
                DigestOutputStream(aus, sha).use { digest ->
                    val zaehler = object : FilterOutputStream(digest) {
                        override fun write(b: Int) { out.write(b); groesse++ }
                        override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); groesse += len }
                    }
                    daten.sichern(zaehler, code, pruefen = statusPruefen)
                }
                val kontrolle = MessageDigest.getInstance("SHA-256")
                DigestInputStream(checkNotNull(resolver.openInputStream(ziel)), kontrolle).use { ein ->
                    daten.pruefen(ein, code, statusPruefen)
                }
                check(MessageDigest.isEqual(sha.digest(), kontrolle.digest()))
                val jetzt = System.currentTimeMillis()
                val status = mutableMapOf<String, String?>("erfolg" to "$jetzt|$groesse", "fehler" to null)
                if (automatisch) status["autoErfolg"] = jetzt.toString()
                check(prefs.mehrereSpeichern(status))
                Unit
            } catch (e: Exception) {
                neu?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
                if (e !is InterruptedIOException) runCatching { prefs.speichern("fehler", "1") }
                throw e
            }
        }) { meldung(app.getString(R.string.backup_written)) }
    }

    private fun schluesselEingeben(uri: Uri, vorausgefuellt: String? = null) {
        val feld = EditText(app).apply {
            hint = app.getString(R.string.backup_recovery_key)
            setText(vorausgefuellt)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
        }
        fun pruefen(code: String) {
            if (!entsperrt()) return
            feld.text.clear()
            wiederherstellungsUri = null
            arbeiten(app.getString(R.string.backup_checking), { pruefen ->
                SicherungQuelle.lesen(resolver, uri) { ein, laenge ->
                    var letzterStand = -1
                    val fortschritt = SicherungQuelle.Fortschritt(ein) { bytes ->
                        if (laenge > 0) {
                            val stand = (100.0 * bytes / laenge).toInt().coerceIn(0, 99)
                            if (stand != letzterStand) {
                                letzterStand = stand
                                pruefen(stand, 100)
                            } else pruefen(0, 0)
                        } else pruefen(0, 0)
                    }
                    daten.vorbereiten(fortschritt, code) { geprueft, gesamt ->
                        if (laenge > 0) pruefen(0, 0) else pruefen(geprueft, gesamt)
                    }
                }
            }, ::wiederherstellungsfehler, ::vorschau)
        }
        val transport = schluesselTransport
        val inhalt = LinearLayout(app).apply {
            orientation = LinearLayout.VERTICAL
            addView(feld)
            if (transport != null) {
                addView(button(app.getString(R.string.qr_key_scan)) {
                    transport.codeScannen(R.string.qr_key_scan) { qr ->
                        val code = Sicherungsschluessel.ausQr(qr)
                        if (code == null) meldung(app.getString(R.string.qr_key_invalid))
                        else if (schluesselDialog?.isShowing == true) feld.setText(code)
                        else schluesselEingeben(uri, code)
                    }
                })
                addView(button(app.getString(R.string.qr_key_open)) {
                    app.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }, SCHLUESSEL_LESEN)
                })
            }
        }
        val builder = AlertDialog.Builder(app).setTitle(app.getString(R.string.backup_restore_archive)).setView(inhalt)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(app.getString(R.string.backup_check_file), null)
        if (prefs.vorhanden("schluessel")) {
            builder.setNeutralButton(app.getString(R.string.backup_use_saved_key)) { _, _ ->
                if (!entsperrt()) return@setNeutralButton
                val code = runCatching { prefs.lesen("schluessel") }.getOrNull()
                if (code.isNullOrBlank()) meldung("Der gespeicherte Schlüssel ist nicht verfügbar. Gib den Schlüssel dieser Sicherung ein.")
                else pruefen(code)
            }
        }
        val fenster = builder.create()
        fenster.setOnDismissListener {
            feld.text.clear()
            schluesselDialog = null
            // Locking dismisses all secure dialogs. Keep only the URI for the next unlock.
            if (entsperrt() && !app.isChangingConfigurations) wiederherstellungsUri = null
        }
        schluesselDialog = fenster
        anzeigen(fenster)
        fenster.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            val code = feld.text.toString()
            if (code.isBlank()) {
                feld.error = app.getString(R.string.backup_restore_key_required)
            } else {
                fenster.dismiss()
                pruefen(code)
            }
        }
    }

    private fun wiederherstellungsfehler(fehler: Throwable): String = when (fehler) {
        is InterruptedIOException -> app.getString(R.string.backup_restore_canceled)
        is SicherungQuelle.ZugriffFehler ->
            "Die Sicherungsdatei konnte nicht gelesen werden. Wähle die Datei erneut und prüfe den Speicheranbieter."
        is ArchivSicherung.ZielSchluesselFehler ->
            "Der lokale Archivschlüssel konnte nicht geöffnet oder eingerichtet werden. Entsperre die App erneut."
        is SicherungFormat.Fehler -> when (fehler.problem) {
            SicherungFormat.Problem.SCHLUESSELFORMAT -> app.getString(R.string.backup_restore_invalid_key)
            SicherungFormat.Problem.DATEIFORMAT -> app.getString(R.string.backup_restore_invalid_file)
            SicherungFormat.Problem.ERSTER_NACHWEIS ->
                app.getString(R.string.backup_restore_bad_proof)
            SicherungFormat.Problem.INTEGRITAET -> app.getString(R.string.backup_restore_corrupt)
        }
        is java.io.EOFException -> app.getString(R.string.backup_restore_incomplete)
        else -> if (generateSequence(fehler) { it.cause }.any {
                it is android.system.ErrnoException && it.errno == android.system.OsConstants.ENOSPC
            }) app.getString(R.string.backup_restore_no_space)
            else "Wiederherstellung fehlgeschlagen. Prüfe die Sicherungsdatei und den freien Gerätespeicher."
    }

    private fun vorschau(neu: ArchivSicherung.Plan) {
        plan = neu
        val fenster = AlertDialog.Builder(app).setTitle(app.getString(R.string.backup_confirm_restore))
            .setMessage("${neu.neu.size} neue Dokumente und ${neu.neueMappen.size} Mappen werden hinzugefügt. " +
                "${neu.duplikate} Dokumente sind bereits vorhanden. Bestehende Dokumente behalten Titel, Notizen und Kategorien.")
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(app.getString(R.string.backup_add_to_archive)) { _, _ ->
                plan = null
                if (!entsperrt()) { neu.close(); return@setPositiveButton }
                arbeiten(app.getString(R.string.backup_restoring), { pruefen ->
                    neu.use { daten.uebernehmen(it, pruefen) { pruefen(0, 0) } }
                }, ::wiederherstellungsfehler) {
                    aktualisieren()
                    meldung("${neu.neu.size} Dokumente wiederhergestellt. ${neu.duplikate} vorhandene Dokumente wurden wiederverwendet.")
                }
            }.create()
        fenster.setOnDismissListener {
            if (plan === neu) {
                plan = null
                worker.execute { neu.close() }
            }
        }
        fenster.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        anzeigen(fenster)
    }

    private fun <T> arbeiten(
        titel: String,
        aktion: ((Int, Int) -> Unit) -> T,
        fehlertext: ((Throwable) -> String)? = null,
        fertig: (T) -> Unit
    ) {
        if (!entsperrt() || lauf != null) return
        val abbruch = AtomicBoolean()
        lauf = abbruch
        val balken = ProgressBar(app, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true }
        val fenster = AlertDialog.Builder(app).setTitle(titel).setView(balken).setCancelable(false)
            .setNegativeButton(R.string.settings_cancel, null).create()
        fenster.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        anzeigen(fenster)
        fenster.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            abbruch.set(true)
            it.isEnabled = false
        }
        worker.execute {
            val result = runCatching {
                aktion { erledigt, gesamt ->
                    if (abbruch.get()) throw InterruptedIOException()
                    if (gesamt > 0) app.runOnUiThread {
                        balken.isIndeterminate = false
                        balken.max = gesamt
                        balken.progress = erledigt
                    }
                }
            }
            app.runOnUiThread {
                lauf = null
                fenster.dismiss()
                val vorbereitet = result.getOrNull() as? ArchivSicherung.Plan
                if (!entsperrt() || abbruch.get() && vorbereitet != null) {
                    vorbereitet?.let { worker.execute { it.close() } }
                    if (entsperrt()) meldung(app.getString(R.string.backup_finished))
                } else result.fold(fertig) {
                    meldung(fehlertext?.invoke(it) ?: if (it is InterruptedIOException) app.getString(R.string.backup_canceled)
                    else "Datensicherung fehlgeschlagen. Prüfe den Speicherzugriff und den freien Speicherplatz.")
                }
            }
        }
    }

    fun unterbrechen() { lauf?.set(true) }

    companion object {
        private const val SCHLUESSEL_SCHREIBEN = 6913
        private const val SCHLUESSEL_LESEN = 6914
        private const val MANUELL = 6910
        private const val AUTOMATISCH = 6911
        private const val WIEDERHERSTELLEN = 6912
    }
}
