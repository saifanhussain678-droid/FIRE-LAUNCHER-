#!/usr/bin/env python3
"""Build the self-contained Minecraft-style 3D launcher UI preview.

Output: docs/minecraft-ui-preview.html (single file, works offline / in htmlpreview).

Assets:
  * textures/   Pixel Perfection Chorus Edition (CC BY-SA 4.0) block textures
  * vendor/     three.js r160 (MIT) + Monocraft font subset (OFL 1.1)
"""
import base64
import io
import json
import pathlib

from PIL import Image

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parent.parent
TEX = HERE / "textures"
OUT = ROOT / "docs" / "minecraft-ui-preview.html"
OUT_NEMESIS = ROOT / "docs" / "nemesis-launcher.html"  # live cherry grove + red Nemesis UI
OUT_TITLE = ROOT / "docs" / "minecraft-title-screen.html"  # Java title screen + pre-rendered panorama (docs/assets/panorama)

# multiply tints for the grayscale "biome coloured" textures
GRASS = (0.55, 0.98, 0.53)
FOLIAGE = (0.46, 0.86, 0.36)
BIRCH = (0.62, 0.86, 0.48)
TINTS = {
    "grass_block_top": GRASS,
    "grass": GRASS,
    "fern": GRASS,
    "oak_leaves": FOLIAGE,
}


def png_data(img: Image.Image) -> str:
    buf = io.BytesIO()
    img.save(buf, "PNG", optimize=True)
    return "data:image/png;base64," + base64.b64encode(buf.getvalue()).decode()


def tinted(img: Image.Image, t) -> Image.Image:
    img = img.convert("RGBA")
    px = img.load()
    for y in range(img.height):
        for x in range(img.width):
            r, g, b, a = px[x, y]
            px[x, y] = (min(255, int(r * t[0])), min(255, int(g * t[1])), min(255, int(b * t[2])), a)
    return img


def jpg_data(img: Image.Image, q=90) -> str:
    buf = io.BytesIO()
    img.convert("RGB").save(buf, "JPEG", quality=q, optimize=True, progressive=True)
    return "data:image/jpeg;base64," + base64.b64encode(buf.getvalue()).decode()


def cherry_bg():
    """Background picture + sway mask (R = cherry leaves, G = grass, B = sky) for the Nemesis UI."""
    from PIL import ImageFilter
    bg = Image.open(HERE / "art" / "cherry_grove_bg.png").convert("RGB")
    sm = bg.resize((bg.width // 2, bg.height // 2), Image.BILINEAR)
    W, H = sm.size
    src = sm.load()
    mask = Image.new("RGB", sm.size)
    m = mask.load()
    for y in range(H):
        fy = y / H
        for x in range(W):
            r, g, b = src[x, y]
            leaf = r > 150 and r > g + 28 and b > g - 6 and fy < 0.66
            grass = g > r + 8 and g > b + 25 and fy > 0.5
            sky = b > r + 40 and b > g + 8 and fy < 0.5
            m[x, y] = (255 if leaf else 0, int(255 * min(1, (fy - 0.5) * 3)) if grass else 0, 255 if sky else 0)
    r_, g_, b_ = mask.split()
    r_ = r_.filter(ImageFilter.MaxFilter(5)).filter(ImageFilter.GaussianBlur(5))
    g_ = g_.filter(ImageFilter.GaussianBlur(1.5))
    b_ = b_.filter(ImageFilter.GaussianBlur(2))
    return jpg_data(bg, 92), png_data(Image.merge("RGB", (r_, g_, b_)))


def main() -> None:
    textures = {}
    for f in sorted(TEX.glob("*.png")):
        img = Image.open(f).convert("RGBA")
        name = f.stem
        if name in TINTS:
            img = tinted(img, TINTS[name])
        textures[name] = png_data(img)
    # cherry grove biome colours (lighter, yellow-green grass)
    CH = (1.0, 1.38, 0.68)
    textures["cherry_grass_top"] = png_data(tinted(Image.open(TEX / "grass_block_top.png"), CH))
    textures["cherry_tall_grass"] = png_data(tinted(Image.open(TEX / "grass.png"), CH))
    side = Image.open(TEX / "grass_block_side.png").convert("RGBA")
    px = side.load()
    for y in range(side.height):
        for x in range(side.width):
            r, g, b, a = px[x, y]
            if g > r + 12 and g > b:
                px[x, y] = (min(255, int(r * 1.85)), min(255, int(g * 1.42)), min(255, int(b * 1.1)), a)
    textures["cherry_grass_side"] = png_data(side)
    # birch leaves: use the oak leaf shape with a lighter birch tint (PP birch leaves are autumn orange)
    textures["birch_leaves"] = png_data(tinted(Image.open(TEX / "oak_leaves.png"), BIRCH))

    font = base64.b64encode((HERE / "vendor" / "monocraft-subset.woff2").read_bytes()).decode()
    three = (HERE / "vendor" / "three.min.js").read_text()
    bg, bg_mask = cherry_bg()
    for tpl_name, out in (("template.html", OUT), ("title_template.html", OUT_TITLE), ("nemesis_template.html", OUT_NEMESIS)):
        tpl = (HERE / tpl_name).read_text()
        html = (tpl.replace("/*__THREE__*/", three)
                   .replace("__FONT_B64__", font)
                   .replace("/*__TEX__*/{}", json.dumps(textures))
                   .replace("__BG_JPG__", bg).replace("__BG_MASK__", bg_mask))
        out.write_text(html)
        print(f"wrote {out.relative_to(ROOT)} ({out.stat().st_size // 1024} KB)")


if __name__ == "__main__":
    main()
