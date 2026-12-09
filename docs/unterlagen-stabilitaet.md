# Stabilitätsprüfung der automatischen Unterlagenzusammenstellung

## Ursachen im bisherigen Stand

- `Anforderungsschreiben.zuordnen` las Titelbestand, Kategorien und OCR-Dateien nacheinander. Der OCR-Dienst konnte zwischen zwei Lesezugriffen Texte und ihren Vollständigkeitsstatus veröffentlichen. Die Zuordnung prüfte anschließend lediglich, ob die PDF-Dateien noch vorhanden waren. Der verwendete Indexstand und zwischenzeitlich geänderte Mappenzuordnungen wurden beim Speichern nicht überprüft.
- `MainActivity.archivAnforderungAnalysieren` verwendete je nach Verfügbarkeit einen bereits erzeugten OCR-Text. Upload und Scan gingen dagegen über eine erneute Texterkennung. In `OcrHilfe` konnte ein noch laufender ML-Kit-Auftrag nach einem Zeitlimit beeinflussen, welcher Motor beim nächsten Schreiben eingesetzt wurde. Diese Pfade konnten bei identischen PDF-Bytes unterschiedliche Texte liefern.
- Die erneute automatische Suche aus einer Mappe verwendete einen Auszug des UI-Textcaches und konnte Vorschläge für einen älteren Mappenstand speichern. Der alte OCR-Nebenpfad versuchte zudem nach Entfernung des Warteschlangeneintrags noch eine Zuordnung, deren Prüfung diesen Eintrag voraussetzte.
- Diese Ursachen sind im Quellcode und mit einem gezielt ausgelösten Indexwechsel reproduzierbar. Die konkrete private Gerätedatei stand nicht zur Verfügung.

## Korrekturen

- Upload, Scan und Archivauswahl lesen Anforderungsschreiben mit derselben eingebetteten Textebene und derselben lokalen Raster-OCR als Rückfall. Unvollständig erkannte Schreiben führen zu einem sichtbaren Wiederholungsangebot. Relative Zeiträume verwenden ein einmal pro Lauf festgelegtes Bezugsdatum.
- Die Zusammenstellung liest den gültigen eigenen Archivbestand und seine vorhandenen OCR-Texte mit einem gemeinsamen Indexstand. Bei Änderungen am Archiv, OCR-Index oder an der Mappe wird die Berechnung kontrolliert wiederholt. Nach drei kollidierenden Versuchen bleibt die bestehende Zuordnung erhalten. Die App bietet eine erneute Prüfung an.
- Eindeutige Titel bleiben bei fehlender OCR nutzbar. Ungeklärte Titel oder widersprüchliche Kandidaten werden separat als „Zuordnung prüfen“ geführt. Erst bestätigte Nachweise zählen zur Vollständigkeit. Die erneute Suche übernimmt neu verfügbare OCR-Texte. Auf Wunsch lässt sich OCR für die betroffenen Kandidaten starten.
- Die Zuordnungen werden anhand stabiler Dokumenten-IDs sortiert. Manuelle Nachweise und Ausschlüsse des aktuellen Mappenstands bleiben erhalten. Die vorherigen Fachregeln für Personen, Zeiträume und Dokumentenarten werden weiterhin geprüft.
- Die App archiviert ein reines Analyseschreiben bei dieser Verarbeitung nicht dauerhaft. Ein zusätzlicher persistenter Cache wurde untersucht. Für seine Invalidierung wären mindestens Inhaltsfingerabdruck, Analyseversion, Sprache, OCR-Umgebung und Bezugsdatum erforderlich. Die aktuelle Änderung verwendet daher dieselbe Verarbeitung für alle Quellen und behält nur die benötigten verschlüsselten Mappendaten.

## Wiederholungsprüfung

Der Android-Test verwendet ein synthetisches PDF und ein verschlüsseltes Testarchiv. Er wechselt zwischen direkten PDF-Bytes und einem aus dem Archiv entschlüsselten Original. Er ändert den Dateinamen bei gleichem Inhalt und mischt die Reihenfolge der Archiveinträge. Jede Runde liest die gespeicherte Mappe neu und vergleicht Anforderungen, Reihenfolge, die tatsächlichen IDs, beide Personen, Monatsabdeckung und Vollständigkeit mit dem erwarteten Ergebnis und mit dem ersten Lauf.

| Anforderung | Soll pro Durchlauf |
|---|---:|
| Gehaltsabrechnungen August bis Oktober 2026 | 6 · drei pro Person |
| Renteninformationen | 3 |
| Kontoauszüge August bis Oktober 2026 | 1 · alle drei Monate abgedeckt |
| Steuerbescheid 2025 | 1 |
| Energieausweis | 1 |
| Vollständigkeit | 5 von 5 Punkten · 100 % |

Der Android-Test prüft zusätzlich eine OCR-Veröffentlichung unmittelbar vor dem Speichern und einen Abbruch mit anschließendem Neustart des Vorgangs. Vorhandene Instrumentierungstests prüfen auch Scan-Rückgaben, erneuten Upload nach Mappenlöschung, Entsperrung, Suche und den Erhalt verschlüsselter Archivdaten beim App-Update. Ein physisches Gerät stand nicht zur Verfügung.

## Laufzeitvergleich

Der JVM-Vergleich umfasst Anforderungsanalyse und Auswahl aus bereits geladenen Texten, jeweils der Median von sieben Messungen nach vier Warmläufen. Die Vergleichsbasis ist `86a5866`. Die Zahlen erfassen weder die Oberfläche noch die Android-Entschlüsselung, die PDF-Lesezeit oder Bild-OCR. Die neue Erfassung verwendet für alle gelesenen OCR-Einträge eines Versuchs denselben Keystore-Schlüsselzugriff.

| Synthetische Dokumente | Vorher | Nachher |
|---:|---:|---:|
| 50 | 61,0 ms | 33,2 ms |
| 100 | 43,4 ms | 25,7 ms |
| 500 | 121,4 ms | 88,6 ms |
| 1.000 | 134,3 ms | 129,8 ms |
| 5.000 | 674,6 ms | 689,9 ms |

Beide Stände fanden in diesem Mikrobenchmark neun erwartete Nachweise. Bei 5.000 Dokumenten lag ein einzelner Vergleich rund 2,3 % über dem bisherigen Wert. Für Aussagen über die reale Geräteleistung sind Messungen auf einem Android-Gerät nötig.

## Ergebnis vor dem Versionsbuild

- 50 von 50 Durchläufen ergaben jeweils zwölf korrekte Dokumentenzuordnungen und 100 % Vollständigkeit. Die gesamte gemessene Wiederholungsreihe dauerte im Emulator 4.262 ms.
- Ein OCR-Indexwechsel vor dem Speichern erzwang einen zweiten Versuch. Der Abbruch hinterließ keine gespeicherte Zuordnung. Der anschließende neue Versuch war erfolgreich.
- 205 JVM-Tests, Android Lint, die Manifestprüfung und der Android-Smoke-Test waren auf dem Vorprüfungscommit erfolgreich. Alle zwölf gezielt ausgeführten Android-Regressionstests bestanden.
- Eine physische Wiederholung mit der ursprünglichen Gerätedatei, ein eigener Geräteneustart für die 50er-Reihe und eine Ende-zu-Ende-Laufzeitmessung auf einem physischen Android-Gerät waren nicht möglich.

[Android-Vorprüfung](https://github.com/wsterzer89-beep/WSter89-/actions/runs/47044155377) · [Unit-Tests und Android Lint](https://github.com/wsterzer89-beep/WSter89-/actions/runs/47044161365) · Vorprüfungscommit `b020e895538848e490f19d6e905c13c8edaf5fb3`.
