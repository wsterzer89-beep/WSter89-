"""Check presence and format argument parity for the import error messages."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

RES = Path(__file__).resolve().parents[1] / "app" / "src" / "main" / "res"
LANGUAGES = ("", "-en", "-ar", "-es", "-fr", "-pl", "-ru", "-tr", "-uk")
KEYS = {
    "import_format_unsupported",
    "import_file_damaged",
    "import_file_too_large",
    "import_source_unavailable",
}
PLACEHOLDER = re.compile(r"(?<!%)%(?:\d+\$)?[a-zA-Z]")

def messages(directory):
    found = {}
    for path in directory.glob("*.xml"):
        for element in ET.parse(path).getroot().findall("string"):
            key = element.get("name")
            if key not in KEYS:
                continue
            value = "".join(element.itertext())
            if key in found or not value.strip():
                raise SystemExit(f"{directory.name}: invalid or duplicate string {key}")
            found[key] = sorted(PLACEHOLDER.findall(value))
    if found.keys() != KEYS:
        raise SystemExit(f"{directory.name}: missing {', '.join(sorted(KEYS - found.keys()))}")
    return found

def main():
    expected = messages(RES / "values")
    for language in LANGUAGES:
        directory = RES / f"values{language}"
        if messages(directory) != expected:
            raise SystemExit(f"{directory.name}: formatting differs from base resources")
    print(f"{len(LANGUAGES)} languages, {len(KEYS)} messages checked")

if __name__ == "__main__":
    main()
