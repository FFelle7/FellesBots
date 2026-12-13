"""Shelf Sea - "The Nautilus Lagoon".

A prismarine reef rises from a shallow lagoon - a ring of wadeable water crossed by slab bridges on every lane. On
the reef stands a great nautilus, smooth and cream with flame-brown stripes and a pearly lit mouth opening east over
the treasure. Coral-coloured reef mounds, sea-lantern buoys and driftwood shelters fill the sandy flats around it.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (hang, plaza_floor, lane_offset, dais, lamp_post, ring_angles, pos_at, outward, inward, patch,
                    frame, catmull)

KEY = "shelf_sea"
TITLE = "The Nautilus Lagoon - Shelf Sea"

CORAL = ["pink_terracotta", "magenta_terracotta", "yellow_terracotta", "orange_terracotta", "purple_terracotta",
         "light_blue_terracotta"]


def build():
    k = Build(KEY, TITLE, field="sand", fill="sandstone", subsoil="sandstone")

    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 18:
            return "prismarine_bricks" if off < 1.9 else "dark_prismarine"
        if abs(d - 41.5) <= .8:
            return "prismarine_bricks"
        n = smooth_noise(x, z, 7, 3)
        return "sand" if n < .55 else ("smooth_sandstone" if n < .8 else "gravel")
    plaza_floor(k, floor)
    for x in range(-45, 46):
        for z in range(-45, 46):
            if k.get(x, 0, z) in ("gravel", "sand"):
                k.set(x, -1, z, "sandstone")

    # ---------------------------------------------------------------- the lagoon: a wadeable ring, bridged on the lanes
    for x in range(-19, 20):
        for z in range(-19, 20):
            d = math.hypot(x, z)
            if 13.5 < d <= 17.5:
                if lane_offset(x, z)[0] <= 2.6:
                    k.set(x, 0, z, "prismarine_bricks")
                    k.set(x, -1, z, "prismarine_bricks")
                    continue
                k.set(x, -2, z, "sandstone")
                k.set(x, -1, z, "sand" if hash01(x, 0, z) < .7 else "gravel")
                k.set(x, 0, z, "water")
                if hash01(x, 1, z, 4) < .06:
                    k.set(x, -1, z, "sea_lantern")
            elif 12.5 < d <= 13.5 or 17.5 < d <= 18.5:
                k.set(x, 0, z, "dark_prismarine")
                k.set(x, -1, z, "dark_prismarine")
    # kerbs on the bridges
    for a in ring_angles(8):
        at, along, outax = frame(a, 15.5)
        for u in (-3, 3):
            for v in range(-2, 3):
                x, z = at(u, v)
                k.set(x, 0, z, "dark_prismarine")
                k.set(x, -1, z, "dark_prismarine")
                k.set(x, 1, z, S("prismarine_brick_slab", type="bottom"))

    # ---------------------------------------------------------------- the reef platform
    def body(x, y, z):
        return "prismarine" if hash01(x, y, z) < .6 else "prismarine_bricks"
    dais(k, [(12.5, 1), (9.5, 2)], body, "prismarine_brick_stairs",
         stair_where=lambda x, z, t: lane_offset(x, z)[0] <= 3.0,
         rim_block=lambda x, y, z: CORAL[int(hash01(x, y, z) * 6)] if hash01(x, y, z, 2) < .5 else "dark_prismarine")
    for x in range(-13, 14):
        for z in range(-13, 14):
            d = math.hypot(x, z)
            if d <= 9.0:
                k.set(x, 2, z, "prismarine_bricks" if (x + z) % 3 else "dark_prismarine")
            elif d <= 12.0 and not k.empty(x, 1, z) and lane_offset(x, z)[0] > 3:
                k.set(x, 1, z, "sand" if False else "smooth_sandstone")
    deck = 3

    # ---------------------------------------------------------------- the nautilus (coiled in the y-z plane, opening east)
    C = np.array([-1.0, 16.0, 0.0])
    n = 700
    t = np.linspace(0, 1, n)
    phi = -math.pi / 2 - 2 * math.pi * 1.6 * (1 - t)       # ends at the bottom, heading east: the mouth opens east
    r = 1.0 + 7.4 * (t ** 1.35)
    pts = np.stack([C[0] + r * np.cos(phi), C[1] + r * np.sin(phi), np.zeros(n)], 1)
    rad = .6 + 5.4 * t ** 1.5

    def shell(tt, theta, depth, pos):
        x, y, z = pos
        if y < deck:
            return None
        if depth > .9 and tt > .7:
            return "pearlescent_froglight" if hash01(*pos) < .15 else "smooth_quartz"
        if tt > .985:
            return "smooth_quartz"
        flame = (tt * 30 + .8 * math.sin(theta * 2)) % 1
        if flame < .28 and tt < .9 and math.sin(theta) > -.4:
            return "brown_terracotta" if tt > .4 else "orange_terracotta"
        return "white_terracotta" if smooth_noise(x * 2, y * 2 + z, 3, 6) < .6 else "calcite"
    k.sweep(pts, rad, shell, thickness=1.3, clip=lambda x, y, z: abs(z) <= 6)
    # flatten the shell sides a little (a nautilus is narrow): keep |z| <= 4.5 except the mouth
    for (x, y, z) in list(k.blocks):
        if abs(z) > 5 and y >= deck and x < 6 and k.get(x, y, z) in ("white_terracotta", "calcite", "brown_terracotta",
                                                                      "orange_terracotta"):
            k.clear(x, y, z)
    # walk-in mouth
    mx = round(pts[-1][0])
    for x in range(mx - 6, mx + 4):
        for z in range(-3, 4):
            for y in range(deck, deck + 3):
                if k.get(x, y, z) not in ("air",) and y < deck + 3 and abs(z) <= 3:
                    k.clear(x, y, z)
    hang(k, mx - 2, 0, deck + 3, kind="sea_lantern" if False else "lantern", reach=14)

    # ---------------------------------------------------------------- centre chests
    for x, z, f in ((mx - 4, -2, "south"), (mx - 4, 2, "north"), (mx - 1, -2, "south"), (mx - 1, 2, "north")):
        k.chest(x, deck, z, f, True)
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 10.8)
        k.chest(x, 2, z, outward(a), True)

    # ---------------------------------------------------------------- reef mounds, buoys and driftwood shelters
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        shelter(k, a, 31.0)
        for da, r in ((-.23, 23.0), (.22, 25.0)):
            x, z = pos_at(a + da, r)
            reef(k, x, z, i)
    for a in ring_angles(8):
        at, _, _ = frame(a, 20.5)
        for u in (-4, 4):
            x, z = at(u, 0)
            k.set(x, 1, z, "dark_prismarine")
            k.set(x, 2, z, "prismarine_wall")
            k.set(x, 3, z, "sea_lantern")
    return k


def reef(k, cx, cz, seed):
    for x in range(cx - 3, cx + 4):
        for z in range(cz - 3, cz + 4):
            for y in range(1, 4):
                q = ((x - cx) / 2.8) ** 2 + ((y - .3) / 2.4) ** 2 + ((z - cz) / 2.4) ** 2
                if q <= 1 + .4 * (smooth_noise(x * 3, z * 3 + y * 2, 2, seed) - .5):
                    k.set(x, y, z, CORAL[int(smooth_noise(x * 2, z * 2 + y, 2, seed + 4) * 6) % 6]
                          if q > .5 else "prismarine")
    k.set(cx, 4, cz, "sea_lantern")


def shelter(k, a, r):
    """A driftwood shelter: stripped logs and a slatted roof, nets of chain, three caches."""
    at, along, outax = frame(a, r)
    for u in (-4, 4):
        for v in (-2, 2):
            x, z = at(u, v)
            for y in range(1, 4):
                k.set(x, y, z, S("stripped_birch_log", axis="y") if (u + v) % 4 else S("stripped_oak_log", axis="y"))
    for u in range(-5, 6):
        for v in range(-3, 4):
            x, z = at(u, v)
            if abs(v) <= 2:
                k.set(x, 4, z, S("birch_slab", type="bottom") if u % 2 else S("stripped_birch_log", axis=outax))
    for u in range(-4, 5):
        x, z = at(u, -2)
        if abs(u) < 4:
            k.set(x, 1, z, "barrel" if u % 3 == 0 else S("prismarine_brick_slab", type="bottom"))
    for u in (-2, 0, 2):
        x, z = at(u, 0)
        k.chest(x, 1, z, outward(a), False)
    for u in (-3, 3):
        x, z = at(u, 1)
        hang(k, x, z, 3, kind="lantern", reach=2)
