# Veröffentlichungshandbuch · Familienlizenz

Die nachfolgende Beschreibung dokumentiert die ursprüngliche Phase 1. Der aktuelle Stand und die Konsolenschritte stehen unter [Phase 2](play-console-phase-2.md).

Die verbindliche Entscheidung für DokumentenPilot Plus ist ein einmaliger, nicht verbrauchbarer In-App-Kauf pro teilnehmendem Nutzer. In Deutschland sind 3,99 € vorgesehen. Der angezeigte Endpreis kommt aus dem zur Region gehörenden Google-Play-Angebot. Freigebende und zugreifende Nutzer benötigen jeweils Plus. Eine Kopplung überträgt keinen Kauf. Ein bereits gültiger Kauf desselben berechtigten Google-Kontos kann auf dessen weiteren Geräten wiederhergestellt werden.

## Prüfschritte vor Freigabe

1. In der Play Console das einmalige, nicht verbrauchbare Produkt `dokumentenpilot_plus_lifetime` konfigurieren und die vorgesehenen regionalen Preise prüfen. Der derzeitige Build liest bei verfügbarer Google-Play-Verbindung nur den Produktpreis.
2. Die Kaufprüfung nach [Lizenzarchitektur](play-lizenzarchitektur.md) anbinden. Bis zur Abnahme bleibt der öffentliche Familienzugriff gesperrt. Die getrennte Debug-Variante bleibt für Gerätetests freigeschaltet.
3. Im internen Test mit Lizenztestkonten die Kombinationen Plus/Plus, Free/Plus, Plus/Free und Free/Free prüfen. Eine gültige Kopplung und ein gültiger Kauf sind getrennte Voraussetzungen. Zusätzlich Wiederherstellung, ausstehende Käufe, Widerruf, Erstattung, Kontowechsel, Offline-Zeit und Ablauf prüfen.
4. Signierten Release-Build auf fehlende Testfreischaltungen prüfen. Erst nach dokumentierter Abnahme die [Store-Beschreibung](play-store-beschreibung.md) mit freigeschalteten Funktionen übernehmen.

Der Cloud-Tarif für 2,99 € monatlich bleibt eine Planung. Dafür werden derzeit weder ein Angebot aktiviert noch Abonnements gestartet.
