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
adb shell am start -W -n "$component"

erwarte() {
    local muster="$1"
    for versuch in {1..15}; do
        adb shell uiautomator dump /sdcard/dp-demo.xml >/dev/null 2>&1 || true
        if adb exec-out cat /sdcard/dp-demo.xml | grep -F "$muster" >/dev/null; then return; fi
        sleep 1
    done
    adb exec-out cat /sdcard/dp-demo.xml >&2 || true
    return 1
}

erwarte "SYNTHETISCHES ARCHIV"

aufnahme() {
    local ziel="$1" muster="$2"
    adb shell am start -W -n "$component" --es demo_screen "$ziel"
    erwarte "$muster"
    sleep 1
    adb exec-out screencap -p > "$out/$ziel.png"
}

aufnahme start "SYNTHETISCHES ARCHIV"
aufnahme archiv "Entgeltabrechnung"
aufnahme scan "Dokument scannen"
aufnahme suche 'class="android.widget.EditText"'
aufnahme mappe "Baufinanzierung"
aufnahme familie "Meine Familie"
aufnahme regeln "Jona Beispiel"
aufnahme plus "In der Demo freigeschaltet"
aufnahme eingang "Simulierter Freigabebestand"
aufnahme freigaben "Jona Beispiel"
aufnahme mitglieder "Jona Beispiel"
aufnahme hintergrund "Simulierte Zugriffe"
