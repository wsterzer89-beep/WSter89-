#!/usr/bin/env python3
"""Check a Pages deployment or the static files before upload."""
import argparse
from html.parser import HTMLParser
from pathlib import Path
import subprocess
import sys
import tempfile
from urllib.parse import urljoin, urlsplit


SELLER = "google.com, pub-6525001351529551, DIRECT, f08c47fec0942fa0"
ROUTES = ["/", "/impressum", "/datenschutz", "/app-datenschutz", "/nutzungsbedingungen"]
VIRTUAL = "https://local.invalid"

class HttpStatus(OSError):
    def __init__(self, code):
        super().__init__(f"HTTP {code}")
        self.code = code

class Page(HTMLParser):
    def __init__(self):
        super().__init__()
        self.ids = set()
        self.links = []
    def handle_starttag(self, tag, attrs):
        values = dict(attrs)
        if "id" in values:
            self.ids.add(values["id"])
        self.links.extend(values[key] for key in ("href", "src") if values.get(key))

def check(source, live):
    base = source.rstrip("/") if live else VIRTUAL
    errors, cache, visited = [], {}, set()
    def read(path):
        if path not in cache:
            if live:
                with tempfile.NamedTemporaryFile() as received:
                    outcome = subprocess.run(
                        ["curl", "-sS", "-L", "--max-redirs", "5", "--max-time", "20",
                         "--max-filesize", "10000000", "-o", received.name,
                         "-w", "%{http_code}\n%{content_type}\n%{url_effective}", base + path],
                        capture_output=True, check=False, text=True)
                    if outcome.returncode:
                        raise OSError(outcome.stderr.strip())
                    status, kind, final = outcome.stdout.splitlines()
                    if status != "200":
                        raise HttpStatus(int(status))
                    if urlsplit(final).netloc != urlsplit(base).netloc:
                        raise ValueError(f"Unerwartete Weiterleitung für {path}")
                    cache[path] = received.read(), kind.split(";", 1)[0].strip()
            else:
                root = Path(source).resolve()
                candidate = (root / path.lstrip("/")).resolve()
                if not candidate.is_relative_to(root):
                    raise ValueError(path)
                if candidate.is_dir():
                    candidate /= "index.html"
                elif not candidate.is_file() and not candidate.suffix:
                    candidate = candidate.with_suffix(".html")
                content = candidate.read_bytes()
                cache[path] = content, "text/html" if candidate.suffix == ".html" else "text/plain"
        return cache[path]
    def parse(path):
        data, kind = read(path)
        if kind != "text/html":
            return None
        page = Page()
        page.feed(data.decode())
        return page
    def visit(path):
        if path in visited:
            return
        visited.add(path)
        page = parse(path)
        if not page:
            return
        for link in page.links:
            target = urlsplit(urljoin(base + path, link))
            if target.netloc != urlsplit(base).netloc:
                continue
            try:
                if target.fragment:
                    linked = parse(target.path)
                    if not linked or target.fragment not in linked.ids:
                        raise ValueError(f"Anker {target.fragment} fehlt")
                visit(target.path)
            except (OSError, ValueError) as error:
                errors.append(f"{path} → {link}: {error}")
    for route in ROUTES:
        try:
            if not parse(route):
                raise ValueError("Keine HTML-Seite")
            visit(route)
        except (OSError, ValueError) as error:
            errors.append(f"{route}: {error}")
    try:
        body, kind = read("/app-ads.txt")
        if kind != "text/plain" or body.decode().strip() != SELLER:
            errors.append(f"/app-ads.txt: Verkäuferzeile oder Content-Type falsch ({kind})")
    except (OSError, ValueError) as error:
        errors.append(str(error))
    if live:
        try:
            read("/.dp-pages-404-pruefung")
        except OSError as error:
            if getattr(error, "code", None) != 404:
                errors.append(f"Unbekannter Pfad: {error}")
        else:
            errors.append("Unbekannter Pfad liefert 200 statt 404")
    elif not (Path(source) / "404.html").is_file():
        errors.append("404.html fehlt")
    print(f"{len(visited)} interne Ressourcen geprüft")
    return errors

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source")
    parser.add_argument("--live", action="store_true")
    args = parser.parse_args()
    errors = check(args.source, args.live)
    print("\n".join(errors) if errors else "OK")
    sys.exit(bool(errors))
