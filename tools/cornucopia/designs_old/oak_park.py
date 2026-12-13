"""Oak Park - "The Horn Oak".

An ancient oak has grown into a horn: its hollow trunk rises from a spread of roots on the west of an octagonal
stone terrace, arches over and opens east as a great bark-lipped mouth, while its living crown spreads over the
whole terrace. The park around is gravel walks, clipped box hedges, oaks in stone planters and Victorian lamps.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (plaza_floor, lane_offset, dais, lamp_post, hanging_lantern, ring_angles, pos_at, outward,
                    inward, patch, frame, catmull, in_poly, poly_dist)

KEY = "oak_park"
TITLE = "The Horn Oak - Oak Park"

STONE = "stone_bricks"
MOSSY = "mossy_stone_bricks"
CHALK = "calcite"


def build():
    k = Build(KEY, TITLE, field="grass_block", fill="dirt")

    # ---------------------------------------------------------------- plaza: gravel walks in a lawn
    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 15:
            return "polished_andesite" if off > 1.9 else ("gravel" if hash01(x, 0, z) < .8 else "andesite")
        for ring in (24.0, 41.5):
            if abs(d - ring) <= 1.3:
                return "polished_andesite" if abs(d - ring) > .8 else "gravel"
        if patch(x, z, 10, 4, .8):
            return "moss_block"
        return "grass_block"
    plaza_floor(k, floor)
    # gravel needs support: the plaza floor sits on the fill, which Java places under it
    for x in range(-45, 46):
        for z in range(-45, 46):
            if k.get(x, 0, z) == "gravel":
                k.set(x, -1, z, "dirt")

    # ---------------------------------------------------------------- the octagonal terrace
    def oct_shape(x, z, r):
        return poly_dist(x, z, 8, r / math.cos(math.pi / 8), math.pi / 8)

    def body(x, y, z):
        return MOSSY if smooth_noise(x, z + y * 7, 4, 9) < .35 else STONE

    def stairs_here(x, z, tier):
        off, rel = lane_offset(x, z)
        return off <= 3.3

    dais(k, [(15.5, 1), (12.5, 2), (9.5, 3)], body, "stone_brick_stairs", shape=oct_shape,
         stair_where=stairs_here, rim_block=lambda x, y, z: "chiseled_stone_bricks" if (x + z) % 4 == 0 else
         "polished_andesite")
    # terrace tops: moss lawn on the lower tiers, flagstones on top
    for x in range(-16, 17):
        for z in range(-16, 17):
            for y in (1, 2):
                if k.get(x, y, z) in (STONE, MOSSY) and k.empty(x, y + 1, z):
                    k.set(x, y, z, "moss_block" if smooth_noise(x, z, 5, 3) < .55 else "grass_block")
            if oct_shape(x, z, 9.5) <= -.5:
                k.set(x, 3, z, "polished_andesite" if (x + z) % 2 == 0 else "andesite")

    # ---------------------------------------------------------------- the horn oak
    deck = 4
    ctrl = [(-17.0, -1.0, 2.0), (-13.5, 3.0, 1.0), (-11.0, 9.0, 0.0), (-7.0, 14.0, 0.0), (-1.0, 15.5, 0.0),
            (4.5, 12.5, 0.0), (7.5, 8.6, 0.0)]
    rad = [5.6, 5.0, 4.6, 4.4, 4.6, 5.2, 5.6]
    P, R = catmull(ctrl, rad, per=30)

    def bark(t, theta, depth, pos):
        x, y, z = pos
        if y < deck and math.hypot(x, z) < 10:
            return None
        if y < -1:
            return None
        if t > .955:
            return S("oak_wood", axis="y") if depth < .6 else "stripped_oak_wood"
        if depth > 1.0:
            return "stripped_oak_wood"     # the pale heartwood shows inside the hollow
        n = smooth_noise(x * 1.3 + z, y * 2.1, 3, 4)
        if n < .18:
            return "mossy_cobblestone" if y < 6 else "oak_wood"
        return "dark_oak_wood" if n > .82 else "oak_wood"
    k.sweep(P, R, bark, thickness=1.6)
    # the mouth: a thick lip of rough bark, flaring, open to the east
    mc, mr = P[-1], R[-1]
    for i in range(720):
        a = 2 * math.pi * i / 720
        for dr in (0.4, 1.2):
            y = mc[1] + (mr + dr) * math.sin(a)
            z = mc[2] + (mr + dr) * math.cos(a)
            p = (round(mc[0] - .5 + dr * .6), round(y), round(z))
            if p[1] >= deck:
                k.set(*p, "oak_wood" if dr < 1 else "dark_oak_wood")
    # keep the floor of the hollow walkable: flagstones under the mouth
    for x in range(-2, 9):
        for z in range(-5, 6):
            if k.get(x, 3, z) in ("polished_andesite", "andesite"):
                k.set(x, 3, z, "polished_andesite")
            for y in range(deck, deck + 3):
                b = k.get(x, y, z)
                if b in ("oak_wood", "dark_oak_wood", "stripped_oak_wood") and abs(z) < 4 and x > -1:
                    k.clear(x, y, z)
    # roots: radiating oak-wood ridges over the west of the terrace and down into the lawn
    for i, ang in enumerate(np.linspace(math.pi * .55, math.pi * 1.45, 9)):
        L = 9 + (i % 3) * 3
        start = np.array([-14.0, 2.5, 1.0])
        pts = []
        for j in range(L * 2 + 1):
            s = j / (L * 2)
            r = 2.5 + L * s
            pts.append((start[0] + r * math.cos(ang), 2.5 - 2.6 * s + .8 * math.sin(s * 5 + i), start[2] + r * math.sin(ang)))
        rads = [1.4 * (1 - s) + .5 for s in np.linspace(0, 1, len(pts))]
        k.sweep(np.array(pts), np.array(rads), lambda t, th, dp, pos: None if pos[1] < 0 else (
            "oak_wood" if hash01(*pos) < .8 else "mossy_cobblestone"), solid=True)
    # the crown: heavy limbs from the top of the arch, carrying broad leaf cushions
    limbs = [((-2, 18, 0), (-12, 24, -9)), ((-2, 18, 0), (-10, 26, 8)), ((-1, 18, 0), (8, 25, -10)),
             ((-1, 18, 0), (9, 24, 9)), ((-3, 18, 0), (-1, 29, 1)), ((-6, 16, 0), (-16, 21, 2))]
    for a, b in limbs:
        k.line(a, b, "oak_wood", width=1.1)
    cushions = [(-12, 25, -9, 5.0), (-10, 27, 8, 5.0), (8, 26, -10, 4.6), (9, 25, 9, 4.6), (-1, 30, 1, 5.4),
                (-16, 22, 2, 4.0), (1, 23, 0, 4.4)]
    blobs = []
    for i, (cx, cy, cz, r) in enumerate(cushions):
        blobs.append((cx, cy, cz, r))
        for j in range(5):
            a = 2 * math.pi * (j / 5 + hash01(i, j, 0) * .2)
            rr = r * (.7 + .3 * hash01(i, j, 1))
            blobs.append((cx + math.cos(a) * r * .8, cy - 1 + 2.5 * hash01(i, j, 2), cz + math.sin(a) * r * .8, rr))
    for cx, cy, cz, r in blobs:
        for x in range(int(cx - r) - 1, int(cx + r) + 2):
            for y in range(int(cy - r * .7) - 1, int(cy + r * .7) + 2):
                for z in range(int(cz - r) - 1, int(cz + r) + 2):
                    q = ((x - cx) / r) ** 2 + ((y - cy) / (r * .62)) ** 2 + ((z - cz) / r) ** 2
                    wob = .75 + .5 * smooth_noise(x * 2 + y, z * 2 - y, 3, 17)
                    if q <= wob and k.empty(x, y, z):
                        k.set(x, y, z, "oak_leaves" if hash01(x, y, z, 2) < .82 else "dark_oak_leaves")
    for cx, cy, cz, r in cushions:
        k.set(cx, cy - 2, cz, "shroomlight")
    # ivy and bracket fungus on the trunk
    for (x, y, z), st in list(k.blocks.items()):
        if st in ("oak_wood", "dark_oak_wood") and 5 <= y <= 14 and hash01(x, y, z, 5) < .06:
            for dx, dz, f in ((1, 0, "west"), (-1, 0, "east"), (0, 1, "north"), (0, -1, "south")):
                if k.empty(x + dx, y, z + dz) and k.empty(x + dx, y - 1, z + dz):
                    k.set(x + dx, y, z + dz, S("vine", **{f: "true"}))
                    break

    # ---------------------------------------------------------------- centre chests
    # six inside the hollow mouth, six round the upper terrace between the lanes
    for x, z, f in ((1, -3, "south"), (1, 3, "north"), (4, -3, "south"), (4, 3, "north"), (-1, -2, "south"),
                    (-1, 2, "north")):
        k.chest(x, deck, z, f, True)
    for a in (math.pi / 8 * s for s in (1, -1, 5, -5, 3, -3)):
        x, z = pos_at(a, 11.0)
        if k.get(x, 2, z) in ("moss_block", "grass_block", STONE, MOSSY):
            k.set(x, 2, z, "chiseled_stone_bricks")
            k.chest(x, 3, z, outward(a), True)
    hanging_lantern(k, 3, max(y for (x, y, z) in k.blocks if x == 3 and z == 0 and y < 20 and y > deck + 3) - 1, 0)

    # ---------------------------------------------------------------- park oaks in planters with the outer caches
    for a in ring_angles(8, math.pi / 8):
        park_oak(k, a, 32.0)
    # clipped box hedges (low, broken) between lanes on the inner ring
    for x in range(-40, 41):
        for z in range(-40, 41):
            d = math.hypot(x, z)
            off, rel = lane_offset(x, z)
            if off < 5 or not (19 < d < 22):
                continue
            deg = math.degrees(math.atan2(z, x)) % 45
            if 9 < deg < 36 and abs(d - 20.5) < .7:
                k.set(x, 1, z, "azalea_leaves" if deg % 6 > 1 else "flowering_azalea_leaves")
    # Victorian lamps on the lane edges
    for a in ring_angles(8):
        at, _, _ = frame(a, 0)
        for r in (18.5, 38.5):
            at, _, _ = frame(a, r)
            for u in (-4, 4):
                x, z = at(u, 0)
                k.set(x, 1, z, "polished_andesite")
                k.set(x, 2, z, "dark_oak_fence")
                k.set(x, 3, z, "dark_oak_fence")
                k.set(x, 4, z, "iron_bars")
                k.set(x, 5, z, "lantern")
                k.set(x, 6, z, S("dark_oak_trapdoor", half="bottom"))
    return k


def park_oak(k, a, r):
    at, along, outax = frame(a, r)
    # a round stone planter, one block high, with a lawn
    for du in range(-4, 5):
        for dv in range(-4, 5):
            dd = math.hypot(du, dv)
            if dd <= 3.6:
                x, z = at(du, dv)
                k.set(x, 1, z, "stone_bricks" if dd > 2.7 else "grass_block")
                if dd > 2.7 and (du + dv) % 3 == 0:
                    k.set(x, 1, z, "mossy_stone_bricks")
    tx, tz = at(0, 0)
    for y in range(2, 8):
        k.set(tx, y, tz, S("oak_log", axis="y"))
    for (du, dv, y) in ((1, 0, 6), (2, 1, 7), (-1, 1, 7), (0, -2, 7)):
        x, z = at(du, dv)
        k.set(x, y, z, "oak_wood")
    for du in range(-5, 6):
        for dv in range(-5, 6):
            for y in range(7, 11):
                dd = math.hypot(du, dv * 1.0) + abs(y - 8.5) * 1.4
                if dd <= 5.2 and hash01(du, y, dv, int(a * 100)) < .93:
                    x, z = at(du, dv)
                    k.put(x, y, z, "oak_leaves")
    # three caches facing outward against the planter rim
    for du in (-2, 0, 2):
        x, z = at(du, 4)
        k.chest(x, 1, z, outward(a), False)
