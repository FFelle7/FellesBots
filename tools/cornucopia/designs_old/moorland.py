"""Moorland - "The Carnyx Broch".

A drystone broch - a tapering double-walled round tower, its crown fallen to a ragged edge - guards the
moor. Four lintelled passages and four old breaches open it to every lane. From its courtyard rises a colossal
bronze carnyx, the boar-headed war horn, green with age, its open-jawed boar head bellowing east. A henge of
standing stones rings the heath; turf-roofed shielings shelter the outer caches.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (plaza_floor, lane_offset, dais, lamp_post, hanging_lantern, ring_angles, pos_at, outward,
                    inward, patch, frame, catmull)

KEY = "moorland"
TITLE = "The Carnyx Broch - Moorland"

DRY = ["cobblestone", "mossy_cobblestone", "stone", "andesite", "tuff", "cobblestone"]


def drystone(x, y, z):
    v = hash01(x, y, z, 3)
    if y > 9 and v < .3:
        return "mossy_cobblestone"
    return DRY[int(v * len(DRY))]


def build():
    k = Build(KEY, TITLE, field="grass_block", fill="dirt")

    # ---------------------------------------------------------------- plaza: heath and peat tracks
    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 12:
            if off > 1.9:
                return "coarse_dirt"
            return "gravel" if hash01(x, 0, z) < .6 else ("stone" if hash01(x, 2, z) < .5 else "andesite")
        n = smooth_noise(x, z, 8, 7)
        if n > .63:
            return "moss_block"
        if n < .2:
            return "coarse_dirt"
        return "grass_block"
    plaza_floor(k, floor)
    for x in range(-45, 46):
        for z in range(-45, 46):
            if k.get(x, 0, z) == "gravel":
                k.set(x, -1, z, "dirt")
            d = math.hypot(x, z)
            if 12 < d < 45 and k.get(x, 0, z) in ("grass_block", "moss_block") and lane_offset(x, z)[0] > 3:
                h = hash01(x, 1, z, 9)
                n = smooth_noise(x, z, 5, 21)
                if n > .5 and h < .5:
                    k.set(x, 1, z, "allium" if h < .18 else "bush" if h < .35 else "short_grass")
                elif h < .06:
                    k.set(x, 1, z, "fern")

    # ---------------------------------------------------------------- the broch
    R_OUT, THICK, H = 9.5, 2.4, 17
    for x in range(-11, 12):
        for z in range(-11, 12):
            d = math.hypot(x, z)
            for y in range(1, H + 1):
                # walls batter inward as they rise
                ro = R_OUT - .16 * y
                ri = ro - THICK
                if not (ri < d <= ro):
                    continue
                a = math.atan2(z, x)
                # a ragged, fallen crown: higher to the north-west, broken low to the south-east
                crown = H - 3.2 * (.5 + .5 * math.cos(a - 2.4)) - 1.6 * smooth_noise(x * 3, z * 3, 3, 5)
                if y > crown:
                    continue
                st = drystone(x, y, z)
                if y in (5, 10) and d > ro - .9:
                    st = "polished_andesite"          # scarcement ledges
                if y in (7, 8, 12) and d > ro - .9 and abs(((a * 6 / math.pi) % 1) - .5) < .07:
                    st = "cave_air"                    # slit windows
                if st == "cave_air":
                    k.clear(x, y, z)
                else:
                    k.set(x, y, z, st)
            # courtyard floor
            if d <= R_OUT - THICK - .1:
                k.set(x, 0, z, "cobblestone" if hash01(x, 0, z) < .4 else "stone")
    # passages through the wall on the four cardinal lanes, lintelled; breaches on the diagonals
    for i, a in enumerate(ring_angles(8)):
        at, along, outax = frame(a, 8.0)
        h_open = 4 if i % 2 == 0 else 7
        w = 1 if i % 2 == 0 else 2
        for u in range(-w, w + 1):
            for v in range(-3, 4):
                x, z = at(u, v)
                for y in range(1, h_open + 1 + (2 if i % 2 else 0)):
                    k.clear(x, y, z)
                if i % 2 == 0:
                    k.set(x, h_open + 1, z, "polished_andesite")
        # rubble spill at the breaches
        if i % 2:
            for v in (3, 4):
                for u in (-2, 2):
                    x, z = at(u, v)
                    k.set(x, 1, z, "mossy_cobblestone")
    # gallery stair inside the wall: a short climb to a lookout ledge on the high (north-west) side
    for i in range(8):
        a = 2.4 - .8 + i * .14
        x, z = pos_at(a, 7.6)
        k.set(x, 1 + i // 1, z, S("cobblestone_stairs", facing=facing_from(-math.sin(a), math.cos(a))))
        for y in range(1, 1 + i):
            k.set(x, y, z, "cobblestone")
        for y in range(2 + i, 4 + i):
            k.clear(x, y, z)
    # lookout ledge
    for x in range(-11, 12):
        for z in range(-11, 12):
            d = math.hypot(x, z)
            a = math.atan2(z, x)
            if 6.0 < d <= 8.2 and abs(((a - 2.4 + math.pi) % (2 * math.pi)) - math.pi) < .5:
                k.set(x, 9, z, S("cobblestone_slab", type="top"))
                for y in (10, 11):
                    k.clear(x, y, z)

    # ---------------------------------------------------------------- the carnyx
    carnyx(k)

    # ---------------------------------------------------------------- centre chests: round the courtyard wall
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 5.6)
        k.chest(x, 1, z, inward(a), True)
    for a in ring_angles(4, 0):
        x, z = pos_at(a, 3.8)
        if k.empty(x, 1, z):
            k.chest(x, 1, z, outward(a), True)
    for a in ring_angles(4, math.pi / 4):
        x, z = pos_at(a, 4.5)
        k.set(x, 1, z, "mossy_cobblestone")
        k.set(x, 2, z, S("lantern"))

    # ---------------------------------------------------------------- the henge and the shielings
    for i, a in enumerate(ring_angles(24, math.pi / 24)):
        if lane_offset(*pos_at(a, 21))[0] < 4.5:
            continue
        x, z = pos_at(a, 21.0)
        standing_stone(k, x, z, a, 4 + int(hash01(x, 0, z) * 3))
    for a in ring_angles(8, math.pi / 8):
        shieling(k, a, 32.5)
        x, z = pos_at(a + .3, 39.0)
        cairn(k, x, z)
    return k


def carnyx(k):
    """A vertical bronze tube up from the courtyard, bending east at the top into an open-jawed boar head."""
    ctrl = [(-1.0, 0.0, 0), (-1.0, 8.0, 0), (-1.0, 16.0, 0), (-.5, 22.0, 0), (1.5, 25.5, 0), (4.5, 26.5, 0)]
    rad = [1.9, 1.6, 1.5, 1.5, 1.6, 1.9]
    P, R = catmull(ctrl, rad, per=30)

    def bronze(t, theta, depth, pos):
        x, y, z = pos
        if y < 1:
            return None
        if abs((t * 10) % 1 - .5) > .43:
            return "waxed_weathered_cut_copper"
        return "waxed_exposed_copper" if smooth_noise(x + y, z * 2, 2, 8) < .5 else "waxed_weathered_copper"
    k.sweep(P, R, bronze, solid=True)
    # the mouthpiece foot: a bronze collar on a stone base
    for x in range(-3, 2):
        for z in range(-2, 3):
            if math.hypot(x + 1, z) <= 2.2:
                k.set(x, 1, z, "polished_andesite" if math.hypot(x + 1, z) > 1.2 else "waxed_exposed_copper")
    # boar head facing east at the end of the bell
    hx, hy, hz = 7.5, 26.5, 0.0
    k.ellipsoid(hx, hy, hz, 3.4, 2.6, 2.6, lambda x, y, z: "waxed_exposed_copper" if hash01(x, y, z) < .55 else
                "waxed_weathered_copper")
    # snout and open jaws
    for x in range(10, 14):
        for z in range(-1, 2):
            k.set(x, 27, z, "waxed_exposed_cut_copper")
            k.set(x, 24 + (1 if x < 12 else 0), z, "waxed_exposed_cut_copper")
        for y in range(25, 27):
            k.clear(x, y, 0)
            k.clear(x, y, -1)
            k.clear(x, y, 1)
    k.set(13, 28, 0, "waxed_exposed_cut_copper")
    for z in (-1, 1):
        k.set(13, 26, z, "waxed_weathered_cut_copper")
    # mouth interior red, tusks, eyes, ears, crest
    k.set(10, 25, 0, "red_terracotta")
    k.set(9, 26, 0, "red_terracotta")
    for z in (-1, 1):
        k.set(12, 25, z, "bone_block")
        k.set(12, 26, z * 2, "bone_block")
    for z in (-2, 2):
        k.set(9, 28, z, "amethyst_block")
        k.set(7, 29, z, "waxed_weathered_copper")
        k.set(6, 30, z, "waxed_weathered_copper")
        k.set(6, 31, z, "waxed_weathered_cut_copper")
    for x in range(3, 9):
        k.set(x, 29 + (1 if 5 <= x <= 7 else 0), 0, "waxed_weathered_cut_copper")


def standing_stone(k, x, z, a, h):
    tang = facing_from(-math.sin(a), math.cos(a))
    dx, dz = {"north": (0, -1), "south": (0, 1), "east": (1, 0), "west": (-1, 0)}[tang]
    for y in range(1, h + 1):
        for s in (0, 1):
            st = "andesite" if hash01(x, y, z + s) < .5 else ("tuff" if hash01(x, y, z, 2) < .5 else "stone")
            if y == h and s == 1:
                continue
            k.set(x + dx * s, y, z + dz * s, st)
    k.set(x, h + 1, z, "moss_carpet")


def shieling(k, a, r):
    """A low stone hut with a turf roof and an open front."""
    at, along, outax = frame(a, r)
    for u in range(-4, 5):
        for v in range(-2, 3):
            x, z = at(u, v)
            edge_back = v == -2
            edge_side = abs(u) == 4
            if edge_back or edge_side:
                for y in range(1, 4):
                    k.set(x, y, z, drystone(x, y, z))
            k.set(x, 4, z, "moss_block" if hash01(x, 4, z) < .7 else "grass_block")
            if abs(u) < 4 and v > -2 and hash01(x, 5, z) < .3:
                k.set(x, 5, z, "short_grass" if k.get(x, 4, z) == "grass_block" else "moss_carpet")
    for u in (-2, 0, 2):
        x, z = at(u, -1)
        k.chest(x, 1, z, outward(a), False)
    x, z = at(0, 0)
    hanging_lantern(k, x, 3, z, drop=0)


def cairn(k, x, z):
    for y, rr in ((1, 1.6), (2, 1.1), (3, .5)):
        for dx in range(-2, 3):
            for dz in range(-2, 3):
                if math.hypot(dx, dz) <= rr:
                    k.set(x + dx, y, z + dz, drystone(x + dx, y, z + dz))
