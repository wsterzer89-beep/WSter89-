# Textindex und Scanablage · 1.21.0-test

Die Anzeige zählte zuvor die Dateinamen im OCR-Verzeichnis unabhängig
vom Dokumentkatalog und davon, ob die verschlüsselte Datei Text enthielt.
Verwaiste Einträge und leere OCR-Ergebnisse konnten wie verfügbare Texte
erscheinen. Die Zählung verwendet jetzt dieselben eindeutigen lokalen
Dokument-IDs für beide Zahlen. Beim Entsperren werden verwaiste und
strukturell unbrauchbare Indexdateien entfernt. Fehlerhafte
Authentifizierungstags werden beim bedarfsgerechten Lesen erkannt.
Diese Korrektur berührt ausschließlich den OCR-Index. Vorhandener
brauchbarer Text bleibt erhalten.

Scannergebnisse liefen durch die Metadaten- und Größenvorgaben des
allgemeinen Dateiimports. Der Quellcode konnte deshalb ein gültiges PDF
abweisen, wenn der Scanner optionale Metadaten nicht lieferte oder das
PDF über 20 MiB groß war. Für den Scanner nutzt die App jetzt den
gewährten Content-URI ohne erforderliche Provider-Metadaten. Die
Scannergrenze beträgt 64 MiB. Das Format und die gerenderte Vorschau
werden vor der Ablage geprüft. Der Dateiimport behält seine 20-MiB-Grenze.
Die genaue Ursache auf dem ursprünglichen physischen Gerät ist ohne
dieses Gerät und dessen Scanner-URI nicht direkt reproduzierbar.

Die Datei wird nach Vorschau und Duplikatentscheidung verschlüsselt
abgelegt. OCR läuft danach getrennt. Leere Erkennungsergebnisse werden
als „Kein Text erkannt“ festgehalten und erzeugen keinen leeren
Textindex. Fehlgeschlagene Erkennung kann erneut gestartet werden.
Ein bereits vorhandener nutzbarer Index wird bei einem fehlgeschlagenen
Wiederholungsversuch beibehalten. Scheitert die Ablage, bleibt die
Vorschau während der aktiven, entsperrten Sitzung für einen erneuten
Versuch im Arbeitsspeicher. Sperren, Abbruch und Verlassen der Sitzung
verwerfen die gepufferten Daten. Die App legt keine dauerhafte
unverschlüsselte Kopie an.

Das zentrale Einfügen-Menü enthält Scan, Datei, Foto und Galerie. Neue
EML-Dateien, Nachrichten und reine Texteingaben sind keine Importquellen
mehr. Archivierte PDFs und bestehende verschlüsselte Textindizes bleiben
nutzbar. Vorhandene EML-Originale und bestehende Anhangverknüpfungen bleiben
im Altbestands-Lese- beziehungsweise Exportpfad erhalten. Unterstützte
Dateianhänge lassen sich weiterhin per normalem Dateiimport oder Teilen
ablegen.
