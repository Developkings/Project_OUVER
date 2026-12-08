"""Makes the OUVIR logo app resource from the partner's source file (M09d-b, plan item 10).

Usage: python scripts/make-partner-logo.py   (needs Pillow, installed in the user's site-packages)

The source (docs/partners/ouvir-logo-white.webp, 2000x582, white on transparent) is scaled to
1000 px wide and stored as lossless WebP in drawable-nodpi. Only the alpha channel matters: the
app tints the logo from a colour token, so it follows the theme.
"""
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "docs" / "partners" / "ouvir-logo-white.webp"
OUT = ROOT / "app" / "src" / "main" / "res" / "drawable-nodpi" / "partner_ouvir_logo.webp"
WIDTH = 1000

img = Image.open(SRC).convert("RGBA")
height = round(img.height * WIDTH / img.width)
small = img.resize((WIDTH, height), Image.LANCZOS)
# White everywhere, the source's alpha kept: a tint then gives one clean colour.
alpha = small.getchannel("A")
white = Image.new("RGBA", small.size, (255, 255, 255, 0))
white.putalpha(alpha)
OUT.parent.mkdir(parents=True, exist_ok=True)
white.save(OUT, "WEBP", lossless=True, exact=False)
print(f"wrote {OUT.relative_to(ROOT)} {WIDTH}x{height}, {OUT.stat().st_size} bytes")
