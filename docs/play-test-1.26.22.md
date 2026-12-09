# Interner Play-Test 1.26.22

Das bisherige Banner blieb aus, weil der Play-Workflow die Testanzeigen
deaktivierte und ohne eingerichtete Kaufprüfung keine Bestätigung des
Free-Status vorlag. Die Workflow-Option `testanzeigen` aktiviert ausschließlich
Googles offizielle Testbanner. Sie ist standardmäßig aus. Der Testbuild kann
eine erfolgreiche Play-Abfrage ohne Plus-Kauf separat erkennen. Diese Abfrage
stellt keine Lizenz aus und widerruft keinen gespeicherten Nachweis. Unklare
Kaufabfragen sowie vorhandene oder ausstehende Plus-Käufe lassen das Banner aus.

Der Bannerplatz liegt am Ende des scrollbaren Startseiteninhalts. Eine Anfrage
setzt voraus, dass die entsperrte Startseite im Vordergrund und fokussiert ist,
der Nutzer zum Bannerbereich gescrollt hat und UMP Werbung zulässt. Ein
fehlgeschlagener Ladevorgang hinterlässt keinen Banner. Zur Anzeigenanfrage
werden keine Archivdaten, Suchbegriffe oder Dokumentinformationen übergeben.
Die oberen Kacheln wurden bisher in einem Resthöhen-Container unter mehreren
fixierten Bedienelementen gerendert. Suche, Aktionen und Kacheln befinden sich
jetzt im selben Scrollbereich. Die Kopfzeile und der Assistentenzugang bleiben
erreichbar.

## Play Console

1. Für `de.dokumentenpilot.app.play` den internen Test und die Tester-Konten
   einrichten. Für Kaufprüfungen diese Konten zusätzlich als Lizenztester
   hinterlegen.
2. Unter Monetarisierung einen **einmalig kaufbaren** Artikel mit der ID
   `dokumentenpilot_plus_lifetime` anlegen bzw. prüfen. Eine aktive Kaufoption
   für Deutschland mit 3,99 € setzen. Länder, Steuern, lokalisierte Preise
   und Verfügbarkeit kontrollieren. Kein Abonnement anlegen.
3. Das AAB aus GitHub lokal mit dem bestehenden Upload-Schlüssel signieren.
   Den VersionCode in der Play Console prüfen. Das signierte Bundle bei
   Bedarf manuell in den internen Kanal hochladen.
4. Eine sicher konfigurierte Kaufprüfung benötigt die separat abgenommene
   Prüf-URL und ihren öffentlichen Schlüssel, Google-Client-ID sowie
   das verknüpfte Play-Integrity-Projekt. Produkt, Testkauf, Wiederherstellung,
   ausstehende Käufe und Widerruf in einem entsprechend konfigurierten
   Build abnehmen. Der normale Build ohne diese Werte gibt Plus nicht frei.
5. Die Angaben zu Werbung und Datensicherheit in der Play Console anhand
   des tatsächlich hochgeladenen Builds pflegen.

## AdMob und Einwilligung

- Für diese Testphase nutzt der Build Googles Sample-App-ID und die offizielle
  adaptive Testbanner-ID. Keine produktive Anzeigen-ID eintragen.
- Auf einem separaten Testgerät die App aus dem internen Kanal öffnen,
  entsperren, zum Ende der Startseite scrollen und die angezeigte
  Datenschutzabfrage durchlaufen. Testbanner, Ablehnung, Datenschutzoptionen
  und das Entfernen des Banners beim Wechsel zu Suche oder Scanner prüfen.
- Vor späterem Livebetrieb die Android-App in AdMob mit derselben Paketkennung
  anlegen oder verknüpfen, Bannerblock und regionale Datenschutzmitteilungen
  einrichten und tatsächliche Auslieferung separat freigeben. Die
  mitgelieferte Konfiguration schaltet dabei keine Live-Werbung ein.

[Lokale AAB-Signierung](google-play-aab-signieren.md)
· [AdMob-Testanzeigen](https://developers.google.com/admob/android/test-ads)
· [Einwilligung über UMP](https://developers.google.com/admob/android/privacy)
