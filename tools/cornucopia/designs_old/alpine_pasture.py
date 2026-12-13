"""Alpine Pasture - "The Great Alphorn".

A colossal spruce alphorn lies propped across the pasture: its mouthpiece high in the west on timber trestle
towers, the long bound tube sweeping down to a painted, flaring bell that rests on a fieldstone dais and spills the
best supplies. Gravel cattle tracks, alpine flowers, boulders, young spruces and hay-rack shelters with cow bells
fill the meadow.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (plaza_floor, lane_offset, dais, lamp_post, hanging_lantern, ring_angles, pos_at, outward,
                    inward, patch, frame, catmull)

KEY = "alpine_pasture"
TITLE = "The Great Alphorn - Alpine Pasture"

FIELD_STONE = ["cobblestone", "mossy_cobblestone", "stone", "andesite"]


def build():
    k = Build(KEY, TITLE, field="grass_block", fill="dirt")

    # ---------------------------------------------------------------- plaza: meadow with cattle tracks
    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 12:
            if off > 1.8:
                return "cobblestone" if hash01(x, 0, z) < .5 else "mossy_cobblestone"
            return "gravel" if hash01(x, 1, z) < .75 else "coarse_dirt"
        if abs(d - 40.5) < .9:
            return "cobblestone" if hash01(x, 2, z) < .6 else "gravel"
        if patch(x, z, 9, 5, .78):
            return "podzol" if d > 30 else "grass_block"
        return "grass_block"
    plaza_floor(k, floor)
    for x in range(-45, 46):
        for z in range(-45, 46):
            if k.get(x, 0, z) == "gravel":
                k.set(x, -1, z, "dirt")
    flowers = ["cornflower", "dandelion", "oxeye_daisy", "azure_bluet", "allium", "blue_orchid"]
    for x in range(-44, 45):
        for z in range(-44, 45):
            d = math.hypot(x, z)
            if 13 < d < 44 and k.get(x, 0, z) in ("grass_block", "podzol"):
                if lane_offset(x, z)[0] < 3.3:
                    continue
                v = smooth_noise(x, z, 6, 31)
                h = hash01(x, 3, z, 7)
                if v > .5 and h < .55:
                    k.set(x, 1, z, flowers[int(smooth_noise(x, z, 11, 9) * 6) % 6])
                elif h < .12:
                    k.set(x, 1, z, "short_grass")

    # ---------------------------------------------------------------- fieldstone dais
    def body(x, y, z):
        return FIELD_STONE[int(hash01(x, y, z, 4) * 4)]

    def stairs_here(x, z, tier):
        return lane_offset(x, z)[0] <= 3.0

    dais(k, [(13.4, 1), (10.4, 2)], body, "cobblestone_stairs", stair_where=stairs_here,
         rim_block=lambda x, y, z: "mossy_stone_bricks" if hash01(x, y, z) < .4 else "stone_bricks")
    for x in range(-14, 15):
        for z in range(-14, 15):
            d = math.hypot(x, z)
            if d <= 9.9:
                k.set(x, 2, z, "stone_bricks" if (x + z) % 2 else "polished_andesite")
            elif d <= 12.9 and k.get(x, 1, z) in FIELD_STONE:
                k.set(x, 1, z, "grass_block" if lane_offset(x, z)[0] > 3 else "stone_bricks")

    # ---------------------------------------------------------------- the alphorn
    deck = 3
    # bell resting on the dais facing east, tube rising west to the mouthpiece
    ctrl = [(9.5, 8.6, 0), (6.0, 8.8, 0), (2.5, 9.6, 0), (-4.0, 12.6, 0), (-14.0, 17.8, 0), (-24.0, 23.0, 0),
            (-30.0, 26.0, 0)]
    P, _ = catmull(ctrl, [1] * len(ctrl), per=40)
    # radius by distance from the bell end: a wide exponential flare
    seg = np.linalg.norm(np.diff(P, axis=0), axis=1)
    arc = np.concatenate([[0], np.cumsum(seg)])
    R = 1.3 + 4.6 * np.exp(-arc / 3.0) - .25 * (arc / arc[-1])
    L = arc[-1]

    def horn(t, theta, depth, pos):
        x, y, z = pos
        if y < deck:
            return None
        s = t * L                    # distance from the bell rim
        if s < .45:
            return "dark_oak_planks"   # the rim
        if s < 5.0:
            # the painted bell: inside pale, outside a red band with white flowers
            if depth > .55:
                return "stripped_birch_wood"
            band = int((theta + math.pi) / (2 * math.pi) * 20)
            if 1.2 < s < 3.0:
                return "white_concrete" if band % 4 == 0 else "red_concrete"
            return "stripped_oak_wood"
        if (s % 3.4) < .75:
            return "spruce_wood"        # bark bindings
        if s > L - 2.2:
            return "birch_planks" if s < L - .8 else "dark_oak_planks"   # mouthpiece
        return "stripped_oak_wood"
    k.sweep(P, R, horn, thickness=1.1)
    # a stone cradle under the bell
    for x in range(2, 9):
        for z in range(-3, 4):
            if abs(z) == 3 or x in (2, 8):
                k.set(x, deck, z, "stone_brick_wall" if abs(z) == 3 and x not in (2, 8) else "chiseled_stone_bricks")
    # trestle towers carrying the tube
    for tx in (-11.0, -22.0):
        i = int(np.argmin(np.abs(P[:, 0] - tx)))
        ty = P[i][1] - R[i] - .6
        trestle(k, round(tx), ty, 1)

    # ---------------------------------------------------------------- centre chests
    for x, z, f in ((6, -2, "south"), (6, 2, "north"), (4, -2, "south"), (4, 2, "north")):
        k.chest(x, deck, z, f, True)
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 8.0)
        if x > 1 and abs(z) <= 4:
            continue
        k.chest(x, deck, z, outward(a), True)
    for a in (math.radians(68), math.radians(-68), math.radians(112), math.radians(-112)):
        if len(k.centre_chests) < 12:
            x, z = pos_at(a, 5.0)
            k.chest(x, deck, z, outward(a), True)
    for x in (-3, 3):
        tops = [y for (px, y, pz) in k.blocks if px == x and pz == 0 and y > deck + 4]
        if tops:
            hanging_lantern(k, x, min(tops) - 1, 0, chain="iron_chain", drop=1)

    # ---------------------------------------------------------------- hay racks with the outer caches
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        hay_rack(k, a, 31.0)
    # boulders and young spruces as cover between the lanes
    for a in ring_angles(8, math.pi / 8):
        for da, r in ((-.22, 21.5), (.2, 24.0)):
            x, z = pos_at(a + da, r)
            boulder(k, x, z, 1.8 + hash01(x, 0, z) * 1.2)
        for da, r in ((-.12, 38.0), (.14, 37.0)):
            x, z = pos_at(a + da, r)
            spruce(k, x, z, 6 + int(hash01(x, 1, z) * 3))
    for a in ring_angles(8):
        at, _, _ = frame(a, 15.5)
        for u in (-4, 4):
            x, z = at(u, 0)
            lamp_post(k, x, z, 1, "spruce_fence", 2, S("spruce_trapdoor", half="bottom"), S("lantern"),
                      foot="mossy_cobblestone")
    return k


def trestle(k, x0, top, y0):
    """An A-frame timber trestle: a splayed leg each side, one cross brace, a cradle beam and a shingle cap."""
    top = int(math.floor(top))
    for side in (-1, 1):
        for y in range(y0, top + 1):
            t = (y - y0) / max(1, top - y0)
            z = side * round(5.5 * (1 - t) + 1.5)
            k.set(x0, y, z, S("spruce_log", axis="y"))
        mid = y0 + (top - y0) // 2
    zl = round(5.5 * (1 - (mid - y0) / max(1, top - y0)) + 1.5)
    for z in range(-zl, zl + 1):
        k.set(x0, mid, z, S("stripped_spruce_log", axis="z"))
    for z in range(-3, 4):
        k.set(x0, top, z, S("spruce_log", axis="z"))
    for z in (-3, 3):
        k.set(x0, top + 1, z, "spruce_fence")
    # a stone footing under each leg
    for side in (-1, 1):
        k.set(x0, y0 - 1 if y0 > 1 else 0, side * 7, "mossy_cobblestone")


def hay_rack(k, a, r):
    at, along, outax = frame(a, r)
    # a little open shelter: four posts and a steep spruce-shingle A-roof running along the ring
    for u in (-3, 3):
        for v in (-2, 2):
            x, z = at(u, v)
            k.set(x, 1, z, "mossy_cobblestone")
            for y in (2, 3):
                k.set(x, y, z, S("spruce_log", axis="y"))
    for u in range(-4, 5):
        for v in range(-3, 4):
            x, z = at(u, v)
            y = 4 + (3 - abs(v)) // 1 - 0
            y = 7 - abs(v) if abs(v) > 0 else 7
            f_in = facing_from(*_vec(a, 0, -1 if v > 0 else 1))
            if v == 0:
                k.set(x, 7, z, S("spruce_slab", type="bottom") if abs(u) < 4 else "spruce_planks")
            else:
                k.set(x, 7 - abs(v), z, S("spruce_stairs", facing=f_in))
                k.auto_stairs.discard((x, 7 - abs(v), z))
    # gable boards and a hay loft under the ridge
    for u in (-4, 4):
        for v in range(-2, 3):
            x, z = at(u, v)
            for y in range(4, 7 - abs(v)):
                k.set(x, y, z, "spruce_planks")
    for u in range(-3, 4):
        for v in (-1, 0, 1):
            x, z = at(u, v)
            k.set(x, 5, z, S("hay_block", axis=along))
    # three caches, a bell on a post, a water trough
    for u in (-2, 0, 2):
        x, z = at(u, 1)
        k.chest(x, 1, z, outward(a), False)
    x, z = at(0, -1)
    k.set(x, 4, z, S("bell", attachment="ceiling", facing=outward(a)))
    x, z = at(-2, -1)
    k.set(x, 1, z, "cauldron")


def _vec(a, u, v):
    ca, sa = math.cos(a), math.sin(a)
    return -u * sa + v * ca, u * ca + v * sa


def boulder(k, cx, cz, r):
    for x in range(int(cx - r) - 1, int(cx + r) + 2):
        for z in range(int(cz - r) - 1, int(cz + r) + 2):
            for y in range(1, int(r * 1.2) + 2):
                q = ((x - cx) / r) ** 2 + ((y - .3) / (r * .9)) ** 2 + ((z - cz) / (r * .85)) ** 2
                if q <= 1 + .25 * (smooth_noise(x * 3, z * 3 + y * 5, 2, 4) - .5):
                    k.set(x, y, z, "mossy_cobblestone" if y >= r * .9 and hash01(x, y, z) < .6 else
                          ("andesite" if hash01(x, y, z, 1) < .5 else "stone"))


def spruce(k, cx, cz, h):
    for y in range(1, h + 1):
        k.set(cx, y, cz, S("spruce_log", axis="y"))
    for y in range(3, h + 2):
        rr = max(0, (h + 1 - y) * .45) + (.6 if y % 2 else 0)
        for x in range(cx - 3, cx + 4):
            for z in range(cz - 3, cz + 4):
                if (x, z) != (cx, cz) or y > h:
                    if math.hypot(x - cx, z - cz) <= rr:
                        k.put(x, y, z, "spruce_leaves")
    k.put(cx, h + 2, cz, "spruce_leaves")
