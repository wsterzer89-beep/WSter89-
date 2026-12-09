"""Checks the Play home layout with only the isolated demo's synthetic archive."""
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "de.dokumentenpilot.app.demo"
COMPONENT = f"{PACKAGE}/de.dokumentenpilot.app.MainActivity"


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True)


def ansicht():
    adb("shell", "uiautomator", "dump", "/sdcard/dp-startseite.xml")
    return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/dp-startseite.xml")).iter("node"))


def position(knoten, attribut, wert):
    element = next((node for node in knoten if node.get(attribut) == wert), None)
    if element is None:
        return None
    return tuple(map(int, re.findall(r"\d+", element.get("bounds"))))


def vorschau(sprache, breite, hoehe, schrift):
    adb("shell", "wm", "size", f"{breite}x{hoehe}")
    adb("shell", "wm", "density", "320")
    adb("shell", "settings", "put", "system", "font_scale", schrift)
    adb("shell", "cmd", "locale", "set-app-locales", PACKAGE, "--user", "0", "--locales", sprache)
    adb("shell", "am", "start", "-W", "-n", COMPONENT)
    verzeichnis = "values" if sprache == "de" else f"values-{sprache}"
    texte = ET.parse(Path("app/src/main/res") / verzeichnis / "family_plus.xml")
    vorteile = texte.find("./string[@name='plus_home_benefits']").text
    for _ in range(10):
        adb("shell", "am", "start", "-W", "-n", COMPONENT, "--es", "demo_screen", "plus-start")
        knoten = ansicht()
        if position(knoten, "text", vorteile) and position(knoten, "text", "☰"):
            return knoten
        time.sleep(1)
    raise AssertionError(f"Vorschau nicht erreichbar: {sprache}")


def wischen(von, bis):
    adb("shell", "input", "swipe", "360", str(von), "360", str(bis), "450")


for sprache in ("de", "en", "ar", "es", "fr", "pl", "ru", "tr", "uk"):
    vorher = vorschau(sprache, 1080 if sprache in ("ar", "fr", "pl") else 720, 1600, "1.0")
    verzeichnis = "values" if sprache == "de" else f"values-{sprache}"
    texte = ET.parse(Path("app/src/main/res") / verzeichnis / "strings.xml")
    titel = texte.find("./string[@name='home_categories']").text
    plurale = ET.parse(Path("app/src/main/res") / verzeichnis / "archive_localization.xml")
    nullform = {"ar": "zero", "fr": "one", "pl": "many", "ru": "many", "uk": "many"}
    schluessel = nullform.get(sprache, "other")
    vorlage = plurale.find(f"./plurals[@name='archive_document_count']/item[@quantity='{schluessel}']").text
    nullwert = vorlage.replace("%1$d", "٠" if sprache == "ar" else "0")
    assert position(vorher, "text", nullwert), (sprache, nullwert)
    assert position(vorher, "text", titel), sprache
    wischen(1270, 930)
    nachher = ansicht()
    for attribut, wert in (("text", "☰"), ("class", "android.widget.EditText")):
        ort = position(vorher, attribut, wert)
        assert ort and position(nachher, attribut, wert) == ort, (sprache, wert)
    assert position(nachher, "text", titel) != position(vorher, "text", titel), sprache
    print(f"{sprache}: Kopfposition konstant, Kategorien scrollen", flush=True)

vorher = vorschau("de", 720, 940, "1.5")
wischen(650, 290)
nachher = ansicht()
assert position(nachher, "text", "☰") != position(vorher, "text", "☰")
for _ in range(8):
    wischen(650, 290)
nachher = ansicht()
assert position(nachher, "text", "＋ Neue Kategorie") or any(
    "neue kategorie" in node.get("text", "").casefold() for node in nachher
)
assert any("assistenten" in node.get("text", "").casefold() for node in nachher)
print("Kompaktes Display und 150 % Schrift: gemeinsames Scrollen bis Neue Kategorie und Assistenten erreichbar")


def vergleich(text):
    # Android uppercases buttons using the app locale, including Turkish dotted İ.
    return text.casefold().replace("\u0307", "")


def sichtbare_texte(knoten):
    return [vergleich(node.get("text", "")) for node in knoten]


def lokalisierte_ansicht(ziel, tasten):
    for _ in range(8):
        adb("shell", "am", "start", "-W", "-n", COMPONENT, "--es", "demo_screen", ziel)
        knoten = ansicht()
        sichtbar = sichtbare_texte(knoten)
        if all(any(vergleich(text) in wert for wert in sichtbar) for text in tasten):
            return knoten
        time.sleep(1)
    raise AssertionError((ziel, tasten, sichtbar))


for sprache in ("en", "ar", "de", "es", "fr", "pl", "ru", "tr", "uk"):
    adb("shell", "wm", "size", "1080x1920")
    adb("shell", "settings", "put", "system", "font_scale", "1.0")
    adb("shell", "cmd", "locale", "set-app-locales", PACKAGE, "--user", "0", "--locales", sprache)
    verzeichnis = "values" if sprache == "de" else f"values-{sprache}"
    texte = ET.parse(Path("app/src/main/res") / verzeichnis / "localized_interface.xml")

    def uebersetzung(name):
        return texte.find(f"./string[@name='{name}']").text

    lokalisierte_ansicht("familie", [uebersetzung(name) for name in (
        "family_home", "family_my_archive", "family_incoming", "family_members", "family_add_member",
    )])
    lokalisierte_ansicht("eingang", [uebersetzung("family_incoming"), uebersetzung("family_open_archive")])
    lokalisierte_ansicht("archiv", [uebersetzung("archive_recognize_pdf_text")])
    mitglieder = lokalisierte_ansicht("mitglieder", [uebersetzung("family_confirmed_devices")])
    link, oben, rechts, unten = position(mitglieder, "text", "Jona Beispiel")
    adb("shell", "input", "tap", str((link + rechts) // 2), str((oben + unten) // 2))
    details = sichtbare_texte(ansicht())
    assert vergleich(uebersetzung("family_device_security")) in details, (sprache, details)

    status_texte = [uebersetzung("family_background_access"), uebersetzung("family_same_wifi"),
                    uebersetzung("family_stop_background")]
    hintergrund = lokalisierte_ansicht("hintergrund", status_texte)
    dauer = uebersetzung("family_access_duration").split("%1$s")
    assert any(all(vergleich(teil) in text for teil in dauer) for text in sichtbare_texte(hintergrund)), sprache
    print(f"{sprache}: Familienübersicht, Geräteliste, Sicherheitsmenü, Hintergrundzugriff und PDF-OCR geprüft", flush=True)
