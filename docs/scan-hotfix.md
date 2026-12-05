# Hotfix für den Mehrseitenscanner · 1.25.1-test

## Was die Git-Historie belegt

Die ältere Implementierung vor `479c0e9` forderte beim Google-Scanner
ein PDF im vollständigen Scannermodus an und las die GMS-PDF-URI im
eigenen Rückgabezweig mit `openInputStream`. Die gemeinsame
Importimplementierung in `479c0e9` hielt die URI als Importquelle
vor und verwendete bei fehlendem GMS-PDF den Fehlerstatus für
ungültige Android-Freigaben. Der Start über Google Play Services
und der getrennte Android-Requestcode blieben vorhanden.
`d7bdbd1` ergänzte Bildseiten. 1.25.0 stellte die ursprüngliche
PDF-Konfiguration wieder her und prüfte deklarierte Seitenzahlen.
Die Scannerbibliothek und die relevanten API-Ziele wurden während
dieser Korrekturen nicht umgestellt.

Im Vorgänger wartete der Leseauftrag auf eine entsperrte Activity im
Vordergrund. Sperren und bestimmte Lebenszyklusübergänge konnten
die Importserie mit der noch ungelesenen URI verwerfen. Ein
synthetisch dauerhaft lesbarer Provider misst diesen Fehlerpfad nicht.
Die genaue Fehlersituation auf dem betreffenden physischen Gerät ist
ohne dessen Diagnose nicht eindeutig festgestellt. Die früheste
Version, die auf genau diesem Gerät funktioniert hat, ist ebenfalls
noch nicht einer Commit-ID zugeordnet. Ein Bisect mit einem anderen
Provider kann den Gerätebefund nicht ersetzen.

## Umsetzung

`MainActivity.scannerErgebnis` startet das Einlesen sofort bei
Rückgabe des dedizierten Scanner-Requestcodes. PDF und geordnete
Bildseiten laufen durch die vorhandenen Format-, Größen- und
Seitenzahlprüfungen. `ScanUebergabe` verschlüsselt den übernommenen
Inhalt mit einem flüchtigen Schlüssel im lokalen Prozessspeicher.
Die Zwischenspeicherung liest kein Archiv. Sie erzeugt keinen
persistenten Scan-Klartext. Die appinterne Vorschau erscheint erst
nach erfolgreicher Authentifizierung. Der verschlüsselte Puffer
bleibt bei einer Activity-Neuerstellung im selben Prozess nutzbar,
läuft nach zwei Minuten ab und wird bei Entnahme oder Abbruch
verworfen. Nach vollständigem Prozessende muss neu gescannt werden.

Danach verwendet der Scan die bestehende Vorschau, die
Duplikatentscheidung und die verschlüsselte Archivtransaktion.
OCR beginnt nach der Ablage und entscheidet nicht darüber, ob der
Scan im Archiv gespeichert wird. Die bisherige Systemkamera bleibt
bei einem erkannten Scanner-Startfehler ausdrücklich als manuell
wählbare Einzelbild-Alternative verfügbar.

## Diagnosen

„Diagnose kopieren“ kopiert den Code DP-SCAN-01 bis DP-SCAN-08,
die Phase, App-Version, Android-API, Rückgabestatus, bekannte
Seitenanzahl, Vorliegen einer GMS-PDF-URI, Lese- und PDF-Prüfstatus,
Speicherstatus und die Exception-Klasse. Die Codes stehen für Start,
Resultat, URI, PDF, Puffer, Vorschau, Archiv und Ablauf. Weder URI,
Dateiname, Anbieterkennung noch der Text einer Ausnahme werden
angezeigt oder kopiert. Ein abgebrochener Scan ist kein Fehler und
legt keinen Archiveintrag an.

Für den Praxistest im bestehenden Scanner-Menü ein, zwei, drei und
fünf nummerierte Testblätter aufnehmen, eine Seite drehen oder
zuschneiden und die gespeicherte PDF erneut öffnen. Bei einem
Abbruch die Archivanzahl vergleichen. Wenn der Vorgang fehlschlägt,
die kopierte Diagnose mitsenden. Die Emulatorprüfung arbeitet mit
synthetischen Rückgaben und ersetzt keinen Test des GMS-Scanners,
des Kamerasensors oder echter zeitlich begrenzter URI-Freigaben.
