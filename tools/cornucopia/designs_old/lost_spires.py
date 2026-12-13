"""Lost Spires - "The Serpent Pyramid".

A mossy stepped pyramid rises among the ruins, a crested shrine on its summit. Up its western face climbs a
feathered serpent of jade copper and green stone, its body undulating over the terraces before it rears above the
shrine, jaws open over the summit where the treasure lies. Broken columns, little jungle trees hung with vines and
stepped altar shrines with the outer caches fill the plaza.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (hang, plaza_floor, lane_offset, dais, lamp_post, ring_angles, pos_at, outward, inward, patch,
                    frame, catmull)

KEY = "lost_spires"
TITLE = "The Serpent Pyramid - Lost Spires"


def ruin(x, y, z):
    v = hash01(x, y, z, 3)
    m = smooth_noise(x + y, z - y, 4, 6)
    if m < .4:
        return "mossy_stone_bricks"
    return "cracked_stone_bricks" if v < .2 else "stone_bricks"


def build():
    k = Build(KEY, TITLE, field="grass_block", fill="dirt")

    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 17:
            return ruin(x, 0, z) if hash01(x, 9, z) < .85 else "moss_block"
        n = smooth_noise(x, z, 7, 1)
        if n > .6:
            return "moss_block"
        if n < .2:
            return "podzol"
        return "grass_block"
    plaza_floor(k, floor)
    for x in range(-44, 45):
        for z in range(-44, 45):
            d = math.hypot(x, z)
            if 17 < d < 44 and k.get(x, 0, z) in ("grass_block", "moss_block", "podzol") and lane_offset(x, z)[0] > 3:
                h = hash01(x, 1, z, 2)
                if h < .12:
                    k.set(x, 1, z, "fern")
                elif h < .16:
                    k.set(x, 1, z, "short_grass")
                elif h < .2:
                    k.set(x, 1, z, S("large_fern", half="lower"))
                    k.set(x, 2, z, S("large_fern", half="upper"))

    # ---------------------------------------------------------------- the stepped pyramid
    sq = lambda x, z, r: max(abs(x), abs(z)) - r
    dais(k, [(16.0, 1), (13.0, 2), (10.0, 3), (7.0, 4)], ruin, "stone_brick_stairs", shape=sq,
         stair_where=lambda x, z, t: lane_offset(x, z)[0] <= 3.0,
         rim_block=lambda x, y, z: "chiseled_stone_bricks" if (x + z) % 6 == 0 else ruin(x, y, z))
    # talud-tablero: a recessed panel band on each terrace face, moss on the ledges
    for x in range(-17, 18):
        for z in range(-17, 18):
            for y in (1, 2, 3, 4):
                if not k.empty(x, y, z) and k.empty(x, y + 1, z) and lane_offset(x, z)[0] > 3.0:
                    if hash01(x, y, z, 7) < .35:
                        k.set(x, y + 1, z, "moss_carpet")
    deck = 5
    # summit shrine: corner piers, lintels, a pierced roof comb
    for sx in (-4, 4):
        for sz in (-4, 4):
            for y in range(deck, deck + 5):
                k.set(sx, y, sz, "chiseled_stone_bricks" if y in (deck, deck + 4) else "mossy_stone_bricks")
    for i in range(-4, 5):
        for y in (deck + 5,):
            for (x, z) in ((i, -4), (i, 4), (-4, i), (4, i)):
                k.set(x, y, z, "stone_bricks")
    for x in range(-4, 5):
        for z in range(-4, 5):
            k.set(x, deck + 6, z, ruin(x, deck + 6, z) if max(abs(x), abs(z)) == 4 else "stone_bricks")
    for x in range(-3, 4):
        for y in range(deck + 7, deck + 10):
            if (x + y) % 2 == 0 or y == deck + 9:
                k.set(x, y, 0, "chiseled_stone_bricks" if y == deck + 9 else "mossy_stone_bricks")
    for x, z in ((-2, -2), (2, 2), (-2, 2), (2, -2)):
        hang(k, x, z, deck + 3, reach=4)

    # ---------------------------------------------------------------- the feathered serpent
    ctrl = [(-24.0, 1.5, 6.0), (-18.0, 3.0, 2.0), (-13.0, 4.5, -3.5), (-9.0, 7.0, -1.0), (-7.5, 9.5, 3.5),
            (-4.5, 12.5, 4.5), (-1.5, 15.5, 2.0), (1.5, 17.5, 0.0), (4.5, 17.0, 0.0)]
    rad = [1.3, 1.6, 1.9, 2.0, 2.0, 2.0, 2.0, 2.1, 2.3]
    P, R = catmull(ctrl, rad, per=30)

    def scales(t, theta, depth, pos):
        x, y, z = pos
        belly = math.sin(theta) < -.55
        if belly:
            return "smooth_sandstone" if (t * 40) % 1 < .5 else "cut_sandstone"
        stripe = (t * 18 + theta / math.pi) % 1 < .22
        if stripe:
            return "waxed_oxidized_cut_copper" if t > .2 else "prismarine_bricks"
        return "waxed_oxidized_copper" if smooth_noise(x * 2, y + z, 2, 5) < .55 else "waxed_weathered_copper"
    k.sweep(P, R, scales, solid=True, clip=lambda x, y, z: not (max(abs(x), abs(z)) <= 4 and deck <= y <= deck + 6))
    # quetzal feathers along the neck: jungle leaves fanned out
    for i in range(len(P) // 2, len(P), 6):
        p = P[i]
        for side in (-1, 1):
            for s in (1.5, 2.5, 3.2):
                q = (round(p[0] - .4 * s), round(p[1] + R[i] * .6 + s * .4), round(p[2] + side * (R[i] + s * .6)))
                k.put(*q, "jungle_leaves" if s < 3 else "azalea_leaves")
    # the head: a broad crested skull with open jaws facing east over the summit
    hx, hy, hz = 6.5, 17.0, 0.0
    k.ellipsoid(hx, hy, hz, 3.0, 2.2, 2.4, lambda x, y, z: "waxed_oxidized_copper" if hash01(x, y, z) < .7 else
                "waxed_oxidized_cut_copper")
    for x in range(8, 12):
        for z in range(-2, 3):
            k.set(x, hy + 1, z, "waxed_oxidized_cut_copper")
            k.set(x, hy - 2, z, "waxed_oxidized_cut_copper")
            for y in (int(hy) - 1, int(hy)):
                k.clear(x, y, z)
    for z in (-2, 2):
        k.set(11, int(hy) - 1, z, "bone_block")
        k.set(11, int(hy), z, "bone_block")
        k.set(7, int(hy) + 1, z, "gold_block")      # eyes
    for x in range(3, 9):
        k.set(x, int(hy) + 3, 0, "jungle_leaves")
        if x % 2:
            k.set(x, int(hy) + 4, 0, "jungle_leaves")
    k.set(9, int(hy) - 1, 0, "red_terracotta")       # tongue
    # gold falling from the jaws onto the summit (a column of gold and raw gold below the mouth)
    for y in range(deck, deck + 2):
        k.set(10, y, 0, "raw_gold_block" if y == deck else "gold_block")

    # ---------------------------------------------------------------- centre chests: on the summit and terraces
    for x, z, f in ((-2, -3, "north"), (2, -3, "north"), (-2, 3, "south"), (2, 3, "south")):
        k.chest(x, deck, z, f, True)
    for a in ring_angles(8, math.pi / 8):
        at, along, outax = frame(a, 11.5)
        x, z = at(0, 0)
        top = max([y for y in range(0, 7) if not k.empty(x, y, z)] or [0])
        if not k.empty(x, top + 1, z):
            x, z = at(2, 0)
            top = max([y for y in range(0, 7) if not k.empty(x, y, z)] or [0])
        k.chest(x, top + 1, z, outward(a), True)

    # ---------------------------------------------------------------- the ruins round about
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        altar(k, a, 31.5)
        x, z = pos_at(a + (.2 if i % 2 else -.2), 23.5)
        jungle_tree(k, x, z, 7 + i % 3, i)
        x, z = pos_at(a - (.2 if i % 2 else -.2), 22.0)
        column_stump(k, x, z, 2 + int(hash01(x, 0, z) * 5))
        x, z = pos_at(a + .05, 40.0)
        column_stump(k, x, z, 1 + int(hash01(z, 0, x) * 4))
    for a in ring_angles(8):
        at, _, _ = frame(a, 19.5)
        for u in (-4, 4):
            x, z = at(u, 0)
            lamp_post(k, x, z, 1, "mossy_stone_brick_wall", 2, None, S("lantern"), foot="chiseled_stone_bricks")
    return k


def column_stump(k, x, z, h):
    for y in range(1, h + 1):
        k.set(x, y, z, "chiseled_stone_bricks" if y == 1 else ruin(x, y, z))
    if h > 2:
        k.set(x + 1, 1, z, "mossy_cobblestone")
    k.set(x, h + 1, z, "moss_carpet")


def jungle_tree(k, cx, cz, h, seed):
    for y in range(1, h + 1):
        k.set(cx, y, cz, S("jungle_log", axis="y"))
    for x in range(cx - 4, cx + 5):
        for z in range(cz - 4, cz + 5):
            for y in range(h - 1, h + 3):
                q = ((x - cx) / 3.8) ** 2 + ((y - h - .5) / 1.8) ** 2 + ((z - cz) / 3.8) ** 2
                if q <= 1 and hash01(x, y, z, seed) < .9:
                    k.put(x, y, z, "jungle_leaves")
    for dx, dz, f in ((1, 0, "west"), (-1, 0, "east"), (0, 1, "north"), (0, -1, "south")):
        for y in range(h - 3, h - 1):
            k.put(cx + dx, y, cz + dz, S("vine", **{f: "true"}))


def altar(k, a, r):
    """A stepped altar shrine: a two-step platform with a back wall and carved posts over three caches."""
    at, along, outax = frame(a, r)
    for u in range(-4, 5):
        for v in range(-3, 2):
            x, z = at(u, v)
            k.set(x, 1, z, ruin(x, 1, z) if v < 1 else S("stone_brick_slab", type="bottom"))
    for u in range(-4, 5):
        x, z = at(u, -3)
        for y in range(2, 5):
            k.set(x, y, z, ruin(x, y, z) if abs(u) != 0 else "chiseled_stone_bricks")
    for u in (-4, 4):
        x, z = at(u, 0)
        for y in range(2, 4):
            k.set(x, y, z, "chiseled_stone_bricks" if y == 3 else "mossy_stone_brick_wall")
        k.set(x, 4, z, S("lantern"))
    for u in (-2, 0, 2):
        x, z = at(u, -1)
        k.chest(x, 2, z, outward(a), False)
