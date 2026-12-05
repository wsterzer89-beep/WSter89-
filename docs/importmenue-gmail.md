# Dokumente hinzufügen · 1.17.0-test

„Dokument hinzufügen“ öffnet auf der Startseite und in einer Kategorie die
zentrale Quellenauswahl. In einer Mappe kann man entweder neu importieren
oder ein vorhandenes Archivdokument zuordnen. Die aktuelle Kategorie oder
Mappe ist beim neuen Import vorausgewählt.

- **Scannen** verwendet den vorhandenen Android-Dokumentenscanner und erfasst
  bis zu 30 Seiten als PDF. **Foto aufnehmen** nutzt dessen Einzelbildmodus
  ohne Galerieoption und übernimmt das Ergebnis als PDF. Beide brauchen
  verfügbare Google Play-Dienste und eine kompatible Kamera.
- **Datei** und **Galerie** verwenden den Android-Dateiauswahldialog. Galerien
  und lokale Bilderanbieter erscheinen abhängig vom Gerät. Bis zu zwölf
  PDF-, JPEG- und PNG-Dateien lassen sich in einer Auswahl importieren.
  Bilder werden einzeln zu PDFs. Dieselbe vorhandene Validierung begrenzt
  Dateien auf 20 MiB und PDFs auf 500 Seiten.
- **E-Mail** bietet EML, vorhandene PDF, eingefügten Text und separat
  verfügbare Anhänge. Der EML-Parser übernimmt verfügbare Kopfzeilen und
  kann Anlagen mit ihrer Leseansicht verknüpfen. Einzeln erhaltene Anhänge
  liefern keine eindeutige Zuordnung zu einer ursprünglichen Nachricht.
  EML wird zusätzlich bei den MIME-Typen `application/eml` und
  `application/x-eml` erkannt. HTML wird als Text verarbeitet.
- **Text** bietet manuelle Eingabe und Einfügen über eine ausdrückliche
  Schaltfläche. Der erste Absatz liefert einen bearbeitbaren Titelvorschlag.
  Der Text wird als PDF gespeichert und direkt in den verschlüsselten
  Textindex übernommen. Beide Assistenten verwenden diesen Index. Gmail-Druck
  wird für diesen Importweg nicht benötigt.

PDF- und Bildimporte laufen nacheinander über die vorhandene geschützte
Vorschau. Text und EML zeigen einen Textauszug vor der Übernahme. Kategorie,
Mappe und optionale Notiz können bei der Übernahme festgelegt werden.
Notizen liegen als authentifiziert verschlüsselte Metadaten vor und sind
über das Dokumentmenü im eigenen Archiv erreichbar. Ein Abbruch beendet
noch ausstehende Schritte. Bereits bestätigte und geschriebene Dokumente
bleiben im Archiv.

## Untersuchung einer direkten Gmail-Anbindung

- **Gmail REST API.** `users.messages.list` und `users.messages.get` erlauben
  eine eigene Nachrichtenauswahl. `get?format=raw` kann die ausgewählte
  Nachricht als kodiertes RFC-822-Original liefern. Google stuft
  `gmail.readonly` als eingeschränkt ein. Das Token kann damit auch andere
  Nachrichten lesen, selbst wenn DokumentenPilot in der Oberfläche nur die
  Auswahl importiert. `gmail.metadata` liefert keinen Nachrichtentext.
  Quellen [Scopes](https://developers.google.com/workspace/gmail/api/auth/scopes)
  und [messages.get](https://developers.google.com/workspace/gmail/api/reference/rest/v1/users.messages/get).
- **Google Workspace Add-on in Gmail.** Der Scope
  `gmail.addons.current.message.readonly` erlaubt zeitlich begrenzten Zugriff
  auf den aktuell geöffneten Inhalt. Damit ließe sich ein ausdrücklich
  ausgelöster Import je Nachricht entwerfen. Installation, Mobilverfügbarkeit,
  sichere Übergabe an das lokale Archiv und Marketplace-Freigabe wären separat
  zu prüfen. Quellen [Add-on-Scopes](https://developers.google.com/workspace/add-ons/concepts/workspace-scopes)
  und [Gmail-Oberfläche](https://developers.google.com/workspace/add-ons/gmail/extending-message-ui).
- **Verifizierung, Datenschutz und Kosten.** Eine öffentliche Integration
  braucht OAuth-Einwilligung, Verifizierung entsprechend dem Scope sowie eine
  zutreffende Datenschutzerklärung und die Einhaltung der Google-Nutzungsregeln.
  Wenn eingeschränkt zugängliche Daten auf einem Server gespeichert oder
  übertragen werden, verlangt Google für diesen Einsatz eine
  Sicherheitsprüfung. Das Standard-Tier hat laut aktueller Google-Dokumentation
  feste Limits und keine API-Nutzungsgebühr. Beim optionalen Scaled Tier sind
  ab 1. April 2027 REST-Gebühren oberhalb täglich freier Kontingente
  vorgesehen. Ein Add-on-Backend und gegebenenfalls eine Sicherheitsprüfung
  können eigene Kosten verursachen. Quellen [Scope-Anforderungen](https://developers.google.com/workspace/gmail/api/auth/scopes),
  [Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy)
  und [Nutzungstarife](https://developers.google.com/workspace/guides/quota-usage-tiers).

Dieses Update enthält ausschließlich lokale Importwege. Auf dem beschriebenen
Gmail-Gerät ist kopierter Nachrichtentext ein Weg ohne Druckfunktion.
Anhänge können unabhängig davon als lokal verfügbare Datei importiert werden.

## Abnahme

Automatisiert sind die vorhandenen Archiv-, MIME-, Authentifizierungs- und
OCR-Tests sowie ein zusätzlicher Android-Test für die sechs Menüeinträge
und den verschlüsselten Text- und Notizimport vorgesehen. Die Google-Kamera,
die gerätespezifische Galerie, Mehrfachauswahl über reale Dateianbieter und
Gmail-Teilen müssen auf einem echten Gerät geprüft werden. Das gilt auch für
Sperre oder Abbruch während eines langen Imports, 20-MiB-Grenzfälle in der
Oberfläche und Reaktionszeiten bei gleichzeitiger Hintergrund-OCR.
