# Familienarchiv nach vollständiger Trennung erneut öffnen

## Ursache im Quellcode

`MainActivity.onStop` schließt vorhandene UI-Piloten und ihre WLAN-Ankündigung. Der separate Foreground Service soll danach erreichbar bleiben. Sein Server benutzte jedoch denselben zehnminütigen Ressourcentimer wie der interaktive Kopplungspilot. Bei Ablauf schloss der Timer TLS-Server, Sitzungen und DNS-SD-Ankündigung. Der Dienst erzeugte anschließend einen neuen Listener. Ein Fehler bei der Socket-Erstellung oder Ankündigung beendete dabei den Dienst und seine flüchtigen Autorisierungen. Wenn anschließend die freigebende Activity den Familienbereich wieder öffnete, konnte ihr eigener Listener den Ausfall verdecken. Welcher Schritt auf den betroffenen physischen Geräten scheiterte, ist ohne Ablaufprotokoll offen.

## Änderungen

- Der Foreground Service besitzt weiterhin Listener, WLAN-Ankündigung und Verbindungen. Der Listener nutzt eine eigene Laufzeit von zwölf Stunden. Das temporäre Zertifikat ist zwei Minuten länger gültig. Bei der Rotation werden Listener und Zertifikat erneuert. Laufende Sitzungen können dabei kurz unterbrochen werden.
- Auf unterstützten Android-Versionen wird das DNS-SD-Angebot an das zugelassene Android-Netz gebunden. Der Dienst hält während der Bereitstellung einen WLAN-Multicast-Lock mit der bereits vorhandenen Berechtigung und gibt ihn beim Ende der Bereitstellung frei.
- Fehler beim Einrichten des Listeners oder der Ankündigung löschen keine Autorisierungen. Nach höchstens drei aufeinanderfolgenden Fehlern wartet der Dienst auf ein Netzwerk- oder Autorisierungsereignis. Eine Benachrichtigung meldet die fehlende Erreichbarkeit.
- Die WLAN-Überwachung und der Listener verwenden dieselbe geprüfte Netzwerkbindung. Clients räumen eine unvollständige DNS-SD-Auflösung auf unterstützten Android-Versionen auf. TLS-Pin, signierte Geräteauthentifizierung und aktuelle Berechtigungsprüfung gelten weiterhin bei jeder neuen Sitzung.
- Die Debug-Diagnose unter dem Logcat-Tag `DokumentenPilotFamilie` protokolliert ausschließlich feste Ereigniscodes. Adressen, Fingerabdrücke, Geräte- und Dateinamen sowie Dokumenteninhalte werden ausgelassen.

## Abnahme auf zwei physischen Geräten

Den Host einmal entsperren, Hintergrundzugriff aktivieren und im Familienarchiv einen synthetischen Testbeleg freigeben. Auf beiden Geräten DokumentenPilot verlassen und den Host außerhalb der App lassen. Anschließend auf dem Client 30-mal erneut öffnen, die Verbindung vollständig trennen und pro neuer Sitzung denselben PDF-Beleg öffnen. Einen zulässigen Kopiervorgang separat prüfen. Für jeden Lauf Dauer und Ergebnis festhalten. Auf dem Host beim selben Versuch auf `NSD_REGISTRIERT`, `TLS_ANNAHME_OK` und `AUTH_OK` prüfen. Diagnosedaten lassen sich mit `adb logcat -s DokumentenPilotFamilie:I` auslesen.

Mit gesperrtem Host nach 5, 30 und 60 Minuten sowie nach mehreren Stunden wiederholen. Danach WLAN-Unterbrechung, Client-Neustart, gleichzeitige Clients, Ablauf und Widerruf prüfen. Bei einem neuen Android-Netz ist die Rückkehr nur möglich, wenn der bereits bestätigte sichere Zugangspunkt erkannt wird. Android oder der Gerätehersteller kann den Prozess beenden. Nach einer erzwungenen Beendigung oder einem Host-Neustart ist eine erneute bewusste Aktivierung erforderlich. Das gilt auch bei deaktiviertem Benachrichtigungskanal.

Der automatisierte Android-Test verwendet denselben TLS-Listener für 30 neue Sitzungen mit PDF-Übertragung und prüft anschließend die Ablehnung nach Widerruf. Die Autorisierungsuhr wird über mehrere Stunden vorgestellt. Dieser Test prüft das Protokoll und die Übertragung unter Android. Physisches WLAN, Gerätesperre und OEM-Energiesparverhalten gehören zur Geräteabnahme.

## Ergebnisse der Vorprüfung

- 206 Unit-Tests bestanden. Android Lint meldete 0 Fehler. Debug- und Release-Build waren erfolgreich. [Qualitätslauf](https://github.com/wsterzer89-beep/WSter89-/actions/runs/47194497129)
- Auf Android 15 (API 35) waren 30 von 30 neuen TLS-Sitzungen mit PDF-Übertragung über denselben Listener erfolgreich. Gesamtzeit 7,589 s, Median 228 ms, Maximum 332 ms. Nach Widerruf wurde der nächste Verbindungsaufbau abgelehnt. Die simulierte Autorisierungsuhr deckte 3 h 52 min ab.
- Die Android-Update-, Archiv-, Freigabe- und anderen Regressionstests im selben Lauf waren erfolgreich, darunter 50 von 50 korrekte Wiederholungen der Unterlagenzusammenstellung. [Emulator-Vorprüfung](https://github.com/wsterzer89-beep/WSter89-/actions/runs/47194480599)
- Die Messung gilt für den Emulator und seine lokale Transportverbindung. Standby, WLAN-Wiederkehr und Langzeitstabilität auf zwei physischen Geräten wurden noch nicht gemessen.
