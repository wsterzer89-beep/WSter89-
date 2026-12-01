# DP-SCAN-02 · Hotfix 1.25.2-test

## Reproduzierte Ursache

Der Gerätebericht aus 1.25.1-test enthielt RESULT_OK, eine Seite, eine
vorhandene PDF-URI und keinen begonnenen Dateizugriff. In
`MainActivity.scannerErgebnis` (vorher Zeilen 4567–4570) waren Status und
Metadaten damit bereits gelesen. Für diese Kombination blieben in
`ExternerImport.scanQuelle` die URI-Auswahl und die Anforderungen in
Zeilen 116–117 des Commits `180a084`. Eine einzelne PDF mit der Seitenzahl
1 passiert die allgemeine Seitenzahlprüfung in Zeile 105.

Die eingebundene Bibliothek
`com.google.android.gms:play-services-mlkit-document-scanner:16.0.0-beta1`
enthält in `com.google.mlkit.vision.documentscanner.internal.zzh` den
Kopiervorgang nach `Context.getCacheDir()/mlkit_docscan_ui_client`
mit Rückgabe via `Uri.fromFile`. Der Altcode akzeptierte in
`ExternerImport.scanQuelle` Zeile 103 ausschließlich `content://`. Daher
wurde ein gültiges SDK-PDF als `file://` verworfen. Ohne Bildliste folgte
`requireNotNull` in Zeile 117 und damit
`IllegalArgumentException`, bevor ein Stream geöffnet wurde. Mit einer
unbrauchbaren Bildliste konnte schon Zeile 116 abbrechen. Die alte
Gerätediagnose enthielt weder URI-Schema noch Stackframe. Der exakte
Frame auf dem Gerät bleibt deshalb unbestätigt. Der typisierte
SDK-Dateifall ist reproduzierbar.

Der ältere Scannerpfad vor `479c0e9` öffnete die vom SDK zurückgegebene
PDF-URI direkt mit `contentResolver.openInputStream(pdf.uri)`. Beim
Wechsel zur gemeinsamen Importquelle kam die Einschränkung auf
`content://` hinzu. Im Scannerpfad gab und gibt es keinen Aufruf von
`takePersistableUriPermission`. Der Fehler lag vor dem Dateizugriff
und damit vor der MIME-, PDF-, Verschlüsselungs- oder OCR-Prüfung.

## Hotfix und Abgrenzung

- `ExternerImport.gmsScanDatei` akzeptiert typisierte GMS-Dateiergebnisse
  nur als direkte Dateien im kanonischen SDK-Cacheverzeichnis der App.
  PDF- und Bildendungen sind getrennt begrenzt. Pfadwechsel, Symlinks
  aus diesem Bereich und generische Dateirückgaben werden abgewiesen.
- `content://` wird weiterhin direkt über den ContentResolver geöffnet.
  Der Scanner benötigt keine dauerhaft gewährte Berechtigung. Der
  verschlüsselte Übergabepuffer, die PDF-Validierung und der Rückfall
  auf gültige geordnete Bildseiten bleiben erhalten.
- Der Bericht unterteilt Ergebnisobjekt, PDF- und Seiten-URIs,
  URI-Richtlinie, Öffnen und Kopieren des Streams, PDF-Prüfung und
  Archivablage. Untercode, Exception-Klasse, fest formulierter Hinweis
  und begrenzte Stackframes verwenden keine Exception-Rohnachrichten,
  URIs, Dateinamen oder Inhalte.
- SDK, Android-Ziele, Anwendungs-ID, Archivformat und Berechtigungen
  bleiben unverändert. Android 17 / API 37 steht im lokalen SDK und
  bestehenden GitHub-Emulatorworkflow nicht zur Verfügung.

Die Instrumentierung bildet das einseitige SDK-Ergebnis als typisiertes
Parcelable mit RESULT_OK nach und prüft Vorschau, verschlüsselte Ablage
und bytegleichen Inhalt beim anschließenden Entschlüsseln. Weitere
Fälle prüfen temporäre Content-URI-Flags, den Ausschluss generischer
Datei-URIs, PDF-/Bildrückgaben und textlose PDFs. Die endgültige Prüfung
der tatsächlichen Google-Scanner-Rückgabe erfolgt auf dem Android-17-Gerät.
