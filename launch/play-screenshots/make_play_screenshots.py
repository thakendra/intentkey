"""Builds the Google Play phone screenshots from raw emulator captures, in IntentKey's brand:
gold #D4AF37 on near-black #0A0A0A.

Each image is 1080 x 2160 (Play allows a long side up to 2x the short side): a headline with one
gold phrase, a subtitle, and the real screen in a phone with a thin gold rim. Run from this folder:
    python make_play_screenshots.py
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = Path(__file__).parent
RAW = HERE / "raw"
OUT = HERE
W, H = 1080, 2160
FONTS = Path("C:/Windows/Fonts")
BOLD = ImageFont.truetype(str(FONTS / "segoeuib.ttf"), 78)
SUB = ImageFont.truetype(str(FONTS / "segoeui.ttf"), 40)
STEP = ImageFont.truetype(str(FONTS / "segoeuib.ttf"), 40)
BRAND = ImageFont.truetype(str(FONTS / "segoeuib.ttf"), 34)

GOLD = (212, 175, 55)
GOLD_LIGHT = (240, 214, 128)
BLACK = (10, 10, 10)
INK = (242, 240, 234)
MUTED = (190, 184, 168)

# (raw file or a pair, headline with the gold phrase in [brackets], subtitle). Play shows at most 8.
SHOTS = [
    ("02_reply.png", "Reply in [seconds]", "Type a few words. Get a polished reply in any app."),
    (("10_askai_panel.png", "11_askai_inserted.png"), "AI chat [inside your keyboard]", "Emails, paragraphs, long posts. Insert in one tap."),
    ("03_tasks.png", "Messages become [tasks]", "Find to-dos in any chat and add them with a tap."),
    ("12_aiedit.png", "Polish anything [in one tap]", "Fix, make it formal, shorten or translate, with a preview."),
    ("01_home.png", "Your day [at a glance]", "Today's tasks, reminders and progress on Home."),
    ("05_assistant.png", "An assistant that [writes for you]", "Letters, plans and answers. Then make it a task."),
    ("09_themes.png", "Make your keyboard [yours]", "Themes previewed on the real keyboard."),
    ("08_privacy.png", "Private [by design]", "Typing stays on your phone. You choose what's sent."),
]
STEP_LABELS = ("1  Ask AI writes it", "2  Insert in one tap")

# Not in the 8 uploaded to Play, kept for the website or a later swap.
EXTRAS = [
    ("06_calendar.png", "Never miss [a thing]", "Reminders on time, and your week at a glance."),
    ("07_usage.png", "See exactly [what you use]", "Today's allowance and this week's AI actions."),
]


def background() -> Image.Image:
    """Near-black with a soft gold glow behind the phone and a faint one behind the headline."""
    canvas = Image.new("RGB", (W, H), BLACK)
    glow = Image.new("L", (W, H), 0)
    d = ImageDraw.Draw(glow)
    d.ellipse((-200, 900, W + 200, 2500), fill=120)
    d.ellipse((140, -260, W - 140, 520), fill=55)
    glow = glow.filter(ImageFilter.GaussianBlur(220))
    canvas.paste(Image.new("RGB", (W, H), (120, 92, 18)), mask=glow)
    return canvas.convert("RGBA")


def tokens(text: str) -> list[tuple[str, bool]]:
    """Words with a flag for the gold phrase marked by [brackets]."""
    out, gold = [], False
    for word in text.split():
        start, end = word.startswith("["), word.endswith("]")
        gold = gold or start
        out.append((word.strip("[]"), gold))
        if end:
            gold = False
    return out


def headline(draw: ImageDraw.ImageDraw, text: str, top: int) -> int:
    """Draws the headline centred, wrapping by width, with the gold phrase in gold. Returns the next y."""
    words, lines, line = tokens(text), [], []
    for word in words:
        trial = " ".join(w for w, _ in line + [word])
        if line and draw.textlength(trial, font=BOLD) > W - 120:
            lines.append(line)
            line = [word]
        else:
            line.append(word)
    lines.append(line)
    y = top
    for line in lines:
        width = draw.textlength(" ".join(w for w, _ in line), font=BOLD)
        x = (W - width) / 2
        for i, (word, gold) in enumerate(line):
            piece = word + (" " if i < len(line) - 1 else "")
            draw.text((x, y), piece, font=BOLD, fill=GOLD if gold else INK)
            x += draw.textlength(piece, font=BOLD)
        y += 94
    return y


def wrap(draw: ImageDraw.ImageDraw, text: str, font: ImageFont.FreeTypeFont, width: int) -> list[str]:
    lines, line = [], ""
    for word in text.split():
        trial = f"{line} {word}".strip()
        if draw.textlength(trial, font=font) <= width:
            line = trial
        else:
            lines.append(line)
            line = word
    return lines + [line]


def rounded(img: Image.Image, radius: int) -> Image.Image:
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, *img.size), radius, fill=255)
    out = img.convert("RGBA")
    out.putalpha(mask)
    return out


def phone_frame(raw: str, screen_w: int) -> Image.Image:
    """The real screen in a black phone with a thin gold rim."""
    screen = Image.open(RAW / raw).convert("RGB")
    screen = screen.resize((screen_w, round(screen.height * screen_w / screen.width)), Image.LANCZOS)
    bezel, rim = round(screen_w * 0.024), max(3, round(screen_w * 0.005))
    size = (screen.width + 2 * bezel, screen.height + 2 * bezel)
    radius = round(screen_w * 0.092)
    phone = Image.new("RGBA", size, (0, 0, 0, 0))
    d = ImageDraw.Draw(phone)
    d.rounded_rectangle((0, 0, size[0] - 1, size[1] - 1), radius, fill=GOLD)
    d.rounded_rectangle((rim, rim, size[0] - 1 - rim, size[1] - 1 - rim), radius - rim, fill=(14, 14, 14, 255))
    phone.alpha_composite(rounded(screen, round(screen_w * 0.071)), (bezel, bezel))
    return phone


def place(canvas: Image.Image, phone: Image.Image, left: int, top: int) -> None:
    """Draws [phone] with a soft dark shadow."""
    shadow = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    radius = round(phone.width * 0.09)
    ImageDraw.Draw(shadow).rounded_rectangle((left + 8, top + 26, left + phone.width + 8, top + phone.height + 26), radius, fill=(0, 0, 0, 170))
    canvas.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(30)))
    canvas.alpha_composite(phone, (left, top))


def wordmark(draw: ImageDraw.ImageDraw) -> None:
    """Small "IntentKey" mark at the top: a gold keycap with the name."""
    label = "IntentKey"
    width = 44 + 14 + draw.textlength(label, font=BRAND)
    x, y = (W - width) / 2, 64
    draw.rounded_rectangle((x, y, x + 44, y + 44), 10, fill=GOLD)
    draw.rectangle((x + 19, y + 11, x + 25, y + 33), fill=BLACK)
    draw.text((x + 58, y + 22), label, font=BRAND, fill=GOLD_LIGHT, anchor="lm")


def build(raw, title: str, subtitle: str, name: str) -> Path:
    canvas = background()
    draw = ImageDraw.Draw(canvas)
    wordmark(draw)
    y = headline(draw, title, 150)
    y += 8
    for line in wrap(draw, subtitle, SUB, W - 160):
        draw.text((W / 2, y), line, font=SUB, fill=MUTED, anchor="ma")
        y += 54

    top_y = max(y + 56, 520)
    if isinstance(raw, tuple):
        # Side by side, so both stay readable: the AI writing it, then the result in the chat.
        first, second = (phone_frame(r, 494) for r in raw)
        gap = W - first.width - second.width - 2 * 22
        for (phone, left), label in zip(((first, 22), (second, 22 + first.width + gap)), STEP_LABELS):
            phone_top = top_y + (H - top_y - phone.height) // 2 + 30
            number, text = label.split("  ", 1)
            cx = left + phone.width / 2
            text_w = draw.textlength(text, font=STEP)
            start = cx - (text_w + 58) / 2
            draw.ellipse((start, phone_top - 104, start + 44, phone_top - 60), fill=GOLD)
            draw.text((start + 22, phone_top - 82), number, font=STEP, fill=BLACK, anchor="mm")
            draw.text((start + 58, phone_top - 82), text, font=STEP, fill=INK, anchor="lm")
            place(canvas, phone, left, phone_top)
    else:
        phone = phone_frame(raw, 760)
        place(canvas, phone, (W - phone.width) // 2, top_y)  # Runs off the bottom edge, as in most store shots.

    path = OUT / f"{name}.png"
    canvas.convert("RGB").save(path, optimize=True)
    return path


def stem(raw) -> str:
    return Path(raw[0] if isinstance(raw, tuple) else raw).stem.split("_")[1]


if __name__ == "__main__":
    for old in list(OUT.glob("0*.png")) + list(OUT.glob("extra_*.png")):
        old.unlink()
    for i, (raw, title, subtitle) in enumerate(SHOTS, start=1):
        print(build(raw, title, subtitle, f"{i:02d}_{stem(raw)}"))
    for raw, title, subtitle in EXTRAS:
        print(build(raw, title, subtitle, f"extra_{stem(raw)}"))
