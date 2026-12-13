"""Frost Vale - "The Tusk Lodge".

An ice-age camp built from the bones of the giants: a great domed lodge of stacked mammoth bone and turf, its four
doors framed by crossed tusk arches, and beside it the cornucopia itself - one colossal hollow tusk curving up into
the cold sky, its open root spilling supplies onto the snow. Snow-laden spruces, drifts and little bone huts with the
outer caches complete the camp.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (hang, plaza_floor, lane_offset, dais, lamp_post, hanging_lantern, ring_angles, pos_at, outward,
                    inward, patch, frame, catmull)

KEY = "frost_vale"
TITLE = "The Tusk Lodge - Frost Vale"


def ivory(x, y, z, t=0.0):
    v = smooth_noise(x * 2 + y, z * 2 - y, 3, 11)
    return "bone_block" if v < .45 else ("calcite" if v < .8 else "smooth_quartz")


def build():
    k = Build(KEY, TITLE, field="snow_block", fill="dirt")

    # ---------------------------------------------------------------- plaza: packed snow with trodden paths
    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 13:
            if off > 1.9:
                return "stone_bricks"
            return "cobblestone" if hash01(x, 0, z) < .5 else ("gravel" if hash01(x, 3, z) < .4 else "stone")
        if abs(d - 40.5) <= .8:
            return "spruce_planks"
        return "snow_block" if smooth_noise(x, z, 9, 3) < .8 else "powder_snow" if False else "snow_block"
    plaza_floor(k, floor)
    for x in range(-45, 46):
        for z in range(-45, 46):
            if k.get(x, 0, z) == "gravel":
                k.set(x, -1, z, "dirt")
    # a dusting of snow layers on the paths
    for x in range(-44, 45):
        for z in range(-44, 45):
            d = math.hypot(x, z)
            if 13 < d < 45 and k.get(x, 0, z) in ("cobblestone", "stone", "stone_bricks") and hash01(x, 1, z) < .35:
                k.set(x, 1, z, S("snow", layers=1))

    # ---------------------------------------------------------------- low stone dais under the lodge
    dais(k, [(15.0, 1), (12.0, 2)], lambda x, y, z: "stone_bricks" if hash01(x, y, z) < .7 else "cobblestone",
         "stone_brick_stairs", stair_where=lambda x, z, t: lane_offset(x, z)[0] <= 3.0,
         rim_block=lambda x, y, z: "snow_block")
    for x in range(-16, 17):
        for z in range(-16, 17):
            d = math.hypot(x, z)
            if d <= 11.5:
                k.set(x, 2, z, "spruce_planks" if d < 7.5 else "snow_block")
            elif d <= 14.5 and k.get(x, 1, z) in ("stone_bricks", "cobblestone"):
                k.set(x, 1, z, "snow_block")
    deck = 3

    # ---------------------------------------------------------------- the bone lodge
    R = 8.4
    for x in range(-10, 11):
        for z in range(-10, 11):
            d = math.hypot(x, z)
            for y in range(deck, deck + 10):
                h = y - deck
                rr = R * math.sqrt(max(0, 1 - (h / 9.5) ** 2))
                if rr - 1.3 < d <= rr:
                    # courses of bone and turf, mammoth jaws and skulls in the base course
                    if h <= 1:
                        st = "bone_block" if (int(math.atan2(z, x) * 8) % 2) else "packed_mud"
                    elif h >= 7:
                        st = "snow_block"
                    else:
                        st = ivory(x, y, z) if (h + int(math.atan2(z, x) * 5)) % 3 else "packed_mud"
                    k.set(x, y, z, st)
    k.set(0, deck + 9, 0, "snow_block")
    # four doors under tusk arches (cardinal lanes) and four low windows (diagonals)
    for i, a in enumerate(ring_angles(8)):
        at, along, outax = frame(a, R - .6)
        hw, hh = (1, 4) if i % 2 == 0 else (1, 2)
        for u in range(-hw, hw + 1):
            for v in range(-2, 3):
                x, z = at(u, v)
                for y in range(deck if i % 2 == 0 else deck + 2, deck + hh + (0 if i % 2 == 0 else 2)):
                    k.clear(x, y, z)
        if i % 2 == 0:
            tusk_arch(k, a, R + 1.5)
    # hearth light: froglights set in the lodge floor
    for x, z in ((2, 2), (-2, -2), (2, -2), (-2, 2)):
        k.set(x, 2, z, "ochre_froglight")
    for x, z in ((0, 3), (0, -3), (3, 0), (-3, 0)):
        hang(k, x, z, deck + 4, reach=8)

    # ---------------------------------------------------------------- the great hollow tusk
    ctrl = [(9.0, 6.6, 6.0), (13.0, 6.8, 3.0), (17.0, 9.0, -1.0), (18.0, 14.0, -6.0), (14.5, 19.0, -9.5),
            (9.0, 21.5, -9.0), (5.5, 20.0, -6.5)]
    rad = [3.6, 3.4, 3.0, 2.5, 1.9, 1.2, .6]
    P, Rr = catmull(ctrl, rad, per=30)

    def tusk(t, theta, depth, pos):
        x, y, z = pos
        if y < deck:
            return None
        if t < .03:
            return "packed_mud"     # the broken root edge
        ring = (t * 22) % 1 < .12
        if depth > .6 and t < .3:
            return "brown_terracotta" if hash01(*pos) < .3 else "calcite"
        return "smooth_quartz" if ring else ivory(x, y, z)
    k.sweep(P, Rr, tusk, thickness=1.3)
    # support where the tusk crosses the ring path: a cairn of stones and bone
    for y in range(1, 5):
        for x in range(16, 19):
            for z in range(-1, 2):
                if math.hypot(x - 17, z) <= 1.4:
                    k.set(x, y, z, "cobblestone" if y < 3 else "bone_block")

    # ---------------------------------------------------------------- centre chests
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 5.4)
        k.chest(x, deck, z, outward(a), True)
    for x, z, f in ((10, 5, "west"), (10, 7, "west"), (12, 5, "north"), (8, 8, "north")):
        if k.empty(x, deck, z):
            k.chest(x, deck, z, f, True)
    extra = [(-11, 3, "west"), (-11, -3, "west"), (3, -11, "north"), (-3, 11, "south")]
    for x, z, f in extra:
        if len(k.centre_chests) >= 12:
            break
        k.chest(x, deck, z, f, True)

    # ---------------------------------------------------------------- the camp: bone huts, spruces, drifts
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        bone_hut(k, a, 31.0)
        for da, r in ((-.24, 22.0), (.26, 24.0)):
            x, z = pos_at(a + da, r)
            drift(k, x, z, a)
        x, z = pos_at(a + .14, 39.5)
        snowy_spruce(k, x, z, 8 + int(hash01(x, 0, z) * 4))
        x, z = pos_at(a - .13, 37.0)
        snowy_spruce(k, x, z, 7 + int(hash01(z, 0, x) * 3))
    for a in ring_angles(8):
        at, _, _ = frame(a, 17.0)
        for u in (-4, 4):
            x, z = at(u, 0)
            k.set(x, 1, z, "bone_block")
            k.set(x, 2, z, "spruce_fence")
            k.set(x, 3, z, "spruce_fence")
            k.set(x, 4, z, S("lantern"))
            k.set(x, 5, z, S("snow", layers=2))
    return k


def tusk_arch(k, a, r):
    """Two tusks rising from either side of the doorway and crossing overhead."""
    at, along, outax = frame(a, r)
    for side in (-1, 1):
        pts, rad = [], []
        for i in range(60):
            t = i / 59
            u = side * (4.2 - 6.0 * t ** 1.4)
            y = 2.5 + 9.5 * math.sin(t * math.pi * .62)
            v = 1.0 * math.sin(t * math.pi)
            x, z = at(0, 0)
            ca, sa = math.cos(a), math.sin(a)
            pts.append((r * ca - u * sa + v * ca, y, r * sa + u * ca + v * sa))
            rad.append(1.5 * (1 - t) + .4)
        k.sweep(np.array(pts), np.array(rad), lambda t, th, dp, pos: ivory(*pos), solid=True)


def bone_hut(k, a, r):
    at, along, outax = frame(a, r)
    cx, cz = at(0, -1)
    for x in range(cx - 5, cx + 6):
        for z in range(cz - 5, cz + 6):
            d = math.hypot(x - cx, z - cz)
            for y in range(1, 6):
                rr = 4.3 * math.sqrt(max(0, 1 - ((y - 1) / 4.6) ** 2))
                if rr - 1.1 < d <= rr:
                    k.set(x, y, z, "snow_block" if y >= 4 else (ivory(x, y, z) if (x + y + z) % 3 else "packed_mud"))
    # open front toward the outside
    for u in range(-2, 3):
        for v in range(0, 5):
            x, z = at(u, v - 1)
            for y in range(1, 4):
                k.clear(x, y, z)
    for u in (-2, 0, 2):
        x, z = at(u, -2)
        k.chest(x, 1, z, outward(a), False)
    x, z = at(0, -1)
    hang(k, x, z, 3, reach=4)


def drift(k, cx, cz, a):
    for x in range(cx - 4, cx + 5):
        for z in range(cz - 4, cz + 5):
            d = math.hypot((x - cx) * 1.0, (z - cz) * 1.6)
            h = 2.6 * (1 - (d / 4.2) ** 2)
            for y in range(1, int(h) + 1):
                k.set(x, y, z, "snow_block")
            frac = h - int(h)
            if h > 0 and frac > .25:
                k.set(x, int(h) + 1, z, S("snow", layers=max(1, min(7, int(frac * 8)))))


def snowy_spruce(k, cx, cz, h):
    for y in range(1, h + 1):
        k.set(cx, y, cz, S("spruce_log", axis="y"))
    for y in range(3, h + 2):
        rr = (h + 1 - y) * .45 + (.6 if y % 2 else 0)
        for x in range(cx - 3, cx + 4):
            for z in range(cz - 3, cz + 4):
                if (x, z) != (cx, cz) and math.hypot(x - cx, z - cz) <= rr:
                    k.put(x, y, z, "spruce_leaves")
    k.put(cx, h + 1, cz, "spruce_leaves")
    # snow on the top of every leaf column
    for x in range(cx - 3, cx + 4):
        for z in range(cz - 3, cz + 4):
            tops = [y for y in range(1, h + 3) if parse_is(k, x, y, z, "spruce_leaves")]
            if tops:
                k.put(x, max(tops) + 1, z, S("snow", layers=2))


def parse_is(k, x, y, z, name):
    return k.get(x, y, z) == name or k.get(x, y, z).startswith(name + "[")
