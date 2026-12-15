package de.dokumentenpilot.app

import android.app.KeyguardManager
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AnmeldungEmailPraxisTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun zeitgesteuerteSperreNachRotation() {
        pruefgeraet()
        val vorher = AppSperre.anmeldung(context)
        val start = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(start)
        try {
            warte("credential before timeout test") { credentialSichtbar() }
            pinEingeben()
            warte("archive visible") { hatText(activity, R.string.home_archive_total, true) }
            assertTrue(AppSperre.speichern(context, vorher.copy(automatisch = false, minuten = 1)))
            shell("input keyevent KEYCODE_HOME")
            SystemClock.sleep(1_000)
            shell("am start -n ${context.packageName}/.MainActivity")
            warte("archive available before timeout") { hatText(activity, R.string.home_archive_total, true) }
            instrumentation.runOnMainSync {
                activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
            warte("landscape without recreation before timeout") {
                var ready = false
                instrumentation.runOnMainSync {
                    ready = !activity.isDestroyed && activity.resources.configuration.orientation ==
                        android.content.res.Configuration.ORIENTATION_LANDSCAPE
                }
                ready
            }
            shell("input keyevent KEYCODE_HOME")
            SystemClock.sleep(62_000)
            shell("am start -n ${context.packageName}/.MainActivity")
            warte("locked after timeout") { !hatText(activity, R.string.home_archive_total, true) }
            assertFalse(credentialSichtbar())
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            AppSperre.speichern(context, vorher)
        }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun prozessverlustVorbereiten() {
        pruefgeraet()
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        warte("credential before process loss") { credentialSichtbar() }
        pinEingeben()
        warte("archive unlocked before process loss") { hatText(activity, R.string.home_archive_total, true) }
        assertTrue(AppSperre.speichern(context, AppSperre.Anmeldung(automatisch = false)))
        instrumentation.sendStatus(2, android.os.Bundle().apply {
            putString("stream", "\nDP_PROCESS_BEFORE=${android.os.Process.myPid()}\n")
        })
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun prozessverlustBleibtGesperrt() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("anmeldungPraxis") == "verify")
        val altePid = checkNotNull(args.getString("alterProzess")).toInt()
        assertTrue(altePid != android.os.Process.myPid())
        assertFalse(AppSperre.anmeldung(context).automatisch)
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            assertFalse(hatText(activity, R.string.home_archive_total, true))
            assertFalse(credentialSichtbar())
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            AppSperre.speichern(context, AppSperre.Anmeldung())
        }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun rotationErhaeltSucheUndBeachtetHintergrundsperre() {
        pruefgeraet()
        val vorher = AppSperre.anmeldung(context)
        val start = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(start)
        try {
            warte("credential dialog before rotation test") { credentialSichtbar() }
            pinEingeben()
            warte("archive visible") { hatText(activity, R.string.home_archive_total, true) }
            // An immediate lock on leaving the app must distinguish rotation from backgrounding.
            assertTrue(AppSperre.speichern(context, vorher.copy(automatisch = false, minuten = 0)))
            val suchtext = "Synthetische Suche bei Rotation"
            fun eingabe() = inhalt(activity.window.decorView).filterIsInstance<android.widget.EditText>().firstOrNull()
            instrumentation.runOnMainSync { checkNotNull(eingabe()).setText(suchtext) }

            fun drehen(ausrichtung: Int, erwartet: Int) {
                instrumentation.runOnMainSync { activity.requestedOrientation = ausrichtung }
                warte("actual orientation change without activity recreation") {
                    var gedreht = false
                    instrumentation.runOnMainSync {
                        gedreht = !activity.isDestroyed && activity.resources.configuration.orientation == erwartet
                    }
                    gedreht
                }
            }

            val hoch = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            val quer = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            val portrait = android.content.res.Configuration.ORIENTATION_PORTRAIT
            val landscape = android.content.res.Configuration.ORIENTATION_LANDSCAPE
            repeat(2) {
                drehen(quer, landscape)
                instrumentation.runOnMainSync { assertTrue(eingabe()?.text.toString() == suchtext) }
                drehen(hoch, portrait)
                instrumentation.runOnMainSync { assertTrue(eingabe()?.text.toString() == suchtext) }
            }
            assertFalse(credentialSichtbar())

            shell("input keyevent KEYCODE_HOME")
            warte("background must remove the archive view") {
                !hatText(activity, R.string.home_archive_total, true)
            }
            context.startActivity(start)
            drehen(quer, landscape)
            drehen(hoch, portrait)
            assertFalse(hatText(activity, R.string.home_archive_total, true))
            instrumentation.runOnMainSync { assertTrue(eingabe() == null) }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            AppSperre.speichern(context, vorher)
        }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun archivSucheZeigtFortschrittUndNurAktuelleTiteltreffer() {
        pruefgeraet()
        val katalog = FamilienArchivDaten.indexLesen(context)
        val ordner = java.io.File(context.filesDir, "dokumente")
        val quelle = ordner.resolve(katalog.first().first)
        val zusatz = listOf("Renteninformation Testperson A", "Renteninformation Testperson B",
            "Energieausweis Wohnhaus").map { titel ->
            val id = java.util.UUID.randomUUID().toString() + ".dp"
            quelle.copyTo(ordner.resolve(id))
            id to titel
        }
        FamilienArchivDaten.indexSpeichern(context, katalog + zusatz)
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            warte("credential dialog before archive search") { credentialSichtbar() }
            pinEingeben()
            warte("archive opened before search") { hatText(activity, R.string.home_archive_total, true) }
            fun eingabe() = inhalt(activity.window.decorView).filterIsInstance<android.widget.EditText>().first()
            instrumentation.runOnMainSync {
                eingabe().setText("Renteninformation Testperson")
                eingabe().onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH)
            }
            fun treffer() = inhalt(activity.window.decorView).filterIsInstance<android.widget.ListView>()
                .firstOrNull()?.adapter?.let { adapter ->
                    (0 until adapter.count).map { adapter.getItem(it) }.toSet()
                }.orEmpty()
            warte("two unindexed pension titles found") {
                var bereit = false
                instrumentation.runOnMainSync { bereit = treffer() == zusatz.take(2).toSet() }
                bereit
            }
            instrumentation.runOnMainSync {
                eingabe().setText("Renteninformation")
                eingabe().setText("Kein synthetischer Treffer")
                eingabe().setText("Energieausweis Wohnhaus")
                assertTrue(inhalt(activity.window.decorView).filterIsInstance<android.widget.ProgressBar>().any { it.isShown })
                assertTrue(treffer().isEmpty())
            }
            warte("only the latest search result is visible") {
                var bereit = false
                instrumentation.runOnMainSync {
                    bereit = treffer() == setOf(zusatz.last()) &&
                        inhalt(activity.window.decorView).filterIsInstance<android.widget.ProgressBar>().none { it.isShown }
                }
                bereit
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            FamilienArchivDaten.indexSpeichern(context, katalog)
            zusatz.forEach { ordner.resolve(it.first).delete() }
        }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun renteninformationenInBeidenAssistentenAusVerschluesseltemArchiv() {
        pruefgeraet()
        val katalog = FamilienArchivDaten.indexLesen(context)
        val ordner = java.io.File(context.filesDir, "dokumente")
        val verwaltung = UnterlagenMappen(context)
        val vorher = verwaltung.laden()
        val mappe = verwaltung.neueMappe("Synthetische Rentenmappe")
        val kategorien = ArchivEinstellungen(context, ArchivEinstellungen.KATEGORIEN)
        val belege = listOf("Renteninformation Testperson A.pdf", "Renteninformation Testperson B.pdf").mapIndexed { i, titel ->
            val id = java.util.UUID.randomUUID().toString() + ".dp"
            ordner.resolve(katalog.first().first).copyTo(ordner.resolve(id))
            assertTrue(kategorien.speichern(id, if (i == 0) "Allgemein" else "Synthetische Rentenkategorie"))
            id to titel
        }
        val idMitOcr = belege.first().first
        val key = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            .getKey(FamilienArchivDaten.SCHLUESSEL, null) as javax.crypto.SecretKey
        OcrIndexBestand.speichern(context, idMitOcr,
            "Ihre Renteninformation\nFür eine Beratung benötigen wir folgende Unterlagen.", key) {}
        val archiv = katalog + belege
        FamilienArchivDaten.indexSpeichern(context, archiv)
        verwaltung.speichern(vorher + mappe)
        try {
            val ergebnis = checkNotNull(Anforderungsschreiben.zuordnen(context, mappe.id, "", "Renteninformation") {})
            val ids = belege.map { it.first }.toSet()
            assertTrue(ergebnis.manuelleNachweise.values.flatten().toSet() == ids)
            assertTrue(verwaltung.laden().single { it.id == mappe.id }.dokumentIds.toSet() == ids)
            assertTrue(FamilienArchivDaten.indexLesen(context) == archiv)
            val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                warte("credential dialog before pension search") { credentialSichtbar() }
                pinEingeben()
                warte("archive opened before pension search") { hatText(activity, R.string.home_archive_total, true) }
                warte("assistants menu") { dialogKnopf(activity, R.string.menu_assistants) }
                warte("document assistant") { sichtbareAnsicht {
                    if (it !is android.widget.TextView || it.text.toString() != activity.getString(R.string.home_assistant)) false
                    else (it.parent as? android.widget.ListView)?.let { liste ->
                        val position = liste.getPositionForView(it)
                        position >= 0 && liste.performItemClick(it, position, liste.getItemIdAtPosition(position))
                    } == true
                } }
                warte("enter general pension request") { sichtbareAnsicht {
                    if (it !is android.widget.EditText) false else {
                        it.setText("Renteninformationen")
                        true
                    }
                } }
                warte("start pension search") { dialogKnopf(activity, R.string.ui_text_064) }
                warte("open pension results") { dialogKnopf(activity, R.string.assistant_open_results) }
                warte("both pension documents in result summary") { sichtbareAnsicht {
                    it is android.widget.TextView && belege.all { beleg -> beleg.second in it.text }
                } }
            } finally { instrumentation.runOnMainSync { activity.finish() } }
        } finally {
            verwaltung.speichern(vorher)
            FamilienArchivDaten.indexSpeichern(context, katalog)
            OcrHintergrundDienst.ocrDatei(context, idMitOcr).delete()
            belege.forEach { (id, _) ->
                kategorien.speichern(id, null)
                ordner.resolve(id).delete()
            }
        }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun hintergrundMenueZeigtDreiGetrennteSchalterUndDauern() {
        pruefgeraet()
        val prefs = context.getSharedPreferences(ArchivEinstellungen.NAMEN, 0)
        val altePeers = prefs.getStringSet("weitere_peers", null)?.toSet()
        val vertrauen = FamilienGeraeteVertrauen(context)
        val rechte = FamilienHintergrundRechte(context)
        val peers = (1..3).map { FamilienGeraeteIdentitaet.nurTransporttest().fingerprint }
        val dauer = listOf(FamilienFreigabedauer.STUNDE, FamilienFreigabedauer.STUNDEN_4, FamilienFreigabedauer.AUS)
        for ((i, peer) in peers.withIndex()) {
            assertTrue(vertrauen.weiteresGeraetBestaetigen(peer))
            assertTrue(vertrauen.geraeteNameSpeichern(peer, "Synthetisches Familienmitglied ${i + 1}"))
            assertTrue(rechte.speichern(peer, dauer[i]))
        }
        val localeManager = if (android.os.Build.VERSION.SDK_INT >= 33)
            context.getSystemService(android.app.LocaleManager::class.java) else null
        val previousLocales = localeManager?.applicationLocales
        try {
            localeManager?.applicationLocales = android.os.LocaleList.forLanguageTags("en")
            val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                warte("credential before background access overview") { credentialSichtbar() }
                pinEingeben()
                warte("archive opened before family menu") { hatText(activity, R.string.home_archive_total, true) }
                warte("open app menu") { sichtbareAnsicht {
                    it.isClickable && it.contentDescription == activity.getString(R.string.home_menu) && it.performClick()
                } }
                warte("open family menu") { sichtbareAnsicht {
                    it is android.widget.Button && activity.getString(R.string.family_sharing_title) in it.text && it.performClick()
                } }
                if (localeManager != null) {
                    assertEquals("Settings and security", activity.getString(R.string.family_security))
                    warte("English family title on screen") { hatText(activity, R.string.family_home, false) }
                }
                fun oeffnen() {
                    warte("family security settings") { sichtbareAnsicht {
                        it is android.widget.TextView && it.text.toString().endsWith(activity.getString(R.string.family_security)) &&
                            (it.parent as? android.view.View)?.performClick() == true
                    } }
                    warte("background access menu item") { sichtbareAnsicht {
                        if (it !is android.widget.TextView || it.text.toString() != activity.getString(R.string.family_background_access)) false
                        else (it.parent as? android.widget.ListView)?.let { liste ->
                            val position = liste.getPositionForView(it)
                            position >= 0 && liste.performItemClick(it, position, liste.getItemIdAtPosition(position))
                        } == true
                    } }
                }
                fun pruefen() {
                    warte("three disabled switches and disabled stop button") { sichtbareAnsicht { ansicht ->
                        if (ansicht !is android.widget.Button || ansicht.text != activity.getString(R.string.family_stop_background) ||
                            ansicht.isEnabled) false else {
                            val inhalt = fensterInhalte().toList()
                            val schalter = inhalt.filterIsInstance<android.widget.Switch>().filter {
                                (1..3).any { member ->
                                    it.contentDescription == activity.getString(R.string.family_background_for,
                                        "Synthetisches Familienmitglied $member")
                                }
                            }
                            schalter.size == 3 && schalter.none { it.isChecked } &&
                                inhalt.filterIsInstance<android.widget.Button>().map { it.text.toString() }
                                    .containsAll(listOf(R.string.family_duration_hour, R.string.family_duration_four, R.string.ocr_background_30)
                                        .map { activity.getString(R.string.family_access_duration, activity.getString(it)) }) &&
                                inhalt.filterIsInstance<android.widget.TextView>().none { text ->
                                    peers.any { it in text.text }
                                }
                        }
                    } }
                }
                oeffnen()
                pruefen()
                instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                oeffnen()
                pruefen()
            } finally { instrumentation.runOnMainSync { activity.finish() } }
        } finally {
            if (previousLocales != null) localeManager?.applicationLocales = previousLocales
            for (peer in peers) {
                context.getSharedPreferences("familien_hintergrund_v1", 0).edit().remove(peer).commit()
                vertrauen.geraeteNameSpeichern(peer, "")
            }
            val editor = prefs.edit()
            if (altePeers == null) editor.remove("weitere_peers") else editor.putStringSet("weitere_peers", altePeers)
            editor.commit()
        }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun familienarchivOeffnetDirektUndZeigtOfflineZusammenfassung() {
        pruefgeraet()
        val trust = FamilienGeraeteVertrauen(context)
        val peer = FamilienGeraeteIdentitaet.nurTransporttest().fingerprint
        val prefs = context.getSharedPreferences(ArchivEinstellungen.NAMEN, 0)
        val vorher = prefs.getStringSet("weitere_peers", null)?.toSet()
        val bestand = FamilienSynchronbestand(context)
        val name = "Synthetische Freigabeperson"
        val titel = "Synthetischer Offline-Beleg"
        try {
            assertTrue(trust.weiteresGeraetBestaetigen(peer))
            assertTrue(trust.geraeteNameSpeichern(peer, name))
            assertTrue(bestand.speichern(peer, listOf(FamilienArchivAustausch.Eintrag(
                "${java.util.UUID.randomUUID()}.dp", titel, false, false,
                quellKategorie = "Synthetische Kategorie", mappen = listOf("Synthetische Mappe"))), emptyList()))
            val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                warte("credential before incoming shares") { credentialSichtbar() }
                pinEingeben()
                warte("archive opened before incoming shares") { hatText(activity, R.string.home_archive_total, true) }
                instrumentation.runOnMainSync {
                    MainActivity::class.java.getDeclaredMethod("einstellungenAnzeigen")
                        .apply { isAccessible = true }.invoke(activity)
                }
                warte("settings remain available") { sichtbareAnsicht {
                    it is android.widget.Button && it.text.toString() == activity.getString(R.string.ocr_settings)
                } }
                assertFalse(sichtbareAnsicht {
                    it is android.widget.TextView && it.text.contains("Verbindungsdiagnose")
                })
                instrumentation.runOnMainSync {
                    MainActivity::class.java.getDeclaredMethod("familienGeteiltAnzeigen")
                        .apply { isAccessible = true }.invoke(activity)
                }
                warte("offline counts before a successful connection") { sichtbareAnsicht {
                    it is android.widget.TextView && it.text.contains("Dokumente 1 · Kategorien 1 · Mappen 1")
                } }
                assertTrue(sichtbareAnsicht { it is android.widget.TextView && it.text.toString() == name })
                assertFalse(sichtbareAnsicht { it is android.widget.TextView && it.text.contains(titel) })
                fun zumTestPeer(view: android.view.View): Boolean =
                    (view.parent as? android.view.ViewGroup)?.let { karte ->
                        inhalt(karte).filterIsInstance<android.widget.TextView>()
                            .any { it.text.toString() == name }
                    } == true
                warte("direct archive action without mode dialog") { sichtbareAnsicht {
                    if (it !is android.widget.Button || it.text.toString() != activity.getString(R.string.family_open_archive) || !zumTestPeer(it)) false
                    else {
                        it.performClick()
                        assertTrue(fensterInhalte().filterIsInstance<android.widget.TextView>()
                            .any { ansicht -> ansicht.text.toString() == "Archiv wird geöffnet …" })
                        true
                    }
                } }
                assertFalse(sichtbareAnsicht {
                    it is android.widget.TextView && it.text.toString() == "Archiv mit Löschanfragen und Einreichen öffnen"
                })
                warte("cached catalogue remains available during the connection attempt") { sichtbareAnsicht {
                    it is android.widget.Button && it.text.toString() == activity.getString(R.string.family_view_last_snapshot) && zumTestPeer(it) && it.performClick()
                } }
                warte("cached title remains in its details") { sichtbareAnsicht {
                    it is android.widget.TextView && it.text.contains(titel)
                } }
            } finally { instrumentation.runOnMainSync { activity.finish() } }
        } finally {
            bestand.entfernen(peer)
            trust.geraeteNameSpeichern(peer, "")
            prefs.edit().apply {
                if (vorher == null) remove("weitere_peers") else putStringSet("weitere_peers", vorher)
            }.commit()
        }
    }

    @Test fun ausgehendeFreigabenZeigenEindeutigeDokumenteUndBehaltenDenSuchzustand() {
        pruefgeraet()
        val katalog = FamilienArchivDaten.indexLesen(context)
        val ordner = java.io.File(context.filesDir, "dokumente")
        val belege = listOf("Synthetischer Freigabebeleg.pdf", "Synthetisch ausgeschlossen.pdf").map { titel ->
            val id = "${java.util.UUID.randomUUID()}.dp"
            ordner.resolve(katalog.first().first).copyTo(ordner.resolve(id))
            id to titel
        }
        val id = belege.first().first
        val privat = belege.last().first
        val name = "Alpha Synthetisches Familienmitglied"
        val peer = FamilienGeraeteIdentitaet.nurTransporttest().fingerprint
        val zweiterPeer = FamilienGeraeteIdentitaet.nurTransporttest().fingerprint
        val owner = FamilienGeraeteIdentitaet.laden().fingerprint
        val vertrauen = FamilienGeraeteVertrauen(context)
        val store = FamilienArchivFreigaben(context)
        val prefs = context.getSharedPreferences(ArchivEinstellungen.NAMEN, 0)
        val vorher = prefs.getStringSet("weitere_peers", null)?.toSet()
        FamilienArchivDaten.indexSpeichern(context, katalog + belege)
        try {
            assertTrue(vertrauen.weiteresGeraetBestaetigen(peer))
            assertTrue(vertrauen.geraeteNameSpeichern(peer, name))
            assertTrue(vertrauen.weiteresGeraetBestaetigen(zweiterPeer))
            assertTrue(vertrauen.geraeteNameSpeichern(zweiterPeer, "Beta Synthetisches Familienmitglied"))
            val docs = belege.map { FamilienBerechtigungen.Dokument(it.first, owner, "Allgemein") }
            val ansehen = FamilienBerechtigungen.Aktion.ANSEHEN
            val regeln = listOf(
                FamilienBerechtigungen.Freigabe(peer, FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV, "",
                    setOf(ansehen), setOf(id, privat), archivEigentuemerId = owner),
                FamilienBerechtigungen.Freigabe(peer, FamilienBerechtigungen.Bereich.DOKUMENT, id,
                    setOf(ansehen, FamilienBerechtigungen.Aktion.UEBERNEHMEN), archivEigentuemerId = owner)
            )
            assertTrue(store.speichern(owner, peer, FamilienArchivFreigaben.Regeln(regeln, setOf(privat)), docs))
            val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                warte("credential before outgoing shares") { credentialSichtbar() }
                pinEingeben()
                warte("archive opened before outgoing shares") { hatText(activity, R.string.home_archive_total, true) }
                instrumentation.runOnMainSync {
                    MainActivity::class.java.getDeclaredMethod("familienFreigabenZentral",
                        FamilienFreigabeAnzeige.Navigation::class.java).apply { isAccessible = true }
                        .invoke(activity, FamilienFreigabeAnzeige.Navigation())
                }
                warte("named member card opens") { sichtbareAnsicht {
                    it is android.widget.Button && it.text.toString() == name && it.performClick()
                } }
                fun knopfMit(res: Int, anzahl: Int) = sichtbareAnsicht {
                    it is android.widget.Button && it.text.toString().endsWith(activity.getString(res, anzahl)) && it.performClick()
                }
                warte("two rules are grouped") { knopfMit(R.string.family_rule_count, 2) }
                warte("overlap counts as only one accessible document") { knopfMit(R.string.family_access_count, 1) }
                warte("select all documents") { sichtbareAnsicht {
                    if (it is android.widget.Spinner && it.contentDescription == activity.getString(R.string.family_access_grouping)) {
                        it.setSelection(2)
                        true
                    } else false
                } }
                warte("enter title fragment") { sichtbareAnsicht {
                    if (it is android.widget.EditText && it.hint == activity.getString(R.string.family_access_search)) {
                        it.setText("Freigabebeleg")
                        true
                    } else false
                } }
                warte("accessible row exposes existing management menu") { sichtbareAnsicht {
                    it.contentDescription == activity.getString(R.string.document_actions_for, belege.first().second) &&
                        it.performClick()
                } }
                warte("select effective permissions in document menu") {
                    var geklickt = false
                    instrumentation.runOnMainSync {
                        val eintrag = android.view.inspector.WindowInspector.getGlobalWindowViews()
                            .asSequence().flatMap(::inhalt).filterIsInstance<android.widget.TextView>()
                            .firstOrNull { it.isShown && it.text.toString() == activity.getString(R.string.family_effective_rights) }
                        if (eintrag != null) {
                            var zeile: android.view.View = eintrag
                            while (zeile.parent is android.view.View && zeile.parent !is android.widget.ListView) {
                                zeile = zeile.parent as android.view.View
                            }
                            val liste = zeile.parent as? android.widget.ListView
                            if (liste != null) {
                                val position = liste.getPositionForView(zeile)
                                geklickt = position >= 0 && liste.performItemClick(zeile, position, liste.getItemIdAtPosition(position))
                            }
                        }
                    }
                    geklickt
                }
                warte("effective permissions dialog opened") { sichtbareAnsicht {
                    it is android.widget.TextView && it.id == android.R.id.message &&
                        it.text.contains("Ins eigene Archiv übernehmen")
                } }
                warte("return to the accessible documents") { dialogKnopf(activity, R.string.ui_text_002) }
                warte("search restored") { sichtbareAnsicht {
                    it is android.widget.EditText && it.text.toString() == "Freigabebeleg"
                } }
                assertTrue(store.lesen(owner, peer)?.freigaben == regeln)
            } finally { instrumentation.runOnMainSync { activity.finish() } }
        } finally {
            listOf(peer, zweiterPeer).forEach {
                store.entfernen(it)
                vertrauen.geraeteNameSpeichern(it, "")
            }
            prefs.edit().apply {
                if (vorher == null) remove("weitere_peers") else putStringSet("weitere_peers", vorher)
            }.commit()
            FamilienArchivDaten.indexSpeichern(context, katalog)
            belege.forEach { ordner.resolve(it.first).delete() }
        }
    }

    @Test fun automatischeGeraeteanmeldungUndRueckkehrAusAndererApp() {
        pruefgeraet()
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            warte("credential dialog appears automatically") { credentialSichtbar() }
            pinEingeben()
            warte("archive opened after successful credential") { hatText(activity, R.string.home_archive_total, true) }
            val wurzel = activity.findViewById<android.view.View>(android.R.id.content)
            val archiv = wurzel as android.view.ViewGroup
            val inhalt = archiv.getChildAt(0)
            shell("input keyevent KEYCODE_HOME")
            shell("am start -a android.settings.SETTINGS")
            warte("main activity no longer focused") { !activity.hasWindowFocus() }
            shell("am start -n de.dokumentenpilot.app/.MainActivity")
            warte("archive resumed") { activity.hasWindowFocus() }
            instrumentation.runOnMainSync {
                assertTrue(archiv.getChildAt(0) === inhalt)
            }

        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun geteiltePdfKannOhneTextGespeichertUndAlsDuplikatGesteuertWerden() {
        pruefgeraet()
        val titel = "Synthetischer geteilter Scan.pdf"
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            warte("credential dialog appears before PDF share") { credentialSichtbar() }
            pinEingeben()
            warte("archive is unlocked before PDF share") { hatText(activity, R.string.home_archive_total, true) }
            val uri = android.net.Uri.parse("content://de.dokumentenpilot.app.test.synthetischer-import/pdf")
            fun teilenUndAblageAnfragen() {
                context.startActivity(Intent(context, MainActivity::class.java)
                    .setAction(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                warte("PDF confirmation dialog visible") { dialogKnopf(activity, R.string.external_import_save) }
            }
            fun archivIds() = FamilienArchivDaten.indexLesen(context).filter { it.second == titel }.map { it.first }.toSet()
            teilenUndAblageAnfragen()
            warte("PDF stored") { archivIds().size == 1 }
            warte("first import completed") { dialogKnopf(activity, android.R.string.ok) }
            val ersteIds = archivIds()
            teilenUndAblageAnfragen()
            warte("reject exact duplicate") { dialogKnopf(activity, R.string.duplicate_no) }
            warte("duplicate rejection completed") { dialogKnopf(activity, android.R.string.ok) }
            assertTrue(archivIds() == ersteIds)
            teilenUndAblageAnfragen()
            warte("allow exact duplicate") { dialogKnopf(activity, R.string.duplicate_yes) }
            warte("duplicate stored separately") { archivIds().size == 2 && archivIds().containsAll(ersteIds) }
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun zentralesImportmenueZeigtNurVierDokumentquellen() {
        pruefgeraet()
        val mengen = listOf(0, 1, 2, 5)
        val erwartungen = mapOf(
            "de" to listOf("Dokumente", "Dokument", "Dokumente", "Dokumente"),
            "en" to listOf("documents", "document", "documents", "documents"),
            "es" to listOf("documentos", "documento", "documentos", "documentos"),
            "fr" to listOf("document", "document", "documents", "documents"),
            "tr" to listOf("belge", "belge", "belge", "belge"),
            "pl" to listOf("dokumentów", "dokument", "dokumenty", "dokumentów"),
            "ru" to listOf("документов", "документ", "документа", "документов"),
            "uk" to listOf("документів", "документ", "документи", "документів"),
            "ar" to listOf("مستند", "مستند", "مستندان", "مستندات")
        )
        for ((sprache, woerter) in erwartungen) {
            val konfiguration = android.content.res.Configuration(context.resources.configuration).apply {
                setLocale(java.util.Locale.forLanguageTag(sprache))
            }
            val ressourcen = context.createConfigurationContext(konfiguration).resources
            for ((anzahl, wort) in mengen.zip(woerter)) {
                val angezeigt = ressourcen.getQuantityString(R.plurals.archive_document_count, anzahl, anzahl)
                    .map { zeichen -> zeichen.digitToIntOrNull()?.digitToChar() ?: zeichen }
                    .joinToString("")
                org.junit.Assert.assertEquals(sprache, "$anzahl $wort", angezeigt)
            }
        }
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            warte("credential dialog for central import") { credentialSichtbar() }
            pinEingeben()
            warte("archive opened") { hatText(activity, R.string.home_archive_total, true) }
            instrumentation.runOnMainSync {
                org.junit.Assert.assertEquals("de.dokumentenpilot.app", activity.packageName)
                assertTrue(FamilienLizenz.erlaubt(activity))
                assertFalse(activity.resources.getBoolean(R.bool.dp_testanzeigen))
                assertFalse(activity.resources.getBoolean(R.bool.plus_test_nachweis))
                assertTrue(runCatching {
                    activity.classLoader.loadClass("com.google.android.gms.ads.AdView")
                }.exceptionOrNull() is ClassNotFoundException)

                val elemente = inhalt(activity.window.decorView).toList()
                val suche = elemente.filterIsInstance<android.widget.EditText>().single()
                val kategorienScroll = elemente.filterIsInstance<android.widget.ScrollView>().single()
                val startseitenLayout = kategorienScroll.parent
                org.junit.Assert.assertSame(startseitenLayout, (suche.parent as android.view.View).parent)
                val texte = elemente.filterIsInstance<android.widget.TextView>()
                for (id in listOf(R.string.home_categories, R.string.import_add, R.string.home_folders)) {
                    val text = texte.single { it.text.toString() == activity.getString(id) }
                    org.junit.Assert.assertSame(startseitenLayout, text.parent)
                }
                assertFalse(texte.any { it.text.toString() == activity.getString(R.string.family_plus_title) })
                val nullDokumente = activity.resources.getQuantityString(R.plurals.archive_document_count, 0, 0)
                assertTrue("Kategoriekacheln zeigen den lokalisierten Zähler", texte.any { it.text == nullDokumente })
            }
            warte("central import button") { dialogKnopf(activity, R.string.import_add) }
            warte("four import sources") {
                var sichtbar = false
                instrumentation.runOnMainSync {
                    val knoepfe = fensterInhalte().filterIsInstance<android.widget.Button>()
                        .filter { it.isShown && it.text.contains('\n') }.toList()
                    val quellen = listOf(R.string.import_scan, R.string.import_file, R.string.import_photo, R.string.import_gallery)
                    sichtbar = knoepfe.size == 4 && quellen.all { res -> knoepfe.any { it.text.contains(activity.getString(res)) } }
                }
                sichtbar
            }
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun kategorieloeschenErhaeltDokumentUndMappeBisZurVollstaendigenBestaetigung() {
        pruefgeraet()
        val katalog = FamilienArchivDaten.indexLesen(context)
        val id = java.util.UUID.randomUUID().toString() + ".dp"
        val titel = "Synthetische Löschprobe.pdf"
        val nurMappe = java.util.UUID.randomUUID().toString() + ".dp"
        val beiAndererMappe = java.util.UUID.randomUUID().toString() + ".dp"
        val archivOhneKategorie = java.util.UUID.randomUUID().toString() + ".dp"
        val ordner = java.io.File(context.filesDir, "dokumente")
        val datei = ordner.resolve(id)
        ordner.resolve(katalog.first().first).copyTo(datei)
        listOf(nurMappe, beiAndererMappe, archivOhneKategorie).forEach {
            ordner.resolve(katalog.first().first).copyTo(ordner.resolve(it))
        }
        val kategorien = ArchivEinstellungen(context, ArchivEinstellungen.KATEGORIEN)
        val mappen = UnterlagenMappen(context)
        val vorher = mappen.laden()
        val erste = mappen.neueMappe("Erste synthetische Mappe").apply {
            dokumentIds.addAll(listOf(id, id, java.util.UUID.randomUUID().toString() + ".dp"))
        }
        val punkt = UnterlagenAnforderung("Synthetischer Nachweis", 1, false)
        val zweite = mappen.neueMappe("Zweite synthetische Mappe").apply {
            punktSpeichern(punkt, 0)
            nachweisHinzufuegen(punkt.schluessel, id)
        }
        val dritte = mappen.neueMappe("Mappe mit internem Scan").apply {
            dokumentIds.addAll(listOf(nurMappe, beiAndererMappe, archivOhneKategorie))
        }
        val vierte = mappen.neueMappe("Weitere synthetische Mappe").apply { dokumentIds.add(beiAndererMappe) }
        mappen.speichern(vorher + listOf(erste, zweite, dritte, vierte))
        FamilienArchivDaten.indexSpeichern(context, katalog + listOf(id to titel,
            nurMappe to "Interner synthetischer Scan.pdf", beiAndererMappe to "Synthetischer Mehrmappenbeleg.pdf",
            archivOhneKategorie to "Synthetischer Archivbeleg ohne Kategorie.pdf"))
        assertTrue(kategorien.speichern(id, "Arbeit"))
        assertTrue(kategorien.speichern(nurMappe, MappenImportRegeln.KATEGORIE))
        assertTrue(kategorien.speichern(beiAndererMappe, MappenImportRegeln.NUR_MAPPE))
        assertTrue(kategorien.speichern(archivOhneKategorie, MappenImportRegeln.OHNE_KATEGORIE))
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            fun archiv(kategorie: String) = instrumentation.runOnMainSync {
                MainActivity::class.java.getDeclaredMethod("dokumentenAnsichtAnzeigen",
                    String::class.java, String::class.java).apply { isAccessible = true }.invoke(activity, kategorie, titel)
            }
            fun text(wert: String) = sichtbareAnsicht { it is android.widget.TextView && it.text.toString().contains(wert) }
            fun loeschen() {
                warte("document actions") { sichtbareAnsicht {
                    it.contentDescription == activity.getString(R.string.document_actions_for, titel) && it.performClick()
                } }
                warte("delete action") { sichtbareAnsicht {
                    if (it !is android.widget.TextView || it.text.toString() != activity.getString(R.string.ui_text_006)) false
                    else (it.parent as? android.widget.ListView)?.let { liste ->
                        val position = liste.getPositionForView(it)
                        position >= 0 && liste.performItemClick(it, position, liste.getItemIdAtPosition(position))
                    } == true
                } }
            }
            warte("device credential") { credentialSichtbar() }
            pinEingeben()
            warte("archive unlocked") { hatText(activity, R.string.home_archive_total, true) }
            archiv("Arbeit")
            loeschen()
            warte("all locations shown") { text(erste.name) && text(zweite.name) }
            warte("category-only default") { sichtbareAnsicht {
                it is android.widget.RadioButton && it.isChecked &&
                    it.text.toString() == activity.getString(R.string.document_remove_category_only)
            } }
            warte("cancel removal") { dialogKnopf(activity, android.R.string.cancel) }
            assertTrue(kategorien.lesen(id) == "Arbeit" && datei.isFile)
            loeschen()
            warte("remove category only") { dialogKnopf(activity, R.string.ui_text_008) }
            warte("category removed") { kategorien.lesen(id) == MappenImportRegeln.OHNE_KATEGORIE }
            assertTrue(FamilienArchivDaten.entschluesseln(context, id).also { it.fill(0) }.isNotEmpty())
            assertTrue(mappen.laden().filter { it.id in setOf(erste.id, zweite.id) }.all {
                it.dokumenteImBestand(FamilienArchivDaten.indexLesen(context)).single().first == id
            })
            instrumentation.runOnMainSync {
                MainActivity::class.java.getDeclaredMethod("dokumentEntfernenDialog",
                    String::class.java, String::class.java, Function0::class.java).apply { isAccessible = true }
                    .invoke(activity, id, erste.id, {})
            }
            warte("folder-only default") { sichtbareAnsicht {
                it is android.widget.RadioButton && it.isChecked &&
                    it.text.toString() == activity.getString(R.string.document_remove_folder_only)
            } }
            warte("unlink only first folder") { dialogKnopf(activity, R.string.ui_text_008) }
            warte("second folder still links the same document") {
                val stand = mappen.laden()
                stand.single { it.id == erste.id }.dokumentIds.none { it == id } &&
                    id in stand.single { it.id == zweite.id }.dokumentIds && datei.isFile
            }
            warte("return to folder overview") { dialogKnopf(activity, R.string.ui_text_002) }
            warte("both counts reflect valid references") {
                text("${erste.name} (0)") && text("${zweite.name} (1)")
            }
            warte("close folder overview") { dialogKnopf(activity, R.string.ui_text_001) }
            archiv("Alle Kategorien")
            loeschen()
            warte("confirm complete deletion") { dialogKnopf(activity, R.string.ui_text_006) }
            warte("document removed everywhere") {
                !datei.exists() && FamilienArchivDaten.indexLesen(context).none { it.first == id } &&
                    mappen.laden().none { id in it.dokumentIds || it.manuelleNachweise.values.any { ids -> id in ids } } &&
                    kategorien.lesen(id) == null
            }
            mappenLoeschdialog(activity, dritte.id)
            warte("folder deletion warns about one deletion and two retained originals") {
                text(activity.getString(R.string.folder_delete_count, 1, 2))
            }
            warte("cancel entire folder deletion") { dialogKnopf(activity, android.R.string.cancel) }
            assertTrue(mappen.laden().any { it.id == dritte.id } && ordner.resolve(nurMappe).isFile)
            warte("leave folder after cancellation") { dialogKnopf(activity, R.string.ui_text_002) }
            warte("close folder list after cancellation") { dialogKnopf(activity, R.string.ui_text_001) }
            mappenLoeschdialog(activity, dritte.id)
            warte("confirm entire folder deletion") { dialogKnopf(activity, R.string.folder_delete_action) }
            warte("only the privately scoped scan is deleted") {
                mappen.laden().none { it.id == dritte.id } && !ordner.resolve(nurMappe).exists() &&
                    FamilienArchivDaten.indexLesen(context).none { it.first == nurMappe } &&
                    kategorien.lesen(nurMappe) == null
            }
            assertTrue(mappen.laden().single { it.id == vierte.id }.dokumentIds == listOf(beiAndererMappe))
            assertTrue(kategorien.lesen(archivOhneKategorie) == MappenImportRegeln.OHNE_KATEGORIE)
            listOf(beiAndererMappe, archivOhneKategorie).forEach { erhalten ->
                assertTrue(FamilienArchivDaten.entschluesseln(context, erhalten).also { it.fill(0) }.isNotEmpty())
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            mappen.speichern(vorher)
            FamilienArchivDaten.indexSpeichern(context, katalog)
            kategorien.speichern(id, null)
            datei.delete()
            listOf(nurMappe, beiAndererMappe, archivOhneKategorie).forEach { fixture ->
                kategorien.speichern(fixture, null)
                ordner.resolve(fixture).delete()
            }
        }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun mappenChecklisteGruppiertNachweiseUndSpeichertEindeutigeTreffer() {
        pruefgeraet()
        val katalog = FamilienArchivDaten.indexLesen(context)
        val erster = checkNotNull(katalog.firstOrNull()).first
        val ordner = java.io.File(context.filesDir, "dokumente")
        fun testDokument(titel: String): Pair<String, String> {
            val id = java.util.UUID.randomUUID().toString() + ".dp"
            ordner.resolve(erster).copyTo(ordner.resolve(id))
            return id to titel
        }
        val zweiter = testDokument("Synthetischer zweiter Nachweis.pdf")
        val steuer = testDokument("Lea Beispiel Steuerbescheid 2024.pdf")
        val weitere = testDokument("Synthetische sonstige Anlage.pdf")
        val titel = "Synthetische Checklistenmappe"
        val punkt = UnterlagenAnforderung("Synthetischer Nachweis", 2, false)
        val anforderung = UnterlagenAnforderung("Steuerbescheid", 1, false, jahr = 2024, namensFilter = "Lea Beispiel")
        val verwaltung = UnterlagenMappen(context)
        val vorher = verwaltung.laden()
        val mappe = verwaltung.neueMappe(titel)
        val neu = listOf(zweiter, steuer, weitere)
        mappe.punktSpeichern(punkt, 0)
        mappe.punktSpeichern(anforderung, 1)
        mappe.nachweisHinzufuegen(punkt.schluessel, erster)
        mappe.nachweisHinzufuegen(punkt.schluessel, zweiter.first)
        mappe.dokumentIds.add(weitere.first)
        FamilienArchivDaten.indexSpeichern(context, katalog + neu)
        verwaltung.speichern((vorher + mappe).toMutableList())
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            fun textSichtbar(wert: String) = sichtbareAnsicht {
                it is android.widget.TextView && it.text.toString() == wert
            }
            fun klicken(wert: String) = sichtbareAnsicht {
                if (it !is android.widget.TextView || !it.text.toString().startsWith(wert)) false
                else if (it.performClick()) true
                else (it.parent as? android.widget.ListView)?.let { liste ->
                    val position = liste.getPositionForView(it)
                    position >= 0 && liste.performItemClick(it, position, liste.getItemIdAtPosition(position))
                } == true
            }
            fun falten(label: Int) = sichtbareAnsicht {
                it.contentDescription == activity.getString(label) && it.performClick()
            }
            warte("credential dialog before folder") { credentialSichtbar() }
            pinEingeben()
            warte("archive opened before folder") { hatText(activity, R.string.home_archive_total, true) }
            warte("open folders") { klicken(activity.getString(R.string.home_folders)) }
            warte("open synthetic folder") { klicken("📁 $titel") }
            warte("grouped title and evidence") {
                textSichtbar(punkt.anzeigeTitel) && textSichtbar(zweiter.second) && !textSichtbar(weitere.second)
            }
            warte("collapse document group") { falten(R.string.checklist_collapse) }
            warte("collapsed group only shows count") {
                textSichtbar(activity.getString(R.string.checklist_document_count, 2, 2)) && !textSichtbar(zweiter.second)
            }
            warte("point add document button") { dialogKnopf(activity, R.string.import_add) }
            warte("archive, scan, file, photo and gallery sources") {
                val quellen = listOf(R.string.import_from_archive, R.string.import_scan, R.string.import_file,
                    R.string.import_photo, R.string.import_gallery)
                quellen.all { res -> sichtbareAnsicht {
                    it is android.widget.Button && it.text.contains(activity.getString(res))
                } }
            }
            warte("return to the checklist") { dialogKnopf(activity, android.R.string.cancel) }
            assertTrue(!textSichtbar(zweiter.second))
            warte("automatic assignment action") { dialogKnopf(activity, R.string.checklist_auto_assemble) }
            warte("unique tax assessment was linked") {
                verwaltung.laden().first { it.id == mappe.id }.manuelleNachweise[anforderung.schluessel] == listOf(steuer.first)
            }
            assertTrue(FamilienArchivDaten.indexLesen(context).toSet() == (katalog + neu).toSet())
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            verwaltung.speichern(vorher)
            FamilienArchivDaten.indexSpeichern(context, katalog)
            neu.forEach { ordner.resolve(it.first).delete() }
        }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun textlosesKamerafotoWirdUeberActivityResultVerschluesseltAbgelegt() {
        pruefgeraet()
        val vorher = FamilienArchivDaten.indexLesen(context).map { it.first }.toSet()
        val kamera = object : android.app.Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): android.app.Instrumentation.ActivityResult? {
                if (intent.action != android.provider.MediaStore.ACTION_IMAGE_CAPTURE) return null
                @Suppress("DEPRECATION")
                val uri = checkNotNull(intent.getParcelableExtra<android.net.Uri>(android.provider.MediaStore.EXTRA_OUTPUT))
                assertTrue(intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
                assertTrue(uri.authority == "${context.packageName}.kamera")
                val bild = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
                try {
                    bild.eraseColor(android.graphics.Color.WHITE)
                    checkNotNull(context.contentResolver.openOutputStream(uri)).use {
                        check(bild.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it))
                    }
                } finally { bild.recycle() }
                return android.app.Instrumentation.ActivityResult(android.app.Activity.RESULT_OK, null)
            }
        }
        instrumentation.addMonitor(kamera)
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            warte("credential before camera") { credentialSichtbar() }
            pinEingeben()
            warte("archive opened before camera") { hatText(activity, R.string.home_archive_total, true) }
            warte("add document") { dialogKnopf(activity, R.string.import_add) }
            warte("photo action") { sichtbareAnsicht {
                it is android.widget.Button && it.text.contains(activity.getString(R.string.import_photo)) && it.performClick()
            } }
            warte("save image without recognized text") { dialogKnopf(activity, R.string.external_import_save) }
            warte("photo committed") { FamilienArchivDaten.indexLesen(context).any { it.first !in vorher } }
            val id = FamilienArchivDaten.indexLesen(context).single { it.first !in vorher }.first
            val datei = java.io.File(context.filesDir, "dokumente/$id")
            assertTrue(datei.inputStream().use { stream -> ByteArray(5).also { stream.read(it) }.toString(Charsets.US_ASCII) } != "%PDF-")
            val klartext = FamilienArchivDaten.entschluesseln(context, id)
            try { assertTrue(klartext.copyOf(5).toString(Charsets.US_ASCII) == "%PDF-") }
            finally { klartext.fill(0) }
            assertTrue(java.io.File(context.cacheDir, "kamera").listFiles().orEmpty().isEmpty())
        } finally {
            instrumentation.removeMonitor(kamera)
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun hochgeladenesSchreibenWartetAufAnalyseUndVerknuepftBeleg() =
        anforderungVerknuepftBeleg(scannen = false)

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun scanErgaenztAnforderungUndChecklistenpunktOhneDoppelteAblage() =
        anforderungVerknuepftBeleg(scannen = true)

    private fun anforderungVerknuepftBeleg(scannen: Boolean) {
        pruefgeraet()
        val katalog = FamilienArchivDaten.indexLesen(context)
        val beleg = java.util.UUID.randomUUID().toString() + ".dp"
        val datei = java.io.File(context.filesDir, "dokumente/$beleg")
        java.io.File(context.filesDir, "dokumente/${katalog.first().first}").copyTo(datei)
        FamilienArchivDaten.indexSpeichern(context, katalog + (beleg to "Entgeltabrechnung 202609.pdf"))
        val picker = object : android.app.Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): android.app.Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_OPEN_DOCUMENT) return null
                val uri = android.net.Uri.parse("content://de.dokumentenpilot.app.test.synthetischer-import/request")
                return android.app.Instrumentation.ActivityResult(android.app.Activity.RESULT_OK,
                    Intent().setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
        }
        if (!scannen) instrumentation.addMonitor(picker)
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val mappen = UnterlagenMappen(context)
        val name = if (scannen) "Synthetische Scan-Abnahme" else "Synthetische Upload-Abnahme"
        val dateiFuerScan = java.io.File(context.cacheDir, "mlkit_docscan_ui_client/request-regression.pdf")
        val nachweisScan = java.io.File(context.cacheDir, "mlkit_docscan_ui_client/proof-regression.pdf")
        fun waehle(res: Int) = sichtbareAnsicht {
            if (it !is android.widget.TextView || it.text.toString() != activity.getString(res)) false
            else (it.parent as? android.widget.ListView)?.let { liste ->
                val position = liste.getPositionForView(it)
                position >= 0 && liste.performItemClick(it, position, liste.getItemIdAtPosition(position))
            } == true
        }
        try {
            warte("credential before request upload") { credentialSichtbar() }
            pinEingeben()
            warte("archive opened before request upload") { hatText(activity, R.string.home_archive_total, true) }
            fun neueAnforderung(mappeName: String) {
                warte("assistant menu") { dialogKnopf(activity, R.string.menu_assistants) }
                warte("assembly source") { waehle(R.string.home_collect) }
                warte("folder name field") { sichtbareAnsicht {
                    if (it is android.widget.EditText) { it.setText(mappeName); true } else false
                } }
                warte("confirm folder") { dialogKnopf(activity, R.string.home_next) }
                warte("three request sources use import buttons") {
                    var bereit = false
                    instrumentation.runOnMainSync {
                        val knoepfe = fensterInhalte().filterIsInstance<android.widget.Button>()
                            .filter { it.isShown && '\n' in it.text }.toList()
                        val quellen = listOf(R.string.request_source_archive, R.string.home_upload_file, R.string.request_source_scan)
                        bereit = knoepfe.size == 3 && knoepfe.zip(quellen).all { (knopf, res) ->
                            activity.getString(res) in knopf.text.toString().substringBefore('\n')
                        }
                    }
                    bereit
                }
            }
            val archivVorAnforderung = FamilienArchivDaten.indexLesen(context)
            neueAnforderung(name)
            if (scannen) {
                val ordnerId = mappen.laden().single { it.name == name }.id
                val uri = android.net.Uri.parse("content://de.dokumentenpilot.app.test.synthetischer-import/request")
                dateiFuerScan.parentFile?.mkdirs()
                checkNotNull(context.contentResolver.openInputStream(uri)).use { quelle ->
                    dateiFuerScan.outputStream().use { quelle.copyTo(it) }
                }
                assertTrue(dialogKnopf(activity, android.R.string.cancel))
                scanErgebnisEinspeisen(activity, ordnerId, true, dateiFuerScan, 1)
            } else warte("choose upload") { sichtbareAnsicht {
                it is android.widget.Button && activity.getString(R.string.home_upload_file) in it.text && it.performClick()
            } }
            warte("analyze request without archiving") { dialogKnopf(activity, R.string.request_analyse) }
            warte("uploaded request linked its September match") {
                mappen.laden().firstOrNull { it.name == name }
                    ?.manuelleNachweise?.get("Gehaltsabrechnungen") == listOf(beleg)
            }
            assertTrue(FamilienArchivDaten.indexLesen(context) == archivVorAnforderung)
            if (!scannen) {
                val mappeId = mappen.laden().single { it.name == name }.id
                warte("request checklist ready") { dialogKnopf(activity, R.string.ui_text_002) }
                warte("close folder list") { dialogKnopf(activity, R.string.ui_text_001) }
                mappenLoeschdialog(activity, mappeId)
                warte("delete generated request folder") { dialogKnopf(activity, R.string.folder_delete_action) }
                warte("generated folder removed") { mappen.laden().none { it.id == mappeId } }
                warte("close folders after deletion") { dialogKnopf(activity, R.string.ui_text_001) }
                val zweiteMappe = "$name Wiederholung"
                neueAnforderung(zweiteMappe)
                warte("upload same document") { sichtbareAnsicht {
                    it is android.widget.Button && activity.getString(R.string.home_upload_file) in it.text && it.performClick()
                } }
                warte("analyze same file again") { dialogKnopf(activity, R.string.request_analyse) }
                // A duplicate dialog would block this assertion.
                warte("repeated upload linked its September match") {
                    mappen.laden().firstOrNull { it.name == zweiteMappe }
                        ?.manuelleNachweise?.get("Gehaltsabrechnungen") == listOf(beleg)
                }
                assertTrue(FamilienArchivDaten.indexLesen(context) == archivVorAnforderung)
            }
            if (scannen) {
                val ordnerId = mappen.laden().single { it.name == name }.id
                val punkt = "Gehaltsabrechnungen"
                val archivVorScan = FamilienArchivDaten.indexLesen(context).map { it.first }.toSet()
                val dokument = android.graphics.pdf.PdfDocument()
                try {
                    repeat(2) { i ->
                        val seite = dokument.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(210, 220, i + 1).create())
                        seite.canvas.drawColor(android.graphics.Color.WHITE)
                        dokument.finishPage(seite)
                    }
                    nachweisScan.outputStream().use(dokument::writeTo)
                } finally { dokument.close() }
                warte("request checklist ready") { sichtbareAnsicht {
                    it is android.widget.Button && it.text.toString() == activity.getString(R.string.checklist_auto_assemble)
                } }
                warte("open checklist import menu") { dialogKnopf(activity, R.string.import_add) }
                warte("same three checklist sources") { sichtbareAnsicht {
                    it is android.widget.Button && activity.getString(R.string.request_source_scan) in it.text
                } }
                assertTrue(dialogKnopf(activity, android.R.string.cancel))
                val archivVorAbbruch = FamilienArchivDaten.indexLesen(context)
                scanErgebnisEinspeisen(activity, ordnerId, false, null, 0, punkt)
                assertTrue(archivVorAbbruch == FamilienArchivDaten.indexLesen(context))
                scanErgebnisEinspeisen(activity, ordnerId, false, nachweisScan, 2, punkt)
                warte("set unique evidence title") { sichtbareAnsicht {
                    if (it is android.widget.EditText && it.hint == activity.getString(R.string.external_import_name)) {
                        it.setText("Synthetischer Mehrseitennachweis")
                        true
                    } else false
                } }
                warte("save textless multipage evidence") { dialogKnopf(activity, R.string.external_import_save) }
                warte("multipage scan linked to the requested point") {
                    dialogKnopf(activity, R.string.duplicate_yes)
                    mappen.laden().single { it.id == ordnerId }.manuelleNachweise[punkt].orEmpty()
                        .any { it !in archivVorScan }
                }
                val nachweisId = mappen.laden().single { it.id == ordnerId }.manuelleNachweise.getValue(punkt)
                    .single { it !in archivVorScan }
                warte("folder-only scope committed") {
                    ArchivEinstellungen(context, ArchivEinstellungen.KATEGORIEN).lesen(nachweisId) ==
                        MappenImportRegeln.NUR_MAPPE
                }
                val klartext = FamilienArchivDaten.entschluesseln(context, nachweisId)
                try { assertTrue(klartext.contentEquals(nachweisScan.readBytes())) } finally { klartext.fill(0) }
                warte("finish import") { dialogKnopf(activity, android.R.string.ok) }
                warte("checklist reopened") { sichtbareAnsicht {
                    it is android.widget.Button && it.text.toString() == activity.getString(R.string.checklist_auto_assemble)
                } }
                val ohneDuplikat = FamilienArchivDaten.indexLesen(context)
                scanErgebnisEinspeisen(activity, ordnerId, false, nachweisScan, 2, punkt)
                warte("save repeated scan") { dialogKnopf(activity, R.string.external_import_save) }
                warte("link already archived scan") { dialogKnopf(activity, R.string.request_use_existing_button) }
                warte("finish repeated import") { dialogKnopf(activity, android.R.string.ok) }
                assertTrue(FamilienArchivDaten.indexLesen(context) == ohneDuplikat)
                warte("leave checklist after repeated scan") { dialogKnopf(activity, R.string.ui_text_002) }
                warte("close folder list before deletion") { dialogKnopf(activity, R.string.ui_text_001) }
                mappenLoeschdialog(activity, ordnerId)
                warte("delete folder with the new scan") { dialogKnopf(activity, R.string.folder_delete_action) }
                warte("exclusive scan and its encrypted file were removed") {
                    mappen.laden().none { it.id == ordnerId } &&
                        FamilienArchivDaten.indexLesen(context).none { it.first == nachweisId } &&
                        !java.io.File(context.filesDir, "dokumente/$nachweisId").exists() &&
                        !OcrHintergrundDienst.ocrDatei(context, nachweisId).exists()
                }
                assertTrue(FamilienArchivDaten.indexLesen(context).any { it.first == beleg })
                warte("close folders after scan deletion") { dialogKnopf(activity, R.string.ui_text_001) }
                val weitereMappe = mappen.neueMappe("Synthetischer erneuter Scan")
                mappen.speichern(mappen.laden() + weitereMappe)
                scanErgebnisEinspeisen(activity, weitereMappe.id, false, nachweisScan, 2)
                warte("reuse the deleted scan title") { sichtbareAnsicht {
                    if (it is android.widget.EditText && it.hint == activity.getString(R.string.external_import_name)) {
                        it.setText("Synthetischer Mehrseitennachweis")
                        true
                    } else false
                } }
                warte("save the identical file after deletion") { dialogKnopf(activity, R.string.external_import_save) }
                // A stale duplicate prompt would block the commit.
                warte("identical file can be archived again") {
                    mappen.laden().single { it.id == weitereMappe.id }.dokumentIds.any { it !in setOf(beleg, nachweisId) }
                }
            }
        } finally {
            if (!scannen) instrumentation.removeMonitor(picker)
            dateiFuerScan.delete()
            nachweisScan.delete()
            instrumentation.runOnMainSync { activity.finish() }
            datei.delete()
            FamilienArchivDaten.indexSpeichern(context, FamilienArchivDaten.indexLesen(context).filter { it.first != beleg })
        }
    }

    private fun mappenLoeschdialog(activity: android.app.Activity, mappeId: String) {
        instrumentation.runOnMainSync {
            MainActivity::class.java.getDeclaredMethod("mappeLoeschdialog", String::class.java)
                .apply { isAccessible = true }.invoke(activity, mappeId)
        }
    }

    private fun scanErgebnisEinspeisen(activity: android.app.Activity, mappe: String, anforderung: Boolean,
                                       datei: java.io.File?, seiten: Int, punkt: String? = null) {
        val ziel = MainActivity::class.java.getDeclaredField("importZiel").apply { isAccessible = true }
        val ersteller = ziel.type.getDeclaredConstructor(String::class.java, String::class.java, String::class.java,
            Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        val empfang = MainActivity::class.java.getDeclaredMethod("onActivityResult",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Intent::class.java).apply { isAccessible = true }
        val daten = datei?.let {
            val typ = com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult::class.java
            val factory = typ.declaredMethods.single { methode ->
                java.lang.reflect.Modifier.isStatic(methode.modifiers) && methode.returnType == typ &&
                    methode.parameterTypes.contentEquals(arrayOf(List::class.java, android.net.Uri::class.java, Int::class.javaPrimitiveType))
            }.apply { isAccessible = true }
            val result = factory.invoke(null, emptyList<android.net.Uri>(), android.net.Uri.fromFile(it), seiten)
                as android.os.Parcelable
            Intent().putExtra("extra_scanning_result", result).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        instrumentation.runOnMainSync {
            val kategorie = if (anforderung) MappenImportRegeln.KATEGORIE else null
            ziel.set(activity, ersteller.newInstance(kategorie, mappe, punkt, anforderung))
            empfang.invoke(activity, 103,
                if (daten == null) android.app.Activity.RESULT_CANCELED else android.app.Activity.RESULT_OK, daten)
        }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun scannerErgebnisWirdVorEntsperrungGesichertUndUeberstehtActivityNeuerstellung() {
        pruefgeraet()
        val anmeldung = AppSperre.Anmeldung(automatisch = false)
        assertTrue(AppSperre.speichern(context, anmeldung))
        val vorher = FamilienArchivDaten.indexLesen(context).map { it.first }.toSet()
        var activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val ziel = MainActivity::class.java.getDeclaredField("importZiel").apply { isAccessible = true }
        val scan = MainActivity::class.java.getDeclaredField("aktiverScan").apply { isAccessible = true }
        val ergebnis = MainActivity::class.java.getDeclaredMethod("onActivityResult",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Intent::class.java).apply { isAccessible = true }
        val ersteller = ziel.type.getDeclaredConstructor(String::class.java, String::class.java, String::class.java,
            Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        val wurzel = java.io.File(context.cacheDir, "mlkit_docscan_ui_client").apply { mkdirs() }
        val testdatei = java.io.File(wurzel, "synthetic-1.pdf")
        val dokument = android.graphics.pdf.PdfDocument()
        try {
            val seite = dokument.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(142, 106, 1).create())
            seite.canvas.drawColor(android.graphics.Color.WHITE)
            dokument.finishPage(seite)
            testdatei.outputStream().use(dokument::writeTo)
        } finally { dokument.close() }
        val uri = android.net.Uri.fromFile(testdatei)
        val sdkErgebnis = com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult::class.java
        val factory = sdkErgebnis.declaredMethods.single {
            java.lang.reflect.Modifier.isStatic(it.modifiers) && it.returnType == sdkErgebnis &&
                it.parameterTypes.contentEquals(arrayOf(List::class.java, android.net.Uri::class.java, Int::class.javaPrimitiveType))
        }.apply { isAccessible = true }
        val result = factory.invoke(null, emptyList<android.net.Uri>(), uri, 1) as android.os.Parcelable
        val scannerIntent = Intent().putExtra("extra_scanning_result", result)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            instrumentation.runOnMainSync {
                ziel.set(activity, ersteller.newInstance(null, null, null, false))
                ergebnis.invoke(activity, 103, android.app.Activity.RESULT_CANCELED, null)
                assertTrue(scan.get(activity) == null)
                ziel.set(activity, ersteller.newInstance(null, null, null, false))
                ergebnis.invoke(activity, 103, android.app.Activity.RESULT_OK, scannerIntent)
            }
            warte("scanner URI is read while the archive is locked") {
                val aktiv = scan.get(activity) ?: return@warte false
                val uebergabe = aktiv.javaClass.getDeclaredField("uebergabe").apply { isAccessible = true }
                    .get(aktiv) as ScanUebergabe
                uebergabe.fertig.isDone && !uebergabe.fertig.isCompletedExceptionally
            }
            assertTrue(FamilienArchivDaten.indexLesen(context).map { it.first }.toSet() == vorher)
            val alteAktivitaet = activity
            instrumentation.runOnMainSync { activity.recreate() }
            warte("new Activity retains captured input") {
                var bereit = false
                instrumentation.runOnMainSync {
                    val aktuell = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                        .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED)
                        .filterIsInstance<MainActivity>().singleOrNull()
                    if (aktuell != null && aktuell !== alteAktivitaet && scan.get(aktuell) != null) {
                        activity = aktuell
                        bereit = true
                    }
                }
                bereit
            }
            warte("authenticate before reviewing scan") { dialogKnopf(activity, R.string.lock_unlock) }
            warte("credential after recreating Activity") { credentialSichtbar() }
            pinEingeben()
            warte("scanner preview title field") { sichtbareAnsicht {
                if (it is android.widget.EditText && it.hint == activity.getString(R.string.external_import_name)) {
                    it.setText("Synthetische Scanner-Ablage")
                    true
                } else false
            } }
            warte("save scanner result") { dialogKnopf(activity, R.string.external_import_save) }
            warte("scanner committed after any duplicate confirmation") {
                // The same synthetic PDF is also used in the earlier Android share regression.
                dialogKnopf(activity, R.string.duplicate_yes)
                FamilienArchivDaten.indexLesen(context).any { it.first !in vorher && it.second == "Synthetische Scanner-Ablage.pdf" }
            }
            warte("archive summary after scanner save") { dialogKnopf(activity, android.R.string.ok) }
            val id = FamilienArchivDaten.indexLesen(context).single { it.first !in vorher }.first
            val pdf = FamilienArchivDaten.entschluesseln(context, id)
            try {
                assertTrue(pdf.copyOf(5).toString(Charsets.US_ASCII) == "%PDF-")
                assertTrue(pdf.contentEquals(testdatei.readBytes()))
            } finally { pdf.fill(0) }
        } finally {
            testdatei.delete()
            instrumentation.runOnMainSync { activity.finish() }
            AppSperre.speichern(context, AppSperre.Anmeldung())
        }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    private fun sichtbareAnsicht(pruefen: (android.view.View) -> Boolean): Boolean {
        var gefunden = false
        instrumentation.runOnMainSync { gefunden = fensterInhalte().any { it.isShown && pruefen(it) } }
        return gefunden
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    private fun dialogKnopf(activity: android.app.Activity, text: Int): Boolean {
        var geklickt = false
        instrumentation.runOnMainSync {
            geklickt = fensterInhalte().filterIsInstance<android.widget.Button>()
                .firstOrNull { it.isShown && it.text.toString().equals(activity.getString(text), true) }
                ?.performClick() == true
        }
        return geklickt
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    private fun fensterInhalte(): Sequence<android.view.View> {
        return android.view.inspector.WindowInspector.getGlobalWindowViews().asSequence()
            .filter { it.hasWindowFocus() }.flatMap(::inhalt)
    }

    private fun inhalt(view: android.view.View): Sequence<android.view.View> = sequence {
        yield(view)
        if (view is android.view.ViewGroup)
            for (i in 0 until view.childCount) yieldAll(inhalt(view.getChildAt(i)))
    }

    private fun pruefgeraet() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("anmeldungPraxis") == "verify")
        assertTrue(context.getSystemService(KeyguardManager::class.java).isDeviceSecure)
        assertTrue(AppSperre.speichern(context, AppSperre.Methode.GERAET))
        assertTrue(AppSperre.speichern(context, AppSperre.Anmeldung()))
    }

    private fun pinEingeben() {
        // The resumed Settings activity can precede the PIN widget becoming ready.
        SystemClock.sleep(900)
        shell("input text 482619")
        shell("input keyevent KEYCODE_ENTER")
    }

    private fun credentialSichtbar(): Boolean = shell("dumpsys activity activities")
        .lineSequence().any { "ResumedActivity" in it && ("ConfirmLock" in it || "ConfirmDeviceCredential" in it) }

    private fun hatText(activity: android.app.Activity, res: Int, formatiert: Boolean): Boolean {
        var gefunden = false
        val erwartet = if (formatiert) activity.getString(res, 0).substringBefore('0').trim() else activity.getString(res)
        fun pruefen(view: android.view.View): Boolean {
            if (view is android.widget.TextView && view.text.toString().startsWith(erwartet)) return true
            if (view is android.view.ViewGroup) return (0 until view.childCount).any { pruefen(view.getChildAt(it)) }
            return false
        }
        instrumentation.runOnMainSync { gefunden = pruefen(activity.window.decorView) }
        return gefunden
    }

    private fun warte(label: String, bedingung: () -> Boolean) {
        val ende = SystemClock.elapsedRealtime() + 25_000
        while (SystemClock.elapsedRealtime() < ende) {
            if (bedingung()) return
            SystemClock.sleep(200)
        }
        error(label)
    }

    private fun shell(cmd: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(cmd))
            .bufferedReader().use { it.readText() }
}
