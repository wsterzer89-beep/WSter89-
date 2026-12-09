# Dokumente aus anderen Android-Apps importieren

Für PDF, JPG/JPEG und PNG steht DokumentenPilot bei kompatiblen Apps unter
„Teilen“ und „Öffnen mit“ zur Verfügung. Mehrfachfreigaben können PDF und Bilder
mischen. Da Android gemischte Formate mit `*/*` ankündigt, kann DokumentenPilot
auch in der Auswahl für andere Mehrfachfreigaben erscheinen. Ungeeignete Dateien
werden bei der Prüfung abgewiesen.

Bei gesperrter App erscheint nur der Hinweis auf einen ausstehenden Import.
Nach erfolgreicher Entsperrung zeigt der Dialog die erste Seite und bietet
Dokumentname, Kategorie und eine vorhandene Mappe zur Auswahl. Die vorhandene
Dokumenttyperkennung kann anhand des Dateinamens eine vorhandene Kategorie
vorschlagen. Nach dem Speichern läuft die vorhandene lokale OCR. Die Auswahl
wird für jedes Dokument einzeln bestätigt. Bereits gespeicherte Dokumente bleiben
beim späteren Abbruch erhalten. Am Ende erscheinen die jeweiligen Anzahlen.

Der Import liest nur Android-Content-URIs und verwendet die Zugriffskontrolle
des jeweiligen Providers. Er prüft MIME-Typ, Dateisignatur, Größe, Bildabmessungen
und PDF-Lesbarkeit. Pro Freigabe gelten maximal 12 Dateien und pro Datei 20 MiB.
PDFs mit mehr als 500 Seiten oder mit Kennwortschutz werden abgewiesen. Externe
Dateien werden weder gelöscht noch geändert. Die Vorschau verwendet die
bestehende PDF-Darstellung mit einem vor dem Schreiben vom Dateisystem gelösten
Deskriptor. Bilder werden in das bestehende PDF-Archivformat umgewandelt.
Archivdateien behalten ihre AES-GCM-Verschlüsselung. Identische direkt
geteilte Quellen werden unabhängig von ihrem Namen erkannt. Für andere
Archivimporte wird zusätzlich ein zeitlich begrenzter Vergleich gleich großer
PDFs durchgeführt. Die Speicherung erzeugt keine neuen Familienfreigaben.
Bereits autorisierte Regeln für künftige Dokumente können weiterhin greifen.

Die URI-Warteschlange gilt für die laufende Activity. Bei Abbruch der
Authentifizierung, Verlassen einer aktiven Vorschau oder Prozessende muss
bei Bedarf erneut aus der Quell-App geteilt werden. Fristen, Erinnerungen und
Notizen sind in diesem Importdialog nicht verfügbar.

Praktisch mit synthetischen Dateien in E-Mail, WhatsApp, Galerie, Browser und
Dateimanager prüfen. Einzel-, Misch- und Mehrfachauswahl, „Öffnen mit“,
gesperrte und laufende App, Abbruch, ungültige oder abgelaufene URI,
Mehrfachimport desselben Dokuments und Freigaberegeln nach dem Import prüfen.
