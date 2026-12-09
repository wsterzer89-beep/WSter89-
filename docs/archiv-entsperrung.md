# Archiv entsperren · 1.9.0-test

DokumentenPilot verwendet die Android-Bildschirmsperre. Bestehende Installationen
starten mit der bisherigen Android-Methode. In den Sicherheitseinstellungen kann
der Eigentümer das Archiv sofort lokal sperren oder nach erneuter Prüfung der
Android-Geräteanmeldedaten die bevorzugte Methode wechseln. Ab Android 11 kann
Android Biometrie der Klasse 3 anbieten, sofern ein unterstützter Sensor angemeldet
ist. Android entscheidet anhand seiner Gerätekonfiguration, ob Fingerabdruck oder
Gesichtserkennung zum Einsatz kommt. Geräte-PIN, Passwort und Muster bleiben
je nach eingerichteter Android-Sperre verfügbar. Android verwaltet Fehlversuche,
Wartezeiten und die temporäre Sperre der Biometrie.

## Schlüssel und Hintergrundfreigaben

Der nicht exportierbare AES-GCM-Schlüssel `DokumentenPilotSchluessel` im Android
Keystore und das vorhandene Archivdateiformat bleiben erhalten. Der existierende
Schlüssel ist an die App-Identität gebunden und wird sowohl für lokale Dokumente
und OCR-Daten als auch für ausdrücklich freigegebene Inhalte im WLAN genutzt.
Der Schlüssel wurde ohne nutzerbezogene Keystore-Authentifizierung pro Verwendung
angelegt. Die Android-Entsperrung regelt daher die lokale Benutzeroberfläche.
Der Hintergrunddienst prüft zusätzlich seine Freigabe, die Geräteidentität und
das WLAN. Gewöhnliches lokales Sperren beendet laufende Hintergrundfreigaben
nicht. Ein bestätigter Wechsel der Entsperrmethode beendet sie.

Ohne sichere Android-Bildschirmsperre bleibt das Archiv gesperrt. Das gilt auch,
wenn der Eigentümer die Android-Sperre nachträglich entfernt. Die App bietet den
Sprung zu Androids Sicherheitseinstellungen an. Neue Familien-Hintergrundfreigaben
und relevante Zugriffe setzen eine konfigurierte Android-Sperre voraus. Ein
fehlender oder unbrauchbarer Archivschlüssel bei vorhandenen verschlüsselten
Dateien führt zu einer Meldung. Die App erzeugt in diesem Fall keinen Ersatz.

## Eigene PIN und eigenes Passwort

Eine eigene PIN vor dem bisherigen Schlüssel wäre nur eine Oberflächensperre.
Der vorhandene Keystore-Schlüssel kann weder exportiert noch nachträglich an
ein App-Passwort gebunden werden. App-PIN und App-Passwort werden deshalb in
dieser Version nicht angeboten. Androids Bildschirmsperre bleibt die verfügbare
Alternative. DokumentenPilot bietet keine eigene Kennwortwiederherstellung.

Eine spätere sichere Lösung erfordert ein separates, auditiertes Schlüsseldesign
mit einem durch die Zugangsdaten gesicherten Archivschlüssel, Schutz gegen
Offline-Raten und einer transaktionalen Migration der bestehenden Daten. Der
Hintergrunddienst müsste getrennt revokierbare, eingeschränkte Schlüsselrechte
erhalten. Vor einer Migration müssen insbesondere Abbruch, Wiederaufnahme und
Datenverlustschutz verifiziert werden.

## Gerätetests

Auf realen Geräten prüfen: Fingerabdruck, sichere Gesichtserkennung und
Geräte-PIN, Passwort oder Muster, Fehlversuche und Wartezeiten, Wechsel der
Entsperrmethode, Entfernen der Gerätesperre, Neustart, lokale Sperre bei laufender
WLAN-Freigabe und Ende der Freigabe nach Methodenwechsel. Hell- und Dunkelmodus,
große Schrift, TalkBack, Screenshot und Bildschirmaufzeichnung am Gerät prüfen.
