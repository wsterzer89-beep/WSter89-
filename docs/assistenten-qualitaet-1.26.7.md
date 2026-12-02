# Assistentensuche und Anforderungsschreiben in 1.26.7-test

## Ursachen und Korrekturen

- Die allgemeine Entgeltsuche im Assistenten lief im Stand `8fcb83b` durch die fachliche Monatsauswahl. Diese sortierte Gehaltsabrechnungen automatisch als aktuell und ließ nur Belege mit jeweils einem erkannten Monat durch. Dadurch fehlten undatierte Dateinamentreffer und weitere Belege desselben Monats. Allgemeine Suchen bewerten jetzt direkte Titel zuerst und ergänzen passende Klassifikations- und Texttreffer. Die Checklistenlogik verwendet weiterhin explizite Datums-, Mengen- und Personenanforderungen.
- Neue Anforderungsmappen übernahmen auch ohne Mengenangabe den historischen Standardwert von drei Gehaltsabrechnungen. Dies konnte eine allgemeine Gehaltsanforderung zu einer Monatsauswahl mit festem Umfang machen. Die automatischen Anforderungsmappen begrenzen den Umfang jetzt anhand der tatsächlichen Anforderung. Die bisherigen Standardmappen behalten ihren Standardwert.
- Die bisherige Renten-Auswahl für mehrere Personen kannte das Ausstellungsdatum. Bei der automatischen Zuordnung einer einzelnen *aktuellen* Renteninformation enthielt der Vorschlag dieses Merkmal dagegen nicht zuverlässig. Die Auswahl verlangte datierte Kandidaten und konnte bei vorhandenen Belegen leer bleiben. Die automatische Zuordnung und die Assistenzsuche verwenden nun dieselbe Datumsfunktion für Ausstellungsdatum und Titel. Renteninformation, Rentenauskunft und Rentenbescheid werden fachlich unterschieden. Im Gerätetest erwähnte fehlende Titel lassen sich damit plausibel erklären, der konkrete private Archivbestand stand für eine Reproduktion nicht zur Verfügung.
- Der Dokument-Assistent hatte nur die in der Sitzung bereits geladenen Texte. Nun liest er vorhandene verschlüsselte Indexeinträge bei Bedarf. Bei einer allgemeinen Dokumentart werden Titeltreffer vor den ergänzenden Indexzugriffen gemeldet. Bei konkreten Anforderungen wird ein Indextext pro Dokument und Suche höchstens einmal nachgeladen. Die Checklisten-Zusammenfassung verwendet die bereits berechneten Treffer.
- Vor der Korrektur leitete der Assistent auch eine reine Analyse durch `archivImportSchreiben`. Die Datei bekam damit eine verschlüsselte Archivdatei, einen Titelindexeintrag und einen Eintrag in der Duplikaterkennung. Mit `52bb0d4` wurde das Löschen ganzer Mappen datenerhaltend. Die frühere Analysedatei blieb dadurch als echtes Archivoriginal bestehen. Der Hash-Treffer war folglich gültig. Eine zusätzliche Analyse legt jetzt standardmäßig nur das Ergebnis in der verschlüsselten Mappe ab. PDF und OCR-Arbeitstext bleiben während der Verarbeitung im Speicher. Eine dauerhaft gespeicherte Kopie setzt die Auswahl „Anforderungsschreiben zusätzlich im Archiv speichern“ voraus.
- Bestehende Originale bleiben auch bei Mappenlöschung erhalten. Historische Dateien im eindeutig internen Anforderungsbereich kommen als Treffer für normale Archivimporte nicht infrage. Dateien außerhalb dieses Bereichs behalten ihre bisherigen Archiv- und Duplikatregeln. Insbesondere werden ältere bereits ins Archiv überführte Kopien bei fehlendem Herkunftsnachweis erhalten. Verwaiste, nie bestätigte Einreichungen aus dem vorhandenen Wiederanlaufverfahren verlieren zusätzlich eventuell verbliebene Metadaten.
- Die Scanner-Ergebnisübernahme, PDF-Erzeugung und Vorbereitung der Vorschau verwenden die vorhandenen Pfade. Neu ist die Entscheidung zwischen Analyse und Archivkopie nach der Vorschau. Belege für Checklistenpunkte benutzen weiterhin den regulären Archivimport.

## Vergleichsmessung

Synthetisches JDK-21-Mikrobenchmark ohne Android-UI oder Dateizugriffe. Gemessen wurde die Medianlaufzeit von neun Durchläufen je Wert nach drei Warmläufen. Die OCR-Testtexte waren bereits im Speicher. Die Läufe fanden auf einer geteilten Ausführungsumgebung statt und erfassen die Suchlogik. Geräteleistung, Entschlüsselungszeit und die End-to-End-Zeit der OCR sind damit nicht gemessen. Der Vergleich benutzt die Runtime-Klassen aus `8fcb83b` und dem neuen Entwicklungsstand. Der Benchmark ist als [AssistentBenchmark.java](benchmarks/AssistentBenchmark.java) ausführbar, jeweils mit dem Runtime-Klassen-JAR und der Kotlin-Standardbibliothek im Klassenpfad.

| Dokumente | Entgeltnachweis vorher / nachher | Renteninformationen vorher / nachher | Freitext vorher / nachher |
|---:|---:|---:|---:|
| 50 | 147,4 / 92,0 ms | 4,0 / 6,7 ms | 21,6 / 8,4 ms |
| 100 | 181,8 / 97,4 ms | 6,6 / 12,6 ms | 32,6 / 13,7 ms |
| 500 | 794,3 / 194,7 ms | 81,2 / 111,8 ms | 93,5 / 99,3 ms |
| 1.000 | 473,6 / 406,6 ms | 188,6 / 131,2 ms | 166,2 / 96,0 ms |
| 5.000 | 2.892,1 / 1.688,8 ms | 893,1 / 613,9 ms | 657,8 / 507,8 ms |

Bei allen Größen wurden vorher einer von drei und nach der Anpassung drei von drei passenden Entgeltnachweisen gefunden. Beide Renteninformationen und das gesuchte Freitextdokument wurden in beiden Ständen gefunden. Die kleinen Rentensuchfälle und die Freitextsuche mit 500 Dokumenten zeigen in diesen Läufen höhere Messwerte.

## Regressionstests

204 Unit-Tests waren im lokalen Lauf erfolgreich. Der Katalog enthält unter anderem verschiedene Entgeltnachweise, Monats- und Personenfilter, mehrere Renteninformationen, die Trennung von Rente, Steuer und Lohn, Kontoauszüge, Energieausweise, freie Titel, OCR-Fehler, verschlüsselte Bestände und Checklisten. Die neuen Tests prüfen die Meldereihenfolge direkter Treffer und Indexzugriffe sowie die automatische Auswahl nach Rentenausstellungsdatum. Der Android-Smoke-Test verwendet synthetische Scanner-Rückgaben und prüft das erneute Hochladen nach Mappenlöschung mit unverändertem Archivbestand. Eine physische Kamera stand nicht zur Verfügung.
