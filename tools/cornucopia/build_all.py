"""Build, check and export every biome's cornucopia into the F-Bots resources, plus a one-page gallery.

    python build_all.py [--gallery] [design ...]
"""
import argparse
import importlib
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE / "designs"))

DESIGNS = ["cold", "temperate", "desert", "nether", "end"]
RES = HERE.parents[1] / "src/main/resources/data/carpetf/structure/cornucopia"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("designs", nargs="*")
    ap.add_argument("--gallery", action="store_true")
    a = ap.parse_args()
    names = a.designs or DESIGNS
    report, built = {}, []
    failed = False
    for name in names:
        b = importlib.import_module(name).build()
        b.finish()
        r = b.check(verbose=False)
        problems = r["problems"]
        bad = r["bad_chests"]
        info = b.export(RES / f"{b.key}.nbt")
        report[b.key] = dict(title=b.title, blocks=info["blocks"], size=info["size"], palette=info["palette"],
                             centre_chests=len(b.centre_chests), outer_chests=len(b.outer_chests),
                             traps=r["traps"], unreachable_chests=len(bad), openness=round(r["openness"], 2),
                             problems=len(problems), height=r["extent"]["ymax"])
        ok = not problems and not bad and r["traps"] == 0 and len(b.centre_chests) == 6 and len(b.outer_chests) == 0
        failed |= not ok
        print(f"{'ok ' if ok else 'BAD'} {b.key:18s} {info['blocks']:6d} blocks  size {info['size']}  "
              f"chests {len(b.centre_chests)}/{len(b.outer_chests)}  traps {r['traps']}  "
              f"open {r['openness']:.2f}  problems {len(problems)}")
        for p in problems[:5]:
            print("     !", p)
        built.append(b)
    (HERE / "out").mkdir(exist_ok=True)
    (HERE / "out/report.json").write_text(json.dumps(report, indent=1))
    if a.gallery:
        gallery(built)
    sys.exit(1 if failed else 0)


def gallery(builds):
    import math
    from concurrent.futures import ProcessPoolExecutor
    from PIL import Image
    import render
    W, H = 640, 440
    tiles = []
    for b in builds:
        top = b.extent()["ymax"]
        raised = [math.hypot(x, z) for (x, y, z) in b.blocks if y > 1]
        close = max(16.0, min(30.0, max(raised) + 2))
        cams = [(render.Ortho(45, 30, scale=2 * close * 1.25 / W, center=(0, top * .38, 0)), "isometric"),
                (render.Persp((0, 2.62, 41), (0, 2.62 + top * .25, 0), fov=78), "player eye, south rim")]
        tasks = [(c, W, H, 1, b.title, sub) for c, sub in cams]
        with ProcessPoolExecutor(max_workers=2, initializer=render._init_worker,
                                 initargs=(render.context_blocks(b), b.key)) as ex:
            for data, sz in ex.map(render._render_task, tasks):
                tiles.append(Image.frombytes("RGB", sz, data))
        print("gallery:", b.key, flush=True)
    cols = 4
    rows = (len(tiles) + cols - 1) // cols
    sheet = Image.new("RGB", (W * cols, H * rows), (24, 24, 24))
    for i, t in enumerate(tiles):
        sheet.paste(t, ((i % cols) * W, (i // cols) * H))
    sheet.save(HERE / "out/gallery.png")
    half = rows // 2 + rows % 2
    sheet.crop((0, 0, W * cols, H * half)).save(HERE / "out/gallery-1.png")
    sheet.crop((0, H * half, W * cols, H * rows)).save(HERE / "out/gallery-2.png")


if __name__ == "__main__":
    main()
