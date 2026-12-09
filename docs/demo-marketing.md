# DokumentenPilot Demo

`gradle assembleDemo -PdpDemo=true` erstellt die getrennte APK mit Paketkennung `de.dokumentenpilot.app.demo`. Das Demo-Bundle ist deaktiviert. Test und Produktion verwenden weiter die vorhandenen Varianten und getrennte App-Daten samt Android-Keystore-Namensraum.

Die Demo enthält 48 synthetische PDFs mit verschlüsseltem Archiv und Textindex, eine Baufinanzierungsmappe aus der bestehenden Zuordnung sowie drei fiktive Familienidentitäten. Automatische Hintergrundanzeigen und eingegangene Kataloge sind in der Demo lokale Beispiele. Der Build hat weder Internet- noch Billing-Berechtigung. Verbindungswege sind gesperrt. Die Demo nimmt keine externen Dokumente über Kamera, Scanner, Dateiauswahl oder Android-Teilen an.

Der Workflow **DokumentenPilot Demo und Marketing** installiert die APK im Android-Emulator. Er prüft die App-Kennung, das Erscheinungsbild der Archivübersicht, das Suchergebnis und die angezeigten Ansichten. Die Store-Grafiken verwenden vollständige Screenshotdateien aus diesem Lauf in einem separaten Layout. Texte, Farben und Fassungen der App-Oberfläche selbst werden im Grafiksatz nicht nachgebaut.

Die Aufnahme für das Scannen zeigt das in der App vorhandene Importmenü. Die Demo verwendet keine realen Scanneraufnahmen. Die Plus-Seite zeigt die lokale Demo-Freischaltung. Die Grafiken sollen erst mit den tatsächlich verfügbaren Funktionen im Store eingesetzt werden.
