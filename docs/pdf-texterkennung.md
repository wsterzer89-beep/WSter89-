# PDF-Texterkennung · 1.11.0-test

Bisher wurde jede PDF-Seite gerendert. Auf schwachen lateinischen Ergebnissen
konnten zusätzlich mehrere lokale Sprachmodelle und Drehungen folgen. Ein
Import startete jeweils einen separaten Thread mit den vollständigen PDF-Bytes.
Die Erkennung selbst war serialisiert, also konnten wartende Threads weiterhin
Speicher belegen. Bereits vorhandene OCR-Indexdateien wurden beim Import nicht
vollständig neu erzeugt. Der Index wurde beim Entsperren geladen, damit seine
entschlüsselten Einträge außerhalb der Sitzung nicht angezeigt wurden.

PDF-Text wird jetzt seitenweise vor der Erkennung geprüft. Android 15 nutzt die
native PDF-API. Frühere Versionen versuchen die Extraktion mit PDFBox-Android im
Speicher und mit einer begrenzten Ausgabemenge. Hat eine Seite zu wenig
brauchbaren Text, verwendet sie weiter die bisherige lokale Raster-OCR und
Spracherkennung. Text- und Bildseiten werden in Originalreihenfolge kombiniert.
Die Analyse verwendet einen vor dem Schreiben anonymisierten PDF-Dateideskriptor.

Erst nach dem verschlüsselten Import wird die stabile Dokument-ID in die
Warteschlange aufgenommen. Eine einzelne Arbeitsroutine verarbeitet höchstens
ein PDF gleichzeitig und lädt es erst bei Bedarf. Bereits indexierte, unveränderte
Dokumente werden übersprungen. Umbenennen, Verschieben, Kategorisieren und Freigeben
verändern den Index nicht. Ein erfolgreiches Ergebnis wird einzeln im vorhandenen
AES-GCM-Index gespeichert und danach für Suche und Assistent verfügbar. Der Index
wird beim Entsperren wie bisher geladen. Das Dateiformat bleibt gleich.

Unter „PDF-Texterkennung“ gibt es Automatik, manuellen Betrieb, Deaktivierung,
optionalen Ladebetrieb für automatische Aufträge, Pause, Fortsetzen, Abbrechen
und Sammelanalyse. Einzelne Dokumente können aus der Archivliste eingereiht
werden. Abbruch entfernt geplante Aufträge, lässt vorhandene Texte erhalten und
hat keinen Einfluss auf die PDF. Die Warteschlange enthält nur IDs und
Ablaufinformationen. Beim Sperren oder Wechsel in eine andere App stoppt der
laufende Auftrag, soweit die OCR-Bibliothek den Abbruch sofort unterstützt. Es
wird kein Ergebnis nach der Sperre übernommen. Nach dem Entsperren und nach dem
Neustart beginnt das unterbrochene Dokument erneut auf Seite 1. Nur das eigene
Archiv wird indexiert, einschließlich ausdrücklich ins eigene Archiv übernommener Kopien.

Ein Emulatorvergleich misst dieselbe synthetische dreiseitige PDF mit zwei
Textseiten und einer Bildseite über den alten Rasterpfad und den neuen
Hybridpfad. Die Messung enthält Startkosten und ist keine Akku- oder
Speicherempfehlung für echte Geräte. Auf echten Geräten bleiben insbesondere
RAM, Akku, Ladezustandswechsel, lange Stapel und Wechsel zwischen entsperrter App,
Systemhintergrund, Sperrbildschirm und Neustart zu prüfen.
