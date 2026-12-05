# Sicherheits- und Datenschutzprüfung · 1.14.0-test

Prüfgrundlage sind [OWASP MASVS](https://mas.owasp.org/MASVS/) und
[OWASP MASTG](https://mas.owasp.org/MASTG/). Der Prüfstand umfasst Quellcode,
Release-Abhängigkeiten, das zusammengeführte Manifest und synthetische
Emulatorprüfungen. Das ist keine Zertifizierung oder Veröffentlichungsempfehlung.

| Bereich / Schweregrad | Betroffene Dateien und Befund | Behebung und verbleibendes Risiko |
| --- | --- | --- |
| STORAGE · Hoch | `FamilienArchivDaten.kt`, `MainActivity.kt`, `UnterlagenMappen.kt`: Titel und Mappen einschließlich zugehöriger Anfragen im Klartext. | `ArchivMetadaten.kt` schreibt und liest atomar AES-GCM mit zweckgebundenem AAD. Vor dem Entfernen der Altdaten werden Format und Rücklesen geprüft. Der Emulator-Upgrade-Test enthält Altdaten. Physische Löschung auf Flash lässt sich daraus nicht ableiten. |
| STORAGE · Hoch | Kategorien, Anzeigenamen und echte Archivregeln lagen als Klartextwerte in privaten Preferences. | `ArchivEinstellungen.kt` migriert Werte einzeln mit AES-GCM und AAD für Speicher und Eintragskennung. Technische Zuordnungen, Gerätefingerabdrücke, Widerrufmarker, Laufzeiten, Warteschlangen-IDs und Einstellungen können weiterhin als strukturelle Metadaten im App-Sandboxspeicher stehen. |
| CRYPTO/AUTH · Hoch, offen | Der Archivschlüssel war und ist nicht exportierbar, verlangt im Keystore aber keinen `setUserAuthenticationRequired`. Die lokale App-Sperre und die getrennten Dienstfreigaben sind Anwendungsentscheidungen. | Ein fehlender Originalschlüssel wird nicht ersetzt, wenn verschlüsselte Archivdaten erkannt werden. Eine kryptografische Bindung der Geräteauthentifizierung bleibt eine eigene Migration mit Wiederherstellungsnachweis. Die neue Metadatenverschlüsselung ändert die Schlüsselfreigabe nicht. |
| STORAGE/PLATFORM · Mittel | `MainActivity.kt`: Die externe Anzeige und der eigene PDF-Versand hinterließen Klartextdateien mit wiederverwendeten Namen. | `TemporaerePdfFreigabe.kt` erstellt getrennte zufällige Pfade, widerruft Leserechte und räumt nach 120 Sekunden im laufenden Prozess sowie beim nächsten Prozessstart auf. Der Provider prüft die monotone Frist vor jedem neuen Öffnen. Ein bereits offener Deskriptor oder eine beim Empfänger erzeugte Kopie lässt sich so nicht zurückholen. Verbleibendes Risiko bei Prozessabbruch bis zum Neustart und auf Flash-Speicher. |
| PLATFORM/CODE · Mittel | Lokaler Dateiauswahldialog und Scanner nutzten unbeschränkte Leseoperationen. | Lokale Lesewege sind auf 64 MiB begrenzt. Beim Dateiauswahldialog werden Typkennzeichen und PDF-Lesbarkeit geprüft. Der direkte Android-Import bleibt separat begrenzt. Der Plattform-PDF-Parser und PDFBox bleiben bei gültigen oder absichtlich komplexen Dokumenten eine Angriffsfläche. |
| CODE · Hoch | PDFBox-Android zog Bouncy Castle 1.72 mit OSV-Treffern für Provider und PKIX ein. | Die drei Artefakte werden gemeinsam auf 1.87 aufgelöst. Der erneute OSV-Abgleich gilt für die erfassten Maven-Komponenten, nicht für das Android-System oder eine vollständige Analyse des Parser-Codes. PDFBox-Android 2.0.27.0 bleibt ein älterer Port und ist separat zu bewerten. |
| NETWORK/PRIVACY · offen | ML Kit und der Scanner verwenden Google-SDKs. Im Release-Abhängigkeitsgraphen stehen unter anderem Transport-Runtime und ein CCT-Backend. Statische Referenzen belegen keine konkreten übertragenen Nutzdaten. | Klartextverkehr wird über die Android-Manifesteinstellung untersagt. Das ersetzt weder eine Paketmessung noch eine SDK-Prüfung. Emulator-Netzwerkdaten aus synthetischen Tests lassen sich nicht zuverlässig einzelnen UIDs oder Scanner-Aufrufen zuordnen. Aussagen über Offline-Betrieb, Empfänger oder fehlende Telemetrie sind damit nicht abgesichert. |
| AUTH/PLATFORM · teilweise | `OcrHintergrundDienst.kt`, `FamilienHintergrundDienst.kt`: begrenzte Berechtigungen im Arbeitsspeicher, generische Benachrichtigungen, Dienst nicht exportiert. Familienverbindungen nutzen authentifizierte TLS-Identitäten und explizite Regeln. | App-Sperre, Dienstgrenzen, lokale Schlüssel und bestehende Freigaben bleiben getrennt. Die bestehenden synthetischen Tests prüfen unter anderem fremde Geräte, Widerruf und Ausschlüsse. Eine unabhängige Protokollanalyse einschließlich Replays und echte Zwei-Geräte-Tests stehen aus. Bewusst übernommene, versendete oder exportierte Kopien bleiben beim Empfänger. |
| STORAGE/RESILIENCE · hoch, offen | Android-Backup und Gerätetransfer sind ausgeschlossen. Der Keystore-Schlüssel ist gerätegebunden. Einzelne PDFs können exportiert werden. | Es gibt keinen getesteten Wiederherstellungsweg für ein vollständiges Archiv nach Handy- oder Schlüsselverlust. Keine Zusage für Wiederherstellung und kein Notfallzugang. |
| PLATFORM/PRIVACY · offen | Vertrauliche Fenster verwenden `FLAG_SECURE`; die Geräteauthentifizierung wird Android überlassen. Externe Tastaturen, externe PDF-Viewer und Empfänger sind außerhalb des App-Fensters. | Physische Tests für Biometrie, App-Übersicht und Bildschirmaufzeichnung sowie Überprüfung der Eingabemethoden sind offen. Kein Nachweis einer durchgängigen Absicherung fremder Anwendungen. |

## Zielarchitektur für einen späteren Schlüsselwechsel

Ein künftiger, versionierter Archivspeicher kann pro Dokument einen zufälligen
Inhaltsschlüssel verwenden. Ein an Android-Geräteauthentifizierung gebundener
Keystore-Schlüssel schützt die lokale Freigabe dieser Schlüssel. Dienste erhalten
nach expliziter Autorisierung ausschließlich einen begrenzten Zugriff auf die
Inhaltsschlüssel freigegebener Dokumente. Neustart, Fristablauf, Widerruf und
Dienstende vernichten die Sitzung. Eine portable Sicherung wäre ein separates,
authentifiziert verschlüsseltes Format mit passwortgebundenem Schlüssel und
eigenem Wiederherstellungstest. Vor einem Wechsel müssen kopierende Migration,
Abbruch und Wiederaufnahme, Rückleseprüfung aller Daten und eine getestete
Wiederherstellung auf einem zweiten Gerät abgeschlossen sein. Diese
Schlüsselarchitektur wird in diesem Build nicht aktiviert.

## Berechtigungen und Veröffentlichung

Internet und Netzwerkstatus erlauben WLAN-Archivverbindungen und SDK-Netzwerk.
Genauer und ungefährer Standort sowie der Standort-Foreground-Service sind für
die optionale Wiedererkennung desselben geschützten WLAN-Zugangspunkts auf
neueren Android-Versionen relevant. Standortmerkmale bleiben im aktiven Dienst
und werden nach der Quellcodeprüfung von der App weder persistiert noch übertragen.
WLAN-Zugriff und Multicast unterstützen die lokale Erkennung. Biometrie und
Benachrichtigungen unterstützen Gerätesicherheit und sichtbare Freigaben.
Wake Lock und Datendienst werden für die ausdrücklich autorisierte OCR eingesetzt.
Der Release-Build hat die Android-Debug-Funktion aus und die Familien-
Testoberfläche bleibt an den Debug-Build gebunden. Signaturschlüssel bleiben
außerhalb des Repositorys. Verwendete Actions sind teilweise nur auf Versionstags
fixiert. Eine strengere Commit-Fixierung und Build-Provenienz bleiben offen.

## Entwurf der Datenschutz- und Play-Store-Angaben

| Funktion | Daten und Zweck | Empfänger und Löschweg |
| --- | --- | --- |
| Archiv, OCR und Assistent | PDFs/Bilder, Titel, Kategorien, Mappen und lokal erkannte Texte für Ablage, Suche und Zuordnung. Assistentenanfragen und Vorschauen sind sitzungsbezogen. | Lokale App-Sandbox/Android-Keystore. Ein Dokument kann in der App entfernt werden. Exportierte Kopien liegen beim gewählten Empfänger. |
| Familienbereich | Bestätigte Geräteidentitäten, Anzeigenamen, Freigaberegeln, Zeitstatus und ausdrücklich freigegebene Inhalte. | Vom Nutzer bestätigte Geräte im autorisierten privaten WLAN. Rechte können widerrufen werden. Bewusst ausgehändigte Kopien bleiben eigenständig. |
| Android und SDKs | Gerätesicherheit, sichtbare Aufgabenbenachrichtigungen, WLAN-Wiedererkennung sowie Scanner/OCR. | Android-System und gegebenenfalls Google Play Services oder Google-SDK-Transport. Konkrete Telemetrie, Felder und Zwecke müssen vor Veröffentlichung mit einem separaten Netzwerknachweis und den Herstellerangaben abgeglichen werden. |
| Teilen und Export | Bewusst ausgewählte Dokumente. | Vom Nutzer gewählte Android-App oder Dateianbieter. Diese Empfänger verwalten ihre Kopien eigenständig. |

Vor dem Ausfüllen der Play-Datensicherheitsangaben sind Verantwortlicher,
Kontakt, anwendbare Rechtsgrundlagen, konkrete SDK-Datenflüsse, etwaige
Auftragsverarbeitung/Übermittlungen, die Löschwege und die Wiederherstellung
juristisch und technisch zu klären. Diese Übersicht dient als Entwurf einer
Datenschutzerklärung. Sie bescheinigt keine DSGVO-Konformität.

## Erfasste Release-Daten

- [CycloneDX-Stückliste](sbom-release.cdx.json) für 121 tatsächlich aufgelöste
  Maven-Komponenten aus `releaseRuntimeClasspath`. 119 enthalten lokale
  POM-Lizenzangaben. Für Guava ListenableFuture und Tesseract4Android sind die
  Lizenzangaben vor Veröffentlichung anhand der mitgelieferten Artefakte und
  Quellen zu vervollständigen. Native Bibliotheken und Plattformkomponenten
  außerhalb des Maven-Graphen sind kein Bestandteil dieses Inventars.
- OSV-Maven-Abgleich am 29.11.2026. Die Ausgangsliste enthielt Treffer für
  Bouncy Castle 1.72. Der aktualisierte Graph mit 1.87 hatte bei den abgefragten
  Maven-Koordinaten keine Treffer.
- Zusammengeführtes Release-Manifest: Backup aus, Klartextverkehr aus und
  kein gesetztes Debuggable-Attribut. Exportiert sind der für Launcher und
  Inhalteingang benötigte `MainActivity`-Einstieg sowie der
  AndroidX-Profilinstaller-Receiver mit `android.permission.DUMP`.
  Benachrichtigung, WLAN, Biometrie (einschließlich Bibliotheks-
  Fingerabdruckkompatibilität) und die beiden Foreground-Dienste sind erfasst.
- Die lokale App-Sperre greift beim Wechsel in PDF-Vorschau und Scanner.
  Das Scanergebnis wird nach Rückkehr erst nach erneuter Entsperrung verarbeitet.
