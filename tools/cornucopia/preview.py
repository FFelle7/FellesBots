"""Build one or more designs, run the checks and render a QA contact sheet.

    python preview.py <design> [<design> ...] [--views iso,plan,eye] [--ss 1]
"""
import argparse
import importlib
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE / "designs"))

import render  # noqa: E402


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("designs", nargs="+")
    ap.add_argument("--views", default="iso,plan,eye")
    ap.add_argument("--ss", type=int, default=1)
    ap.add_argument("--size", default="760x520")
    ap.add_argument("--out", default=str(HERE / "out"))
    a = ap.parse_args()
    models = render.Models()
    w, h = map(int, a.size.split("x"))
    for name in a.designs:
        t0 = time.time()
        mod = importlib.import_module(name)
        b = mod.build()
        b.finish()
        b.check()
        t1 = time.time()
        out = Path(a.out) / f"{name}.png"
        render.sheet(b, out, models, views=a.views.split(","), size=(w, h), ss=a.ss)
        print(f"  build {t1 - t0:.1f}s, render {time.time() - t1:.1f}s -> {out}")


if __name__ == "__main__":
    main()
