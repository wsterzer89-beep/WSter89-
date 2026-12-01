# Aufnahme, Anforderungsschreiben und Suche

## Befunde und Prüfungen

| Beobachtung | Befund im Quellcode | Korrektur und Test |
| --- | --- | --- |
| Foto und Scan scheitern in Archiv oder Assistent | Foto und Scan riefen denselben Google-Scanner auf. Das Importziel lag nur im Arbeitsspeicher. Wenn Android die Activity während der Kamera neu erstellte, konnte ein erfolgreiches Ergebnis ohne Ziel verworfen werden. Die ältere Meldung „Die Freigabe enthält keine lesbaren Dokumente“ kam ursprünglich aus dem gemeinsamen ungültigen Importstatus; im Stand 1.23 war die Scanner-Meldung bereits getrennt. | `MainActivity` speichert das Importziel bei einer Activity-Neuerstellung. „Foto aufnehmen“ und das Fotografieren eines Schreibens nutzen `ACTION_IMAGE_CAPTURE` mit einem begrenzten FileProvider-Pfad. Mehrseitige GMS-Scans behalten PDF- und JPEG-Verarbeitung. Der Android-Test simuliert eine Kamerarückgabe über die echte Activity-Result-Schnittstelle und prüft Klartextfreiheit der Archivdatei, Entschlüsselbarkeit und Bereinigung. |
| Direkt hochgeladene Vorlage findet nichts | Der Upload bestätigte die Ablage und öffnete die Mappe, während ein separater OCR-Auftrag erst später die Anforderungen verarbeitete. Der Ablage-Dialog kannte weder das Ergebnis der Anforderungsanalyse noch deren Fehler. | Archivwahl, Upload und Foto benutzen den gleichen Vordergrund-Analysepfad mit Abbruch, Wiederholung, verschlüsseltem Index und Zuordnung nach erfolgreicher Extraktion. `FamilienUpdateDatenTest` prüft die gemeinsame Zuordnungs- und Speicherlogik. |
| September wird übersprungen | `AssistentDatum` kannte den kompakten Dateischlüssel `202609` und weitere Abrechnungsbezeichnungen nicht. Die konkrete Schreibweise des Belegs auf dem Testgerät ist unbekannt. | `DokumentSucheRegressionTest` prüft August bis Oktober mit dem kompakten September-Titel und wiederholt den Test ohne September. Juli wird nicht verknüpft. |
| Kontoauszüge zählen trotz Lücken | Die bisherige Abdeckung projizierte jedes Dokument auf einen oder mehrere Monate. Teilzeiträume innerhalb eines Monats konnten als voller Monat gelten. | `KontoAbdeckung` vereinigt erkannte Tagesintervalle, prüft Lücken und verhindert die automatische Vermischung unterschiedlicher erkannter IBANs. Die Tests prüfen unter anderem eine Teilmonatslücke, Überschneidungen und ein reines Ausstellungsdatum. |
| Allgemeine Suche verfehlt Varianten | Die Suche prüfte reine Dokumentenbegriffe über Synonyme und andere Anfragen hauptsächlich als zusammenhängende Zeichenfolge. | `AssistentSuche` prüft erkannte Arten mit fachlichen Datumsangaben und ergänzt die allgemeine Suche um normalisierte Tokens und eine begrenzte Abweichung auf Wortebene. Die Tests prüfen Synonyme und Formate sowie den Ausschluss eines falschen Monats oder Steuerjahrs. |
| Doppelter Upload in eine Mappe | Die allgemeine Duplikatwarnung erlaubte auch im Checklistenpfad eine zweite Datei. | Die Bestätigung einer identischen Datei im Checklistenpfad liefert deren vorhandene Archiv-ID. Gleiche Titel mit anderem Inhalt bleiben separat. Die Routine legt beim Verknüpfen weder eine Datei noch einen Indexeintrag an und ändert auch keine bestehenden Notizen. |

## Geräte-Diagnose

Die Debug-APK schreibt unter `DokumentenPilotImport` fest definierte
Schrittkennungen. Ein Gerät mit aktiviertem USB-Debugging kann sie mit
`adb logcat -s DokumentenPilotImport:I` auslesen. Die Meldungen enthalten
keine Titel, Pfade, URIs, Inhalte, Personen, Schlüssel oder Fehlerdetails aus Exceptions.
Unter anderem gibt es Kennungen für Start, Abbruch, fehlendes Importziel,
erhaltenes Ergebnis, abgelehnte Quelle, Vorschau und verschlüsselte Ablage.
Die Diagnose ist über das Android-Debug-Flag begrenzt.

Die Kamera verwendet einen separaten FileProvider. Der schreibgeschützte PDF-Provider hatte in der ersten Emulator-Gegenprobe die Ausgabe verweigert und bleibt für PDFs zuständig. Die Kamera schreibt ausschließlich in einen privaten Cachepfad, dessen
einzelne URI vorübergehend an die Kamera-App vergeben wird. Die App
entzieht die Berechtigung bei Rückkehr und entfernt die Datei nach dem
Einlesen oder Abbruch. Verwaiste Kamera-Dateien werden beim nächsten
Start entfernt. Der Verarbeitungspfad erfordert weiterhin eine
entsperrte Sitzung. Archiv- und Indexformat benötigen keine Migration.

## Grenzen

Die konkrete Ursache des beobachteten Gerätefehlers ist erst aus dessen
Schrittkennungen oder einem reproduzierten physischen Kameratest belegbar.
Der Emulator ersetzt weder einen echten Kamerasensor noch den gerätespezifischen
Google-Scanner. Fehlende OCR-Merkmale können abweichende Personen oder Konten
unkenntlich machen. Mehrere eindeutig erkannte Konten beziehungsweise
Gehaltsabrechnungsempfänger erfordern eine Auswahl. Die Tagesabdeckung setzt
lesbare Intervalle voraus. Sie ist keine Prüfung von Salden oder Kontobuchungen.
Kontoauszugsanforderungen mit expliziten Teilmonaten werden in der Checkliste
weiterhin auf Monatsebene angezeigt. Die allgemeine Suche verwendet vorhandene
Indexdaten im Arbeitsthread. Eine vollständige OCR wird durch die Suche nicht gestartet.
