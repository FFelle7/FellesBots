"""Goldgrass - "The Kudu Granary".

A round thatched granary pavilion on a stepped mud-brick dais, framed by two colossal spiral kudu horns that rise
from the dais and lean in over it, their pale tips almost touching above the thatch. Terracotta zigzag bands run
round the risers. Out on the golden grass, umbrella acacias shade the outer caches and termite mounds give cover.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (plaza_floor, lane_offset, dais, lamp_post, hanging_lantern, ring_angles, pos_at, outward,
                    inward, patch, frame, cone_roof)

KEY = "goldgrass"
TITLE = "The Kudu Granary - Goldgrass"

MUD = "packed_mud"
BRICK = "mud_bricks"
ZIG = ["orange_terracotta", "white_terracotta", "brown_terracotta"]


def build():
    k = Build(KEY, TITLE, field="grass_block", fill="dirt")

    # ---------------------------------------------------------------- plaza
    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 13:
            if off > 1.8:
                return "coarse_dirt" if hash01(x, 0, z) < .5 else MUD
            return MUD if (x + 2 * z) % 9 else BRICK
        if abs(d - 22) < 1.1:
            return "coarse_dirt"
        if abs(d - 42) < 1.2:
            return MUD if abs(d - 42) < .6 else "coarse_dirt"
        if patch(x, z, 8, 7, .74):
            return "coarse_dirt"
        return "grass_block"
    plaza_floor(k, floor)
    for x in range(-44, 45):
        for z in range(-44, 45):
            d = math.hypot(x, z)
            if 14 < d < 44 and k.get(x, 0, z) == "grass_block":
                off, rel = lane_offset(x, z)
                if off < 3.4:
                    continue
                h = hash01(x, 1, z, 6)
                if smooth_noise(x, z, 6, 2) > .45 and h < .5:
                    k.set(x, 1, z, "short_dry_grass" if h < .3 else "tall_dry_grass")
                elif h < .04:
                    k.set(x, 1, z, "short_grass")

    # ---------------------------------------------------------------- the dais
    def body(x, y, z):
        return BRICK

    def stairs_here(x, z, tier):
        off, rel = lane_offset(x, z)
        return off <= 3.0

    def rim(x, y, z):
        # a zigzag band of terracotta round each riser
        d, a = math.hypot(x, z), math.atan2(z, x)
        step = int((a + math.pi) / (2 * math.pi) * 96)
        return ZIG[(step + y) % 3]

    dais(k, [(14.4, 1), (11.4, 2)], body, "mud_brick_stairs", stair_where=stairs_here, rim_block=rim)
    for x in range(-15, 16):
        for z in range(-15, 16):
            d = math.hypot(x, z)
            if d <= 10.9:
                ring = abs(d - 9.6) < .5
                k.set(x, 2, z, BRICK if ring else ("chiseled_sandstone" if d < 1.2 else MUD))
            elif d <= 13.9 and k.get(x, 1, z) == BRICK:
                k.set(x, 1, z, MUD)

    # ---------------------------------------------------------------- the granary pavilion
    deck = 3
    cols = ring_angles(12, math.pi / 12)
    for a in cols:
        x, z = pos_at(a, 7.4)
        k.set(x, deck, z, "chiseled_sandstone")
        for y in range(deck + 1, deck + 5):
            k.set(x, y, z, S("stripped_acacia_log", axis="y"))
        k.set(x, deck + 5, z, "acacia_wood")
    # ring beam
    for x in range(-9, 10):
        for z in range(-9, 10):
            d = math.hypot(x, z)
            if 6.9 <= d <= 7.9:
                k.set(x, deck + 5, z, "acacia_planks" if k.empty(x, deck + 5, z) else k.get(x, deck + 5, z))
    # thatch cone: hay with a flared skirt, and terracotta crown bands
    def thatch(x, y, z):
        if y == deck + 11:
            return "orange_terracotta"
        return S("hay_block", axis="y")
    cone_roof(k, 0, 0, 10.4, deck + 5, 12, thatch, "bamboo_mosaic_stairs", "bamboo_mosaic_slab", thickness=1,
              profile=1.0)
    # eave skirt one lower all round, ragged like thatch
    for x in range(-11, 12):
        for z in range(-11, 12):
            d = math.hypot(x, z)
            if 9.4 < d <= 10.6 and hash01(x, 0, z, 3) < .8:
                k.set(x, deck + 5, z, S("hay_block", axis="x" if abs(x) > abs(z) else "z"))
    # finial
    for y in range(deck + 16, deck + 19):
        k.set(0, y, 0, S("stripped_acacia_log", axis="y"))
    k.set(0, deck + 19, 0, "acacia_fence")
    k.set(0, deck + 20, 0, "lightning_rod")
    # under the roof: a woven ceiling ring and hanging lanterns
    for a in ring_angles(6, 0):
        x, z = pos_at(a, 4.2)
        hanging_lantern(k, x, deck + 6, z, chain="iron_chain", drop=1)
    # the centre: a stack of grain sacks (hay) and pots around a carved post
    for y in range(deck + 1, deck + 7):
        k.set(0, y, 0, S("stripped_acacia_log", axis="y"))
    for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        k.set(dx, deck + 1, dz, S("hay_block", axis="y"))
    for dx, dz in ((1, 1), (-1, -1), (1, -1), (-1, 1)):
        k.set(dx, deck + 1, dz, S("decorated_pot", facing=facing_from(dx, dz)))

    # ---------------------------------------------------------------- centre chests: a ring under the thatch
    for a in ring_angles(12, 0):
        x, z = pos_at(a, 4.6)
        k.chest(x, deck, z, outward(a), True)

    # ---------------------------------------------------------------- the kudu horns
    for side in (1, -1):
        kudu(k, side)

    # ---------------------------------------------------------------- umbrella acacias over the outer caches
    for a in ring_angles(8, math.pi / 8):
        acacia(k, a, 33.0)
    # termite mounds as hard cover between the lanes, nearer in
    for a in ring_angles(8, math.pi / 8):
        for da, r in ((-.16, 23.5), (.17, 26.0)):
            x, z = pos_at(a + da, r)
            mound(k, x, z, 1 + int(hash01(x, 0, z) * 2))
    # lamp posts along the lane edges at the rim
    for a in ring_angles(8):
        at, _, _ = frame(a, 40)
        for u in (-4, 4):
            x, z = at(u, 0)
            lamp_post(k, x, z, 1, "acacia_fence", 2, None, S("lantern"), foot="chiseled_sandstone")
    return k


def kudu(k, side):
    """A spiral kudu horn rooted on the dais, twisting up and leaning in over the granary."""
    a0 = math.pi / 8 + (0 if side > 0 else math.pi)
    base = np.array([12.0 * math.cos(a0), 1.0, 12.0 * math.sin(a0)])
    apex = np.array([3.2 * math.cos(a0), 27.0, 3.2 * math.sin(a0)])
    n = 400
    t = np.linspace(0, 1, n)
    axis = base[None, :] + (apex - base)[None, :] * t[:, None]
    # bend the axis outward first, then in, so the horn arcs over the roof
    out = np.array([math.cos(a0), 0, math.sin(a0)])
    axis += out[None, :] * (5.5 * np.sin(np.pi * t) ** 1.2)[:, None]
    turns = 2.25
    hr = 3.4 * (1 - t) ** 1.1 + .4
    ang = side * 2 * np.pi * turns * t
    tang = np.array([-math.sin(a0), 0, math.cos(a0)])
    pts = axis + (np.cos(ang) * hr)[:, None] * out[None, :] + (np.sin(ang) * hr)[:, None] * tang[None, :]
    rad = 2.9 * (1 - t) ** .9 + .45

    def mat(tt, theta, depth, pos):
        x, y, z = pos
        if y < 2:
            return None
        keel = abs(math.sin(theta * .5)) < .2
        if tt > .86:
            return "bone_block" if tt > .92 else "calcite"
        ring = (tt * 30) % 1 < .22 and tt < .8
        if keel:
            return "dark_oak_wood"
        if ring:
            return "stripped_dark_oak_wood"
        return "mud" if smooth_noise(x, y + z, 4, 3) < .35 else "brown_terracotta"
    k.sweep(pts, rad, mat, thickness=1.4)
    # root the horn: a mud-brick socket where it meets the dais
    bx, bz = round(pts[0][0]), round(pts[0][2])
    for x in range(bx - 4, bx + 5):
        for z in range(bz - 4, bz + 5):
            if math.hypot(x - bx, z - bz) <= 3.9:
                k.set(x, 2, z, BRICK if math.hypot(x - bx, z - bz) > 3 else "chiseled_sandstone")
                if k.empty(x, 3, z) and math.hypot(x - bx, z - bz) > 3:
                    k.set(x, 3, z, S("mud_brick_slab", type="bottom"))


def acacia(k, a, r):
    at, along, outax = frame(a, r)
    tx, tz = at(0, 0)
    k.set(tx, 0, tz, "coarse_dirt")
    for y in range(1, 6):
        k.set(tx, y, tz, S("acacia_log", axis="y"))
    # the trunk leans outward and forks
    for (u, v, y) in ((0, 1, 6), (0, 2, 7), (-1, -1, 6), (-2, -1, 7)):
        x, z = at(u, v)
        k.set(x, y, z, "acacia_wood")
    for cu, cv, rr in ((0, 2.5, 4.2), (-2.5, -1.5, 3.4)):
        for du in range(-5, 6):
            for dv in range(-5, 6):
                dd = math.hypot(du, dv)
                if dd <= rr + .3:
                    x, z = at(round(cu) + du, round(cv) + dv)
                    y = 8 if dd < rr - 1.2 else 7
                    if k.empty(x, y, z):
                        k.set(x, y, z, "acacia_leaves")
                    if dd < rr - 2.2 and hash01(x, 9, z) < .6:
                        k.set(x, 9, z, "acacia_leaves")
    # three caches under the shade, round a stone hearth ring
    for u in (-2, 0, 2):
        x, z = at(u, -2)
        k.chest(x, 1, z, inward(a), False)
    for u in (-3, 3):
        x, z = at(u, -2)
        k.set(x, 1, z, S("decorated_pot", facing=inward(a)))
    x, z = at(1, 1)
    hanging_lantern(k, x, 6, z, drop=0) if not k.empty(x, 7, z) else None


def mound(k, cx, cz, h):
    """A termite mound: a lumpy, tapering spire of packed mud with a couple of side chimneys."""
    h = h + 2
    for x in range(cx - 3, cx + 4):
        for z in range(cz - 3, cz + 4):
            d = math.hypot(x - cx, z - cz)
            for y in range(1, h + 1):
                r = 2.6 * (1 - (y - 1) / (h + .5)) ** .8 + .35 * math.sin(y * 1.7 + x * .9 + z * 1.3)
                if d <= r:
                    k.set(x, y, z, "red_terracotta" if y == 1 else MUD if hash01(x, y, z) < .7 else BRICK)
    for dx, dz, hh in ((1, 1, 2), (-1, 0, 1)):
        for y in range(h // 2 + 1, h // 2 + 1 + hh):
            k.set(cx + dx * 2, y, cz + dz * 2, MUD)
