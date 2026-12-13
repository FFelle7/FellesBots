"""Dune Sea - "The Oasis Caravanserai".

Eight tiled iwan portals stand astride the approach lanes round an oasis court: four still pools with palms and
lilies, an eight-point star pavement, and at the heart a ribbed onion-domed pavilion over a brass horn spilling gold.
Striped market awnings shade the outer caches.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise, DIRS
from common import (plaza_floor, lane_offset, dais, lamp_post, hanging_lantern, ring_angles, pos_at, outward,
                    inward, patch, frame, catmull, poly_dist, arch_cut)

KEY = "dune_sea"
TITLE = "The Oasis Caravanserai - Dune Sea"

SAND = "smooth_sandstone"
CUT = "cut_sandstone"
TILE = "light_blue_glazed_terracotta"
TILE2 = "lapis_block"
GOLD = "gold_block"


def star(x, z, period=10):
    """Eight-point star tiling: 0 background, 1 outline, 2 star body, 3 centre."""
    u = (x % period) - period / 2 + .5
    v = (z % period) - period / 2 + .5
    sq = max(abs(u), abs(v))
    di = (abs(u) + abs(v)) / math.sqrt(2)
    s = max(sq, di)
    if s < 1.2:
        return 3
    if s < 3.0:
        return 2
    if s < 3.75:
        return 1
    return 0


def build():
    k = Build(KEY, TITLE, field="sand", fill="sandstone", subsoil="sandstone")

    # ---------------------------------------------------------------- plaza
    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 9:
            if off > 1.9:
                return "smooth_sandstone"
            return "chiseled_sandstone" if round(d) % 6 == 0 and off < .7 else CUT
        if abs(d - 42.5) <= 1.0:
            return "cut_red_sandstone" if abs(d - 42.5) <= .6 else CUT
        if d > 43.6:
            return "sand"
        st = star(x, z)
        if 14 < d < 40:
            return ("sandstone", CUT, SAND, "lapis_block" if d < 30 else SAND)[st]
        return "sandstone" if st == 0 else SAND
    plaza_floor(k, floor)

    # ---------------------------------------------------------------- iwan portals on the lanes
    for a in ring_angles(4):
        iwan(k, a, 21.0)

    # ---------------------------------------------------------------- pools with palms
    for a in ring_angles(4, math.pi / 8):
        pool(k, a, 14.5)
    for a in ring_angles(4, math.pi / 8 + math.pi / 4):
        minaret(k, a, 13.0)
        palm_grove(k, a, 19.5)

    # ---------------------------------------------------------------- the pavilion dais
    def oct_shape(x, z, r):
        return poly_dist(x, z, 8, r / math.cos(math.pi / 8), math.pi / 8)

    def stairs_here(x, z, tier):
        off, rel = lane_offset(x, z)
        return off <= 2.8

    dais(k, [(9.4, 1), (7.4, 2)], CUT, "sandstone_stairs", shape=oct_shape, stair_where=stairs_here,
         rim_block=lambda x, y, z: "chiseled_sandstone" if (x * 3 + z) % 5 == 0 else "smooth_sandstone")
    for x in range(-8, 9):
        for z in range(-8, 9):
            if oct_shape(x, z, 7.4) <= -.5:
                st = star(x + 5, z + 5, 10)
                k.set(x, 2, z, (SAND, TILE, SAND, GOLD)[st] if math.hypot(x, z) < 6.5 else CUT)
    deck = 3
    # eight columns and the drum
    cols = ring_angles(8, math.pi / 8)
    for a in cols:
        x, z = pos_at(a, 7.0)
        k.set(x, deck, z, "chiseled_sandstone")
        for y in range(deck + 1, deck + 7):
            k.set(x, y, z, "smooth_sandstone" if y % 3 else "cut_sandstone")
        k.set(x, deck + 7, z, "chiseled_sandstone")
    # arcade: pointed arches between the columns, carried as a ring beam with tiled spandrels
    for x in range(-9, 10):
        for z in range(-9, 10):
            dd = oct_shape(x, z, 7.4)
            if -1.2 <= dd <= .2:
                a = math.atan2(z, x)
                rel = ((a - math.pi / 8) % (math.pi / 4)) - math.pi / 8
                along = math.hypot(x, z) * math.sin(rel)
                spring = deck + 5
                rise = math.sqrt(max(0, 4.4 ** 2 - (2.2 + abs(along)) ** 2))
                for y in range(deck + 5, deck + 10):
                    if y > spring + rise - .5 or abs(along) > 2.6:
                        k.set(x, y, z, TILE if y == deck + 8 else CUT if y == deck + 9 else SAND)
    # pointed Persian dome: a smooth shell finished with stairs, lapis ribs and a tiled drum band
    base_y, Rb, Hd = deck + 10, 7.9, 11.0

    def dome_h(x, z):
        d = math.hypot(x, z)
        if d > Rb + .4:
            return None
        u = min(1, d / Rb)
        return base_y + Hd * (1 - u ** 1.6) ** .62 + .4

    def dome_mat(x, y, z):
        a = math.atan2(z, x)
        rib = abs(((a + math.pi / 16) % (math.pi / 8)) - math.pi / 16) * max(1.0, math.hypot(x, z)) < .55
        if y <= base_y + 1:
            return TILE2
        return "lapis_block" if rib else SAND
    k.heightfield(-9, -9, 9, 9, dome_h, dome_mat, "smooth_sandstone_stairs", "smooth_sandstone_slab", thickness=1)
    for y in range(base_y + int(Hd), base_y + int(Hd) + 3):
        k.set(0, y, 0, GOLD if y < base_y + int(Hd) + 2 else "lightning_rod")
    k.set(0, base_y + int(Hd) + 3, 0, "lightning_rod")
    # drum ring under the dome
    for x in range(-9, 10):
        for z in range(-9, 10):
            d = math.hypot(x, z)
            if 6.9 < d <= 7.9:
                k.set(x, base_y, z, "chiseled_sandstone" if (x + z) % 2 else CUT)
    # hanging lanterns inside
    for a in ring_angles(4, 0):
        x, z = pos_at(a, 4)
        hanging_lantern(k, x, base_y - 1, z, chain="iron_chain", kind="copper_lantern", drop=3)

    # ---------------------------------------------------------------- the brass horn
    ctrl = [(4.9, 6.2, 0), (1.5, 6.4, 0), (-2.4, 7.4, 0), (-4.6, 10.2, 0), (-3.6, 13.2, .4), (-1.0, 14.2, .8),
            (.4, 12.6, 1.0)]
    rad = [3.3, 2.9, 2.3, 1.8, 1.3, .9, .6]
    P, R = catmull(ctrl, rad, per=30)

    def brass(t, theta, depth, pos):
        x, y, z = pos
        if y < deck:
            return None
        if t > .96:
            return GOLD
        if abs((t * 9) % 1 - .5) > .4:
            return GOLD if t < .5 else "raw_gold_block"
        return "waxed_cut_copper" if math.sin(theta) > -.3 else "waxed_copper_block"
    k.sweep(P, R, brass, thickness=1.0)
    # plinth under the horn
    for x in range(-4, 4):
        for z in range(-1, 2):
            k.set(x, deck, z, "chiseled_sandstone" if x in (-4, 3) else "smooth_sandstone_slab")
    # treasure spilling from the mouth
    spill = [(6, 0, GOLD), (6, -1, "raw_gold_block"), (6, 1, "raw_gold_block"), (7, 0, "raw_gold_block")]
    for x, z, st in spill:
        k.set(x, deck, z, st)
    k.set(6, deck + 1, 0, S("decorated_pot", facing="east"))

    # ---------------------------------------------------------------- centre chests: ring between the columns
    for a in ring_angles(8, 0):
        x, z = pos_at(a, 5.2)
        if abs(z) <= 1 and x > 0:
            continue
        k.chest(x, deck, z, outward(a), True)
    for x, z, f in ((6, -2, "east"), (6, 2, "east"), (-5, -3, "west"), (-5, 3, "west"), (2, -3, "north"),
                    (2, 3, "south")):
        if len(k.centre_chests) < 12:
            k.chest(x, deck, z, f, True)

    # ---------------------------------------------------------------- market stalls with the outer caches
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        stall(k, a, 31.5, i)
    # date palms dotted between the stalls, and low sandstone benches as cover
    for a in ring_angles(16, math.pi / 16):
        at, along, outax = frame(a, 38.5)
        if abs(lane_offset(*at(0, 0))[0]) < 5:
            continue
        for u in range(-2, 3):
            x, z = at(u, 0)
            k.set(x, 1, z, "sandstone_wall" if abs(u) == 2 else S("smooth_sandstone_slab", type="top"))
    return k


def iwan(k, a, r):
    """A pishtaq portal straddling the lane: tiled frame, pointed arch, corner finials."""
    at, along, outax = frame(a, r)
    half_w, depth, H = 6, 1, 14
    for u in range(-half_w, half_w + 1):
        for v in range(-depth, depth + 1):
            x, z = at(u, v)
            for y in range(1, H + 1):
                edge = abs(u) == half_w or y == H
                band = (abs(u) == half_w - 1 or y == H - 1) and v == -depth or (abs(u) == half_w - 1 or y == H - 1) and v == depth
                st = CUT if edge else (TILE if band and y > 1 else SAND)
                if y == 1:
                    st = "chiseled_sandstone" if abs(u) >= half_w - 1 else SAND
                k.set(x, y, z, st)
    # pointed arch through it along the lane (v direction)
    for u in range(-4, 5):
        rr = 8.0
        rise = math.sqrt(max(0, rr * rr - (4.0 + abs(u)) ** 2))
        top = 1 + 4 + rise
        for v in range(-depth, depth + 1):
            x, z = at(u, v)
            for y in range(1, int(top) + 1):
                k.clear(x, y, z)
            # tiled arch soffit one block above the opening
            if int(top) + 1 < H - 1:
                k.set(x, int(top) + 1, z, TILE2 if (u + v) % 2 else TILE)
    # stepped muqarnas hint: inner corners of the arch head
    for u in (-4, 4):
        for v in (-depth, depth):
            x, z = at(u, v)
            tu = (-math.sin(a), math.cos(a))
            f = facing_from(tu[0], tu[1]) if u < 0 else facing_from(-tu[0], -tu[1])
            k.set(x, 6, z, S("smooth_sandstone_stairs", facing=f, half="top"))
    # finials on the corners
    for u in (-half_w, half_w):
        x, z = at(u, 0)
        k.set(x, H + 1, z, "sandstone_wall")
        k.set(x, H + 2, z, "chiseled_sandstone")
        k.set(x, H + 3, z, S("lantern"))
    # crenellated cresting between them
    for u in range(-half_w + 1, half_w):
        if u % 2 == 0:
            x, z = at(u, 0)
            k.set(x, H + 1, z, TILE if abs(u) < 2 else SAND)
    # a hanging lantern under the arch crown
    x, z = at(0, 0)
    tops = [y for (px, y, pz) in k.blocks if px == x and pz == z and y > 5]
    if tops:
        hanging_lantern(k, x, min(tops) - 1, z, kind="copper_lantern", drop=1)


def pool(k, a, r):
    at, along, outax = frame(a, r)
    for u in range(-3, 4):
        for v in range(-2, 3):
            x, z = at(u, v)
            edge = abs(u) == 3 or abs(v) == 2
            if edge:
                k.set(x, 0, z, "smooth_sandstone")
                k.set(x, 1, z, S("smooth_sandstone_slab", type="bottom"))
            else:
                k.set(x, -1, z, "prismarine_bricks" if (u + v) % 2 else "dark_prismarine")
                k.set(x, -2, z, "sandstone")
                k.set(x, 0, z, "water")
                if hash01(x, 2, z) < .3:
                    k.set(x, 1, z, "lily_pad")
    x, z = at(0, 0)
    k.set(x, -1, z, "sea_lantern")


def palm(k, x0, z0, h, seed=0):
    lean = (hash01(seed, 1, 2) - .5) * .5, (hash01(seed, 3, 4) - .5) * .5
    top = None
    for y in range(1, h + 1):
        x = round(x0 + lean[0] * (y / h) ** 2 * 3)
        z = round(z0 + lean[1] * (y / h) ** 2 * 3)
        k.set(x, y, z, S("jungle_log", axis="y"))
        top = (x, y, z)
    tx, ty, tz = top
    k.set(tx, ty + 1, tz, "jungle_leaves")
    for i in range(8):
        a = 2 * math.pi * i / 8 + seed % 7 * .1
        for s in range(1, 5):
            x = round(tx + math.cos(a) * s)
            z = round(tz + math.sin(a) * s)
            y = ty + 1 - (1 if s >= 3 else 0) - (1 if s >= 4 else 0)
            k.put(x, y, z, "jungle_leaves")
    k.put(tx + 1, ty - 1, tz, S("cocoa", facing="west", age=2)) if False else None


def palm_grove(k, a, r):
    at, along, outax = frame(a, r)
    for u, v in ((-2, -1), (2, 1)):
        x, z = at(u, v)
        k.set(x, 0, z, "grass_block")
        palm(k, x, z, 8 + (u > 0), seed=x * 13 + z)
    x, z = at(0, 0)
    k.set(x, 1, z, S("decorated_pot", facing=outward(a)))


def stall(k, a, r, i):
    at, along, outax = frame(a, r)
    colours = [("red_wool", "white_wool"), ("blue_wool", "white_wool"), ("orange_wool", "yellow_wool"),
               ("green_wool", "white_wool")][i % 4]
    for u in (-3, 3):
        for v in (-2, 1):
            x, z = at(u, v)
            k.set(x, 1, z, "chiseled_sandstone")
            for y in (2, 3):
                k.set(x, y, z, "stripped_jungle_log")
    # sloping striped awning: high at the back, low at the front
    for u in range(-4, 5):
        for v in range(-3, 3):
            x, z = at(u, v)
            y = 4 if v >= 0 else 5
            col = colours[(u + 10) % 2]
            k.set(x, y, z, col if v != -3 else S(colours[0].replace("_wool", "_carpet")))
    # a rug, the caches, pots
    for u in range(-2, 3):
        for v in (-1, 0):
            x, z = at(u, v)
            k.set(x, 1, z, colours[0].replace("_wool", "_carpet") if v == -1 else colours[1].replace("_wool", "_carpet"))
    for u in (-2, 0, 2):
        x, z = at(u, 0)
        k.chest(x, 1, z, outward(a), False)
    for u in (-1, 1):
        x, z = at(u, 0)
        k.set(x, 1, z, S("decorated_pot", facing=outward(a)))
    x, z = at(0, -1)
    hanging_lantern(k, x, 4, z, drop=0, kind="lantern")


def minaret(k, a, r):
    """A slender minaret: square base, round tiled shaft, two balconies, a little pointed cap."""
    cx, cz = pos_at(a, r)
    for x in range(cx - 2, cx + 3):
        for z in range(cz - 2, cz + 3):
            for y in range(1, 4):
                edge = abs(x - cx) == 2 or abs(z - cz) == 2
                k.set(x, y, z, CUT if edge and y < 3 else "chiseled_sandstone" if y == 3 else SAND)
    for y in range(4, 22):
        for x in range(cx - 2, cx + 3):
            for z in range(cz - 2, cz + 3):
                d = math.hypot(x - cx, z - cz)
                if d <= 1.5:
                    band = y in (9, 10, 16)
                    k.set(x, y, z, TILE2 if band and (x + z + y) % 2 else (TILE if band else SAND))
    for by in (12, 19):
        for x in range(cx - 2, cx + 3):
            for z in range(cz - 2, cz + 3):
                d = math.hypot(x - cx, z - cz)
                if 1.5 < d <= 2.6:
                    k.set(x, by, z, S("smooth_sandstone_slab", type="top"))
                    k.set(x, by + 1, z, "sandstone_wall")
    for x in range(cx - 1, cx + 2):
        for z in range(cz - 1, cz + 2):
            k.set(x, 22, z, CUT)
            if abs(x - cx) + abs(z - cz) == 1:
                k.set(x, 23, z, S("smooth_sandstone_stairs", facing=facing_from(cx - x, cz - z)))
    k.set(cx, 23, cz, TILE2)
    k.set(cx, 24, cz, GOLD)
    k.set(cx, 25, cz, "lightning_rod")
    k.set(cx, 18, cz, "pearlescent_froglight")
