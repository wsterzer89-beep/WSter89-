#!/usr/bin/env python3
"""Check all supported locales for the large backup and personal QR notices."""
from pathlib import Path
import xml.etree.ElementTree as ET

app = Path(__file__).resolve().parents[1] / "app" / "src" / "main"
res = app / "res"
languages = ("", "-ar", "-en", "-es", "-fr", "-pl", "-ru", "-tr", "-uk")
expected = {
    "strings_backup_large.xml": {"backup_large_format_notice", "backup_large_document_limit"}
}
personal = (app / "java/de/dokumentenpilot/app/GeraetewechselProtokoll.kt").is_file()
if personal:
    expected["strings_qr_large.xml"] = {"qr_large_peer_required", "qr_large_limit"}

for language in languages:
    directory = res / ("values" + language)
    for filename, names in expected.items():
        path = directory / filename
        entries = ET.parse(path).getroot().findall("string")
        assert len(entries) == len(names) and {e.get("name") for e in entries} == names, path
        assert all((e.text or "").strip() and "%" not in e.text for e in entries), path
    if not personal:
        assert not (directory / "strings_qr_large.xml").exists(), directory

print(f"{len(languages)} languages, {sum(map(len, expected.values()))} large archive strings checked")
