# Duplikatprüfung vor der Ablage · 1.20.0-test

Die Ablage prüft das eigene Archiv unabhängig von Ordner und Kategorie.
Bei bytegleich archivierten PDFs ist SHA-256 maßgeblich. Für umgewandelte
Quellen berücksichtigt die App zusätzlich einen Fingerabdruck der
ursprünglichen Quelldaten. Bei gleichem Titel und abweichenden Bytes zeigt
sie einen eigenen Hinweis. Titelzusätze wie „(1)“ und „Kopie“ werden beim
Vergleich berücksichtigt. Personennamen und vierstellige Jahreszahlen
bleiben Teil des Titelvergleichs.

Bereits vorhandene OCR-Indextexte werden über verschlüsselte Fingerabdrücke
verglichen. Für die neue PDF liest die App bis zu zehn Seiten einer bereits
vorhandenen Textebene. Eingetippter oder geteilter Text wird direkt
verwendet. Die Duplikatprüfung startet keine OCR. Textähnlichkeit ist stets
ein Hinweis. Unterschiedliche Zahlengruppen im Text begrenzen die
Ähnlichkeitssuche, ersetzen aber keine Prüfung von Person und Zeitraum.

Die Prüfung ist Teil des zentralen Speichervorgangs für Scan, Datei,
Foto, Galerie, E-Mail und deren Anhänge, Text, Android-Teilen, lokale
Familienkopien und Einreichungen in der sichtbaren Familiensitzung.
Ein Mehrfachimport verarbeitet seine Dokumente nacheinander. Die bereits
bestätigten Dateien fließen in die nächste Prüfung ein.

Der Dialog zeigt den erkannten vorhandenen Titel, Kategorie und Mappen.
Die geschützte Vorschau kann seitenweise geöffnet werden. Ablehnen und
Abbrechen lassen das bestehende Dokument und die Quelle unangetastet.
Eine bestätigte zusätzliche Ablage erhält eine separate ID.

Fingerabdrücke sind AES-GCM-geschützte Metadaten. Die App berechnet fehlende
Altbestandsprüfsummen bedarfsgerecht für Kandidaten gleicher Dateigröße.
Sie lädt erkannte Texte nur, wenn eine brauchbare Textgrundlage für den
Vergleich besteht, und verwendet Fingerabdrücke bis zu einer Änderung
des OCR-Index wieder. Die Prüfung und das Schreiben laufen auf einem
Hintergrundthread. Es gibt keinen periodischen Archivscan und keine
automatische Archivbereinigung.

Die Textprüfung kann bei reinen Bild-PDFs ohne verfügbaren Text, langen
Dokumenten oder nicht unterstützten Textebenen ausfallen. Titel- und
Inhaltsprüfsumme bleiben in diesen Fällen verfügbar. Die Abnahme auf
echten Geräten umfasst Kamera, Scanner, Galerie und Familie. Die
Mikromessung mit vorberechneten Prüfsummen misst nur den Vergleich des
Katalogs, ohne PDF-Verarbeitung, Keystore- und Dateizugriffe.
