#!/usr/bin/env python3
"""Check all app ZIP export string keys and Android positional placeholders."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

RES = Path(__file__).resolve().parents[1] / "app" / "src" / "main" / "res"
LANGUAGES = ("", "-ar", "-en", "-es", "-fr", "-pl", "-ru", "-tr", "-uk")
EXPECTED = {
    "all_pdf": [], "select_pdf": [], "title": [], "share": [], "save": [], "filename": [], "working": [],
    "progress": ["%1$d", "%2$d", "%3$s"], "copy_progress": ["%1$s", "%2$s"],
    "size": ["%1$s"], "no_space": [], "failed": [], "saved": [], "partial": [],
}

for language in LANGUAGES:
    path = RES / ("values" + language) / "strings_folder_zip.xml"
    entries = ET.parse(path).getroot().findall("string")
    names = [entry.attrib["name"].removeprefix("folder_zip_") for entry in entries]
    assert len(names) == len(set(names)) and set(names) == EXPECTED.keys(), path
    for name, entry in zip(names, entries):
        value = entry.text or ""
        assert value.strip(), (path, name)
        assert sorted(re.findall(r"%\d+\$[ds]", value)) == EXPECTED[name], (path, name)
        if name == "filename":
            assert value.endswith(".zip") and not any(c in value for c in "/\\"), path

print(f"{len(LANGUAGES)} languages, {len(EXPECTED)} ZIP strings checked")
