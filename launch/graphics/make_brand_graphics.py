"""Play Store graphics in IntentKey's brand (gold #D4AF37 on near-black #0A0A0A):
the 512 x 512 app icon and the 1024 x 500 feature graphic. Run from this folder:
    python make_brand_graphics.py
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = Path(__file__).parent
SHOTS = HERE.parent / "play-screenshots" / "raw"
FONTS = Path("C:/Windows/Fonts")
GOLD = (212, 175, 55)
GOLD_LIGHT = (240, 214, 128)
BLACK = (10, 10, 10)
INK = (242, 240, 234)
MUTED = (190, 184, 168)


def keycap(size: int) -> Image.Image:
    """The app mark: a gold keycap holding a black text cursor (same geometry as the launcher icon)."""
    mark = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(mark)
    s = size / 108  # The launcher icon's 108-unit grid.
    d.rounded_rectangle((28 * s, 34 * s, 80 * s, 74 * s), 8 * s, fill=GOLD)
    # The I-beam cursor.
    d.rectangle((52 * s, 42 * s, 56 * s, 66 * s), fill=BLACK)
    d.rectangle((47 * s, 42 * s, 61 * s, 45 * s), fill=BLACK)
    d.rectangle((47 * s, 63 * s, 61 * s, 66 * s), fill=BLACK)
    return mark


def icon() -> Path:
    size = 512
    img = Image.new("RGB", (size, size), BLACK)
    glow = Image.new("L", (size, size), 0)
    ImageDraw.Draw(glow).ellipse((60, 80, 452, 470), fill=90)
    img.paste(Image.new("RGB", (size, size), (110, 85, 16)), mask=glow.filter(ImageFilter.GaussianBlur(70)))
    img.paste(keycap(size), (0, 0), keycap(size))
    path = HERE / "icon-512.png"
    img.save(path, optimize=True)
    return path


def feature_graphic() -> Path:
    w, h = 1024, 500
    img = Image.new("RGB", (w, h), BLACK)
    glow = Image.new("L", (w, h), 0)
    ImageDraw.Draw(glow).ellipse((520, -120, 1180, 640), fill=130)
    img.paste(Image.new("RGB", (w, h), (120, 92, 18)), mask=glow.filter(ImageFilter.GaussianBlur(140)))
    canvas = img.convert("RGBA")
    d = ImageDraw.Draw(canvas)

    # Left: mark, name, tagline.
    mark = keycap(150)
    canvas.alpha_composite(mark, (46, 38))
    d.text((70, 180), "IntentKey", font=ImageFont.truetype(str(FONTS / "segoeuib.ttf"), 72), fill=INK)
    tag = ImageFont.truetype(str(FONTS / "segoeuib.ttf"), 40)
    d.text((72, 278), "All-in-one AI", font=tag, fill=INK)
    d.text((72, 326), "smart keyboard", font=tag, fill=GOLD)
    small = ImageFont.truetype(str(FONTS / "segoeui.ttf"), 26)
    d.text((74, 404), "Reply · Write · Ask AI · Tasks · Themes · Voice", font=small, fill=MUTED)

    # Right: the keyboard's Smart Reply, tilted slightly, in a gold-rimmed phone.
    screen = Image.open(SHOTS / "02_reply.png").convert("RGB")
    screen = screen.crop((0, 900, screen.width, screen.height))  # The chat and the reply panel.
    sw = 330
    screen = screen.resize((sw, round(screen.height * sw / screen.width)), Image.LANCZOS)
    pad, radius = 10, 40
    phone = Image.new("RGBA", (sw + 2 * pad, screen.height + 2 * pad), (0, 0, 0, 0))
    pd = ImageDraw.Draw(phone)
    pd.rounded_rectangle((0, 0, phone.width - 1, phone.height - 1), radius, fill=GOLD)
    pd.rounded_rectangle((3, 3, phone.width - 4, phone.height - 4), radius - 3, fill=(14, 14, 14))
    mask = Image.new("L", screen.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, *screen.size), radius - 10, fill=255)
    phone.paste(screen, (pad, pad), mask)
    phone = phone.rotate(-6, resample=Image.BICUBIC, expand=True)
    shadow = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    shadow.paste((0, 0, 0, 160), (640 + 14, 40 + 24), phone.split()[3])
    canvas.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(20)))
    canvas.alpha_composite(phone, (640, 40))

    path = HERE / "feature-graphic-1024x500.png"
    canvas.convert("RGB").save(path, optimize=True)
    return path


if __name__ == "__main__":
    print(icon())
    print(feature_graphic())
