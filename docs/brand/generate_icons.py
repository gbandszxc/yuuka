"""替换同目录的 icon_raw.png 后运行 uv run docs/brand/generate_icons.py。"""
# /// script
# dependencies = ["pillow>=10"]
# ///

from pathlib import Path

from PIL import Image

brand = Path(__file__).resolve().parent
res = brand.parents[1] / "app/src/main/res"
source = Image.open(brand / "icon_raw.png").convert("RGBA")
bounds = source.getchannel("A").point(lambda a: 255 if a > 8 else 0).getbbox()
if bounds is None:
    raise ValueError("原图没有可见内容")

left, top, right, bottom = bounds
side = max(right - left, bottom - top)
left = (left + right - side) // 2
top = (top + bottom - side) // 2
icon = source.crop((left, top, left + side, top + side))


def save(path, size):
    path.parent.mkdir(parents=True, exist_ok=True)
    icon.resize((size, size), Image.Resampling.LANCZOS).save(path, lossless=True, method=6)


for density, size in zip(("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"), (48, 72, 96, 144, 192)):
    save(res / f"mipmap-{density}/ic_launcher.webp", size)
save(res / "drawable-nodpi/yuuka_logo.webp", 256)
