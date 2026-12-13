"""White Coast - "The Foghorn Lighthouse".

A white island terrace in the Cycladic manner - whitewashed cubes, blue domes, blue doors - with a red-and-white
lighthouse at its heart. From the lighthouse base a giant foghorn trumpet, striped like the tower and rimmed in
brass, sweeps out and opens east over the terrace, its mouth full of salvage. Blue-domed chapels and boat sheds hold
the outer caches; white walls and sea-washed rocks give cover.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (hang, plaza_floor, lane_offset, dais, lamp_post, ring_angles, pos_at, outward, inward, patch,
                    frame, catmull)

KEY = "white_coast"
TITLE = "The Foghorn Lighthouse - White Coast"

WHITE = "white_concrete"
BLUE = "blue_concrete"
SKY = "light_blue_concrete"


def build():
    k = Build(KEY, TITLE, field="sand", fill="sandstone", subsoil="sandstone")

    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 13:
            # white pebble mosaic paths with a blue wave line
            if abs(off - 1.3) < .35 and (round(d) % 4) < 2:
                return SKY
            return "smooth_quartz" if off < 2.0 else "calcite"
        if abs(d - 41.5) <= .8:
            return "smooth_quartz"
        if d > 42.5:
            return "sand"
        n = smooth_noise(x, z, 6, 2)
        return "smooth_sandstone" if n > .55 else ("sandstone" if n > .3 else "calcite")
    plaza_floor(k, floor)

    # ---------------------------------------------------------------- whitewashed terraces
    dais(k, [(14.5, 1), (11.5, 2)], lambda x, y, z: WHITE, "quartz_stairs",
         stair_where=lambda x, z, t: lane_offset(x, z)[0] <= 3.0,
         rim_block=lambda x, y, z: SKY if (x + z) % 2 else WHITE)
    for x in range(-15, 16):
        for z in range(-15, 16):
            d = math.hypot(x, z)
            if d <= 11.0:
                k.set(x, 2, z, "smooth_quartz" if (x + z) % 2 else "calcite")
            elif d <= 14.0 and k.get(x, 1, z) == WHITE:
                k.set(x, 1, z, "smooth_quartz")
    deck = 3

    # ---------------------------------------------------------------- the lighthouse (west of centre)
    lx, lz = -5, 0
    H = 30
    for y in range(deck, deck + H):
        r = 3.6 - (y - deck) * .045
        for x in range(lx - 4, lx + 5):
            for z in range(lz - 4, lz + 5):
                d = math.hypot(x - lx, z - lz)
                if r - 1.1 < d <= r:
                    band = ((y - deck) // 4) % 2
                    k.set(x, y, z, "red_concrete" if band else WHITE)
    # door on the east, small windows
    for y in range(deck, deck + 3):
        k.clear(lx + 3, y, lz)
    for y in (deck + 9, deck + 17):
        k.clear(lx, y, lz + 3)
        k.clear(lx, y, lz - 3)
    top = deck + H
    for x in range(lx - 4, lx + 5):
        for z in range(lz - 4, lz + 5):
            d = math.hypot(x - lx, z - lz)
            if d <= 3.6:
                k.set(x, top, z, "smooth_quartz")
            if 3.0 < d <= 3.9:
                k.set(x, top + 1, z, "iron_bars")
            if d <= 2.2:
                for y in range(top + 1, top + 4):
                    k.set(x, y, z, "glass" if d > 1.2 else ("sea_lantern" if y == top + 2 else "glass"))
            if d <= 2.6:
                k.set(x, top + 4, z, S("dark_oak_slab", type="bottom") if d > 1.5 else "red_concrete")
    k.set(lx, top + 5, lz, "red_concrete")
    k.set(lx, top + 6, lz, "lightning_rod")

    # ---------------------------------------------------------------- the foghorn
    ctrl = [(lx + 1.0, deck + 16.0, 0.0), (lx + 4.0, deck + 15.5, 0.0), (lx + 7.5, deck + 12.0, 0.0),
            (lx + 10.0, deck + 7.5, 0.0), (lx + 13.5, deck + 4.6, 0.0)]
    P, _ = catmull(ctrl, [1] * len(ctrl), per=40)
    seg = np.linalg.norm(np.diff(P, axis=0), axis=1)
    arc = np.concatenate([[0], np.cumsum(seg)])
    L = arc[-1]
    R = .9 + 3.4 * (arc / L) ** 3.2

    def fog(t, theta, depth, pos):
        x, y, z = pos
        if y < deck:
            return None
        s = t * L
        if t > .985:
            return "gold_block"
        if depth > .7:
            return "red_terracotta" if t > .7 else WHITE
        return "red_concrete" if int(s / 2.2) % 2 else WHITE
    k.sweep(P, R, fog, thickness=1.0)
    # a brass collar where it leaves the tower, and a cradle under the bell
    for z in (-1, 0, 1):
        for y in (deck + 15, deck + 16, deck + 17):
            k.set(lx + 3, y, z, "waxed_cut_copper")
    for x in (lx + 12, lx + 13):
        for z in (-3, 3):
            k.set(x, deck, z, "polished_diorite")
            k.set(x, deck + 1, z, "diorite_wall")

    # ---------------------------------------------------------------- centre chests: salvage under the bell
    for x, z, f in ((8, -2, "south"), (8, 2, "north"), (6, -2, "south"), (6, 2, "north")):
        k.chest(x, deck, z, f, True)
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 9.5)
        if math.hypot(x - lx, z - lz) < 5:
            x, z = pos_at(a, 10.5)
        k.chest(x, deck, z, outward(a), True)
    for x, z in ((2, -5), (2, 5), (-1, -6), (-1, 6)):
        k.set(x, deck, z, S("decorated_pot", facing="east"))
    for x, z in ((4, 0), (9, 0)):
        hang(k, x, z, deck + 3, reach=12)

    # ---------------------------------------------------------------- chapels, sheds, white walls, rocks
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        chapel(k, a, 31.5) if i % 2 == 0 else boat_shed(k, a, 31.5)
        for da, r in ((-.24, 22.0),):
            x, z = pos_at(a + da, r)
            white_wall(k, a + da, r)
        x, z = pos_at(a + .25, 24.0)
        rock(k, x, z)
    for a in ring_angles(8):
        at, _, _ = frame(a, 16.0)
        for u in (-4, 4):
            x, z = at(u, 0)
            lamp_post(k, x, z, 1, "quartz_pillar", 2, S("blue_concrete"), S("lantern"), foot="smooth_quartz")
    return k


def chapel(k, a, r):
    """A whitewashed chapel with a blue dome, a blue door and a little bell gable; open on the outer side."""
    at, along, outax = frame(a, r)
    for u in range(-3, 4):
        for v in range(-3, 3):
            x, z = at(u, v)
            wall = abs(u) == 3 or v == -3
            for y in range(1, 5):
                if wall:
                    k.set(x, y, z, WHITE)
            k.set(x, 5, z, WHITE)
    cx, cz = at(0, -1)
    for x in range(cx - 3, cx + 4):
        for z in range(cz - 3, cz + 4):
            for y in range(6, 10):
                q = ((x - cx) / 2.8) ** 2 + ((y - 5.5) / 3.6) ** 2 + ((z - cz) / 2.8) ** 2
                if q <= 1:
                    k.set(x, y, z, BLUE if q > .45 else WHITE)
    k.set(cx, 10, cz, "white_concrete")
    k.set(cx, 11, cz, "lightning_rod")
    # bell gable on the back wall
    x, z = at(0, -3)
    k.set(x, 6, z, WHITE)
    k.set(x, 7, z, WHITE)
    for u in (-1, 1):
        xx, zz = at(u, -3)
        k.set(xx, 6, zz, WHITE)
    for u in (-2, 0, 2):
        x, z = at(u, -2)
        k.chest(x, 1, z, outward(a), False)
    x, z = at(0, 0)
    hang(k, x, z, 3, reach=3)


def boat_shed(k, a, r):
    at, along, outax = frame(a, r)
    for u in range(-4, 5):
        for v in range(-2, 3):
            x, z = at(u, v)
            if v == -2 or abs(u) == 4:
                for y in range(1, 4):
                    k.set(x, y, z, WHITE)
            k.set(x, 4, z, SKY if abs(u) < 4 and v > -2 else WHITE)
    for u in (-2, 0, 2):
        x, z = at(u, -1)
        k.chest(x, 1, z, outward(a), False)
    for u in (-3, 3):
        x, z = at(u, 1)
        k.set(x, 1, z, S("barrel", facing="up"))
    x, z = at(0, 1)
    hang(k, x, z, 3, reach=2)


def white_wall(k, a, r):
    at, along, outax = frame(a, r)
    for u in range(-3, 4):
        x, z = at(u, 0)
        h = 2 if abs(u) < 3 else 1
        for y in range(1, h + 1):
            k.set(x, y, z, WHITE)
        k.set(x, h + 1, z, S("smooth_quartz_slab", type="bottom") if abs(u) < 3 else S(SKY))


def rock(k, cx, cz):
    for x in range(cx - 3, cx + 4):
        for z in range(cz - 3, cz + 4):
            for y in range(1, 4):
                q = ((x - cx) / 2.6) ** 2 + ((y - .4) / 2.2) ** 2 + ((z - cz) / 2.0) ** 2
                if q <= 1 + .3 * (smooth_noise(x * 3, z * 3 + y, 2, 3) - .5):
                    k.set(x, y, z, "diorite" if hash01(x, y, z) < .6 else "calcite")
