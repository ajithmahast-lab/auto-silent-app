#!/usr/bin/env python3
"""Generate Android launcher icon resources from a PNG uploaded to the repo root."""
from __future__ import annotations

import sys
from pathlib import Path

from PIL import Image, ImageChops

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app" / "src" / "main" / "res"
DENSITIES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}


def trim_white_margins(image: Image.Image) -> Image.Image:
    rgba = image.convert("RGBA")
    white = Image.new("RGBA", rgba.size, (255, 255, 255, 255))
    composite = Image.alpha_composite(white, rgba).convert("RGB")
    diff = ImageChops.difference(composite, Image.new("RGB", composite.size, "white"))
    bounds = diff.convert("L").point(lambda value: 255 if value > 22 else 0).getbbox()
    if bounds is None:
        raise ValueError("Selected PNG appears entirely white or transparent.")
    return rgba.crop(bounds)


def contain(image: Image.Image, size: int) -> Image.Image:
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    artwork = image.copy()
    artwork.thumbnail((size, size), Image.Resampling.LANCZOS)
    canvas.alpha_composite(artwork, ((size - artwork.width) // 2, (size - artwork.height) // 2))
    return canvas


def write_text(path: Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")


def main() -> int:
    candidates = [p for p in ROOT.glob("*.png") if p.is_file()]
    if not candidates:
        print("No root-level PNG found; launcher resources unchanged.")
        return 0

    source = max(candidates, key=lambda p: (p.stat().st_mtime_ns, p.name))
    print(f"Processing launcher icon: {source.name}")
    with Image.open(source) as opened:
        trimmed = trim_white_margins(opened)

    for directory, pixels in DENSITIES.items():
        target = RES / directory
        target.mkdir(parents=True, exist_ok=True)
        icon = contain(trimmed, pixels)
        icon.save(target / "ic_launcher.png", format="PNG", optimize=True)
        icon.save(target / "ic_launcher_round.png", format="PNG", optimize=True)

    adaptive_size = 432
    safe_size = int(adaptive_size * 0.66)
    foreground = Image.new("RGBA", (adaptive_size, adaptive_size), (0, 0, 0, 0))
    artwork = trimmed.copy()
    artwork.thumbnail((safe_size, safe_size), Image.Resampling.LANCZOS)
    foreground.alpha_composite(
        artwork,
        ((adaptive_size - artwork.width) // 2, (adaptive_size - artwork.height) // 2),
    )
    foreground_dir = RES / "drawable"
    foreground_dir.mkdir(parents=True, exist_ok=True)
    foreground.save(foreground_dir / "ic_launcher_foreground.png", format="PNG", optimize=True)

    write_text(
        RES / "values" / "ic_launcher_background.xml",
        '''<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="ic_launcher_background">#13263A</color>
</resources>
''',
    )
    adaptive_xml = '''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
'''
    adaptive_dir = RES / "mipmap-anydpi-v26"
    write_text(adaptive_dir / "ic_launcher.xml", adaptive_xml)
    write_text(adaptive_dir / "ic_launcher_round.xml", adaptive_xml)

    source.unlink()
    print("Generated launcher resources and removed the processed root PNG.")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"Icon generation failed: {exc}", file=sys.stderr)
        raise SystemExit(1)
