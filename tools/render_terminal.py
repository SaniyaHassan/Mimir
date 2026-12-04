"""Draws a saved run transcript as a standalone terminal window image.

Only the window is drawn: title bar plus text, with no desktop or other windows around it.
The text is the transcript written by Make-Evidence.ps1. An optional fourth argument
lays a long transcript out in that many columns so it fits on a page.
"""
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

FONT_PATH = r"C:\Windows\Fonts\consola.ttf"
TITLE_FONT_PATH = r"C:\Windows\Fonts\segoeui.ttf"
FONT_SIZE = 18
PAD_X, PAD_Y = 18, 14
TITLE_H = 36
BG = (12, 12, 12)
FG = (204, 204, 204)
TITLE_BG = (32, 32, 32)
TITLE_FG = (230, 230, 230)
BORDER = (70, 70, 70)
MIN_COLS = 60
GUTTER = "   |   "


def to_columns(lines, count):
    """Lays the lines out in count side-by-side columns, top to bottom then left to right."""
    per = -(-len(lines) // count)
    chunks = [lines[i * per:(i + 1) * per] for i in range(count)]
    widths = [max((len(l) for l in c), default=0) for c in chunks]
    out = []
    for row in range(per):
        parts = []
        for c, chunk in enumerate(chunks):
            cell = chunk[row] if row < len(chunk) else ""
            parts.append(cell.ljust(widths[c]) if c < count - 1 else cell)
        out.append(GUTTER.join(parts).rstrip())
    return out


def render(source: Path, target: Path, title: str, columns: int = 1) -> None:
    lines = [l.expandtabs(4) for l in source.read_text(encoding="utf-8").splitlines()] or [""]
    if columns > 1:
        lines = to_columns(lines, columns)
    font = ImageFont.truetype(FONT_PATH, FONT_SIZE)
    title_font = ImageFont.truetype(TITLE_FONT_PATH, 14)
    char_w = font.getlength("M")
    line_h = int(FONT_SIZE * 1.3)
    cols = max(MIN_COLS, max(len(line.expandtabs(4)) for line in lines))
    width = int(cols * char_w) + 2 * PAD_X
    height = TITLE_H + len(lines) * line_h + 2 * PAD_Y

    image = Image.new("RGB", (width, height), BG)
    draw = ImageDraw.Draw(image)
    draw.rectangle([0, 0, width, TITLE_H], fill=TITLE_BG)
    draw.text((14, 9), title, font=title_font, fill=TITLE_FG)
    # window buttons on the right: minimise, maximise, close
    for index, glyph in enumerate(("\u2013", "\u25a1", "\u2715")):
        x = width - 46 * (3 - index) + 16
        draw.text((x, 8), glyph, font=title_font, fill=TITLE_FG)
    y = TITLE_H + PAD_Y
    for line in lines:
        draw.text((PAD_X, y), line.expandtabs(4), font=font, fill=FG)
        y += line_h
    draw.rectangle([0, 0, width - 1, height - 1], outline=BORDER)
    target.parent.mkdir(parents=True, exist_ok=True)
    image.save(target)


if __name__ == "__main__":
    render(Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3], int(sys.argv[4]) if len(sys.argv) > 4 else 1)
