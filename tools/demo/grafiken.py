"""Compose marketing images from unaltered in-app views captured by Android adb."""
from pathlib import Path
import argparse
from PIL import Image, ImageDraw, ImageFont, ImageOps, ImageStat

ROOT = Path(__file__).resolve().parents[2]
BRAND = ROOT / "branding/dokumentenpilot"
NAVY = "#082337"
WHITE = "#F5FCFD"
TEAL = "#6DE7D6"
BOLD = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
REGULAR = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
SERIES = [
    ("start", "Deine Dokumente.\nDeine Kontrolle."),
    ("archiv", "Dein gesamtes Archiv\ngriffbereit."),
    ("scan", "Scannen statt\nabheften."),
    ("suche", "Finden statt suchen."),
    ("mappe", "Unterlagen automatisch\nzusammenstellen."),
    ("familie", "Gemeinsam als Familie\norganisiert."),
    ("regeln", "Du bestimmst,\nwer Zugriff erhält."),
    ("sicherung", "Neues Handy? Deine\nDokumente ziehen mit."),
    ("plus", "Einmal Plus.\nDauerhaft freigeschaltet."),
]


def font(size, bold=False):
    return ImageFont.truetype(BOLD if bold else REGULAR, size)


def frame(dest, screenshot, box):
    x, y, w, h = box
    view = ImageOps.contain(screenshot.convert("RGB"), (w - 20, h - 20), Image.Resampling.LANCZOS)
    px, py = x + (w - view.width) // 2, y + (h - view.height) // 2
    draw = ImageDraw.Draw(dest)
    draw.rounded_rectangle((px - 12, py - 12, px + view.width + 12, py + view.height + 12),
                           radius=35, fill=NAVY, outline=TEAL, width=3)
    # Full screenshot, without overlaying, cropping or reconstructing controls.
    dest.paste(view, (px, py))


def store(name, title, source, output):
    card = Image.new("RGB", (1080, 1920), NAVY)
    draw = ImageDraw.Draw(card)
    draw.rectangle((0, 440, 1080, 1920), fill="#E8F7F9")
    draw.text((76, 80), "DOKUMENTENPILOT", font=font(31, True), fill=TEAL)
    draw.multiline_text((74, 145), title, font=font(60, True), fill=WHITE, spacing=8)
    draw.text((76, 365), "DEMO · SYNTHETISCHE BEISPIELE", font=font(23), fill=TEAL)
    with Image.open(source) as screenshot:
        # A uniformly black frame would be a protected/failed capture.
        assert ImageStat.Stat(screenshot.convert("L")).stddev[0] > 8, f"Leere Aufnahme: {source}"
        frame(card, screenshot, (95, 475, 890, 1400))
    card.save(output / name, optimize=True)


def panorama(dest, source, logo, title, subtitle):
    draw = ImageDraw.Draw(dest)
    w, h = dest.size
    mark = ImageOps.contain(logo, (h // 5, h // 5))
    dest.paste(mark, (w // 18, h // 12), mark)
    title_size = h // 11
    while max(draw.textlength(line, font=font(title_size, True)) for line in title.splitlines()) > w * 54 // 100:
        title_size -= 1
    draw.multiline_text((w // 18, h * 33 // 100), title, font=font(title_size, True), spacing=6, fill=WHITE)
    draw.multiline_text((w // 18, h * 65 // 100), subtitle, font=font(h // 23), spacing=5, fill=TEAL)
    with Image.open(source) as screenshot:
        frame(dest, screenshot, (w * 63 // 100, h // 17, w * 32 // 100, h * 87 // 100))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("raw", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    output = args.output
    store_dir = output / "play-store-screenshots"
    website = output / "website"
    store_dir.mkdir(parents=True, exist_ok=True)
    website.mkdir(parents=True, exist_ok=True)
    for i, (screen, title) in enumerate(SERIES, 1):
        store(f"{i:02d}-{screen}.png", title, args.raw / f"{screen}.png", store_dir)
    with Image.open(BRAND / "play-store-symbol-512.png") as original:
        assert original.size == (512, 512)
        original.save(output / "play-store-symbol-512.png", optimize=True)
    with Image.open(BRAND / "logo-transparent-1024.png") as original:
        logo = original.convert("RGBA")
    feature = Image.new("RGB", (1024, 500), NAVY)
    panorama(feature, args.raw / "start.png", logo, "Deine Dokumente.\nDeine Kontrolle.", "Ein Blick in die App\nmit synthetischen Beispielen")
    feature.save(output / "feature-grafik-1024x500.png", optimize=True)
    for name, screen, title in [
        ("startseite", "start", "Deine Dokumente.\nDeine Kontrolle."),
        ("unterlagen", "mappe", "Unterlagen automatisch\nzusammenstellen."),
        ("sicherung", "sicherung", "Neues Handy? Deine\nDokumente ziehen mit."),
        ("familie", "familie", "Gemeinsam als Familie\norganisiert."),
    ]:
        card = Image.new("RGB", (1600, 900), NAVY)
        panorama(card, args.raw / f"{screen}.png", logo, title, "DokumentenPilot Demo\nSynthetische Beispieldaten")
        card.save(website / f"{name}-1600x900.webp", quality=94)


if __name__ == "__main__":
    main()
