# Verschlüsselte Datensicherung und Wiederherstellung

DokumentenPilot 1.26.18-test (VersionCode 52) ergänzt in den Einstellungen **Datensicherung & Wiederherstellung**. Die Funktion ist unabhängig von Plus. Die Demo bleibt auf synthetische Ansichten begrenzt. Die bestehende Gerätetest- und Play-Paketkennung wird weiterverwendet.

## Datensicherung erstellen

1. App entsperren und im neuen Einstellungsbereich den Wiederherstellungsschlüssel anzeigen.
2. Den vollständigen Schlüssel getrennt vom Handy aufbewahren. Für das Wiederherstellen werden sowohl die Sicherungsdatei als auch dieser Schlüssel benötigt. Das Google-Konto kennt den Schlüssel nicht.
3. Über Androids Dateiauswahl eine neue Sicherungsdatei speichern. Lokaler Speicher, USB und Anbieter wie Google Drive sind nutzbar, soweit sie der Android-Dateiauswahl schreib- und lesbaren Zugriff anbieten.
4. Eine Datei zählt erst nach vollständiger Rückleseprüfung mit Authentifizierung und SHA-256-Vergleich als erfolgreich. Zeitpunkt und Bytezahl beziehen sich auf die zuletzt überprüfte Datei. Bei einem Fehler versucht die App ausschließlich, die neu erzeugte Teildatei zu entfernen.

## Automatische Datensicherung

Standardmäßig aus. Der Nutzer kann täglich, wöchentlich oder alle 30 Tage mit optionaler WLAN- und Ladebedingung wählen. Der Anbieter muss Androids dauerhaften Ordnerzugriff, Schreib- und Lesezugriff sowie das Erstellen neuer Dateien in diesem Ordner unterstützen. Eine manuelle Dateiauswahl oder eine installierte Drive-App garantiert diese Fähigkeiten nicht.

Eine fällige Sicherung startet beim Öffnen beziehungsweise Entsperren der App. Die App startet dafür keinen Hintergrunddienst und verwendet den Archivzugriff erst nach Entsperrung. Verlässt der Nutzer die App, wird der Vorgang am nächsten Prüfpunkt beendet. Bei nicht erreichbarem Anbieter, fehlendem Netz oder Widerruf des Ordnerzugriffs entsteht kein neuer Erfolgsstand. Jede automatische Datei hat einen eigenen Namen. Vorherige Sicherungen bleiben erhalten.

## Archiv wiederherstellen

1. App auf dem Zielgerät einrichten und entsperren. In den Einstellungen eine Sicherungsdatei wählen und den Wiederherstellungsschlüssel eingeben.
2. Die App authentifiziert jeden Datensatz einschließlich des Abschlusses der Datei. Neue Dateien werden bis zur Bestätigung ausschließlich mit dem Archivschlüssel des Zielgeräts verschlüsselt zwischengespeichert.
3. Die Vorschau zeigt neue Dokumente und Mappen sowie bereits vorhandene Dokumente. Identische Inhalte werden per SHA-256 erkannt. Bestehende Versionen behalten ihre Namen, Notizen und Kategorien. Neue Mappen werden hinzugefügt, vorhandene Dokumente können als Nachweise darin wiederverwendet werden.
4. Nach Bestätigung werden neue Daten übernommen. Ein lokal verschlüsseltes Rollback-Protokoll erlaubt die Wiederherstellung des alten Index und der alten Mappen bei Fehlern. Nach einer Prozessunterbrechung wird das Protokoll vor Öffnen des Archivs ausgewertet. Falls die Rücksicherung selbst wegen eines Speicherfehlers scheitert, bleibt das Protokoll bis zum nächsten erfolgreichen Versuch erhalten.
5. Die Funktion verlangt ein Ziel ohne aktive Familienkopplung, damit bereits bestehende Freigaben importierte Dokumente nicht erfassen. Auf einem neuen Gerät müssen Familienmitglieder nachher erneut gekoppelt werden. Vorhandene Kopplungen werden durch die Funktion nicht gelöscht.

## Umfang und Format

DPBACK01 ist ein versioniertes Format mit zufällig erzeugtem 256-Bit-Wiederherstellungsschlüssel. Es verwendet AES-256-GCM mit frischen IVs pro Datensatz und authentifiziert Archivkennung, Datensatztyp und Reihenfolge. EOF ohne authentifizierten Abschluss, ein falscher Schlüssel, ein beschädigter Datensatz und nachgestellte Daten werden abgelehnt. Die Sicherung verarbeitet maximal ein Dokument und seinen OCR-Eintrag pro Schritt. Sicherheitsgrenzen dieser Version sind 20.000 Dokumente je Sicherung, 32 MiB für Metadaten oder einen OCR-Datensatz und bis zu 64 MiB pro PDF. Die PDF-Grenze entspricht der bestehenden Obergrenze des lokalen Scanners. Der momentane Speicherbedarf hängt vom größten einzelnen Dokument ab.

Gesichert werden eigene Archivdokumente, Titel, Kategoriezuordnungen, eigene Kategorien, Mappen, Checklisten, Notizen und vorhandene OCR-Texte sowie die OCR-Einstellungen für Modus, Ladebedingung und Pause. Die drei Einstellungen werden nur in ein leeres Zielarchiv übernommen. Die App leitet die Duplikatmerkmale beim Import aus dem Inhalt ab. Geräte- und Sicherheitskonfigurationen bleiben auf dem jeweiligen Gerät. Familienverbindungen, fremde Freigabecaches, Zugangsdaten, Zahlungsnachweise, private Geräteschlüssel, temporäre Dateien und OCR-Warteschlange sind ausgeschlossen. Die Daten gehen über die Systemdateiauswahl an den ausdrücklich gewählten Anbieter. Es gibt keinen Dokumentenserver oder neue Manifest-Berechtigungen.

Der Wiederherstellungsschlüssel wird nach ausdrücklicher Bestätigung auf diesem Gerät im verschlüsselten Einstellungsspeicher aufbewahrt. Er wird nicht in die Sicherungsdatei eingebaut. Die App bietet hier keine Passphrase oder Schlüssel-Reset-Funktion. Während Sicherung, Wiederherstellung und Schlüsseleingabe bleiben die vorhandenen Schutzmechanismen aktiv und die Werbung bleibt auf die normale Startseite beschränkt.

## Gerätetest 1.26.19-test

Die Android-Dateiauswahl läuft als eigene Activity. Bei sofortiger App-Sperre kann sie die vorherige Archivsitzung beenden. Die Dateiauswahl wird getrennt von der Sicherheitsfreigabe behandelt. Bei Activity-Neuerstellung bleibt die ausgewählte URI in der Sitzung vorgemerkt. Der Dialog zur Schlüsseleingabe erscheint erst nach Freigabe und Rückkehr in die App. Geht die Leseerlaubnis verloren, verlangt die App eine erneute Dateiauswahl. Sie fordert dafür weder dauerhaften noch allgemeinen Speicherzugriff an.

Die Meldung „Sicherheitsvorgang fehlgeschlagen“ steht so nicht im untersuchten Wiederherstellungscode. Die bisherige Sammelmeldung konnte unterschiedliche Fehler nach der Schlüsseleingabe verdecken. Beim Authentifizieren des ersten Blocks kann die App einen falschen Schlüssel nicht sicher von einem manipulierten Dateianfang unterscheiden. Dafür gibt es einen gemeinsamen Hinweis. Fehlender Dateizugriff, unpassendes Dateiformat, später festgestellte Beschädigung, Abbruch und ein Fehler am Zielschlüssel werden getrennt angezeigt. Die Datei wird weiterhin im unveränderten Format DPBACK01 gelesen.
