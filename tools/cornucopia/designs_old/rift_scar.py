"""Rift Scar - "The Vent Horn Causeway".

A causeway of hexagonal basalt columns steps up round a sulfur-floored fissure. From the crack rises the vent horn:
a fumarole chimney of tuff and polished basalt banded with cinnabar red and sulfur yellow, flaring open at the
ground to the east and coiling up into the haze. Sulfur spikes crust the vent, dry grass covers the scar, and
basalt shelters hold the outer caches.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (hang, plaza_floor, lane_offset, dais, lamp_post, ring_angles, pos_at, outward, inward, patch,
                    frame, catmull)

KEY = "rift_scar"
TITLE = "The Vent Horn Causeway - Rift Scar"

HEX = 2.0   # hexagon spacing


def hex_cell(x, z):
    """Nearest hexagon centre (axial coords) for a block column."""
    q = (math.sqrt(3) / 3 * x - z / 3) / HEX
    r = (2 / 3 * z) / HEX
    # cube rounding
    cx, cz = q, r
    cy = -cx - cz
    rx, ry, rz = round(cx), round(cy), round(cz)
    dx, dy, dz = abs(rx - cx), abs(ry - cy), abs(rz - cz)
    if dx > dy and dx > dz:
        rx = -ry - rz
    elif dy > dz:
        ry = -rx - rz
    else:
        rz = -rx - ry
    return rx, rz


def hex_centre(q, r):
    return HEX * math.sqrt(3) * (q + r / 2), HEX * 1.5 * r


def build():
    k = Build(KEY, TITLE, field="grass_block", fill="dirt", subsoil="tuff")

    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 16:
            return "tuff_bricks" if off > 1.9 else ("polished_tuff" if hash01(x, 0, z) < .7 else "tuff")
        n = smooth_noise(x, z, 8, 2)
        if n > .72:
            return "tuff"
        if n < .22:
            return "coarse_dirt"
        return "grass_block"
    plaza_floor(k, floor)
    for x in range(-44, 45):
        for z in range(-44, 45):
            d = math.hypot(x, z)
            if 16 < d < 44 and k.get(x, 0, z) in ("grass_block", "coarse_dirt") and lane_offset(x, z)[0] > 3:
                h = hash01(x, 1, z, 3)
                if smooth_noise(x, z, 5, 7) > .45 and h < .55:
                    k.set(x, 1, z, "short_dry_grass" if h < .35 else "tall_dry_grass")

    # ---------------------------------------------------------------- the basalt causeway
    cells = {}
    for x in range(-17, 18):
        for z in range(-17, 18):
            d = math.hypot(x, z)
            if d > 16.5:
                continue
            q, r = hex_cell(x, z)
            cells.setdefault((q, r), []).append((x, z))
    heights = {}
    for (q, r), cols in cells.items():
        cx, cz = hex_centre(q, r)
        d = math.hypot(cx, cz)
        base = 5.6 - d / 3.0
        h = round(base + (hash01(q, 0, r, 5) - .5) * 1.6)
        heights[(q, r)] = max(1, min(6, h))
    # relax so neighbours never differ by more than one block (walkable everywhere)
    nb = [(1, 0), (-1, 0), (0, 1), (0, -1), (1, -1), (-1, 1)]
    changed = True
    while changed:
        changed = False
        for c, h in heights.items():
            for dq, dr in nb:
                o = heights.get((c[0] + dq, c[1] + dr))
                if o is not None and h - o > 1:
                    heights[c] = o + 1
                    h = o + 1
                    changed = True
    # the outer ring of cells can be at most 1 high (stepping up from the plaza)
    for c, cols in cells.items():
        if any(math.hypot(x, z) > 15.0 for x, z in cols):
            heights[c] = min(heights[c], 1)
    changed = True
    while changed:
        changed = False
        for c, h in heights.items():
            for dq, dr in nb:
                o = heights.get((c[0] + dq, c[1] + dr))
                if o is not None and h - o > 1:
                    heights[c] = o + 1
                    changed = True
    tops = [S("polished_basalt", axis="y"), "smooth_basalt", S("basalt", axis="y"), S("polished_basalt", axis="y"),
            "polished_tuff"]
    for c, cols in cells.items():
        h = heights[c]
        top = tops[int(hash01(*c, 9) * len(tops))]
        for x, z in cols:
            cx, cz = hex_centre(*c)
            edge = math.hypot(x - cx, z - cz) > 1.35
            for y in range(1, h + 1):
                k.set(x, y, z, S("basalt", axis="y") if y < h else ("polished_blackstone" if edge else top))
    # the fissure: a sulfur-floored crack running north-south through the causeway, one block deep
    for z in range(-16, 17):
        xc = 1.2 * math.sin(z * .35)
        for x in range(-17, 18):
            if abs(x - xc) <= 1.0 and math.hypot(x, z) < 16:
                top = max([y for y in range(0, 7) if not k.empty(x, y, z)] or [0])
                for y in range(1, top + 1):
                    k.clear(x, y, z)
                k.set(x, 0, z, "sulfur")
    deck_h = {c: heights[c] for c in heights}

    # ---------------------------------------------------------------- the vent horn
    ctrl = [(6.5, 5.6, 0), (2.5, 5.4, 0), (-.5, 7.5, 0), (-1.5, 12.0, 0), (-.5, 17.0, 0), (2.0, 20.5, 0),
            (4.5, 21.0, 0), (5.5, 18.8, 0)]
    rad = [4.4, 3.9, 3.2, 2.5, 1.9, 1.4, 1.0, .6]
    P, R = catmull(ctrl, rad, per=30)

    def vent(t, theta, depth, pos):
        x, y, z = pos
        if y < 1:
            return None
        band = (t * 14 + .25 * math.sin(theta * 3)) % 1
        if t > .96:
            return "chiseled_cinnabar" if hash01(*pos) < .5 else "polished_cinnabar"
        if band < .12:
            return "cinnabar_bricks"
        if band < .2:
            return "sulfur_bricks"
        if depth > .7:
            return "potent_sulfur" if t < .3 else "smooth_basalt"
        return "tuff_bricks" if smooth_noise(x + y, z * 2, 3, 3) < .5 else S("polished_basalt", axis="y")
    k.sweep(P, R, vent, thickness=1.3)
    # the mouth: a flat sulfur-brick landing at column height 2, open above, so it is never a pit
    for x in range(1, 11):
        for z in range(-4, 5):
            if math.hypot(x - 6, z) < 4.2:
                for y in range(1, 3):
                    k.set(x, y, z, S("basalt", axis="y") if y < 2 else ("sulfur_bricks" if (x + z) % 2 else "polished_sulfur"))
                for y in range(3, 6):
                    if not k.get(x, y, z).startswith(("chiseled_cinnabar", "polished_cinnabar")):
                        k.clear(x, y, z)
    deck = 3

    # ---------------------------------------------------------------- centre chests
    for x, z, f in ((4, -2, "south"), (4, 2, "north"), (7, -2, "south"), (7, 2, "north")):
        k.chest(x, deck, z, f, True)
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 11.0)
        top = max([y for y in range(0, 7) if not k.empty(x, y, z)] or [0])
        k.chest(x, top + 1, z, outward(a), True)
    for x, z in ((-6, 6), (-6, -6), (10, 6), (10, -6)):
        top = max([y for y in range(0, 7) if not k.empty(x, y, z)] or [0])
        k.set(x, top + 1, z, "shroomlight")

    # ---------------------------------------------------------------- outcrops and shelters
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        shelter(k, a, 31.5)
        x, z = pos_at(a + (.15 if i % 2 else -.15), 23.0)
        stack(k, x, z, i)
    for a in ring_angles(8):
        at, _, _ = frame(a, 18.5)
        for u in (-4, 4):
            x, z = at(u, 0)
            lamp_post(k, x, z, 1, "tuff_brick_wall", 2, None, S("lantern"), foot="chiseled_tuff_bricks")
    return k


def stack(k, cx, cz, seed):
    """A cluster of basalt columns of mixed height."""
    for j in range(7):
        a = 2 * math.pi * j / 7
        x = cx + round(1.6 * math.cos(a)) if j else cx
        z = cz + round(1.6 * math.sin(a)) if j else cz
        h = 2 + int(hash01(seed, j, 3) * 4) + (2 if j == 0 else 0)
        for y in range(1, h + 1):
            k.set(x, y, z, S("polished_basalt", axis="y") if y < h else "smooth_basalt")


def shelter(k, a, r):
    at, along, outax = frame(a, r)
    for u in range(-4, 5):
        for v in range(-2, 3):
            x, z = at(u, v)
            if v == -2 or abs(u) == 4:
                for y in range(1, 4):
                    k.set(x, y, z, S("basalt", axis="y") if (u + v) % 2 else "tuff_bricks")
            k.set(x, 4, z, "tuff_bricks" if v == -2 or abs(u) == 4 else S("tuff_brick_slab", type="bottom"))
    for u in (-2, 0, 2):
        x, z = at(u, -1)
        k.chest(x, 1, z, outward(a), False)
    x, z = at(0, 1)
    hang(k, x, z, 3, reach=2)
