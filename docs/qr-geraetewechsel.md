# Gerätewechsel und Wiederherstellung im Gerätetest

## Zwei Handys testen

1. Installiere auf beiden Handys die signierte Version 1.26.27-test (Versionscode 61). Stelle sicher, dass beide Geräte eine PIN oder biometrische Anmeldung eingerichtet haben, ausreichend geladen sind und sich im selben privaten WLAN befinden.
2. Öffne **Einstellungen → Datensicherung & Wiederherstellung → Gerätewechsel**. Bei einer frischen Installation kann das Ziel bereits nach dem ersten Entsperren **Archiv vom bisherigen Handy übernehmen** wählen.
3. Wähle **Altes Handy** auf der Quelle und **Neues Handy** auf dem Ziel. Bestätige dich an beiden Android-Dialogen. Scanne den einmaligen QR-Code mit der Zielkamera innerhalb von zwei Minuten.
4. Vergleiche den achtstelligen Code und bestätige auf beiden Geräten. Lass die App auf beiden Geräten geöffnet. Das Ziel prüft den vollständigen Datenstrom und zeigt vor dem Schreiben ins Archiv eine Importübersicht. Erst **Archiv ergänzen** übernimmt die Daten.
5. Prüfe am Ziel Dokumente, Mappen, Notizen, Checklisten, Suche und OCR. Kontrolliere, dass das alte Archiv vollständig erhalten ist. Familienkopplungen bei Bedarf neu einrichten und alte Kopplungen bewusst separat entfernen.
6. Bei Abbruch oder WLAN-Wechsel starte mit einem neuen QR-Code. Prüfe bei fehlender Abschlussbestätigung zuerst am Ziel, ob die Übernahme bereits erfolgt ist.

## Wiederherstellungsschlüssel

Vorhandene 256-Bit-Schlüssel werden weiterhin verwendet. Neue Schlüssel enthalten 128 Bit kryptografisch zufälliges Material in 26 Base32-Zeichen, zur Anzeige gruppiert. Groß-/Kleinschreibung, Leerzeichen und Bindestriche sind bei neuen Schlüsseln tolerant. Das Format DPBACK02 verwendet HKDF-SHA-256 mit individuellem Sicherungssalz und AES-256-GCM. DPBACK01 bleibt lesbar und nutzt weiterhin den ursprünglichen Schlüssel. Es gibt keine automatische Rotation oder Löschung. Unter Schlüsseloptionen lässt sich ein alter Schlüssel freiwillig für künftige Sicherungen umstellen. Den alten Schlüssel für vorhandene Sicherungen separat aufbewahren.

Unter **Wiederherstellungsschlüssel verwalten → Schlüsseloptionen** kann der Schlüssel nach Geräteauthentifizierung kopiert, als QR angezeigt oder als separate Datei gespeichert werden. Die Schlüsseldatei enthält den Wiederherstellungsschlüssel im Klartext und ist entsprechend vertraulich. Sie gehört an einen getrennten, geeigneten Speicherort. Bei der Wiederherstellung zunächst die Sicherungsdatei wählen. Danach kann der Schlüssel eingegeben, aus der separaten Datei gelesen oder per QR gescannt werden. Der Typ DPKEY1 ist vom einmaligen Gerätewechsel-QR DPQR2 getrennt.

## Grenzen und Wiederanlauf

- Das Ziel mit bestätigten Familienkopplungen bleibt gesperrt. Freigaben, Familienidentitäten, Keystore-Schlüssel, aktive Sitzungen, fremde Caches und Lizenzen werden nicht übertragen. Der Gerätewechsel ist als reguläre Archivfunktion unabhängig von Plus.
- SRP oder ein eigener kryptografischer Handshake sind nicht erforderlich. Der bestehende gepinnte TLS-1.3-Kanal und der einmalige QR-Nachweis autorisieren genau eine Sitzung. Ein zusätzlicher zufälliger AES-Schlüssel wird erst nach Bestätigung innerhalb von TLS gesendet. Dauerhafte Zielbestandteile werden mit dem Ziel-Keystore verschlüsselt.
- Übertragbar sind die Daten des vorhandenen Archivformats einschließlich Mappen, Checklisten und OCR, zusätzlich die App-Sprache bei leerem Ziel und die bisherigen portablen OCR-Einstellungen. Sicherheits-, System-, Familien- und Lizenzzustände bleiben lokal. Bei einem befüllten Ziel werden Einstellungen bewusst beibehalten.
- Der Prozentwert bezieht sich auf fertig verarbeitete Dokumente. Die Bytezahl bezieht sich auf den verschlüsselten Nutzdatenstrom. Es gibt keine geschätzte Restzeit. Freier Platz wird konservativ vorab mit den Quelldateigrößen verglichen und während des Imports erneut geprüft. Bei vielen Duplikaten kann die Vorprüfung mehr Platz verlangen, als tatsächlich nötig ist.
- Bei Unterbrechung wird der Transfer neu gestartet. Es gibt keine Offline-Warteschlange und keine Wiederaufnahme ab Byteposition. Nach einem dauerhaft abgeschlossenen lokalen Commit kann ein Verbindungsabbruch die Abschlussmeldung der Quelle verhindern. Eine Wiederholung prüft vorhandene Inhalte erneut auf Duplikate.
- Die bestehenden Formatgrenzen pro Dokument und Metadatensatz gelten weiterhin. Spitzenbedarf und Dauer müssen auf realen Geräten mit größeren Archiven gemessen werden. Phase-1-QR-Codes werden bewusst nicht als Archivtransfer angenommen.
