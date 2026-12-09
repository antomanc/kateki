# /// script
# requires-python = ">=3.12"
# dependencies = ["pillow>=11"]
# ///
"""Compose the README hero images from the README screenshots.

The screenshots in docs/screenshots/ are Roborazzi goldens (ReadmeScreenshotTest), so they
follow the UI; this script lays them out with the app's own fonts and colours, once per theme:

  ./gradlew :app:recordRoborazziDebug --tests '*ReadmeScreenshotTest*'
  uv run scripts/readme_images.py

Writes docs/images/hero-washi.png (light), docs/images/hero-sumi.png (dark) and
docs/images/social-preview.png (the repository's link preview, uploaded in Settings) and
docs/images/more-*.png (the unfolded layout and the widget on a home screen).
"""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
SHOTS = ROOT / "docs" / "screenshots"
OUT = ROOT / "docs" / "images"
FONTS = ROOT / "app" / "src" / "main" / "res" / "font"

WIDTH, HEIGHT = 1760, 900
MARGIN = 120


@dataclass(frozen=True)
class Theme:
    name: str
    canvas: str
    ink: str
    secondary: str
    accent: str
    hairline: tuple[int, int, int, int]
    shadow: tuple[int, int, int, int]
    wallpaper: tuple[str, str]


# The same tokens as ThemeTokens.kt; the wallpaper is a quiet sage, top to bottom.
WASHI = Theme("washi", "#F6F3EC", "#1C1B18", "#6E695F", "#A4452C", (28, 27, 24, 40), (70, 55, 30, 70), ("#CBD0C1", "#97A08A"))
SUMI = Theme("sumi", "#16191F", "#EFECE4", "#9BA3B2", "#E57F5C", (218, 225, 240, 44), (9, 11, 14, 175), ("#222833", "#12151B"))

# The widget's corner radius in the 4x widget captures (system_app_widget_background_radius),
# a little over, after trimming the anti-aliased edge, so no capture background shows.
WIDGET_RADIUS = 96
WIDGET_TRIM = 3


def font(name: str, size: int) -> ImageFont.FreeTypeFont:
    return ImageFont.truetype(str(FONTS / name), size)


def phone(shot: Path, width: int, theme: Theme) -> Image.Image:
    """A screenshot with rounded corners and a hairline edge, on a soft shadow."""
    image = Image.open(shot).convert("RGBA")
    height = round(image.height * width / image.width)
    image = image.resize((width, height), Image.Resampling.LANCZOS)
    radius = width // 9
    mask = Image.new("L", image.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, width - 1, height - 1), radius, fill=255)
    pad = 60
    framed = Image.new("RGBA", (width + pad * 2, height + pad * 2), (0, 0, 0, 0))
    shadow = Image.new("RGBA", framed.size, (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle((pad, pad + 18, pad + width, pad + height + 18), radius, fill=theme.shadow)
    framed.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(26)))
    framed.paste(image, (pad, pad), mask)
    ImageDraw.Draw(framed).rounded_rectangle((pad, pad, pad + width - 1, pad + height - 1), radius, outline=theme.hairline, width=2)
    return framed


def rounded(image: Image.Image, radius: int) -> Image.Image:
    mask = Image.new("L", image.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, image.width - 1, image.height - 1), radius, fill=255)
    out = image.convert("RGBA")
    out.putalpha(mask)
    return out


def gradient(size: tuple[int, int], top: str, bottom: str) -> Image.Image:
    start, end = (Image.new("RGB", (1, 1), c).getpixel((0, 0)) for c in (top, bottom))
    column = Image.new("RGB", (1, size[1]))
    for y in range(size[1]):
        t = y / max(1, size[1] - 1)
        column.putpixel((0, y), tuple(round(a + (b - a) * t) for a, b in zip(start, end)))
    return column.resize(size)


def widget(name: str, width: int, theme: Theme) -> tuple[Image.Image, Image.Image]:
    """The widget with its system corners, and its shadow, at [width]."""
    image = Image.open(SHOTS / f"{name}_{theme.name}.png")
    image = image.crop((WIDGET_TRIM, WIDGET_TRIM, image.width - WIDGET_TRIM, image.height - WIDGET_TRIM))
    scale = width / image.width
    image = rounded(image, WIDGET_RADIUS).resize((width, round(image.height * scale)), Image.Resampling.LANCZOS)
    pad = 50
    shadow = Image.new("RGBA", (image.width + pad * 2, image.height + pad * 2), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle(
        (pad, pad + 12, pad + image.width, pad + image.height + 12), round(WIDGET_RADIUS * scale), fill=(0, 0, 0, 70)
    )
    return image, shadow.filter(ImageFilter.GaussianBlur(20))


def more(theme: Theme) -> Image.Image:
    """The inner screen of a foldable, and a home screen with the widget in two sizes."""
    canvas = Image.new("RGBA", (WIDTH, 980), theme.canvas)
    unfolded = phone(SHOTS / f"unfolded_{theme.name}.png", 737, theme)
    canvas.alpha_composite(unfolded, (0, 0))
    left, top, panel_w, panel_h = 880, 60, 820, unfolded.height - 120
    wall = rounded(gradient((panel_w, panel_h), *theme.wallpaper), 64)
    canvas.alpha_composite(wall, (left, top))
    y = top + 150
    for name in ("widget", "widget_row"):
        image, shadow = widget(name, 680, theme)
        x = left + (panel_w - image.width) // 2
        canvas.alpha_composite(shadow, (x - 50, y - 50))
        canvas.alpha_composite(image, (x, y))
        y += image.height + 70
    return canvas.convert("RGB")


def cubic(
    p0: tuple[float, float],
    p1: tuple[float, float],
    p2: tuple[float, float],
    p3: tuple[float, float],
    steps: int = 40,
) -> list[tuple[float, float]]:
    pts: list[tuple[float, float]] = []
    for i in range(1, steps + 1):
        t = i / steps
        mt = 1.0 - t
        x = mt**3 * p0[0] + 3 * mt**2 * t * p1[0] + 3 * mt * t**2 * p2[0] + t**3 * p3[0]
        y = mt**3 * p0[1] + 3 * mt**2 * t * p1[1] + 3 * mt * t**2 * p2[1] + t**3 * p3[1]
        pts.append((x, y))
    return pts


def mark(canvas: Image.Image, x: int, y: int, theme: Theme, size: int = 84) -> None:
    """The launcher mark: minimalist Japanese bowl with a vermilion seal dot above."""
    ss = 4
    w = size * ss
    scale = w / 64.0
    ox, oy = -22.0, -21.0

    def pt(vx: float, vy: float) -> tuple[float, float]:
        return ((vx + ox) * scale, (vy + oy) * scale)

    hi = Image.new("RGBA", (w, w), (0, 0, 0, 0))
    d = ImageDraw.Draw(hi)

    # Vermilion seal dot: center (54, 31), radius 7.2
    cx, cy = pt(54.0, 31.0)
    r = 7.2 * scale
    d.ellipse((cx - r, cy - r, cx + r, cy + r), fill=theme.accent)

    # Bowl body: M25,45 H83 C83,65 70,76.5 54,76.5 C38,76.5 25,65 25,45 Z
    bowl_pts = (
        [pt(25.0, 45.0), pt(83.0, 45.0)]
        + [pt(px, py) for px, py in cubic((83.0, 45.0), (83.0, 65.0), (70.0, 76.5), (54.0, 76.5))]
        + [pt(px, py) for px, py in cubic((54.0, 76.5), (38.0, 76.5), (25.0, 65.0), (25.0, 45.0))]
    )
    d.polygon(bowl_pts, fill=theme.ink)

    # Rounded foot: x 41..67, y 79.5..84.1, radius 2.3
    fl, ft = pt(41.0, 79.5)
    fr, fb = pt(67.0, 84.1)
    d.rounded_rectangle((fl, ft, fr, fb), radius=2.3 * scale, fill=theme.ink)

    icon = hi.resize((size, size), Image.Resampling.LANCZOS)
    canvas.alpha_composite(icon, (x, y))


def hero(theme: Theme) -> Image.Image:
    canvas = Image.new("RGBA", (WIDTH, HEIGHT), theme.canvas)
    draw = ImageDraw.Draw(canvas)

    mark(canvas, MARGIN + 2, 138, theme)
    draw.text((MARGIN, 250), "Kateki", font=font("newsreader_display_light.ttf", 176), fill=theme.ink)
    tagline = font("inter_regular.ttf", 36)
    draw.text((MARGIN + 6, 500), "Log a meal in three seconds.", font=tagline, fill=theme.ink)
    draw.text((MARGIN + 6, 552), "Calories from food tables, not guesses.", font=tagline, fill=theme.secondary)
    label = font("jetbrains_mono_regular.ttf", 22)
    draw.text((MARGIN + 6, 660), "ANDROID  ·  OPEN SOURCE  ·  YOUR OWN AI KEY", font=label, fill=theme.secondary)

    # Two phones side by side, bleeding off the bottom edge: the day, then one meal opened.
    left = phone(SHOTS / f"day_{theme.name}.png", 340, theme)
    right = phone(SHOTS / f"meal_{theme.name}.png", 340, theme)
    x = WIDTH - 80 - 2 * 340 - 40 - 60
    canvas.alpha_composite(left, (x, 40))
    canvas.alpha_composite(right, (x + 340 + 40, 130))
    return canvas.convert("RGB")


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    for theme in (WASHI, SUMI):
        image = hero(theme)
        path = OUT / f"hero-{theme.name}.png"
        image.save(path, optimize=True)
        print(f"wrote {path.relative_to(ROOT)}")
        if theme is WASHI:
            # GitHub's social preview: 1280x640, set by hand in the repository settings.
            social = image.resize((1280, round(HEIGHT * 1280 / WIDTH)), Image.Resampling.LANCZOS).crop((0, 0, 1280, 640))
            social.save(OUT / "social-preview.png", optimize=True)
            print("wrote docs/images/social-preview.png")
        path = OUT / f"more-{theme.name}.png"
        more(theme).save(path, optimize=True)
        print(f"wrote {path.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
