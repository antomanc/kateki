# /// script
# requires-python = ">=3.12"
# ///
"""Downloads Microsoft Fluent Emoji SVGs (MIT) and converts them into Android Vector Drawables.

Manifest: scripts/data/food_icons_manifest.csv
Output:
  app/src/main/res/drawable/ic_food_<id>_color.xml  (Fluent Emoji Flat)
  app/src/main/res/drawable/ic_food_<id>_ink.xml    (Fluent Emoji High Contrast, #FF000000 for tinting)

Run: uv run scripts/fetch_food_icons.py
"""

from __future__ import annotations

import csv
import re
import sys
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MANIFEST = ROOT / "scripts" / "data" / "food_icons_manifest.csv"
CACHE = ROOT / "scripts" / ".cache" / "fluent_emoji"
DRAWABLE_DIR = ROOT / "app" / "src" / "main" / "res" / "drawable"

BASE_URL = "https://raw.githubusercontent.com/microsoft/fluentui-emoji/main/assets"
SVG_NS = "{http://www.w3.org/2000/svg}"


def slugify(folder: str) -> str:
    return folder.lower().replace(" ", "_")


def fetch_svg(folder: str, style_dir: str, suffix: str) -> str:
    CACHE.mkdir(parents=True, exist_ok=True)
    slug = slugify(folder)
    cached = CACHE / f"{slug}_{suffix}.svg"
    if cached.exists():
        return cached.read_text(encoding="utf-8")
    folder_enc = urllib.parse.quote(folder, safe="")
    style_enc = urllib.parse.quote(style_dir, safe="")
    url = f"{BASE_URL}/{folder_enc}/{style_enc}/{slug}_{suffix}.svg"
    req = urllib.request.Request(url, headers={"User-Agent": "KatekiIconBuilder/1.0"})
    with urllib.request.urlopen(req, timeout=20) as resp:
        data = resp.read().decode("utf-8")
    cached.write_text(data, encoding="utf-8")
    return data


def normalize_color(color: str | None) -> str | None:
    if not color or color.lower() == "none":
        return None
    c = color.strip()
    if c.startswith("#"):
        hex_part = c[1:]
        if len(hex_part) == 3:
            hex_part = "".join(ch * 2 for ch in hex_part)
        if len(hex_part) == 6:
            return f"#FF{hex_part.upper()}"
        if len(hex_part) == 8:
            # SVG #RRGGBBAA -> Android #AARRGGBB
            return f"#{hex_part[6:8].upper()}{hex_part[0:6].upper()}"
    return None


def circle_to_path(cx: float, cy: float, r: float) -> str:
    return f"M{cx - r:g},{cy:g}a{r:g},{r:g} 0 1,0 {2 * r:g},0a{r:g},{r:g} 0 1,0 {-2 * r:g},0z"


def ellipse_to_path(cx: float, cy: float, rx: float, ry: float) -> str:
    return f"M{cx - rx:g},{cy:g}a{rx:g},{ry:g} 0 1,0 {2 * rx:g},0a{rx:g},{ry:g} 0 1,0 {-2 * rx:g},0z"


def rect_to_path(x: float, y: float, w: float, h: float, rx: float, ry: float) -> str:
    if rx <= 0 and ry <= 0:
        return f"M{x:g},{y:g}h{w:g}v{h:g}h{-w:g}z"
    rx = min(rx or ry, w / 2)
    ry = min(ry or rx, h / 2)
    return (
        f"M{x + rx:g},{y:g}h{w - 2 * rx:g}"
        f"a{rx:g},{ry:g} 0 0,1 {rx:g},{ry:g}v{h - 2 * ry:g}"
        f"a{rx:g},{ry:g} 0 0,1 {-rx:g},{ry:g}h{-(w - 2 * rx):g}"
        f"a{rx:g},{ry:g} 0 0,1 {-rx:g},{-ry:g}v{-(h - 2 * ry):g}"
        f"a{rx:g},{ry:g} 0 0,1 {rx:g},{-ry:g}z"
    )


def svg_to_vector_xml(svg_text: str, monochrome: bool) -> str:
    root = ET.fromstring(svg_text)
    viewbox = root.attrib.get("viewBox", "0 0 32 32").split()
    vw = float(viewbox[2]) if len(viewbox) == 4 else 32.0
    vh = float(viewbox[3]) if len(viewbox) == 4 else 32.0

    paths: list[str] = []

    def walk(elem: ET.Element, inherited_opacity: float = 1.0) -> None:
        tag = elem.tag.replace(SVG_NS, "")
        if tag in {"defs", "clipPath", "mask", "title", "metadata"}:
            return
        op = inherited_opacity * float(elem.attrib.get("opacity", "1"))
        if tag == "g":
            for child in elem:
                walk(child, op)
            return

        d: str | None = None
        if tag == "path":
            d = elem.attrib.get("d")
        elif tag == "circle":
            d = circle_to_path(
                float(elem.attrib.get("cx", "0")),
                float(elem.attrib.get("cy", "0")),
                float(elem.attrib.get("r", "0")),
            )
        elif tag == "ellipse":
            d = ellipse_to_path(
                float(elem.attrib.get("cx", "0")),
                float(elem.attrib.get("cy", "0")),
                float(elem.attrib.get("rx", "0")),
                float(elem.attrib.get("ry", "0")),
            )
        elif tag == "rect":
            d = rect_to_path(
                float(elem.attrib.get("x", "0")),
                float(elem.attrib.get("y", "0")),
                float(elem.attrib.get("width", "0")),
                float(elem.attrib.get("height", "0")),
                float(elem.attrib.get("rx", "0")),
                float(elem.attrib.get("ry", "0")),
            )
        elif tag == "polygon":
            pts = re.findall(r"[-+]?\d*\.?\d+", elem.attrib.get("points", ""))
            if len(pts) >= 4:
                pairs = [f"{pts[i]},{pts[i + 1]}" for i in range(0, len(pts) - 1, 2)]
                d = "M" + "L".join(pairs) + "Z"

        if not d:
            return
        d = re.sub(r"\s+", " ", d.strip())

        fill = normalize_color(elem.attrib.get("fill"))
        stroke = normalize_color(elem.attrib.get("stroke"))
        if fill is None and stroke is None:
            return

        attrs = [f'android:pathData="{d}"']
        if fill:
            attrs.append(f'android:fillColor="{"#FF000000" if monochrome else fill}"')
            fill_op = op * float(elem.attrib.get("fill-opacity", "1"))
            if fill_op < 0.999:
                attrs.append(f'android:fillAlpha="{fill_op:.3f}"')
            fill_rule = elem.attrib.get("fill-rule")
            if fill_rule == "evenodd":
                attrs.append('android:fillType="evenOdd"')
        if stroke:
            attrs.append(f'android:strokeColor="{"#FF000000" if monochrome else stroke}"')
            sw = elem.attrib.get("stroke-width", "1")
            attrs.append(f'android:strokeWidth="{sw}"')
            stroke_op = op * float(elem.attrib.get("stroke-opacity", "1"))
            if stroke_op < 0.999:
                attrs.append(f'android:strokeAlpha="{stroke_op:.3f}"')
            lc = elem.attrib.get("stroke-linecap")
            if lc in {"butt", "round", "square"}:
                attrs.append(f'android:strokeLineCap="{lc}"')
            lj = elem.attrib.get("stroke-linejoin")
            if lj in {"miter", "round", "bevel"}:
                attrs.append(f'android:strokeLineJoin="{lj}"')

        paths.append("    <path\n        " + "\n        ".join(attrs) + " />")

    for child in root:
        walk(child)

    lines = [
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
        '    android:width="28dp"',
        '    android:height="28dp"',
        f'    android:viewportWidth="{vw:g}"',
        f'    android:viewportHeight="{vh:g}">',
        *paths,
        "</vector>",
        "",
    ]
    return "\n".join(lines)


def main() -> int:
    DRAWABLE_DIR.mkdir(parents=True, exist_ok=True)
    with MANIFEST.open(encoding="utf-8") as f:
        rows = list(csv.DictReader(f))

    failures: list[str] = []
    for row in rows:
        icon_id = row["id"].strip()
        folder = row["fluent_folder"].strip()
        try:
            flat_svg = fetch_svg(folder, "Flat", "flat")
            hc_svg = fetch_svg(folder, "High Contrast", "high_contrast")
            (DRAWABLE_DIR / f"ic_food_{icon_id}_color.xml").write_text(
                svg_to_vector_xml(flat_svg, monochrome=False), encoding="utf-8"
            )
            (DRAWABLE_DIR / f"ic_food_{icon_id}_ink.xml").write_text(
                svg_to_vector_xml(hc_svg, monochrome=True), encoding="utf-8"
            )
        except Exception as exc:
            failures.append(f"{icon_id} ({folder}): {exc}")

    print(f"Generated {len(rows) - len(failures)}/{len(rows)} food icon pairs in {DRAWABLE_DIR}")
    if failures:
        print("Failures:", file=sys.stderr)
        for item in failures:
            print(f"  - {item}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
