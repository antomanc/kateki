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
SUMI = Theme("sumi", "#141311", "#EFECE6", "#9C968B", "#D9876C", (239, 236, 230, 44), (0, 0, 0, 160), ("#2B312C", "#121513"))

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


def mark(draw: ImageDraw.ImageDraw, x: int, y: int, theme: Theme, scale: float = 3.2) -> None:
    """The launcher mark: an ink bar of three meal segments over a resting stroke."""

    def bar(left: float, right: float, top: float, bottom: float, fill: str | tuple[int, int, int, int]) -> None:
        draw.rounded_rectangle(
            (x + left * scale, y + top * scale, x + right * scale, y + bottom * scale),
            radius=2 * scale,
            fill=fill,
        )

    bar(0, 18, 0, 4, theme.ink)
    bar(22, 33, 0, 4, theme.ink)
    bar(35, 44, 0, 4, theme.accent)
    # The resting stroke is ink at 18 % on the paper; ImageDraw replaces pixels, so blend here.
    ink, paper = (Image.new("RGB", (1, 1), c).getpixel((0, 0)) for c in (theme.ink, theme.canvas))
    stroke = tuple(round(p + (i - p) * 0.18) for i, p in zip(ink, paper))
    draw.rectangle((x - 1 * scale, y + 12 * scale, x + 42 * scale, y + 13.5 * scale), fill=stroke)


def hero(theme: Theme) -> Image.Image:
    canvas = Image.new("RGBA", (WIDTH, HEIGHT), theme.canvas)
    draw = ImageDraw.Draw(canvas)

    mark(draw, MARGIN + 6, 170, theme)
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
