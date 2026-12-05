# OCR-Fortsetzung und Archiv-Performance · 1.15.0-test

## Ursachen und Änderungen

- Der OCR-Dienst speicherte früher nur das Endergebnis. Ein unterbrochener
  Auftrag begann erneut auf Seite 1. `OcrZwischenstand.kt` speichert jetzt nach
  jeder analysierten Seite einen separat authentifizierten AES-GCM-Datensatz.
  Er bindet Dokument-ID, SHA-256 des PDF-Inhalts, Seitenzahl und Seitennummer
  und speichert den Text oder die fehlgeschlagene Seite. Erfolgreiche Seiten
  werden nach der erneuten Freigabe übersprungen. Bei einem Teilergebnis
  bleiben sie für einen manuellen Wiederholungsversuch erhalten.
- Der vorhandene Dienst verarbeitet autorisierte Aufträge außerhalb der App.
  Die Freigabe bleibt im Arbeitsspeicher und wird beim App-Wechsel nicht
  erneuert. Bei Ablauf, Stopp oder Neustart braucht ein Hintergrundlauf
  wieder eine ausdrückliche Freigabe. Zwischenstände bleiben verschlüsselt
  erhalten. Die Anzeige unterscheidet App-intern und außerhalb autorisiert.
- Archivprüfung, Abschlussverschlüsselung, Indexdatei und OCR-Mappenpflege
  laufen auf dem OCR-Worker. Persistierte Seiten und Serviceereignisse
  begrenzen die Fortschrittsmeldungen. Ein unveränderter Status wird nicht
  erneut gesendet. Dienstvoraussetzungen werden bei jedem neuen Seitenzugriff
  sowie durch einen langsameren Kontrolltimer geprüft.
- Der Sicherheitsbuild entschlüsselte Kategorien bei jedem Listenfilter
  erneut. Nun werden sie beim Entsperren gesammelt mit demselben
  Keystore-Handle geladen und bis zur App-Sperre im Sitzungsspeicher gehalten.
  Die Migration schreibt gruppiert je Datei statt einmal pro Eintrag.
  Katalog, Schlüsselprüfung und Migration laufen beim Entsperren auf einem
  Worker. Der OCR-Textindex wird erst für Suche oder Assistenten entschlüsselt.
- Eine ListView erzeugt sichtbare Zeilen bei Bedarf. OCR-Fortschritt
  aktualisiert die betroffene Zeile und den Fortschrittsbereich. Ein neues
  OCR-Ergebnis kann eine laufende Textsuche aktualisieren, da sich deren
  Treffer ändern können. Die Vorbereitung der externen PDF-Vorschau läuft
  ebenfalls auf einem Worker.

## Nachweise und offene Prüfungen

Die Android-Tests enthalten vierseitige Misch-PDFs mit bewusstem Abbruch
nach zwei gespeicherten Seiten, erneute Seitenauswahl und Checksummentausch.
Ein bestehender Emulator-Test prüft den Dienst bei ausgeschaltetem Bildschirm,
App-Wechsel, zwei autorisierten PDFs und einem ausgeschlossenen Dokument.
Die Kategorie-Mikromessung vergleicht dieselben verschlüsselten Werte einzeln
und gesammelt bei 10, 100, 500 und 1.000 Einträgen. Sie erfasst Laufzeit und
CPU-Zeit des Testthreads. Die Zahlen sind keine Messung der gesamten UI.

Physische Tests über mehrere Minuten, WhatsApp, OEM-Energiesparmodi und
Geräteneustart stehen separat aus. Android Profiler, vollständige StrictMode-
Abnahme, Framezeiten, Speicher-Peaks sowie durchgängige Vorher-Nachher-Messungen
für Start, Entsperren, Listen, PDF-Viewer und beide Assistenten sind noch offen.
Interaktive Archivänderungen besitzen weiterhin synchrone Teiloperationen.
