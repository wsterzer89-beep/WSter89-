# Scanner und Nachweiserkennung · 1.25.0-test

## Technische Befunde

- Vor `479c0e9` startete der mehrseitige GMS-Scanner in `SCANNER_MODE_FULL` mit PDF als einzigem Ausgabeformat. Er las dessen PDF über den ContentResolver. `479c0e9` zog den Scan in den gemeinsamen Import und verwendete beim fehlenden GMS-PDF denselben Fehlerstatus wie für ungültige Android-Freigaben. `d7bdbd1` ergänzte das JPEG-Format und die Bildseitenrückgabe. Der Scan konnte dabei eine einzelne direkte Bild-URI vor der vollständigen Seitenliste auswählen.
- Der Start nutzt wieder die frühere PDF-Konfiguration. Der eigene Activity-Result-Zweig behält den Aufnahmezweck über Activity-Neuerstellungen hinweg. Neben dem regulären GMS-PDF verarbeitet er Seitenobjekte und geordnete ClipData-Seiten. Bekannte Seitenzahlen werden mit dem gerenderten PDF verglichen. Ein einzelnes Bild kann eine mehrseitige Rückgabe nicht ersetzen.
- Die Dateisicherheit bleibt im gemeinsamen Import. Nach der Vorschau folgen Duplikatprüfung und verschlüsselte Ablage vor der OCR. Normale Freigaben gelangen weiterhin ausschließlich über ihre eigenen Intent-Prüfungen in diesen Import.
- Datei, Foto und Archivauswahl nutzten in 1.24 bereits dieselbe Analyse. Archivierte Vorlagen mit unvollständigem Textindex werden erneut lokal gelesen. Eine unvollständige Extraktion führt zum vorhandenen Wiederholungsdialog. Der Assistent bekam zusätzlich ein eigenes mehrseitiges Scanangebot. Bei Schreiben mit fehlendem Datum konnte die gemeinsame Monatslogik alle Gehaltsbelege verwerfen. Ein undatiertes Schreiben nutzt jetzt den aktuellen lokalen Monat als nachvollziehbaren Bezug und sucht die abgeschlossenen Vormonate. Die Checkliste kennzeichnet den geschätzten Zeitraum. Widersprüchliche beschriftete Daten bleiben offen. „Letzte drei Gehaltsabrechnungen“ ohne konkrete Monatsperiode bezeichnet die neuesten verfügbaren unterschiedlichen Abrechnungsmonate.
- Der Kreditvertrag war zwar mit „Darlehensvertrag“ verknüpft, das eigenständige Kompositum „Verbraucherdarlehensvertrag“ stand aber weder im Katalog noch wurde es durch die exakten Wortgrenzen erkannt. Die zentrale Klassifikation nutzt jetzt Titel, Kopf und Fachmerkmale und schließt erkennbare Angebote oder Kontoauszüge als Kreditvertrag aus.
- `DokumentKlassifikation`, `SynonymKatalog` und `UnterlagenErkennung` teilen kanonische Arten für die sechs Standardkategorien. Monatliche Lohnabrechnungen, allgemeine Einkommensnachweise, Verträge, Bank-, Behörden- und weitere Dokumente werden unterschieden. OCR-Verwechslungen innerhalb von Wörtern werden begrenzt normalisiert. Bestehende verschlüsselte Indextexte werden wiederverwendet. Es gibt keine Lese- oder Speichermigration und keine erzwungene Neu-OCR.
- `MappenCheckliste` verwendet für Monatsanforderungen die tatsächliche Abdeckung im Fortschrittsbalken. August und Oktober bei gefordertem August bis Oktober ergeben 67 Prozent. Juli bleibt außerhalb des Zeitraums.

## Grenzen und Praxistest

Die konkrete Ursache auf dem physischen Gerät lässt sich aus der Git-Historie allein nicht bestätigen. Geräteabhängige Play-Dienste, Kamera und URI-Gültigkeit benötigen den Gerätetest. Die Debug-APK protokolliert feste Schritte mit `adb logcat -s DokumentenPilotImport:I`. Sie schreibt keine Dokumentnamen, Pfade, URIs oder Inhalte ins Log.

1. Die APK mit dem vorhandenen Originalschlüssel signieren und über die installierte Version installieren.
2. Unter „Dokument hinzufügen“ → „Dokument scannen“ drei synthetische Seiten mit großen Seitennummern aufnehmen. Eine Seite drehen und eine zuschneiden. Nach dem Speichern die Seitenanzahl, Reihenfolge und Vorschau im Archiv prüfen.
3. Einen Scan abbrechen. Die Archivanzahl vor und nach dem Abbruch vergleichen. Ein textloses Blatt speichern und öffnen.
4. Dasselbe synthetische Anforderungsschreiben als Datei, Foto, Mehrseitenscan und Archivvorlage verwenden. August und Oktober als Lohnabrechnungen sowie Juli als Kontrollbeleg ablegen. September muss fehlen. Einen Verbraucherdarlehensvertrag und ein separates Kreditangebot ablegen. Nur der Vertrag soll zugeordnet werden.
5. Bei einem Fehler die Schrittkennungen des Debug-Tags mitsenden. Persönliche Dokumente sind für den Test nicht nötig.

Individuelle Kategorien bleiben erhalten. Nichtstandardisierte Formularfelder, verdeckte Personendaten, Mehrfachkonten ohne lesbare Kennzeichen und fachlich mehrdeutige Dokumente können manuelle Zuordnung erfordern. Aus OCR-Namen ohne weitere Identifikation lässt sich keine verlässliche Personengleichheit ableiten.
