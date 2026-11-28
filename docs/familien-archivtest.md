# Familien-Archivtest

Der Archivtest ist in der Debug-APK unter **Meine Familie → WLAN-Archivtest starten** verfügbar. Auf dem empfangenden Gerät muss **Archivtest** gewählt werden. Beide Geräte müssen dieselbe Protokollversion ausführen, entsperrt sein und ein privates IPv4-WLAN nutzen. Der Fingerabdruckvergleich bleibt Teil jeder Einladung. Die Android-Keystore-Identität und die bestätigten Gegenstellen mit lokalen Namen bleiben über App-Neustarts erhalten. Eine Einladung und die zugehörigen Netzadressen gelten jeweils nur für eine Sitzung.

## Funktionsumfang

- Für jedes bestätigte Gerät verwaltet der Eigentümer eigene Regeln für das Standardarchiv, Mappen, Kategorien oder einzelne PDFs. Bei einer neuen Gruppenregel kann der Eigentümer neue passende Dokumente automatisch einbeziehen. Ohne diese Option gilt die ID-Liste zum Zeitpunkt der Freigabe. Ein privater Ausschluss hat Vorrang vor allen Regeln für dasselbe Gerät. Überlappende Regeln gelten unabhängig voneinander.
- Beide Geräte bieten einander ihre jeweils sichtbaren PDFs aus dem verschlüsselten Archiv an. Die Gegenstelle wählt pro Richtung und Sitzung eine Datei. Der Eigentümer prüft Identität, Sitzungszustand, aktuelle Zuordnung und Berechtigung vor und nach der Entschlüsselung. PDFs werden über das vorhandene gepinnte TLS 1.3 übertragen und in der App seitenweise angezeigt. Der Empfänger übernimmt die PDF weder in sein Archiv noch in einen externen Viewer.
- Die Sitzung kombiniert lokale Treffer mit berechtigten Titeln des jeweils verbundenen Geräts. Die Ansehen-Freigabe umfasst den angezeigten Dokumenttitel. Die Suchfreigabe steuert, ob die App den Titel in Trefferlisten verwendet. Für den Assistenten gibt es eine eigene Freigabe. Lokaler OCR-Text bleibt lokal. Der Assistent kann bei Remote-Dokumenten nur aus dem Titel ableiten, ob ein Treffer passt.
- Der Menüpunkt für das eigene Archiv verwendet die bestehenden Bearbeitungs-, Scan-, Import- und Verwaltungsabläufe. Eine automatische Freigabe kann so hinzugekommene Dokumente in der nächsten Sitzung erfassen. Die zusätzliche Freigabe **Umbenennen erlauben** gilt für sichtbare PDFs im ausgewählten Freigabeumfang. Vor dem Speichern prüft das Eigentümergerät Verbindung, aktuellen Titel, private Ausnahmen und beide Berechtigungen erneut. Das Umbenennen ändert den Titel im Archiv. **Verschieben erlauben** ermöglicht einen Kategorienwechsel. Beide Kategorien müssen das Ansehen und Verschieben für dieses Dokument zulassen. Das Eigentümergerät prüft die aktuelle Quellkategorie, die Zielkategorie und private Ausnahmen erneut. Mappenzuordnungen bleiben erhalten. **Löschen anfragen erlauben** erlaubt eine Anfrage für ein sichtbares Dokument. Dauerhaftes Löschen setzt die Zustimmung am Eigentümergerät innerhalb von 30 Sekunden voraus. Beim Bestätigen werden Freigaben, WLAN-Sitzung, Titel, Kategorie und private Ausnahmen erneut geprüft. Mit **PDFs einreichen erlauben** kann ein bestätigtes Gerät über **PDF ins Partnerarchiv einreichen** einen neuen Eintrag in einer freigegebenen Kategorie anlegen. Die Quelle liegt im eigenen Archiv und kann dort zuvor gescannt oder importiert werden. Die Einreichfreigabe kann ohne Leserecht gelten. Das Eigentümergerät prüft sie vor der Übertragung, nach Empfang und direkt vor dem verschlüsselten Speichern. Dieselbe PDF desselben Geräts in dieselbe Zielkategorie anzufordern erzeugt bei erneutem Versuch keinen zweiten Eintrag, solange der vorherige Eintrag existiert. Die Dateigröße ist auf 20 MiB begrenzt.
- Ein Widerruf über die Oberfläche beendet die lokale Sitzung. Die Vorschau der Gegenstelle benötigt jeweils nach etwa einer Sekunde eine erneute Bestätigung. Verbindungs- oder WLAN-Ausfall beendet den Zugriff bei der nächsten fehlgeschlagenen Bestätigung mit einem Lese-Timeout von drei Sekunden. Die Prüfung ist kein Rückruf bereits empfangener Daten gegenüber einem modifizierten Client.
- Der Test begrenzt eine PDF auf 20 MiB, die Vorschau auf 90 Sekunden und den Katalog auf 500 Einträge. Private Anforderungsschreiben aus der Mappenfunktion liegen außerhalb des Standardarchivs. Das bestehende Archivformat und der bestehende Schlüsselpfad werden weiterverwendet.

## Praktische Prüfungen mit synthetischen Unterlagen

1. Zwei aktuelle Android-Geräte verbinden und auf beiden Seiten die vollständigen Fingerabdrücke vergleichen. App neu starten und danach gespeicherte Kopplung und Namen prüfen. Auf einem dritten Gerät die zusätzliche Aufnahme auf beiden Seiten ausdrücklich auswählen. Einen einzelnen Peer widerrufen und die anderen Kopplungen erneut testen.
2. Je Gerät mehrere synthetische, auch mehrseitige PDFs importieren oder scannen. Je eine Mappe, Kategorie, Einzelfreigabe und Archivregel mit und ohne automatische Aufnahme anlegen. Ein privates Dokument über eine überlappende Regel ausschließen. Mit und ohne Umbenennen-Freigabe einen neuen Titel anfordern und einen gleichzeitig lokal geänderten Titel testen. Mit und ohne Freigabe für die Zielkategorie verschieben. Eine Löschanfrage auf dem Eigentümergerät ablehnen, auslaufen lassen und für eine ausdrücklich entbehrliche synthetische PDF bestätigen. In der App und nach Neustart prüfen, ob der Eintrag wie erwartet vorhanden oder gelöscht ist. Ein PDF in einer freigegebenen und danach in einer gesperrten Zielkategorie einreichen. Einen Scan zunächst im eigenen Archiv anlegen und dann einreichen. Dieselbe PDF zweimal einreichen, einen Abbruch vor der Übertragung und einen Widerruf während der Übertragung prüfen. Danach neue Dokumente hinzufügen, ein vorhandenes Dokument umbenennen, verschieben und löschen. Auf der Gegenstelle jedes Mal die sichtbaren Dokumente und Such- und Assistentenrechte prüfen.
3. In beiden Richtungen eine PDF ansehen. Während der offenen Vorschau die Regel entfernen, das Gerät sperren und den WLAN-Verlust jeweils getrennt auslösen. Vorschau, Bildschirmaufnahme, Screenshot, App-Wechsel, Prozessneustart und Fehlschlag im Hintergrund prüfen. Beide Geräte auf Mobilfunk oder ein anderes WLAN wechseln und kontrollieren, dass keine Verbindung zustande kommt.
4. Einen Update-Test mit derselben Signatur über einen älteren Build durchführen. Vorhandene synthetische Archivdateien danach öffnen und die bestehenden Scan-, Import-, OCR- und Verwaltungsabläufe prüfen. Ein anders signierter Debug-Build lässt sich wegen der Android-Signaturprüfung nicht als Update installieren.
5. Prüfen, dass eine Gegenstelle mit älterer Protokollversion, eine widerrufene Gegenstelle und ein Gerät ohne bestätigte Identität keine Archivdaten erhalten.

## Vorbereitung für späteren Internetbetrieb

Der Archivaustausch verarbeitet Ein- und Ausgabeströme einer bereits authentifizierten Sitzung. Regeln sind an Eigentümer und bestätigte Geräteschlüssel gebunden. Diese Trennung lässt sich für einen späteren Transport nutzen. Ein Internetbetrieb braucht eine gesonderte Ende-zu-Ende-Schlüsselverteilung, vertrauenswürdige Geräteaufnahme und Wiederherstellung, Schlüsselrotation, widerrufbare Sitzungen sowie Tests für Replay, Geräteverlust und konkurrierende Änderungen. Der Test verwendet ausschließlich den vorhandenen WLAN-Transport.

### OCR-Zeitüberschreitungen

Wenn die primäre Texterkennung ausfällt oder ihr Zeitlimit erreicht, nutzt die App für die betroffene und die folgenden Seiten desselben PDFs die installierten lokalen Deutsch- und Englischmodelle. Bei schwacher Erkennung prüft sie auch gedrehte Fassungen. Bereits erkannte Seiten bleiben im Textindex. Die ergänzenden arabischen und kyrillischen Modelle stehen weiterhin zur Verfügung. Auf Testgeräten sollten ein mehrseitiger synthetischer Scan und ein um 90° gedrehtes PDF geprüft werden.

## Familienübersicht und erneuter Zugriff (1.3.0-test)

Beide Geräte behalten die bisherige Kopplung und die lokalen Archivregeln.
Für einen erstmaligen Kontakt wird in **Familienmitglied hinzufügen** eine
Einladung erstellt. Elektronische Fingerabdrücke müssen weiterhin auf beiden
Seiten verglichen werden. Für bereits gekoppelte Geräte reicht **Mit mir
geteilt** und die Auswahl des Eigentümers. Das Eigentümergerät muss entsperrt
sein und seine Familienübersicht im Vordergrund haben. Unter **Einstellungen
und Sicherheit** lässt sich die Bereitstellung nach einem WLAN-Wechsel
erneut starten. Nach Ablauf eines zehnminütigen Fensters endet die aktive
Sitzung, und die App startet die Bereitstellung im selben WLAN erneut.

Die App findet die Geräte per DNS-SD im privaten WLAN. DNS-SD veröffentlicht
während der Bereitstellung die technische Gerätekennung und den kurzlebigen
TLS-Zertifikatsfingerabdruck im lokalen Netz. Dokumenttitel und Freigaben
werden erst übertragen, nachdem beide Seiten die bereits gespeicherten
Geräteschlüssel anhand einer frischen, TLS-gebundenen Signatur geprüft haben.
IP und Route müssen zum aktuellen privaten WLAN gehören. Beim Verlassen
der App, WLAN-Wechsel oder Ändern von Rechten wird die Verbindung geschlossen.
Beim Update bleiben der bestehende Keystore-Alias und die gespeicherten
Regeln erhalten. Die ersten Einladungen verwenden weiterhin den
bisherigen Nachrichtenablauf.

Die aktive Seite zeigt genau ein Partnerarchiv. Darin sind die Anzeigen nach
Kategorie, erlaubter Mappe und zuletzt in dieser App-Nutzung geöffneten
Dokumenten verfügbar. Suche, Filter und Suchbereich bleiben beim Wechsel
zwischen Liste und PDF während der Sitzung erhalten. Der Katalog wird nach
jedem geöffneten Dokument neu geladen. Die Suche und der Assistent verwenden
für fremde Dokumente nur separat freigegebene Titel. Mappennamen werden nur bei
einer wirksamen Mappenfreigabe übertragen. Freigaben sind im eigenen Archiv
über die Dokumentkarte, im Mappenmenü oder über **Mit Familie freigeben**
erreichbar. Mehrere Dokumente und Empfänger lassen sich gleichzeitig
auswählen. Die Regeln werden je Gerät gespeichert. Empfängerrechte auf direkte Scan-, Export-, Weitergabe- oder
Mappenverwaltungsaktionen werden erst angeboten, wenn sie vollständig
umgesetzt sind. Scans oder Importe werden wie bisher zuerst ins eigene
Archiv übernommen und können danach eingereicht werden.

### Offene Abnahme für 1.3.0-test

- Auf zwei Geräten mit dem Originalschlüssel ohne Deinstallation aktualisieren.
  Ein bestehendes synthetisches Dokument, den Gerätenamen und die Regeln
  nach dem Update erneut prüfen.
- Die Familienübersicht auf beiden Geräten öffnen. Ein Partnerarchiv schließen
  und ohne Einladung erneut öffnen. Danach mehrere PDFs nacheinander öffnen
  und überprüfen, dass der gewählte Filter und der Suchtext erhalten bleiben.
- Beide Apps neu starten und mit der gespeicherten Kopplung verbinden.
  Mit einem dritten bereits bestätigten Gerät unabhängige Rechte prüfen.
- Getrennt während Liste und Vorschau WLAN trennen, Eigentümergerät sperren
  sowie einzelne Freigaben widerrufen. Auch einen WLAN-Zugangspunkt mit
  Client-Isolation oder blockierter Multicast-Erkennung prüfen.
- Die Karten, Filterdialoge und PDF-Navigation bei großer Schrift, kleinen
  und großen Displays sowie im Hell- und Dunkelmodus kontrollieren.
- Noch offen bleiben eine geräteübergreifende Gesamtliste, gruppierte
  Personenprofile mit mehreren Geräten und Profilbild sowie eine
  erneute Verbindungsaufnahme im Hintergrund.

## Alltagstest 1.4.0-test

Die Familienübersicht öffnet zuerst die Geräteliste. Das gewählte Archiv hat
eigene Ansichten für **Alle freigegebenen Dokumente**, **Mappen**,
**Kategorien** und **Zuletzt geöffnet**. Mappen und Kategorien zählen die
berechtigten Dokumente. Ein Dokument erscheint je Ansicht einmal und kann in
mehreren seiner berechtigten Mappen vorkommen. In gezielten Mappen und
Kategorien erscheinen nur passende Dokumente dieses Eigentümers. Kategorie-
und Mappennamen werden nur im Rahmen einer dafür wirksamen Freigabe bekannt
gegeben. Die App hat derzeit flache Mappen und Kategorien. Gleichnamige
Mappen verschiedener Geräte liegen in getrennten Archiven.

Die PDF-Liste zeigt den Originaltitel, den Eigentümer als zweite Zeile und
ein Aktionsmenü. Export, Weitergabe und inhaltliche Bearbeitung werden im
Partnerarchiv nicht angeboten. Eine Löschanfrage benötigt die gewohnte
Bestätigung am Eigentümergerät. Der Zurück-Pfeil führt durch die
Archivansichten, ohne beim Wechsel von Ordnern, Kategorien oder Dokumenten den
Transport zu beenden. Bei einem neuen Katalog nach einer PDF-Vorschau bleiben
Suchbegriff, gewählte Ansicht und Scrollposition innerhalb der Sitzung erhalten.
Bei einem Verbindungsfehler versucht die App die Verbindung im unveränderten
WLAN einmal automatisch neu aufzubauen. Nach dem Sitzungsende verwirft sie die
temporären Ansichten. Technische Gerätekennungen erscheinen beim Koppeln und
unter **Geräteinformationen und Sicherheit**.

### Hintergrundzugriff

Unter **Meine Familie → Einstellungen und Sicherheit → Hintergrundzugriff**
lässt sich je bestätigtem Gerät die Dauer auswählen und ausdrücklich
aktivieren. Die Optionen sind deaktiviert, 30 Minuten, 60 Minuten, 4 Stunden,
12 Stunden und bis zur manuellen Deaktivierung. Eine gespeicherte Auswahl
startet keinen Dienst. Frühere aktivierte Einstellungen werden als
30-Minuten-Auswahl übernommen. Neue Geräte sind standardmäßig deaktiviert.
Zeitbegrenzungen laufen ab der jeweiligen ausdrücklichen Aktivierung und
werden mit der monotonen Android-Uhr gemessen. Änderungen einer aktiven
Dauer gelten ab dem ursprünglichen Start. Abgelaufene oder beendete
Freigaben werden durch Ändern der Einstellung nicht wieder aktiviert.

Ein Android-Vordergrunddienst vom Typ `connectedDevice` zeigt eine sichtbare
Benachrichtigung mit **Alle Freigaben beenden**. Er hat im unbegrenzten Modus
keine von der App gesetzte Zeitgrenze. Android-Energiesparregeln oder der
Hersteller können den Dienst oder den Netzzugriff dennoch unterbrechen.
Nach Prozessstopp oder Neustart muss der Eigentümer erneut entsperren und
aktivieren. Gespeicherte Laufzeitoptionen bleiben erhalten.

Bei einer WLAN-Unterbrechung schließt die App alle betroffenen Sockets.
Innerhalb der laufenden Freigabe bindet sie sich neu, sobald Android dasselbe
ursprünglich autorisierte Netz wieder meldet. Erkennt Android nach dem
Wiedereinschalten der WLAN-Schnittstelle eine neue Netzwerkidentität,
bleibt das Archiv gesperrt. Dann müssen die bisherigen Hintergrundfreigaben
beendet und im gewünschten privaten WLAN ausdrücklich neu aktiviert werden.

Der Dienst ist schreibgeschützt. Jede Anfrage und jede Verlängerung der
PDF-Ansicht prüft die bestätigte Geräteidentität und die Hintergrundfreigabe.
Der Eigentümer prüft die Archivregeln einschließlich privater Ausnahmen vor
und nach der Entschlüsselung. Der unveränderte App-gebundene Archivschlüssel
wird nur für eine berechtigte Anfrage aus dem Android Keystore geladen.
Es gibt keinen Schlüsselwechsel, keine Änderung am lokalen Entsperren und keine
neue dauerhafte Klartextdatei. Änderungen an Freigaben schließen bestehende
WLAN-Sitzungen. Für neu gestartete Verbindungen gelten die aktuellen Rechte.

### Abnahme auf echten Geräten

- Über 1.3.0-test mit dem Originalschlüssel aktualisieren. Die vorhandene App
  und ihre Daten behalten. Synthetische Dokumente, Kopplung, Gerätenamen,
  private Ausnahmen und Freigaben erneut öffnen.
- Auf A Hintergrundzugriff ausschließlich für B erlauben und starten. A
  sperren, B öffnen und bei ausgeschaltetem Bildschirm mehrere PDFs ansehen.
  Ein zusätzlich gekoppeltes C darf dabei keine Archivdaten von A erhalten.
  Ausschalten ohne gestarteten Dienst muss den Zugriff beenden.
- Über die Benachrichtigung stoppen und während einer offenen Vorschau die
  Freigabe oder Kopplung widerrufen. Jeweils den Abbruch auf B prüfen.
  WLAN-Wechsel, Bildschirm-Ruhezustand, Akkusparmodus und Ablauf der Laufzeit
  getrennt prüfen. Screenshots und Bildschirmaufnahmen weiterhin blockieren.
- Eine PDF zwei freigegebenen Mappen zuordnen. Auf je einem Gerät gleichnamige
  Mappen anlegen, eine private Ausnahme setzen und ein Dokument nachträglich
  hinzufügen. In jeder Ansicht Eigentümer, Anzahl und Zuordnung prüfen.
- Über Gerät, Mappenübersicht, Mappe und PDF navigieren und den gesamten Weg
  zurückgehen. Zurück-Pfeil und Android-Geste getrennt prüfen. Dreipunktmenü,
  große Schrift und kleine sowie große Displays im Hell- und Dunkelmodus
  kontrollieren.

## Freigabeübersicht 1.5.0-test

**Meine Familie → Von mir freigegeben** zeigt den aktuellen Stand je
gekoppeltem Gerät. Ein Dokument zählt pro Empfänger einmal. Unter
**Regeln und Berechtigungen** stehen die gespeicherten Freigaben mit ihrem
Umfang und der Option für zukünftige Dokumente. **Zugängliche Dokumente**
zeigt die wirksamen Rechte und die direkten oder geerbten Quellen.
Private Ausnahmen haben Vorrang. Das Bearbeiten einer bestehenden Regel
erweitert ihre Momentaufnahme nur bei ausdrücklicher Auswahl.

Das Familiensymbol im Archiv weist auf Freigaben für den Eintrag oder ein
Dokument darin hin. **Geteilt mit** zeigt Empfänger, wirksame Rechte und
deren Herkunft. Beim Widerruf erklärt eine Vorschau, wie viele aktuell
zugängliche Dokumente durch andere Regeln verfügbar bleiben oder
geänderte Rechte haben. Der Widerruf beendet laufende WLAN-Verbindungen.

Gerätetest mit drei synthetischen Empfängern: dieselbe PDF direkt und
über eine Mappe für A, eine andere Auswahl für B und C freigeben.
Eine private Ausnahme für A setzen. Nach neuer PDF und erneutem Öffnen
Anzahl und Rechte vergleichen. Danach die Mappenregel für A widerrufen
und prüfen, dass weiterhin bestehende direkte Rechte für A sowie alle
Rechte für B und C korrekt angezeigt werden.

### Zusätzlicher Gerätetest für 1.6.0-test

- Je zwei Geräten verschiedene Laufzeiten geben und zeitversetzt aktivieren.
  Bildschirm ausschalten, Ablauf und unabhängig weiterlaufenden Zugriff
  prüfen. Für alle sechs Einstellungen die Anzeige und Restlaufzeit
  prüfen. Bei längeren Optionen die Wirksamkeit zusätzlich über längere Zeit
  messen.
- Eine aktive Dauer verlängern und anschließend auf einen bereits
  überschrittenen Zeitraum verkürzen. Ein abgelaufenes Gerät darf durch
  eine Änderung nicht wieder Zugriff erhalten.
- WLAN kurzzeitig unterbrechen und bei Wiederkehr desselben Android-Netzes
  mit je einem Gerät weiterarbeiten. Wechsel zu anderem WLAN oder Mobilfunk
  darf keine Freigabe übertragen.
- Ein Gerät manuell beenden, anderes weiter verwenden und schließlich über
  die Benachrichtigung alle beenden. Erzwungenen App-Stopp und Neustart
  prüfen. Die Auswahl muss erhalten bleiben, aktive Freigaben dürfen nicht
  wieder starten.

## Gerätetest-Korrekturen 1.7.0-test

Die frühere Endpunktsuche zog die Familienoberfläche dem Hintergrunddienst
vor. Beim Verlassen der Familienübersicht schloss Android deshalb den
genutzten Oberflächen-Endpunkt, auch bei weiterhin autorisiertem Dienst.
**Archiv öffnen** versucht jetzt zuerst den authentifizierten
Hintergrund-Endpunkt. Lehnt er die Anmeldung ab, kann die App den
Vordergrund-Endpunkt verwenden. **Archiv zur Bearbeitung öffnen** nutzt
ausdrücklich den Vordergrund für die dort verfügbaren Änderungen. Daten
werden auf beiden Wegen erst nach Prüfung des Geräteschlüssels übertragen.
Der Status unterscheidet zwischen laufender Freigabezeit und tatsächlich
registriertem WLAN-Dienst.

**Geteilt mit** zeigt je Familiengerät eine Karte mit Dokumentzahl,
wirksamen Rechten und Hintergrundstatus. Vorhandene Dokumente und die
Herkunft der Rechte sind eingeklappt. Bei abweichenden Rechten öffnet
ein Dokument seine Einzelheiten. Der Widerruf einer einzelnen Regel
zeigt weiterhin verbleibende Zugriffe. **Zugriff entziehen** setzt für
das ausgewählte Gerät eine private Dokument-, Mappen- oder
Kategorieausnahme. Sie hat Vorrang vor allen Freigaben und gilt bei
Mappen und Kategorien auch für nachträglich zugeordnete Dokumente.
Sich überschneidende Zuordnungen heben die Ausnahme nicht auf.
Der Eigentümer kann die Ausnahme separat aufheben. Beim vollständigen
Entzug auf Archivebene werden die Freigaberegeln dieses Geräts entfernt.
Dokumente werden dabei nicht gelöscht.

### Abnahme auf echten Geräten

- Hintergrundfreigabe für B auf A aktivieren, während A die Familienübersicht
  geöffnet hat. Auf B über **Archiv öffnen** ein synthetisches PDF anzeigen.
  A zur Startseite und ins eigene Archiv wechseln lassen, dann Scan und
  Import öffnen und eine andere App in den Vordergrund holen. B weiter nutzen.
  Vorgang bei ausgeschaltetem Bildschirm wiederholen.
- Mit und ohne Hintergrundfreigabe für B prüfen. Kontrollieren, dass der
  Bearbeitungsmodus Umbenennen und Verschieben bei den vorhandenen Rechten
  erlaubt. WLAN unterbrechen und wieder verbinden. Android-Dienststopp und
  Anzeigen für Startfehler und unerreichbares Netz prüfen.
- B gleichzeitig Archive, Kategorie und eine Mappe freigeben. Eine PDF
  mehreren Mappen zuordnen und den Zugriff auf eine Mappe vollständig
  entziehen. B darf deren PDFs über keine andere Regel erhalten. Gerät C
  muss seine bisherige Freigabe behalten. Neue PDF zuordnen, Vorschau bei
  Widerruf geöffnet lassen und anschließend den Ausschluss wieder aufheben.
- Karten, Detailwechsel, Zurück-Navigation, große Schrift, Hell- und
  Dunkelmodus und die Aktualisierung über 1.6.0-test mit Originalsignatur
  prüfen. Die automatisierten Tests verwenden synthetische Unterlagen.
