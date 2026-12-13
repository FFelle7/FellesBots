"""Pale Moor - "The Chapter House of the Pale Horn".

The roofless ruin of an octagonal Gothic chapter house: mossy stone walls banded with resin brick, tall lancet
windows, buttresses at every doorway and the stumps of its fallen vault ribs. At its heart a gnarled pale-oak horn
grows out of a mound of pale moss, bearded with hanging moss and dripping resin, its mouth leaning east over the
treasure. Pale oaks and resin-lit wayside shrines stand on the grey-green moor around it.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (hang, plaza_floor, lane_offset, dais, lamp_post, ring_angles, pos_at, outward, inward, patch,
                    frame, catmull, poly_dist)

KEY = "pale_moor"
TITLE = "The Chapter House of the Pale Horn - Pale Moor"


def stone(x, y, z):
    m = smooth_noise(x + y * 2, z - y, 4, 5)
    if m < .35:
        return "mossy_stone_bricks"
    return "cracked_stone_bricks" if hash01(x, y, z) < .15 else "stone_bricks"


def oct_d(x, z, r):
    # vertices on the lanes, flat sides facing the gaps between them
    return poly_dist(x, z, 8, r / math.cos(math.pi / 8), 0.0)


def build():
    k = Build(KEY, TITLE, field="grass_block", fill="dirt")

    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 14:
            return stone(x, 0, z) if hash01(x, 7, z) < .8 else "pale_moss_block"
        n = smooth_noise(x, z, 7, 2)
        if n > .55:
            return "pale_moss_block"
        if n < .2:
            return "moss_block"
        return "grass_block"
    plaza_floor(k, floor)
    for x in range(-44, 45):
        for z in range(-44, 45):
            d = math.hypot(x, z)
            if 14 < d < 44 and lane_offset(x, z)[0] > 3:
                b = k.get(x, 0, z)
                h = hash01(x, 1, z, 6)
                if b == "pale_moss_block" and h < .35:
                    k.set(x, 1, z, S("pale_moss_carpet", bottom="true"))
                elif b in ("grass_block", "moss_block") and h < .05:
                    k.set(x, 1, z, "closed_eyeblossom")
                elif b == "grass_block" and h < .1:
                    k.set(x, 1, z, "short_grass")

    # ---------------------------------------------------------------- the chapter house floor and steps
    dais(k, [(14.0, 1)], stone, "stone_brick_stairs", shape=oct_d, stair_where=lambda x, z, t: True)
    for x in range(-14, 15):
        for z in range(-14, 15):
            if oct_d(x, z, 14.0) <= -.5:
                k.set(x, 1, z, "polished_andesite" if (x + z) % 2 else ("pale_moss_block" if smooth_noise(x, z, 4, 1) > .6 else "andesite"))
    deck = 2
    # ruined octagonal walls: r 12, thickness 1, height up to 11, doorways on the lanes, lancet windows in the sides
    for x in range(-13, 14):
        for z in range(-13, 14):
            dd = oct_d(x, z, 12.0)
            if not (-1.0 < dd <= .2):
                continue
            off, rel = lane_offset(x, z)
            a = math.atan2(z, x)
            crown = 11 - 4 * smooth_noise(x * 2, z * 2, 3, 7) - 2.5 * (.5 + .5 * math.cos(a - 1.1))
            side_pos = math.hypot(x, z) * math.sin(((a + math.pi / 8) % (math.pi / 4)) - math.pi / 8)
            for y in range(deck, int(crown) + deck):
                h = y - deck
                if off <= 2.5 and h <= 5 + math.sqrt(max(0, 2.5 ** 2 - off ** 2)) * 1.3:
                    continue                                          # pointed doorway on the lane
                if abs(side_pos) <= 1.0 and 3 <= h <= 7 + (1 - abs(side_pos)) * 1.5:
                    continue                                          # lancet window
                band = h in (2, 8)
                k.set(x, y, z, "resin_bricks" if band else stone(x, y, z))
    # buttresses beside each doorway and the stumps of the vault ribs springing inward
    for a in ring_angles(8):
        at, along, outax = frame(a, 12.0)
        for u in (-4, 4):
            for v in (0, 1, 2):
                x, z = at(u, v)
                for y in range(deck, deck + 8 - v * 2):
                    k.set(x, y, z, stone(x, y, z))
                k.set(x, deck + 8 - v * 2, z, S("stone_brick_slab", type="bottom"))
        for i in range(8):
            t = i / 7
            x, z = at(0, -t * 4)
            y = deck + 10 + round(2.2 * math.sin(t * math.pi))
            k.set(x, y, z, "chiseled_stone_bricks" if i == 0 else "stone_bricks")
    # hanging moss from the wall tops
    for (x, y, z), st in list(k.blocks.items()):
        if y > deck + 4 and st in ("stone_bricks", "mossy_stone_bricks") and k.empty(x, y + 1, z) and hash01(x, y, z, 3) < .25:
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                if k.empty(x + dx, y, z + dz) and k.empty(x + dx, y - 1, z + dz):
                    pass
            k.set(x, y + 1, z, "pale_moss_block")
            if k.empty(x + 1, y, z):
                k.set(x + 1, y, z, S("pale_hanging_moss", tip="true")) if False else None

    # ---------------------------------------------------------------- the pale horn
    # a mound of pale moss in the middle, raised one step
    for x in range(-6, 7):
        for z in range(-6, 7):
            d = math.hypot(x, z)
            if d <= 5.5:
                k.set(x, deck, z, "pale_moss_block" if d > 2 else "moss_block")
    ctrl = [(6.0, 7.0, 0), (2.0, 7.2, 0), (-2.5, 9.0, .5), (-5.0, 12.5, 1.0), (-4.5, 17.0, 1.0), (-1.5, 19.5, 0),
            (1.5, 18.5, -.5), (2.5, 16.0, -1.0)]
    rad = [3.8, 3.4, 2.9, 2.3, 1.7, 1.2, .8, .5]
    P, R = catmull(ctrl, rad, per=30)

    def gnarl(t, theta, depth, pos):
        x, y, z = pos
        if y < deck + 1:
            return None
        if t > .965:
            return S("pale_oak_wood", axis="y")
        n = smooth_noise(x * 2 + y, z * 2 - y, 2, 9)
        if depth > .8:
            return "stripped_pale_oak_wood"
        return "pale_oak_wood" if n < .55 else ("stripped_pale_oak_wood" if n < .8 else "resin_bricks" if n > .93 else "pale_oak_wood")
    k.sweep(P, R, gnarl, thickness=1.3)
    # beards of hanging moss under the horn, resin drips, roots into the mound
    for (x, y, z), st in list(k.blocks.items()):
        if st.startswith(("pale_oak_wood", "stripped_pale_oak_wood")) and y > deck + 3 and k.empty(x, y - 1, z) \
                and hash01(x, y, z, 11) < .3:
            n = 1 + int(hash01(x, y, z, 12) * 3)
            for i in range(n):
                if not k.empty(x, y - 1 - i, z) or y - 1 - i <= deck + 2:
                    break
                k.set(x, y - 1 - i, z, S("pale_hanging_moss", tip="true" if i == n - 1 else "false"))
    for ang in (2.4, 3.3, 4.0):
        for s in range(1, 6):
            x = round(-3 + math.cos(ang) * s)
            z = round(math.sin(ang) * s)
            k.set(x, deck + 1, z, S("pale_oak_wood", axis="x" if abs(math.cos(ang)) > .7 else "z"))
    # clear the walk-in mouth
    mx = round(P[0][0])
    for x in range(mx - 5, mx + 2):
        for z in range(-2, 3):
            for y in range(deck + 1, deck + 4):
                k.clear(x, y, z)
    hang(k, mx - 2, 0, deck + 3, kind="soul_lantern", reach=10)

    # ---------------------------------------------------------------- centre chests
    for x, z, f in ((mx - 3, -2, "south"), (mx - 3, 2, "north"), (mx - 1, -2, "south"), (mx - 1, 2, "north")):
        k.chest(x, deck + 1, z, f, True)
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 8.5)
        k.chest(x, deck, z, outward(a), True)

    # ---------------------------------------------------------------- pale oaks and wayside shrines
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        shrine(k, a, 31.0)
        x, z = pos_at(a + (.2 if i % 2 else -.2), 23.0)
        pale_oak(k, x, z, 6 + i % 3, i)
        x, z = pos_at(a - (.12 if i % 2 else -.12), 39.0)
        pale_oak(k, x, z, 5 + i % 2, i + 7)
    for a in ring_angles(8):
        at, _, _ = frame(a, 17.0)
        for u in (-4, 4):
            x, z = at(u, 0)
            lamp_post(k, x, z, 1, "stone_brick_wall", 2, None, S("soul_lantern"), foot="chiseled_resin_bricks")
    return k


def pale_oak(k, cx, cz, h, seed):
    for y in range(1, h + 1):
        for dx, dz in ((0, 0), (1, 0), (0, 1), (1, 1)):
            if y <= 2 or (dx, dz) == (0, 0):
                k.set(cx + dx, y, cz + dz, S("pale_oak_log", axis="y"))
    for x in range(cx - 4, cx + 6):
        for z in range(cz - 4, cz + 6):
            for y in range(h - 1, h + 3):
                q = ((x - cx - .5) / 4.0) ** 2 + ((y - h - .5) / 1.6) ** 2 + ((z - cz - .5) / 4.0) ** 2
                if q <= 1 and hash01(x, y, z, seed) < .88:
                    k.put(x, y, z, "pale_oak_leaves")
    for x in range(cx - 4, cx + 6):
        for z in range(cz - 4, cz + 6):
            if parse_leaf(k, x, h - 1, z) and k.empty(x, h - 2, z) and hash01(x, 0, z, seed) < .35:
                k.set(x, h - 2, z, S("pale_hanging_moss", tip="true"))


def parse_leaf(k, x, y, z):
    return k.get(x, y, z).startswith("pale_oak_leaves")


def shrine(k, a, r):
    """A wayside shrine: a stone gable with a resin-brick niche over three caches."""
    at, along, outax = frame(a, r)
    for u in range(-4, 5):
        x, z = at(u, -2)
        top = 5 - abs(u) // 2
        for y in range(1, top + 1):
            k.set(x, y, z, "resin_bricks" if (abs(u) <= 1 and 2 <= y <= 3) else stone(x, y, z))
    for u in range(-4, 5):
        for v in (-1, 0, 1):
            x, z = at(u, v)
            k.set(x, 4, z, S("stone_brick_slab", type="bottom") if abs(u) < 4 else stone(x, 4, z))
    for u in (-4, 4):
        for v in (0, 1):
            x, z = at(u, v)
            for y in range(1, 4):
                k.set(x, y, z, stone(x, y, z))
    for u in (-2, 0, 2):
        x, z = at(u, -1)
        k.chest(x, 1, z, outward(a), False)
    x, z = at(0, 0)
    hang(k, x, z, 3, kind="soul_lantern", reach=2)
