# Anmeldung und E-Mail-Archiv · 1.16.0-test

## Anmeldung

Die eingestellte sichere Android-Methode wird beim Öffnen des gesperrten
Archivs einmal automatisch angeboten. Nach Abbruch bleibt die manuelle
Entsperrung verfügbar. Die Standardeinstellungen sind automatische
Authentifizierung, eine fünfminütige Inaktivitätsfrist ab Verlassen der App
und sofortiges Sperren beim Ausschalten des Bildschirms. Die Frist verwendet
Androids monotone Zeit einschließlich Geräteschlaf. Eine Sitzung gilt nur
im laufenden Prozess. Eine Änderung der Anmeldeeinstellungen verlangt eine
neue Android-Gerätebestätigung und beendet die Sitzung. Das schützt auch
Geräte mit einem Sperrintervall von null Minuten.

Eine gültige Sitzung behält das eigene Archiv und die sichtbare Ansicht im
Arbeitsspeicher. Familien-Empfang und Assistenten behalten ihre eigenen
Abbruchregeln. Ausdrücklich genehmigte Familien- und OCR-Hintergrundaufträge
behalten ihre unabhängigen Freigaben bei gewöhnlicher lokaler Sperrung.
Beim Wechsel der Sicherheitseinstellungen werden diese Freigaben beendet.

## E-Mail-Import

| Quelle | Verarbeitung |
| --- | --- |
| EML als Android-Datei | Begrenztes MIME-Lesen. Auswahl für PDF, PDF mit separat gespeichertem EML-Original, Anlagen oder PDF und Anlagen. |
| Geteilter Android-Klartext | Text und verfügbarer Betreff als PDF. Zusätzlich übergebene Dateien können separat importiert werden. Absender, Empfänger und Datum werden beim Klartext-Teilen nicht aus dem Fließtext abgeleitet. |
| Als PDF exportierte E-Mail | Vorhandener PDF-Dateiimport. Verfügbare strukturierte EML-Kopfzeilen sind von der Quellanwendung abhängig. |
| Als Dateien geteilte Anlagen | Vorhandener PDF-, JPEG- und PNG-Import inklusive Android-Mehrfachauswahl. |

Eine MIME-Nachricht ist auf 8 MiB, 40 Teile, fünf Verschachtelungsebenen,
zwölf Anhänge und 120.000 Zeichen Nachrichtentext begrenzt. PDF-, JPEG- und
PNG-Anhänge durchlaufen die vorhandene Typ- und Inhaltsprüfung. Andere
Anlagen werden beim separaten Anlagenimport als fehlgeschlagen gezählt und
bleiben bei gewählter Originalarchivierung Bestandteil der Original-EML.
Die MIME-Unterstützung umfasst Klartext, HTML-Textkonvertierung, Base64 und
Quoted-Printable. Proprietäre Container und sämtliche Sonderfälle der
MIME-Dateinamenskodierung werden nicht abgedeckt.

Es gibt weder ein Mailkonto noch Zugriff auf ein Postfach. Der Import
kopiert die vom Android-Teilen bereitgestellten Inhalte. Das Original wird
nicht verändert. HTML wird zu Text reduziert. Es wird kein WebView
geöffnet und keine externe Ressource angefordert. Suchtext und Zuordnungen
werden verschlüsselt gespeichert. Die PDF-Leseansicht und separat
gespeicherte Anlagen verwenden die vorhandenen Familienregeln. Das
unveränderte EML-Original liegt verschlüsselt als lokale Begleitdatei vor
und lässt sich im eigenen Archiv ausdrücklich exportieren. Bei einer
PDF-Familienfreigabe wird es nicht mit übertragen. Jede Anlage braucht
ihre eigene wirksame Berechtigung.

Die tatsächlichen Teilen-Funktionen von Gmail, Outlook, Samsung E-Mail und
anderen Clients hängen von deren Version und den angebotenen Android-
Intents ab. Vollständige Originalnachrichten lassen sich importieren, wenn
der Client eine EML bereitstellt. Ein Client, der nur PDF, Text oder eine
Anlage bereitstellt, liefert entsprechend nur diese Daten. Der Zugriff auf
echte Postfächer und physische Gerätetests sind in GitHub Actions nicht
möglich.
