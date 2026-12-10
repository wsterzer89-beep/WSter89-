# DokumentenPilot 1.26.29 für Google Play

Release-Paket `de.dokumentenpilot.app.play`, Versionscode 63, Ziel-API 36. Das CI-AAB ist unsigniert und hat Werbung ausgeschaltet. Der Gerätetest-Branch ist getrennt. Es gibt keinen automatischen Upload in die Play Console.

## 1. Google AdMob

- **Laut Betreiber erledigt.** Konto, App und Bannerblock DokumentenPilot_Startseite_Banner wurden angelegt. Eine unabhängige Kontoprüfung war nicht möglich.
- **Automatisch erledigt.** App-ID `ca-app-pub-6525001351529551~6125722230` und Block-ID `ca-app-pub-6525001351529551/1631943453` sind für getrennte Build-Modi hinterlegt. Standard-CI lässt Live-Werbung aus. Der interne Testmodus verwendet ausschließlich Googles Beispiel-App und Beispiel-Banner. Der adaptive Banner bleibt am bisherigen Platz. Das SDK wird stumm geschaltet. Unterstützte Text-, Bild-, Rich-Media- und Video-Creatives hängen vom Inventar und den Einstellungen des Bannerblocks ab. Es gibt keinen neuen Vollbild- oder Startanzeigenpfad.
- **Manuell.** In AdMob Paket und IDs abgleichen. Unter Datenschutz und Mitteilungen eine Google-zertifizierte UMP-Mitteilung für EWR, Vereinigtes Königreich und Schweiz konfigurieren. Pflichtsprachen, Datenschutzerklärungslink, Ablehnung, Änderung und Widerruf prüfen. Auf einem internen Testgerät regionalen UMP-Dialog und seine Rückkehr in die Einstellungen abnehmen. Plus, unklarer Kaufstatus, abgelehnte Anzeige und fehlgeschlagene Einwilligungsabfrage getrennt prüfen. Zugriff auf keine vertraulichen App-Daten als Anzeigenparameter vorsehen.
- **Wartet auf Google.** App-Bereitschaft, mögliche Identitätsprüfung und app-ads.txt-Validierung im Konto kontrollieren. Die App mit dem öffentlichen Store-Eintrag verknüpfen, sobald AdMob diesen findet. Ein crawlbarer Website-Eintrag kann vorab bereitstehen. Vollständige Prüfung und Auslieferung hängen vom Google-Status ab.
- **Nach separater Freigabe.** Live-Werbung nur per eigenem Release-Build mit `-PdpLiveAds=true` und produktiv konfigurierter Plus-Prüfung. `dpTestAds` muss dabei aus sein. Der bestehende CI-Workflow bietet keine Live-Option. Keine Live-Impressionen als Funktionsprüfung erzeugen.

[AdMob Testanzeigen](https://developers.google.com/admob/android/test-ads) · [UMP](https://developers.google.com/admob/android/privacy) · [Werbeoffenlegung](https://developers.google.com/admob/android/privacy/play-data-disclosure)

## 2. Google Play Console

- **Automatisch.** Release-Build, Unit-Tests, Release-Lint, Bundleprüfung, Paketkennung, Ziel-API, Signaturstatus und 16-KB-Ausrichtung werden geprüft. Der synthetische Emulatorlauf prüft Ansicht und Navigation. Er prüft keine echten Zahlungen und keine produktiven Anzeigen.
- **Manuell.** App `de.dokumentenpilot.app.play`, Entwickleridentität, Play App Signing und Upload-Zertifikat abgleichen. Prüfen, ob Versionscode 63 im eigenen Konto verfügbar ist. AAB lokal mit dem bestehenden Upload-Schlüssel signieren. Erst nach Freigabe intern hochladen. Für öffentliche Veröffentlichung aktuelle Kontovoraussetzungen und eventuell vorgeschriebenen geschlossenen Test in der Console prüfen.
- **Manuell.** Einmalprodukt `dokumentenpilot_plus_lifetime` in Deutschland für 3,99 EUR konfigurieren. Lizenztester und internen Track einrichten. Im passend konfigurierten Testbuild offizielle Testzahlungsarten für Kauf, Pending, Abbruch, Wiederherstellung auf einem zweiten Gerät, Erstattung und Widerruf verwenden. Jeweils beide Geräte des Familienbereichs mit und ohne Plus testen. Der CI-Build hat keine Lizenzserver-Konfiguration und kann keinen echten Plus-Nachweis beziehen.
- **Manuell.** Entwicklerwebsite und öffentliche Datenschutzerklärung hinterlegen. Datensicherheit, Werbeangabe und Werbe-ID anhand des konkreten Versand-Bundles ausfüllen. Manifest enthält im Play-Build AdMob-bezogene Berechtigungen auch bei deaktiviertem Anzeigenpfad. Speicher- und Standortverarbeitung unterscheiden. Standortberechtigung dient der WLAN-Netzprüfung. Vordergrunddienste und Benachrichtigungen in den jeweils angeforderten Console-Formularen erläutern und mit dem finalen Manifest abgleichen.
- **Manuell.** App-Zugangsangaben, Altersfreigabe, Zielgruppe, Support und Datenschutzerklärung hinterlegen. App-Symbol und Feature-Grafik liegen in `branding/dokumentenpilot`. Screenshots aus dem synthetischen Demo-Build gegen den tatsächlichen Release abgleichen und in den benötigten Sprachen auswählen. Erst danach Review anstoßen. Release auf einem 16-KB-Gerät ausprobieren, einschließlich Scanner und OCR. Den Upload als Update ohne Datenverlust auf dem internen Track abnehmen.
- **Wartet auf Google.** Gegebenenfalls Kontoverifizierung, Zugang zur Produktion und App-Review. Der Build allein belegt keine Freigabe.

[Ziel-API](https://developer.android.com/google/play/requirements/target-sdk) · [16-KB-Unterstützung](https://developer.android.com/guide/practices/page-sizes) · [Datensicherheit](https://support.google.com/googleplay/android-developer/answer/10787469) · [AAB signieren](google-play-aab-signieren.md)

## 3. Cloudflare

- **Manuell.** Vorhandenes Pages-Projekt und Verbindung zum tatsächlichen Website-Quellordner prüfen. Bei bestehendem Projekt dort die vorbereiteten Dateien einfügen. Kein zweites Projekt und keinen kostenpflichtigen Tarif für diese Aufgabe anlegen.
- **Offen.** Kein funktionsfähiger Cloudflare-Lizenzserver oder eine produktive Bereitstellung konnte verifiziert werden. Pages ist für die statische Website vorgesehen. Der vorhandene Flask-Verifizierer benötigt eine Python-Containerlaufzeit. Eine direkte Ausführung des Containers auf Pages ist nicht vorgesehen. Bei einem bereits vorhandenen geeigneten Dienst dessen Paket-, Signatur-, OAuth-, Integrity- und Publisher-Berechtigungen prüfen. Sonst das dokumentierte Hosting erst nach separater Freigabe wählen. Keine PAYG-Konfiguration nur für diese Abnahme einschalten.
- **Manuell.** Für einen freigegebenen Lizenzhost HTTPS, minimale Berechtigungen, getrennte Test- und Produktionssignaturschlüssel, Protokollierung ohne Tokens und Zugriffsbeschränkung prüfen. App-Konfiguration besteht aus URL, öffentlichem Schlüssel, OAuth-Client-ID und Integrity-Projektnummer. Private Schlüssel und Zugangsdaten ausschließlich im dafür vorgesehenen Secret-Speicher. Cloud-Abonnement bleibt deaktiviert.

[Lizenzserver-Einrichtung](lizenzserver-cloud-run.md)

## 4. Entwicklerwebsite

- **Automatisch vorbereitet.** Die Datei `website/app-ads.txt` enthält den gelieferten autorisierten Google-Eintrag. Datei unverändert in das öffentliche Stammverzeichnis der bestehenden Website übernehmen. Die Gestaltung und Website-Dateien wurden nicht geändert.
- **Manuell.** Beim öffentlichen GET auf `https://dokumentenpilot.pages.dev/app-ads.txt` Status 200 und exakt den Eintrag prüfen. Beim Prüflauf war der Abruf mit HTTP 522 nicht erfolgreich. Den Host in der Play-Entwicklerwebsite korrekt verlinken und in AdMob erneut prüfen. Ein lokal richtiges File belegt keine vom Google-Crawler bestätigte Zuordnung.
- **Manuell.** Datenschutzseite ohne Anmeldung veröffentlichen und App und Website getrennt erläutern. Insbesondere lokale Verschlüsselung, OCR und Play-Dienste, WLAN und Standortberechtigung, Backup, Löschung, Support, UMP/AdMob, Billing und nur die wirklich aktivierten Lizenzflüsse abdecken. Cloudflare als Website-Dienst, Aufbewahrung, Empfänger, etwaige Drittlandtransfers und Betroffenenrechte ergänzen. Datenschutzoptionen, SDK-Verkehr und Auftragsverarbeitung am finalen Stand prüfen.
- **Nach öffentlicher Listung.** Rücklink auf die tatsächlich sichtbare Google-Play-Produktseite und Status der AdMob-Verknüpfung kontrollieren.

[app-ads.txt einrichten](https://support.google.com/admob/answer/9363762) · [Datenschutz-Inventar und Lizenzprüfung](kaufvalidierung-und-datenschutz.md)
