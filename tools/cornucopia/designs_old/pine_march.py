"""Pine March - "The Mead Horn Stave Hall".

An octagonal stave hall of spruce and dark oak: an open gallery all round, a steep shingled main roof with
dragon-head eaves and a tiered spire. Before its east door a gilded ox-horn drinking horn, taller than the hall's
eaves, stands on a carved stand. Boardwalk lanes cross a forest floor of podzol and moss; rune stones and log
shelters stand among young firs.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (hang, plaza_floor, lane_offset, dais, lamp_post, hanging_lantern, ring_angles, pos_at, outward,
                    inward, patch, frame, poly_dist, cone_roof, catmull)

KEY = "pine_march"
TITLE = "The Mead Horn Stave Hall - Pine March"

TIMBER = "spruce_log"
PLANK = "spruce_planks"
DARK = "dark_oak_planks"
SHINGLE = "dark_oak_stairs"


def oct_d(x, z, r):
    return poly_dist(x, z, 8, r / math.cos(math.pi / 8), math.pi / 8)


def build():
    k = Build(KEY, TITLE, field="grass_block", fill="dirt")

    # ---------------------------------------------------------------- plaza: boardwalks over the forest floor
    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 13:
            if off > 1.9:
                return S("stripped_spruce_log", axis="x" if abs(math.cos(a)) < .5 else "z")
            return PLANK if hash01(x, 0, z) < .85 else "spruce_planks"
        if abs(d - 39.5) <= .9:
            return "cobblestone" if hash01(x, 1, z) < .6 else "mossy_cobblestone"
        n = smooth_noise(x, z, 7, 3)
        return "moss_block" if n > .6 else "podzol" if n < .25 else "grass_block"
    plaza_floor(k, floor)
    for x in range(-44, 45):
        for z in range(-44, 45):
            d = math.hypot(x, z)
            if 13 < d < 44 and k.get(x, 0, z) in ("podzol", "moss_block", "grass_block") and lane_offset(x, z)[0] > 3:
                h = hash01(x, 1, z, 5)
                if h < .09:
                    k.set(x, 1, z, "fern")
                elif h < .12:
                    k.set(x, 1, z, "brown_mushroom" if h < .105 else "red_mushroom")
                elif h < .2 and k.get(x, 0, z) == "moss_block":
                    k.set(x, 1, z, "moss_carpet")

    # ---------------------------------------------------------------- stone footing and the hall
    dais(k, [(14.0, 1)], lambda x, y, z: "cobblestone", "cobblestone_stairs",
         shape=lambda x, z, r: oct_d(x, z, r), stair_where=lambda x, z, t: True)
    for x in range(-14, 15):
        for z in range(-14, 15):
            if oct_d(x, z, 14.0) <= -.5:
                k.set(x, 1, z, "spruce_planks" if oct_d(x, z, 7.4) <= 0 else
                      ("polished_andesite" if (x + z) % 2 else "andesite"))
    deck = 2
    # the open gallery: posts every few blocks on an octagon of radius 12, a skirt roof over it
    for x in range(-13, 14):
        for z in range(-13, 14):
            dd = oct_d(x, z, 12.0)
            if -.5 < dd <= .5:
                a = math.atan2(z, x)
                if lane_offset(x, z)[0] > 3.2 and (round(math.degrees(a)) % 9) < 4:
                    for y in range(deck, deck + 4):
                        k.set(x, y, z, S(TIMBER, axis="y"))
    # main hall walls: vertical staves with eight wide portals
    for x in range(-8, 9):
        for z in range(-8, 9):
            dd = oct_d(x, z, 7.4)
            if -.9 < dd <= .3:
                off, rel = lane_offset(x, z)
                if off <= 1.8:
                    continue     # portal
                for y in range(deck, deck + 11):
                    band = y >= deck + 8
                    k.set(x, y, z, ("birch_planks" if y == deck + 10 else S("stripped_spruce_log", axis="y"))
                          if band or (x + z) % 2 else S(TIMBER, axis="y"))
    # portal frames: carved lintels
    for a in ring_angles(8):
        at, along, outax = frame(a, 7.0)
        for u in range(-2, 3):
            x, z = at(u, 0)
            k.set(x, deck + 4, z, DARK)
            if abs(u) == 2:
                for y in range(deck, deck + 4):
                    k.set(x, y, z, S("dark_oak_log", axis="y"))
        x, z = at(0, 0)
        k.set(x, deck + 5, z, "chiseled_tuff_bricks" if False else DARK)
    # skirt roof over the gallery: from r 13 (eave, y deck+4) up to the hall wall (y deck+7)
    def skirt(x, z):
        dd = oct_d(x, z, 13.2)
        if dd > 0 or oct_d(x, z, 7.4) < -.6:
            return None
        t = (-dd) / 5.8
        return deck + 4 + 3.2 * t + .5
    k.heightfield(-14, -14, 14, 14, skirt, DARK, SHINGLE, "dark_oak_slab", thickness=1)
    # main roof: steep octagonal pyramid
    def main(x, z):
        dd = oct_d(x, z, 8.6)
        if dd > 0:
            return None
        return deck + 11 + (-dd) * 1.25 + .5
    k.heightfield(-9, -9, 9, 9, main, DARK, SHINGLE, "dark_oak_slab", thickness=1)
    # spire tiers
    top = deck + 11 + int(8.6 * math.cos(math.pi / 8) * 1.25)
    for i, (r, h) in enumerate(((3.2, 3), (2.4, 3), (1.6, 3))):
        y0 = top - 2 + i * 4
        for x in range(-4, 5):
            for z in range(-4, 5):
                if oct_d(x, z, r) <= 0:
                    for y in range(y0, y0 + h):
                        k.set(x, y, z, S(TIMBER, axis="y") if oct_d(x, z, r) > -1 else PLANK)
        def tier(x, z, r=r, y0=y0, h=h):
            dd = oct_d(x, z, r + 1.2)
            if dd > 0:
                return None
            return y0 + h + (-dd) * 1.6 + .5
        k.heightfield(-5, -5, 5, 5, tier, DARK, SHINGLE, "dark_oak_slab", thickness=1)
    spire_top = max(y for (x, y, z) in k.blocks if abs(x) <= 1 and abs(z) <= 1)
    k.set(0, spire_top + 1, 0, "dark_oak_fence")
    k.set(0, spire_top + 2, 0, "lightning_rod")
    # dragon heads at the eight eave corners of the skirt roof
    for i in range(8):
        a = i * math.pi / 4
        rr = 13.2 / math.cos(math.pi / 8)
        x, z = round(rr * math.cos(a)), round(rr * math.sin(a))
        f = outward(a)
        dx, dz = round(math.cos(a)), round(math.sin(a))
        k.set(x, deck + 5, z, DARK)
        k.set(x + dx, deck + 6, z + dz, S("dark_oak_stairs", facing=OPP_[f], half="top"))
        k.set(x + 2 * dx, deck + 7, z + 2 * dz, S("dark_oak_fence"))
        k.set(x + dx, deck + 7, z + dz, S("dark_oak_stairs", facing=f, half="bottom"))
    # inside: lanterns from the roof, a ring of benches
    for a in ring_angles(4, math.pi / 4):
        x, z = pos_at(a, 4)
        hang(k, x, z, deck + 4, reach=20)

    # ---------------------------------------------------------------- centre chests
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 5.0)
        k.chest(x, deck, z, outward(a), True)
    for a in (math.pi / 8 * s for s in (3, -3, 5, -5)):
        x, z = pos_at(a, 10.0)
        k.chest(x, deck, z, outward(a), True)

    # ---------------------------------------------------------------- the mead horn on its stand, east of the hall
    horn()
    for p, st in HORN.items():
        k.set(*p, st)

    # ---------------------------------------------------------------- outside: rune stones, firs, log shelters
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        shelter(k, a, 31.0)
        for da, r in ((-.2, 22.0), (.22, 24.5)):
            x, z = pos_at(a + da, r)
            runestone(k, x, z, i)
        for da, r in ((-.1, 37.5), (.13, 40.0)):
            x, z = pos_at(a + da, r)
            fir(k, x, z, 8 + int(hash01(x, 0, z) * 4))
    for a in ring_angles(8):
        at, _, _ = frame(a, 16.5)
        for u in (-4, 4):
            x, z = at(u, 0)
            lamp_post(k, x, z, 1, "spruce_fence", 2, None, S("lantern"), foot="mossy_cobblestone")
    return k


OPP_ = {"north": "south", "south": "north", "east": "west", "west": "east"}
HORN = {}


def horn():
    """An ox horn, mouth up, curving from a gold tip on the stand to a gilded rim."""
    ctrl = [(15.5, 3.4, 0), (17.6, 6.0, 0), (17.4, 10.0, 0), (15.6, 14.5, 0), (13.6, 18.6, 0)]
    rad = [.5, 1.1, 1.9, 2.8, 3.5]
    P, R = catmull(ctrl, rad, per=40)
    kk = _Collect()

    def mat(t, theta, depth, pos):
        if t < .07:
            return "gold_block"
        if t > .955:
            return "gold_block" if depth < .7 else "raw_gold_block"
        if abs(t - .36) < .025 or abs(t - .68) < .025:
            return "gold_block"
        # ox horn: dark at the tip, warming to amber and cream toward the mouth
        n = smooth_noise(pos[0] * 2 + pos[1], pos[2] * 3, 2, 4) * .12
        g = t + n
        if g < .3:
            return "brown_terracotta"
        if g < .52:
            return "packed_mud"
        if g < .75:
            return "stripped_birch_wood" if False else "smooth_sandstone"
        return "birch_planks"
    kk.sweep(P, R, mat, thickness=1.0)
    # carved stand: a dark-oak tripod with a cradle
    for (x, z) in ((14, -2), (14, 2), (18, 0)):
        for y in range(2, 6):
            kk.set(x, y, z, S("dark_oak_log", axis="y"))
    for x in range(14, 19):
        kk.set(x, 6, 0, S("stripped_dark_oak_log", axis="x"))
    for z in range(-2, 3):
        kk.set(14, 6, z, S("stripped_dark_oak_log", axis="z"))
    HORN.update(kk.blocks)


class _Collect:
    def __init__(self):
        self.blocks = {}
        from kit import Build as _B
        self._b = _B("tmp", "tmp")

    def sweep(self, *a, **kw):
        self._b.sweep(*a, **kw)
        self.blocks.update(self._b.blocks)

    def set(self, x, y, z, st):
        self.blocks[(x, y, z)] = st


def runestone(k, x, z, i):
    h = 3 + int(hash01(x, 0, z) * 2)
    for y in range(1, h + 1):
        k.set(x, y, z, "tuff" if y < h else "chiseled_tuff")
        k.set(x + (1 if i % 2 else 0), y, z + (0 if i % 2 else 1), "tuff_bricks" if y % 2 else "tuff")
    k.set(x, h + 1, z, "moss_carpet")


def fir(k, cx, cz, h):
    for y in range(1, h + 1):
        k.set(cx, y, cz, S("spruce_log", axis="y"))
    for y in range(3, h + 2):
        rr = (h + 1 - y) * .42 + (.5 if y % 2 else 0)
        for x in range(cx - 3, cx + 4):
            for z in range(cz - 3, cz + 4):
                if (x, z) != (cx, cz) and math.hypot(x - cx, z - cz) <= rr:
                    k.put(x, y, z, "spruce_leaves")
    k.put(cx, h + 1, cz, "spruce_leaves")
    k.put(cx, h + 2, cz, "spruce_leaves")


def shelter(k, a, r):
    """A log lean-to: back wall of logs, a sloped plank roof, three caches under it."""
    at, along, outax = frame(a, r)
    for u in range(-4, 5):
        x, z = at(u, -2)
        for y in range(1, 5):
            k.set(x, y, z, S("spruce_log", axis=along))
        for v in range(-2, 3):
            x, z = at(u, v)
            k.set(x, 5 - (v + 2) // 2, z, S("spruce_stairs", facing=inward(a)) if v > -2 else PLANK)
    for u in (-4, 4):
        x, z = at(u, 2)
        for y in range(1, 3):
            k.set(x, y, z, S("spruce_log", axis="y"))
    for u in (-2, 0, 2):
        x, z = at(u, -1)
        k.chest(x, 1, z, outward(a), False)
    x, z = at(-3, -1)
    hanging_lantern(k, x, 4, z, drop=0)
