# Autorisierte OCR außerhalb der App

Die bisherige MainActivity unterbrach ihre eigene OCR-Arbeitsroutine in
`onStop()`. Die nächste Analyse war außerdem an die entsperrte Vordergrundansicht
gebunden. Beide Ausführungspfade liegen jetzt im nicht exportierten
`OcrHintergrundDienst`. Die Activity verwaltet nur die Oberfläche, die lokale
Sitzungsberechtigung und das Laden bereits verschlüsselter Ergebnisse.

Unter **Einstellungen → PDF-Texterkennung → Texterkennung außerhalb der App
erlauben** lässt sich für die aktuell ausstehenden Dokumente eine Laufzeit von
30 Minuten, einer Stunde oder bis zum Abschluss wählen. Die Ladeoption kann
zusätzlich eingeschaltet werden. Erst die Bestätigung aus der entsperrten App
berechtigt den Dienst. Für neu eingereihte Dokumente ist eine weitere
Bestätigung nötig. Die Voreinstellung für OCR außerhalb der App ist aus.

## Berechtigungsgrenze

Der Dienst verwendet Androids Foreground-Service-Typ `dataSync` für lokale
Dateiverarbeitung. Seine Benachrichtigung zeigt nur Anzahl, Seitenfortschritt
und Status. Pausieren, Fortsetzen und Abbrechen sind über die Benachrichtigung
möglich. Ein nur während der Berechnung gehaltener partieller Wake Lock erlaubt
die Verarbeitung bei ausgeschaltetem Display. Der Dienst endet nach dem letzten
autorisierten Auftrag, beim Ablauf oder bei Entzug der Voraussetzungen. Android
kann einen Dienst nach seinen eigenen Zeit- und Energieregeln früher beenden.

Die Freigabe enthält ausschließlich einen im Speicher gehaltenen Satz lokaler
Dokument-IDs und gegebenenfalls eine monotone Frist. Die Startabsicht enthält
nur ein einmalig geprüftes Token. Der Dienst akzeptiert weder URIs noch Pfade
oder Schlüssel über Intents. Er prüft die Freigabe, Gerätesicherheit, erlaubte
Benachrichtigung und den Warteschlangeneintrag vor erneutem Zugriff oder
Speichern. Ein einzelner Worker verhindert parallele Analysen. Neustart,
Prozessende und erzwungenes Stoppen vernichten die In-Memory-Freigabe. Es gibt
keinen Boot-Empfänger und keine Wiederherstellung der Autorisierung.

Der vorhandene nicht exportierbare Android-Keystore-Schlüssel und das
AES-GCM-Format bleiben erhalten. Der Dienst speichert oder exportiert keinen
Schlüssel. Entschlüsselte Bytepuffer werden nach Gebrauch geleert. Die lokale
App-Sperre beim Verlassen bleibt aktiv. Die OCR-Datei bleibt verschlüsselt;
der Dienst liefert der Activity nur Status und ID, keine Klartexte. Familien-
Hintergrundfreigaben verwenden unverändert ihren separaten Dienst.

## Prüfung

Der Instrumentierungstest speichert drei synthetische mehrseitige PDFs.
Er prüft Fristablauf, Abbruch und Pause/Fortsetzen über die Benachrichtigung.
Anschließend wechselt der Emulator zum Startbildschirm und in die
Android-Einstellungen, simuliert das Laden und schaltet danach den Bildschirm aus. Die
Benachrichtigungsaktion setzt die OCR im gesperrten Zustand fort.
Der Test erwartet Seitenfortschritt und zwei verschlüsselte Endergebnisse,
während der Bildschirm ausgeschaltet bleibt. Das dritte, nicht autorisierte
Dokument muss ohne OCR-Ergebnis bleiben.

Physische Gerätetests bleiben erforderlich: mehrere Minuten mit gesperrtem
Bildschirm und verschiedenen Energiesparmodi, tatsächliche Ladewechsel,
30-Minuten- und 1-Stunden-Laufzeiten, Neustart, erneute Authentifizierung und
OEM-spezifische Dienstbeschränkungen.
