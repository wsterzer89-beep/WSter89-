#!/usr/bin/env bash
set -euo pipefail
out="${1:?Zielordner fehlt}"
mkdir -p "$out"
component="de.dokumentenpilot.app.demo/de.dokumentenpilot.app.MainActivity"
adb shell wm size 1080x1920
adb shell wm density 420
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
adb shell settings put system screen_off_timeout 1800000
adb shell cmd locale set-app-locales de.dokumentenpilot.app.demo --user 0 --locales de-DE
adb shell am start -W -n "$component"

erwarte() {
    local muster="$1"
    for versuch in {1..15}; do
        adb shell rm -f /sdcard/dp-demo.xml
        adb shell uiautomator dump /sdcard/dp-demo.xml >/dev/null 2>&1 || true
        if adb exec-out cat /sdcard/dp-demo.xml | grep -Fi "$muster" >/dev/null; then return; fi
        sleep 1
    done
    adb exec-out cat /sdcard/dp-demo.xml >&2 || true
    return 1
}

erwarte "SYNTHETISCHES ARCHIV"
erwarte "Dokumente im Archiv: 48"

aufnahme() {
    local ziel="$1" muster="$2"
    adb shell am start -W -n "$component" --es demo_screen "$ziel"
    erwarte "$muster"
    sleep 1
    adb exec-out screencap -p > "$out/$ziel.png"
}

aufnahme start "SYNTHETISCHES ARCHIV"
aufnahme archiv "Alle Dokumente"
aufnahme scan "Dokument scannen"
aufnahme suche "Unterlagen suchen"
tippen() {
    local muster="$1" attribut="${2:-text}"
    adb exec-out cat /sdcard/dp-demo.xml > "$out/fenster.xml"
    local coords
    coords="$(python3 - "$out/fenster.xml" "$muster" "$attribut" <<'PY_INNER'
import re
import sys
import xml.etree.ElementTree as ET
datei, muster, attribut = sys.argv[1:]
node = next(n for n in ET.parse(datei).iter("node") if muster.casefold() in n.get(attribut, "").casefold())
x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
print((x1 + x2) // 2, (y1 + y2) // 2)
PY_INNER
)"
    read -r x y <<< "$coords"
    adb shell input tap "$x" "$y"
}
tippen "android.widget.EditText" class
adb shell input text Energieausweis
adb shell input keyevent KEYCODE_BACK
erwarte "Unterlagen suchen"
tippen "Unterlagen suchen"
erwarte "Ergebnisse ansehen"
tippen "Ergebnisse ansehen"
erwarte "Energieausweis Wohnhaus"
adb exec-out screencap -p > "$out/suche.png"
rm -f "$out/fenster.xml"
aufnahme mappe "Baufinanzierung"
erwarte "Teilweise erfüllt"
erwarte "Unterlage fehlt"
aufnahme familie "Meine Familie"
aufnahme regeln "Immobilien"
aufnahme plus "In der Demo freigeschaltet"
aufnahme eingang "Simulierter Freigabebestand"
aufnahme freigaben "Jona Beispiel"
aufnahme mitglieder "Jona Beispiel"
aufnahme hintergrund "Simulierte Zugriffe"
aufnahme anforderung "Neue Unterlagenmappe"
aufnahme sicherung "Anleitung mit Beispieldaten"
tippen "Sicherung erstellen"
erwarte "Android-Dateiauswahl"
aufnahme sicherung "Anleitung mit Beispieldaten"
tippen "Archiv wiederherstellen"
erwarte ".dpbackup-Datei"
rm -f "$out/fenster.xml"

# On a compact display the header and assistant button stay reachable,
# while the category grid and the synthetic Plus preview share the scroll area.
adb shell wm size 720x1280
adb shell wm density 320
erwarte "SYNTHETISCHES ARCHIV"
adb shell am start -W -n "$component" --es demo_screen plus-start
erwarte "vorgesehener Deutschlandpreis"
python3 - <<'PY_INNER'
import re
import subprocess
import xml.etree.ElementTree as ET

nodes = list(ET.fromstring(subprocess.check_output(
    ["adb", "exec-out", "cat", "/sdcard/dp-demo.xml"])).iter("node"))

def oben(begriff):
    feld = next(n for n in nodes if begriff in n.get("text", "") or begriff in n.get("content-desc", ""))
    return int(re.findall(r"\d+", feld.get("bounds"))[1])

assert oben("Dokumente im Archiv: 48") < oben("DokumentenPilot Plus") < oben("Dokumente durchsuchen")
PY_INNER
adb exec-out screencap -p > "$out/start-klein-plus.png"
tippen "DokumentenPilot Plus"
erwarte "In der Demo freigeschaltet"
adb shell am start -W -n "$component" --es demo_screen plus-start
for versuch in {1..5}; do
    adb shell input swipe 500 925 500 560 450
    adb shell rm -f /sdcard/dp-demo.xml
    adb shell uiautomator dump /sdcard/dp-demo.xml >/dev/null 2>&1 || true
    if adb exec-out cat /sdcard/dp-demo.xml | grep -Fi "Finanzen" >/dev/null; then break; fi
done
erwarte "Finanzen"
erwarte "ASSISTENTEN"
adb exec-out screencap -p > "$out/start-klein-kategorien.png"
rm -f "$out/fenster.xml"
