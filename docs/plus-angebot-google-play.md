# Plus-Angebot und Anzeigen im internen Play-Test

Die gemeinsame Plus-Seite zeigt bei einem verfügbaren Einzelkaufangebot dessen
lokalisierten Preis von Google Play Billing. Andernfalls erscheint der
vorgesehene Deutschlandpreis als Planwert. Der Kauf nutzt weiterhin
`dokumentenpilot_plus_lifetime` (einmaliges, nicht verbrauchbares Produkt).
Kauf und Wiederherstellung verwenden die bestehenden Play- und
Kaufprüfpfade. Der Kauf setzt konfigurierte Prüfung, geladenes Angebot
und einen passenden Kaufstatus voraus. Die Wiederherstellung benötigt
keinen verfügbaren Angebotspreis.

## Warum der erste interne Build keine Werbung zeigt

Der Play-Build wurde mit `dpTestAds=false` erstellt. Damit wird kein
Banner angefordert. Die vorhandene Integration verzweigt zudem nur bei
einem bestätigten Free-Status ohne gültigen Plus-Nachweis, mit aktiver
Startseite und bei zulässiger Werbeanfrage nach UMP. Der automatische
Free-Abgleich wird ohne eingerichtete Kaufprüfung nicht gestartet. Der
vorhandene Werbepfad verwendet ausschließlich die offizielle Google-Test-ID.
Eine produktive AdMob-Anzeigen-ID in der Konsole allein aktiviert daher keine
Werbung in diesem Build.

## Voraussetzungen für die spätere Abnahme

1. In Play Console für `de.dokumentenpilot.app.play` den Einmalkauf
   `dokumentenpilot_plus_lifetime` mit aktiver Kaufoption und den gewünschten
   Ländern einrichten. Für Deutschland sind 3,99 € vorgesehen. Tester sowohl
   für den internen Test als auch als Lizenztester einrichten.
2. Für den Kaufprüf-Build die separat abgenommene HTTPS-Prüf-URL, den
   öffentlichen Prüfschlüssel, die Google-Client-ID und das verknüpfte
   Play-Integrity-Projekt setzen. Produkt, Testkonto, Rückerstattung,
   Wiederherstellung und noch ausstehende Käufe im Play-Test abnehmen.
3. Für Werbung die Android-App in AdMob mit derselben Paketkennung anlegen bzw.
   verknüpfen, Bannerblock konfigurieren und die vorgesehenen
   Datenschutzmeldungen unter „Datenschutz und Mitteilungen“ einrichten.
   UMP-Anzeige, Widerruf, Free sowie Plus getrennt auf Testgeräten abnehmen.
   Der aktuelle Workflow aktiviert weder Test- noch Live-Werbung.
4. Vor Live-Anzeigen sind die produktive AdMob-App-ID, der Bannerblock und
   eine gesondert freigegebene Produktionskonfiguration erforderlich.
   Die Play-Console-Angaben zu Werbung, Datenschutz und Datensicherheit
   müssen dem tatsächlichen finalen Build entsprechen. Der Banneraufruf
   übergibt keine Archivdokumente, OCR-Texte oder Suchbegriffe.

[Einmalkäufe in Google Play](https://developer.android.com/google/play/billing/one-time-products)
· [Offizielle AdMob-Testanzeigen](https://developers.google.com/admob/android/test-ads)
· [UMP und Einwilligung](https://developers.google.com/admob/android/privacy)
