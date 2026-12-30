"""Pack output from xpander-models.py into the Android assets. Requires Pillow."""

from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import shutil
import sys

from PIL import Image

source = Path(sys.argv[1])
assets = Path(__file__).resolve().parents[1] / "app/src/main/assets"
(assets / "models").mkdir(exist_ok=True)


def pack(sheet):
    stem = sheet.name.removesuffix("-turn.png")
    with Image.open(sheet) as body, Image.open(source / f"{stem}-brake.png") as brake:
        if body.size != (2016, 1548) or brake.size != body.size:
            raise ValueError(f"Inconsistent 6×6 atlas for {stem}")
        cell_w, cell_h = body.width // 6, body.height // 6
        alpha = body.getchannel("A")
        for i in range(31):
            x, y = i % 6 * cell_w, i // 6 * cell_h
            cell = alpha.crop((x, y, x + cell_w, y + cell_h))
            box = cell.getbbox()
            if (
                not box
                or box[0] < 5
                or box[1] < 5
                or box[2] > cell_w - 5
                or box[3] > cell_h - 5
            ):
                raise ValueError(f"Empty or clipped angle {i} for {stem}")
        body.save(assets / "scene" / f"{stem}-turn.webp", quality=89, method=6)
        brake.convert("RGB").save(
            assets / "scene" / f"{stem}-brake.webp", lossless=True, method=6
        )
        x, y = 3 * cell_w, 2 * cell_h
        thumb = body.crop((x, y, x + cell_w, y + cell_h))
        thumb = thumb.crop(thumb.getchannel("A").getbbox())
        thumb.thumbnail((196, 151), Image.Resampling.LANCZOS)
        canvas = Image.new("RGBA", (240, 160))
        canvas.alpha_composite(
            thumb, ((240 - thumb.width) // 2, (160 - thumb.height) // 2)
        )
        canvas.save(assets / "thumb" / f"{stem}.webp", quality=90, method=6)
    shutil.copyfile(source / f"{stem}.mesh.gz", assets / "models" / f"{stem}.mesh.gz")


sheets = sorted(source.glob("xpander_*-turn.png"))
if not sheets:
    raise SystemExit("No Blender road sheets in the requested directory")
with ThreadPoolExecutor(max_workers=4) as pool:
    for _ in pool.map(pack, sheets):
        pass
