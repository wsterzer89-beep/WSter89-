# Abgenommener Gerätetest und Vorbereitung des späteren Play-Funktionsupdates

## Gesicherter Stand

Die signierte persönliche Test-App **1.26.33-test**, Versionscode **67**, Paket `de.dokumentenpilot.app`, stammt aus Commit `473e9a26aebaca33eedc97f5714ec95735afddf9` auf `feature/qr-geraetewechsel`. Dieser Commit bezeichnet den praktisch abgenommenen App-Code. Die anschließende Sicherung auf demselben Branch ergänzt Dokumentation und Regressionstests.

- [Signiertes Test-Update](https://github.com/wsterzer89-beep/WSter89-/actions/runs/49151366564/artifacts/16692051541)
- SHA-256 der APK · `056c4e11d7ffbf46a134d15ae78330f1fb9cb10ad3acdbfb36f9f0df2b201fdc`
- [Build und Qualitätsprüfung](https://github.com/wsterzer89-beep/WSter89-/actions/runs/49150282749) · [Android-Tests](https://github.com/wsterzer89-beep/WSter89-/actions/runs/49150282736)

## Praktische Abnahme und Fehlerursache

Laut Nutzerprüfung funktionierte die Familienkopplung mit 1.26.33-test auf zwei realen Android-Handys wieder. Der Nutzer hatte zuvor auch den QR-Prototyp und anschließend die vollständige Archivübertragung per QR und WLAN sowie die neuen Wiederherstellungsfunktionen auf zwei realen Android-Handys erfolgreich erprobt. Welche einzelnen Freigaberechte und Wiederherstellungseingaben dabei abgenommen wurden, wurde nicht separat berichtet.

In 1.26.32-test meldete die einladende Seite `TRUST`. Das kam nach erfolgreich gepinntem TLS und nach dem kryptografischen Nachweis der Geräteidentität. Eine gespeicherte globale Sperre (`widerrufen`) ließ die Geräteliste leer erscheinen und ließ zugleich keine neue Einladung zum Bestätigungsdialog durch. Der frühe Abbruch schloss den Socket, während die Gegenseite auf die Bestätigungsquittung wartete. Dort entstand `CONFIRM-REMOTE / EOFException`. Ein TLS-Test mit zwei separaten Identitäten reproduzierte genau diese Folge. Die globale Sperre geht auf `822f66e` zurück. Zwischen 1.26.26-test und 1.26.28-test gab es keine Änderung an den Familien-Transportdateien durch den Gerätewechsel. Der exakte vorherige Gerätezustand wurde nicht ausgelesen.

Die Reparatur trennt Wiederverbindung und erneute Kopplung. Eine Wiederverbindung prüft weiterhin den bestehenden Vertrauenszustand. Für die erneute Kopplung verlangt die App eine frische Einladung, den authentifizierten Fingerabdruck, ausdrückliche Bestätigung auf beiden Geräten und einen abgeschlossenen synthetischen Testaustausch. Vor der Bestätigung des Geräts entfernt sie dessen alte Freigaben, Hintergrundautorisierungen, Endpunkte und Synchronbestand. Bei einem früheren globalen Widerruf erfasst sie die übrigen Altgeräte als einzeln gesperrt. Archivdateien, Archivschlüssel und bestehende gültige Familienkopplungen bleiben erhalten.

Die Tests decken die ursprüngliche Abbruchfolge, erneute Kopplung, fortbestehende Sperre bei abgelehnter Wiederaufnahme, einseitige Altbestätigung und die Trennung von Familien- und Gerätewechsel-QR ab. Der neue Test sichert zusätzlich, dass die Wiederaufnahme eines einzeln gesperrten Geräts nach erneutem Laden des Vertrauensspeichers die Sperren anderer Geräte sowie gültige Kopplungen erhält. Die bestehende Android-Update-CI führt diese Tests aus. Beim abgenommenen Build bestanden außerdem 30 neue Familienverbindungen und der Transfer von 5.000 synthetischen Dokumenten im Emulator.

## Umfang des späteren Play-Funktionsupdates

| Bereich | Geprüfter Entwicklungsumfang |
|---|---|
| Gerätewechsel | Einstieg in Einstellungen und Ersteinrichtung, lokale QR-Kopplung mit kurzer Einmalgültigkeit, Geräteauthentifizierung, TLS 1.3, gegenseitiger Codevergleich und Bestätigung, verschlüsselter Archivtransfer mit Fortschritt und Integritätsprüfung. |
| Archivübernahme | Dokumente, Titel, Notizen, Kategorien, Mappen, Checklisten, Zuordnungen und OCR. Importvorschau, Schutz vorhandener Inhalte, Duplikaterkennung, Zielsprache und portable Einstellungen in den vorgesehenen Fällen, Journal für die Wiederherstellung nach Abbruch. Das alte Archiv bleibt erhalten. Bei einer Unterbrechung wird der Transfer neu gestartet. |
| Sicherungsschlüssel | Neue gruppierte Base32-Schlüssel, freiwilliger Wechsel für neue Sicherungen, Kopieren, Schlüsseldatei und Schlüssel-QR. Wiederherstellung per Eingabe, Datei oder QR. Bestehende Sicherungen und alte Schlüssel bleiben lesbar. |
| Familie | Familien-QR neben der Link-Einladung, Anzeige der Einladungsphase, erneute Kopplung mit Bestätigung und kopierbarer bereinigter Diagnosebericht. Familien-, Gerätewechsel- und Wiederherstellungs-QR haben getrennte Formate und Autorisierungen. |

Details und Grenzen stehen unter [Gerätewechsel und Wiederherstellung](qr-geraetewechsel.md). Geräteidentitäten, Keystore-Schlüssel, Familienfreigaben, fremde Caches und lokale Plus-Nachweise sind keine portablen Archivdaten. Familiengeräte sind nach einem Wechsel erneut zu koppeln. Plus-Käufe werden über den bestehenden Google-Play-Weg wiederhergestellt.

### Free und Plus

- **Free** umfasst verschlüsseltes lokales Archiv, Scanner und Dateiimport, Kategorien und Mappen, OCR, normale Suche, manuelle Checklisten und Sicherheitsfunktionen. Datensicherung, Wiederherstellung und der Wechsel des eigenen Archivs bleiben kostenlos.
- **Plus** umfasst Werbefreiheit, beide intelligenten Assistenten, automatische Unterlagenzusammenstellung und WLAN-Familienfunktionen einschließlich individueller Freigaben und Hintergrundzugriff. Beide teilnehmenden Nutzer benötigen einen eigenen gültigen Kauf. Vorgesehen sind einmalig 3,99 € in Deutschland. Maßgeblich ist der lokalisierte Preis aus Google Play.
- **Cloud** bleibt für ein späteres Angebot vorgesehen. Dauerhaft erworbenes Plus bleibt von einer späteren Abonnementkündigung unabhängig. [Veröffentlichungshandbuch](veroeffentlichungshandbuch.md)

## Google Play vor der Erstveröffentlichung

Die Prüfung erfolgte ausschließlich lesend auf `feature/play-store-release` bei `c45f7b95572c188731546c1fa4afe4650271a2c4`. Der Play-Quellcode enthält denselben Fehlerpfad: `FamilienGeraeteVertrauen` blendet bestätigte Geräte bei globaler Sperre aus und verweigert auch die Aufnahme. `FamilienTestProtokoll` beendet bei dieser Ablehnung den Verbindungsaufbau vor der gegenseitigen Bestätigung. Daraus folgt das gleiche Risiko im Play-Build, falls dort ein solcher Sperrzustand vorliegt. Eine Reproduktion mit einem installierten Play-Build wurde nicht durchgeführt.

Nach ausdrücklicher Freigabe lässt sich die Reparatur gezielt auf die Play-Vertrauensprüfung, ihre erneute Aufnahme und die Regressionstests begrenzen. Die beiden Play-Lizenzprüfungen, die Archivberechtigungen und die Erstveröffentlichungskonfiguration bleiben dabei maßgeblich. Eine interne Abnahme sollte gültiges Plus auf beiden Seiten, eine Kombination ohne Plus sowie Altzustände und fortbestehende Sperren prüfen. Die Übernahme des Familien-QR, Gerätewechsels und der Schlüsselverbesserungen bleibt dem späteren Funktionsupdate vorbehalten.
