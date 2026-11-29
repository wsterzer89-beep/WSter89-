# Checklisten-Zuordnung

Die frühere manuelle Auswahl filterte auf Dokumente, die bereits in der Mappe
lagen. Ein automatisch erkannter Treffer konnte einen Punkt abhaken, obwohl
die Person oder das Jahr noch nicht geprüft war. Bei Steuerdokumenten verlangte
die Jahresprüfung außerdem eine Jahreszahl direkt hinter wenigen fest
vorgegebenen Formulierungen. Außerdem konnte die gemeinsame Normalisierung
die Dateiendung mit dem ersten Wort des PDF-Texts verbinden. Aus
`…pdf Bescheid` wurde so `…pdfbescheid`. Titel und Text werden deshalb vor
der Typbewertung getrennt ausgewertet. Gespeicherte Anforderungen behielten das Jahr,
aber keine Personen- oder Monatsfilter.

Die Auswahl eines Checklistenpunkts listet das ganze eigene Archiv. Interne
Suchvorlagen und fremde Dokumente gehören nicht zur Auswahl. Erkennungsmerkmale
aus dem Titel und bereits vorhandenen PDF-Text sind Vorschläge. Bei ähnlichen
Vorschlägen haben Dokumente aus der Mappe Vorrang. Die Suchzeile findet Personen,
Jahre und Titel, soweit die Angaben im Dateinamen oder vorhandenen Index stehen.
Unbekannte Dokumente lassen sich unabhängig davon auswählen. Mehrfachauswahl
und Korrekturen gelten jeweils für einen Checklistenpunkt. Entfernte Nachweise
bleiben im Archiv und in der Mappe. Sie können ausdrücklich wieder ausgewählt
werden. Bestehende manuelle Zuordnungen werden weiter aus dem verschlüsselten
Mappenspeicher gelesen. Alte automatisch ermittelte Treffer müssen bestätigt
werden, bevor sie einen Punkt abhaken.

Der Steuerzeitraum aus einem eindeutigen Inhaltsmerkmal hat Vorrang vor einem
Jahr im Dateinamen. Fehlt er, kann ein eindeutiges Dateinamenjahr einen Vorschlag
stützen. Bei mehreren möglichen Jahren bleibt das Dokument manuell auswählbar.
Die Zuordnung verwendet den bestehenden Textindex und startet keine OCR.

## Prüfung der automatischen Zusammenstellung

Die Sammelsuche verlor nach der Erkennung die Verbindung zwischen einem
Vorschlag und den Checklistenpunkten. Die Übernahme legte gewählte Dokumente
nur in die Mappe. Passende Dokumente, die schon in der Mappe lagen, kamen in
der Vorschlagsliste nicht vor. Dadurch konnten offene Punkte trotz geeigneter
und gewählter Belege weiterhin offen bleiben.

Die Sammelsuche behält jetzt die möglichen Checklistenpunkte je Dokument,
zeigt vorhandene Belege zuerst und markiert keine Auswahl vorab. Bei
Übernahme wird ein eindeutig zugeordneter Checklistenpunkt bestätigt.
Mehrdeutige Vorschläge können in der Mappe abgelegt und anschließend
gezielt zugeordnet werden. Der Speicherschritt prüft aktuelle Ausschlüsse
und überspringt aus dem Archiv entfernte Belege. Der Dokumentenassistent
berücksichtigt außerdem Namensbestandteile in Dateinamen mit Unterstrichen
und lokalisierte Bezeichnungen in strukturierten Anfragen.
