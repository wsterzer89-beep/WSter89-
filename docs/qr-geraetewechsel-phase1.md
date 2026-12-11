# Gerätewechsel, Phase 1

## Gerätetest

1. Aktualisiere DokumentenPilot Test auf beiden Handys auf 1.26.26-test (Versionscode 60). Beide Geräte benötigen eine aktive Android-Gerätesperre und dasselbe private WLAN. Ein Gastnetz mit Client-Isolation kann direkte Verbindungen verhindern.
2. Öffne auf beiden Handys **Einstellungen → Datensicherung & Wiederherstellung → Gerätewechsel**.
3. Wähle auf dem Quellgerät **Altes Handy** und bestätige dich am Android-Dialog. Auf dem Ziel wählst du **Neues Handy**, bestätigst dich ebenfalls und erteilst bei Bedarf den Kamerazugriff.
4. Scanne den Code mit der Zielkamera. Vergleiche den achtstelligen Code auf beiden Geräten und bestätige nur bei Übereinstimmung. Der QR-Code gilt zwei Minuten.
5. Beide Geräte müssen die erfolgreiche Prüfung melden. Es werden genau 1 MiB künstlicher Daten übertragen. Dokumente, OCR, Einstellungen, Freigaben und Schlüssel des Archivs werden nicht übertragen.
6. Wiederhole mit abgelaufenem Code, Abbruch auf einem Gerät, WLAN-Wechsel und ausgeschaltetem Bildschirm. Starte für jeden Versuch auf beiden Geräten neu. Kontrolliere, dass beide Archive anschließend lesbar sind.

## Sicherheitsgrenzen

Das nur für die Sitzung erzeugte TLS-Zertifikat wird über den QR-Code gepinnt. Das Protokoll bindet Versionskennung, Sitzungskennung, lokalen Endpunkt, Zertifikatsfingerabdruck und frische Herausforderungen an rollengetrennte HMAC-Nachweise. Die Quelle darf den Testdatenstrom erst nach beidseitiger Bestätigung und atomarem Verbrauch der Einladung freigeben. Die Daten werden je Block und per SHA-256 geprüft, der Sender wartet auf die Bestätigung des Empfängers. Der Screenshot-Schutz bleibt aktiv. Kamera und QR-Decodierung arbeiten lokal mit ZXing.

Die Phase enthält keine Archivübernahme und keine Fortsetzung nach einem Abbruch. Die WLAN-Prüfung begrenzt die Verbindung auf einen direkt erreichbaren Peer. Die erste Gegenstelle kann den Versuch blockieren und damit einen Neustart erforderlich machen. Dies ist ein Verfügbarkeitsrisiko, keine Archivfreigabe. Die Lesbarkeit des QR-Codes, Android-Dialoge mit PIN oder Biometrie und die WLAN-Erreichbarkeit müssen auf realen Geräten unterschiedlicher Hersteller abgenommen werden.
