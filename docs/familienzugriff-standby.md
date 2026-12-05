# Familienzugriff bei ausgeschaltetem Bildschirm

Der Dienst hielt in 1.26.11-test einen MulticastLock für die WLAN-Erkennung. Ein CPU-WakeLock fehlte. Außerdem wartete der Dienst nach drei Startfehlern des Listeners unbegrenzt auf ein Signal, selbst wenn das ursprüngliche WLAN verfügbar war. Beides sind bestätigte Lücken im Quellcode. Ob CPU-Schlaf, WLAN-Filterung, Doze oder eine andere Geräteeigenschaft den gemeldeten Ausfall auslöste, lässt sich erst mit einer Messung auf dem betroffenen Gerät entscheiden.

Der Dienst erwirbt jetzt einen nicht referenzgezählten PARTIAL_WAKE_LOCK mit höchstens zehn Minuten Laufzeit und prüft nach spätestens neun Minuten erneut, ob er ihn verlängern darf. Endet die nächste individuelle Autorisierung früher, begrenzt sie auch die aktuelle Lease. Beim Ende der letzten gültigen Autorisierung und in onDestroy gibt der Dienst den Lock frei. Dieser Lock hält die CPU wach, ohne Bildschirm oder Sperre anzufassen. Die Wiederholungsintervalle bei Fehlern auf dem zugelassenen WLAN steigen von einer Sekunde auf höchstens eine Minute. Bei fehlendem oder unzulässigem WLAN wartet der Dienst auf ein Netzwerkereignis.

Ein WLAN-Lock bleibt eine mögliche weitere Maßnahme, falls die Gerätediagnose ein WLAN-Problem belegt. Ein Rückgriff auf eine alte IP-Adresse würde ein reines DNS-SD-Problem nur bei einem weiterhin gültigen Ziel mit aktuellem TLS-Pin lösen. Der Port und der kurzlebige Pin können nach einem Neustart des Listeners wechseln. Eine gespeicherte Adresse ersetzt keine aktuelle Bindungsprüfung und keine kryptografische Authentifizierung.

## Abnahme auf den betroffenen Geräten

- Host sperren und den Bildschirm ausgeschaltet lassen. Auf dem Client nach 10 s, 30 s, 1 min, 5 min, 15 min, 30 min und 60 min jeweils eine neue Verbindung öffnen und die bisherige Sitzung vollständig schließen. Etwas anderes als einen synthetischen Testbeleg braucht es dafür nicht.
- Bei Fehlern zuerst die Verbindungsdiagnose am Client öffnen. CLIENT_KEIN_ENDPUNKT weist auf die Suche hin. CLIENT_TCP_FEHLER, CLIENT_TLS_FEHLER, AUTH-Verweigerung und CLIENT_ARCHIV_FEHLER unterscheiden die folgenden Schritte. Nach dem Versuch den Host entsperren und dort Bildschirmereignisse, TCP_ANNAHME, AUTH_OK und den Zustand des Dienstes vergleichen. Die Diagnose hält die letzten 24 Ereignisse im laufenden Prozess sowie den jüngsten Zeitpunkt pro Ereigniscode. Nach einer Prozessbeendigung kann nur ein zuvor aufgezeichnetes Logcat-Protokoll die Historie belegen.
- Den Test unter Android-Doze getrennt wiederholen. Der WakeLock hebt die Netzwerkbeschränkungen von Doze und weitere OEM-Stromsparregeln nicht auf.
- Auf demselben Gerät bei gleichen WLAN-, Lade- und Sperrbedingungen zwei gleich lange Messungen mit und ohne autorisierten Hintergrundzugriff vergleichen. Akkuverbrauch und Zeitpunkt eines eventuellen Ausfalls protokollieren.

Physische Samsung-Geräte standen zur Entwicklung nicht zur Verfügung. Gerätewirkung, Doze und Akkuverbrauch bleiben Teil der Abnahme.
