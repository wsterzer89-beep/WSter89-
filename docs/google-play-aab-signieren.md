# DokumentenPilot Google Play AAB

Der Workflow **DokumentenPilot Google Play AAB** erstellt auf dem Branch
`feature/familien-geraetetest` ein unsigniertes Release-Bundle für
`de.dokumentenpilot.app.play`. In GitHub unter **Actions** den Workflow öffnen,
**Run workflow** wählen und den Entwicklungsbranch auswählen. Änderungen an der
Workflow-Datei selbst lösen zusätzlich einen Prüflauf aus, damit der Workflow
bereits vor einer Übernahme in den Standardbranch einen nachweisbaren Build hat.

## Lokal mit dem Upload-Schlüssel signieren

1. Das GitHub-Artefakt entpacken und im entpackten Ordner die SHA-256-Prüfsumme
   mit `sha256sum -c SHA256SUMS.txt` vergleichen. Paketkennung und Version stehen
   in `Build-Informationen.txt`.
2. Den bereits vorgesehenen Upload-Keystore auf deinem eigenen Rechner verwenden.
   Den Keystore sicher verwahren und Passwörter interaktiv eingeben. Keine
   Keystore-Datei und keine Passwörter in GitHub oder einem Shell-Befehl ablegen.
3. Ein separates signiertes AAB mit dem JDK erzeugen. Pfad und Alias ersetzen.

   ```sh
   jarsigner -keystore "/sicherer/pfad/upload-keystore.jks" \
     -signedjar DokumentenPilot-Google-Play-signed.aab \
     DokumentenPilot-Google-Play-unsigned.aab DEIN_UPLOAD_ALIAS
   jarsigner -verify -verbose -certs DokumentenPilot-Google-Play-signed.aab
   keytool -printcert -jarfile DokumentenPilot-Google-Play-signed.aab
   ```

4. Den SHA-256-Fingerabdruck mit dem **Upload-Schlüsselzertifikat** der App in
   Play Console vergleichen, sofern dort bereits eines registriert ist. Beim
   erstmaligen Einrichten von Play App Signing den vorgesehenen Upload-Schlüssel
   verwenden. Google Play signiert die ausgelieferten APKs mit dem App-Signaturschlüssel.
5. Prüfen, ob der VersionCode für dieses Play-Paket noch nicht verwendet wurde.
   Anschließend ausschließlich das signierte AAB bei Bedarf manuell in den
   internen Test hochladen. Der Workflow lädt nichts zu Google Play hoch.

## Umfang des Builds

Das Bundle übernimmt Version und Code aus Gradle. Die Release-Variante verwendet
den Standard-Quellsatz. Demo, Testwerbung und Test-Lizenznachweise sind beim
Build ausgeschaltet. Der Workflow bindet keine Live-Konfiguration für den
Kaufprüfdienst ein. Dieser Build kann daher den internen App-Test vorbereiten,
während produktive Plus-Kaufvalidierung und Werbebetrieb separat konfiguriert
und abgenommen werden müssen.
