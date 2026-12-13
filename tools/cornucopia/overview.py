"""Render the README view from the same model that produces colosseum.nbt."""
from pathlib import Path

from designs import colosseum
from render import Models, Ortho, Scene, context_blocks


def main():
    arena = colosseum.build()
    arena.finish()
    scene = Scene(context_blocks(arena), Models(), arena.key)
    view = Ortho(34, 29, scale=88 / 1600, center=(0, 10, 0))
    image = scene.render(view, 1600, 690)
    image.save(Path(__file__).resolve().parents[2] / "docs/media/overview.png")


if __name__ == "__main__":
    main()
