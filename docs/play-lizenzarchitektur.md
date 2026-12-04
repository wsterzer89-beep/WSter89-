# Play-Lizenzarchitektur für den Familienbereich

Die nachfolgende Beschreibung dokumentiert die ursprüngliche Phase 1. Der aktuelle Stand und die Konsolenschritte stehen unter [Phase 2](play-console-phase-2.md).

Auf dem Entwicklungsbranch und dem vorhandenen Play-Store-Vorbereitungsbranch gibt es keine produktive Play-Kaufprüfung. `FamilienLizenz` ist der zentrale Einstieg für die Produktkennung und die Build-Sperre der Familienfunktionen. Der Debug-Build behält seine Gerätetestfreischaltung. Die Release-Implementierung enthält ausschließlich eine Sperre. Familienoberfläche, Deep Links, lokaler Dienst sowie Client- und Server-Einstiege verwenden dieselbe Sperre. Individuelle Archivberechtigungen werden weiterhin separat geprüft.

## Freigabevertrag für eine spätere produktive Anbindung

- Käufe als einmaliges, nicht verbrauchbares Produkt behandeln. Google Play auf jedem Gerät nach verfügbaren Käufen des aktiven berechtigten Kontos fragen und einen vorhandenen Kauf wiederherstellen, bevor ein neuer Kauf angeboten wird. Nur bestätigte Käufe freischalten. Ausstehende und ungültige Käufe bleiben gesperrt.
- Der vertrauenswürdige Prüfdienst prüft das Kauf-Token bei Google Play. Er bindet einen zeitlich begrenzten, signierten Plus-Nachweis an Anwendung, Produkt und den öffentlichen Geräteschlüssel der vorhandenen Familienidentität. Jedes Gerät erhält seinen eigenen Nachweis nach Prüfung des Kaufs. Ein über WLAN übermittelter Boolean oder ein kopierter Kaufbeleg kann diesen Nachweis nicht ersetzen. Kauf-Token, Google-Kontokennungen und Signaturschlüssel des Prüfdienstes gehören nicht in die Familienverbindung.
- Im authentifizierten Verbindungsaufbau prüfen beide Seiten den eigenen und den anderen signierten Nachweis sowie die Bindung an das Gerät, das den Besitz seines privaten Schlüssels im aktuellen TLS-Transkript nachweist. Die Dokumentenprüfung folgt getrennt. Auch Hintergrundverbindungen müssen bei Ablauf oder erkanntem Widerruf enden.
- Bereits bestätigte Nachweise verschlüsselt zwischenspeichern. Als Vorschlag für die Produktabnahme gilt eine maximale Offline-Gültigkeit von 72 Stunden nach vertrauenswürdiger Prüfung. Kurzzeitige Netzausfälle verlängern die Frist nicht und löschen keine Kopplungen oder Archivdaten. Widerruf und Erstattung können offline erst nach erfolgreicher erneuter Prüfung bekannt werden.
- Ein späteres Cloud-Abonnement erhält ein getrenntes Produkt und eine getrennte Berechtigung. Sein Ende darf einen dauerhaften Plus-Kauf nicht verändern.

Der Prüfdienst, seine Produktionsschlüssel und die Play-Produktkonfiguration fehlen für die Aktivierung. Diese Fassung löst keine Käufe aus und schaltet den öffentlichen Familienzugriff nicht frei.

[Google Play Billing einbinden](https://developer.android.com/google/play/billing/integrate) · [Käufe schützen](https://developer.android.com/google/play/billing/security)
