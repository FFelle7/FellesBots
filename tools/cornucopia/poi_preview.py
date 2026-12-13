"""Check, render and export the Rift Royale points of interest (designs/poi.py).

    python poi_preview.py [--export]
"""
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE / "designs"))

import kit  # noqa: E402
import render  # noqa: E402
import poi  # noqa: E402

RES = HERE.parents[1] / "src/main/resources/data/carpetf/structure/cornucopia"


def main():
    kit.PLAZA = 11          # a POI's pad is the "plaza" for the walk check
    models = render.Models()
    for name, fn in poi.DESIGNS.items():
        b = fn()
        b.finish()
        b.check()
        render.sheet(b, HERE / "out" / f"{name}.png", models, views=["iso", "plan", "eye"], size=(640, 440))
        if "--export" in sys.argv:
            print(" ", b.export(RES / f"{name}.nbt"))


if __name__ == "__main__":
    main()
