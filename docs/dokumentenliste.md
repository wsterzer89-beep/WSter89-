# Dokumentenübersicht und OCR-Status

Die Archivliste zeigt pro Dokument einen hervorgehobenen Titel,
den Status und ein Drei-Punkte-Menü. Der Titel öffnet das Dokument.
Das Menü erhält alle bisherigen Aktionen einschließlich Kategorieänderung,
Freigabe, Texterkennung und bestätigungspflichtiger Löschung.
Die aktive Kategorie steht im Kopf der Ansicht. Pro Zeile wird sie nur
angezeigt, wenn sie von der aktiven Kategorie abweicht oder kein einzelner
Kategoriefilter gesetzt ist. Familienlisten behalten den Eigentümernamen.
Die Mappenansicht nennt die geöffnete Mappe weiterhin nur im Kopf.

Der OCR-Status hat in beiden Farbschemata eine Textbeschriftung und eine
eigene Farbe. Teilweise erkannter Text bleibt für Suche und Assistent nutzbar.
Orange erscheint bei neuen mehrseitigen Analysen, wenn einige Seiten keine
Buchstaben oder Ziffern geliefert haben, andere aber Text enthalten. Das kann
auch eine absichtlich leere Seite betreffen. Ältere OCR-Ergebnisse bleiben
nutzbar und behalten den Status „Text verfügbar“, denn sie enthalten keine
seitenbezogene Vollständigkeitsangabe. Fremde Dokumente zeigen keinen
OCR-Status, da die Familienfreigabe keine solchen Metadaten überträgt.

Die OCR läuft weiterhin asynchron innerhalb der entsperrten App. Außerhalb
der App und bei Sperrung hält die vorhandene Warteschlange an. Ein getrennter,
ausdrücklich autorisierter OCR-Dienst für die Verarbeitung bei geschlossener
App ist in dieser Version nicht enthalten. Archivdateien, Verschlüsselung
und Familienfreigaben werden durch diese Darstellungsänderung nicht migriert.
