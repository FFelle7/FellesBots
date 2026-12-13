"""Salt Pan - "The Halite Horn".

On a white crust split by dark mud cracks, a round stepped salt-works rises in evaporation terraces walled with mud
brick, each pan crusted white. On its crown lies a horn of rose and white halite, grown in stepped cubic crystals,
its mouth heaped with salt. Clusters of cubic salt crystals give cover; mud-brick salt-workers' sheds hold the outer
caches.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (hang, plaza_floor, lane_offset, dais, lamp_post, ring_angles, pos_at, outward, inward, patch,
                    frame, catmull)

KEY = "salt_pan"
TITLE = "The Halite Horn - Salt Pan"

SALT = ["calcite", "white_concrete", "calcite", "smooth_quartz"]


def voronoi_crack(x, z, cell=7.0):
    """Distance to the nearest edge of a jittered grid of cells - mud cracks where it is small."""
    gx, gz = math.floor(x / cell), math.floor(z / cell)
    best = [1e9, 1e9]
    for i in range(gx - 1, gx + 2):
        for j in range(gz - 1, gz + 2):
            px = (i + hash01(i, 0, j, 1)) * cell
            pz = (j + hash01(i, 0, j, 2)) * cell
            d = math.hypot(x - px, z - pz)
            if d < best[0]:
                best = [d, best[0]]
            elif d < best[1]:
                best[1] = d
    return best[1] - best[0]


def build():
    k = Build(KEY, TITLE, field="calcite", fill="sandstone", subsoil="sandstone")

    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 14:
            return "mud_bricks" if off > 1.9 else ("smooth_sandstone" if hash01(x, 0, z) < .85 else "sandstone")
        if voronoi_crack(x, z, 12.0) < .55:
            return "packed_mud"
        return "calcite" if smooth_noise(x, z, 6, 3) < .75 else "smooth_sandstone"
    plaza_floor(k, floor)

    # ---------------------------------------------------------------- stepped salt-works
    def body(x, y, z):
        return "mud_bricks"

    dais(k, [(16.0, 1), (13.0, 2), (10.0, 3)], body, "mud_brick_stairs",
         stair_where=lambda x, z, t: lane_offset(x, z)[0] <= 3.0,
         rim_block=lambda x, y, z: "mud_bricks")
    # each terrace is divided into salt pans: white crust inside a mud-brick kerb
    for x in range(-17, 18):
        for z in range(-17, 18):
            d = math.hypot(x, z)
            a = math.atan2(z, x)
            for y, lo, hi in ((1, 13.0, 16.0), (2, 10.0, 13.0), (3, 0.0, 10.0)):
                if lo < d <= hi - .6 and k.get(x, y, z) == "mud_bricks":
                    seg = (a / (2 * math.pi) * 24) % 1
                    kerb = seg < .1 or abs(d - lo) < .6
                    if lane_offset(x, z)[0] <= 3.0:
                        k.set(x, y, z, "smooth_sandstone")
                    elif kerb:
                        k.set(x, y, z, "packed_mud")
                    else:
                        k.set(x, y, z, SALT[int(hash01(x, y, z) * 4)])
    deck = 4
    for x in range(-10, 11):
        for z in range(-10, 11):
            if math.hypot(x, z) <= 9.4:
                k.set(x, 3, z, "smooth_quartz" if (x + z) % 2 else "calcite")

    # ---------------------------------------------------------------- the halite horn: grown in 2-block cubes
    ctrl = [(7.0, 8.0, 0), (2.0, 8.5, 0), (-3.5, 10.5, 0), (-7.0, 14.5, 0), (-6.5, 19.5, 0), (-2.5, 21.5, 0),
            (0.5, 19.5, 0)]
    rad = [4.2, 3.9, 3.3, 2.6, 1.9, 1.3, .8]
    P, R = catmull(ctrl, rad, per=30)
    tmp = Build("tmp", "tmp")

    def mark(t, theta, depth, pos):
        return "x"
    tmp.sweep(P, R, mark, thickness=1.5)
    cubes = {}
    for (x, y, z) in tmp.blocks:
        cubes.setdefault((x // 2, y // 2, z // 2), 0)
        cubes[(x // 2, y // 2, z // 2)] += 1
    for (cx, cy, cz), n in cubes.items():
        if n < 2:
            continue
        h = hash01(cx, cy, cz, 7)
        st = ("pink_stained_glass" if h < .18 else "pink_concrete" if h < .32 else "white_stained_glass" if h < .45
              else "calcite" if h < .7 else "white_concrete" if h < .85 else "smooth_quartz")
        for dx in (0, 1):
            for dy in (0, 1):
                for dz in (0, 1):
                    p = (cx * 2 + dx, cy * 2 + dy, cz * 2 + dz)
                    if p[1] < deck:
                        continue
                    # hollow inside: keep only cube cells that sit on the original shell
                    if p in tmp.blocks or (dx + dy + dz) % 2 == 0:
                        k.set(*p, st)
    # clear the mouth so the hollow is walkable, and heap salt at the lip
    for x in range(3, 12):
        for z in range(-3, 4):
            for y in range(deck, deck + 3):
                if abs(z) <= 2:
                    k.clear(x, y, z)
    for x, z in ((8, -2), (8, 2), (9, 0), (7, -3), (7, 3)):
        k.set(x, deck, z, "white_concrete_powder")
    k.set(9, deck + 1, 0, "pink_concrete_powder")
    for x in (0, 4):
        hang(k, x, 0, deck + 3, reach=10)

    # ---------------------------------------------------------------- centre chests
    for x, z, f in ((6, -2, "south"), (6, 2, "north"), (2, -2, "south"), (2, 2, "north")):
        k.chest(x, deck, z, f, True)
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 11.5)
        k.chest(x, 3, z, outward(a), True)

    # ---------------------------------------------------------------- crystal clusters and salt sheds
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        shed(k, a, 31.5)
        for da, r in ((-.22, 22.0), (.24, 24.5)):
            x, z = pos_at(a + da, r)
            crystals(k, x, z, i)
    for a in ring_angles(8):
        at, _, _ = frame(a, 18.0)
        for u in (-4, 4):
            x, z = at(u, 0)
            lamp_post(k, x, z, 1, "mud_brick_wall", 2, None, "lantern", foot="packed_mud")
    return k


def crystals(k, cx, cz, seed):
    """A cluster of cubic salt crystals, 1-3 blocks, stacked and offset."""
    for j in range(6):
        dx = int((hash01(seed, j, 1) - .5) * 5)
        dz = int((hash01(seed, j, 2) - .5) * 5)
        s = 1 + int(hash01(seed, j, 3) * 2.5)
        y0 = 1 + (int(hash01(seed, j, 4) * 2) if s == 1 else 0)
        st = "pink_concrete" if j % 3 == 0 else ("calcite" if j % 2 else "white_concrete")
        for x in range(s):
            for y in range(s):
                for z in range(s):
                    k.set(cx + dx + x, y0 + y, cz + dz + z, st)
        for yy in range(1, y0):
            k.put(cx + dx, yy, cz + dz, "calcite")


def shed(k, a, r):
    at, along, outax = frame(a, r)
    for u in range(-4, 5):
        for v in range(-2, 3):
            x, z = at(u, v)
            if v == -2 or abs(u) == 4:
                for y in range(1, 4):
                    k.set(x, y, z, "mud_bricks" if hash01(x, y, z) < .8 else "packed_mud")
            k.set(x, 4, z, S("mud_brick_slab", type="bottom") if abs(u) < 4 and v > -2 else "mud_bricks")
    for u in (-2, 0, 2):
        x, z = at(u, -1)
        k.chest(x, 1, z, outward(a), False)
    for u in (-3, 3):
        x, z = at(u, 1)
        k.set(x, 1, z, "white_concrete_powder" if u < 0 else "calcite")
    x, z = at(0, 1)
    hang(k, x, z, 3, reach=2)
