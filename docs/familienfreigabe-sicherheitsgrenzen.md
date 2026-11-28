# Familienfreigabe: Sicherheitsgrenzen

Die lokale Einladungssimulation und das Berechtigungsmodell aktivieren keine Freigabe. PRODUKTIV_AKTIV bleibt false.

Vor Produktivbetrieb erforderlich:
- Authentifizierte, gerätegebundene Identitäten; keine vertrauenswürdigen IDs aus unvalidierten Client-Eingaben.
- Serverseitig atomare, einmalige Einladungsannahme mit vertrauenswürdiger Zeit und Widerrufsprüfung.
- Kryptografisch zufällige Einladungstoken; keine Dokumentdaten in Einladungslinks.
- E2EE mit geprüfter Schlüsselverteilung, Gerätewiderruf und Schlüsselrotation.
- Serverseitige Zugriffskontrolle für alle Objekte und Metadaten.
- Keine Freigabe ohne explizite Zustimmung des Eigentümers.
- Widerruf verhindert zukünftigen Zugriff, kann bereits exportierte Klartexte nicht zurückholen.
- Tests für konkurrierende Annahmen, Replay, Offline-Konflikte und fremde Archivgrenzen.

Kein Backend, keine Konten und keine kostenpflichtigen Dienste eingerichtet. Die lokale Simulation ist kein Sicherheitsnachweis für einen verteilten Betrieb.

## 1.8.0-test · Dokumentaktionen

Der bisherige Hintergrunddienst lieferte Dokumente aus, übergab aber keine
Schreibfunktionen an das Archivprotokoll. Beim Umbenennen und Verschieben in eine
Kategorie prüft das Eigentümergerät jetzt die aktive WLAN-Freigabe, die aktuelle
Geräteberechtigung, private Ausnahmen und den erwarteten Ausgangszustand. Änderungen
laufen nacheinander auf demselben Thread wie lokale Archivänderungen. Veraltete
Änderungen werden abgewiesen. Die verschlüsselte PDF bleibt dabei unverändert.

Übernehmen, Versenden und Exportieren sind separat zu erteilende Rechte. Jede
Übertragung prüft das konkrete Recht und das Leserecht vor dem Lesen, während des
Sendens und erneut vor der Freigabebestätigung. Erteilte Rechte für frühere
Versionen werden nicht aus Leserechten ergänzt. Bereits rechtmäßig erstellte Kopien
bleiben bei Empfängern bestehen.

Übernommene PDFs werden mit dem Schlüssel des Zielarchivs verschlüsselt. Der
Empfänger wählt Kategorie und optional eine bestehende oder neue Mappe. Identische
bereits übernommene PDFs werden unabhängig vom Ursprung erkannt. Für sonstige
Archivimporte läuft zusätzlich ein zeitlich begrenzter Vergleich gleich großer
PDFs. Das Android-Teilen-Menü erhält eine befristete Lese-URI zu einem Speicherpuffer.
Beim Export bestimmt der Nutzer den Speicherort über den Android-Dateidialog.
Der Dateianbieter oder die ausgewählte Ziel-App kontrolliert dort die erhaltene Kopie.

Beide gekoppelten Geräte benötigen für das erweiterte Wiederverbindungsprotokoll
diese Version. Der Betriebssystemprozess muss für eine aktive Hintergrundfreigabe
verfügbar bleiben. Löschanfragen und eingereichte PDFs benötigen weiterhin eine
geöffnete Eigentümeroberfläche. Ein Editor für Änderungen am PDF-Inhalt ist nicht
enthalten. Der Assistent in der Dokumentaktion wertet den freigegebenen Titel aus.

Praktisch mit zwei Geräten und vorhandener Originalsignatur prüfen: Update über die
vorherige Version, Hintergrundzugriff bei ausgeschaltetem Bildschirm, Umbenennen und
Verschieben, gleichzeitige Änderungen, WLAN-Wiederverbindung, Ablauf und Widerruf
während einer Übertragung. Auch Zielmappe, Mehrfachübernahme, native Teilen-Ziele und
Dateianbieter für den Export auf echten Geräten prüfen.
