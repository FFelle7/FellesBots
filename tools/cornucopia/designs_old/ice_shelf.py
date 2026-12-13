"""Ice Shelf - "The Glacier Horn".

A horn of glacier ice - packed ice banded with blue ice, ridged with crystal blades - lies on terraced ice risers
under a fan of frozen spires. The terraces are capped with snow so no one skates; blue ice and glass stay in the
walls and the sculpture. Ice-spike pinnacles give cover between the lanes and snow-block igloos hold the outer caches.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (hang, plaza_floor, lane_offset, dais, lamp_post, hanging_lantern, ring_angles, pos_at, outward,
                    inward, patch, frame, catmull, poly_dist)

KEY = "ice_shelf"
TITLE = "The Glacier Horn - Ice Shelf"


def build():
    k = Build(KEY, TITLE, field="snow_block", fill="packed_ice", subsoil="packed_ice")

    # ---------------------------------------------------------------- plaza: snow with frozen crack lines
    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 13:
            return "polished_diorite" if off > 1.9 else ("snow_block" if hash01(x, 0, z) < .6 else "white_concrete")
        crack = abs(smooth_noise(x, z, 11, 2) - .5) < .018
        if crack and d > 14:
            return "light_blue_concrete"
        if abs(d - 40.5) <= .8:
            return "polished_diorite"
        return "snow_block"
    plaza_floor(k, floor)

    # ---------------------------------------------------------------- terraced ice risers, snow-capped
    def body(x, y, z):
        return "packed_ice" if hash01(x, y, z) < .8 else "blue_ice"

    def snowcap(x, y, z):
        return "snow_block"

    dais(k, [(15.0, 1), (12.0, 2), (9.0, 3)], body, "diorite_stairs",
         stair_where=lambda x, z, t: lane_offset(x, z)[0] <= 3.0,
         rim_block=lambda x, y, z: "snow_block")
    for x in range(-16, 17):
        for z in range(-16, 17):
            for y in (1, 2, 3):
                if k.get(x, y, z) in ("packed_ice", "blue_ice") and k.empty(x, y + 1, z):
                    k.set(x, y, z, "snow_block")
    # the risers show their blue ice faces
    for x in range(-16, 17):
        for z in range(-16, 17):
            d = math.hypot(x, z)
            for y, r in ((1, 15.0), (2, 12.0), (3, 9.0)):
                if r - .5 < d <= r + .5 and k.get(x, y, z) == "snow_block" and lane_offset(x, z)[0] > 3.0:
                    k.set(x, y - 1 if y > 1 else 0, z, "blue_ice" if y > 1 else k.get(x, 0, z))
    deck = 4

    # ---------------------------------------------------------------- the glacier horn
    ctrl = [(8.0, 9.0, 0), (3.0, 9.5, 0), (-3.0, 11.0, .5), (-8.0, 14.0, 1.0), (-10.0, 19.0, 1.5),
            (-7.5, 23.5, 2.0), (-3.5, 24.5, 1.5), (-1.5, 22.0, 1.0)]
    rad = [5.0, 4.6, 3.9, 3.0, 2.3, 1.6, 1.0, .6]
    P, R = catmull(ctrl, rad, per=30)

    def ice(t, theta, depth, pos):
        x, y, z = pos
        if y < deck:
            return None
        if t > .97:
            return "blue_ice"
        band = (t * 12 + theta / (2 * math.pi)) % 1
        if band < .16:
            return "blue_ice"
        if depth > .8:
            return "light_blue_stained_glass"
        return "packed_ice" if smooth_noise(x * 2, y * 2 + z, 3, 7) < .7 else "ice"
    k.sweep(P, R, ice, thickness=1.4)
    # crystal blades along the top ridge and flanks
    n = len(P)
    for i in range(0, n, 14):
        t = i / (n - 1)
        if t > .9:
            continue
        p = P[i]
        for ang, L in ((math.pi / 2, 3.5), (math.pi / 2 + .9, 2.5), (math.pi / 2 - .9, 2.5)):
            d = np.array([0, math.sin(ang), math.cos(ang)])
            base = p + d * R[i]
            L2 = L * (1 - t * .6)
            for s in np.linspace(0, L2, int(L2 * 3) + 2):
                q = base + d * s + np.array([-.25 * s, 0, 0])
                st = "light_blue_stained_glass" if s > L2 * .6 else "blue_ice"
                k.set(round(q[0]), round(q[1]), round(q[2]), st)
    # a frozen spill from the mouth: ice blocks and sea lanterns glowing inside
    for x, z in ((10, -2), (10, 2), (11, 0), (12, -1), (12, 1)):
        k.set(x, deck, z, "packed_ice")
    for x, z in ((4, 0), (-2, 0)):
        k.set(x, 3, z, "sea_lantern")
    hang(k, 2, 0, deck + 4, kind="soul_lantern", reach=12)
    hang(k, -3, 0, deck + 5, kind="soul_lantern", reach=12)

    # ---------------------------------------------------------------- centre chests
    for x, z, f in ((5, -3, "south"), (5, 3, "north"), (1, -3, "south"), (1, 3, "north")):
        k.chest(x, deck, z, f, True)
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 10.5)
        k.set(x, 2, z, "snow_block")
        k.chest(x, 3, z, outward(a), True)

    # ---------------------------------------------------------------- spires, igloos, lamps
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        igloo(k, a, 31.5)
        for da, r, h in ((-.23, 21.5, 9), (.25, 23.5, 12)):
            x, z = pos_at(a + da, r)
            spike(k, x, z, h + int(hash01(x, 0, z) * 5))
    for a in ring_angles(8):
        at, _, _ = frame(a, 16.5)
        for u in (-4, 4):
            x, z = at(u, 0)
            k.set(x, 1, z, "packed_ice")
            k.set(x, 2, z, "diorite_wall")
            k.set(x, 3, z, "sea_lantern")
            k.set(x, 4, z, S("snow", layers=3))
    return k


def spike(k, cx, cz, h):
    """An ice spike: a packed-ice pinnacle with a tapering square-ish section."""
    for y in range(1, h + 1):
        r = 1.8 * (1 - y / (h + 1)) ** .8 + .2
        for x in range(cx - 2, cx + 3):
            for z in range(cz - 2, cz + 3):
                if abs(x - cx) + abs(z - cz) * .9 <= r * 1.4 and math.hypot(x - cx, z - cz) <= r + .3:
                    k.set(x, y, z, "packed_ice" if hash01(x, y, z) < .8 else "blue_ice")


def igloo(k, a, r):
    at, along, outax = frame(a, r)
    cx, cz = at(0, -1)
    for x in range(cx - 5, cx + 6):
        for z in range(cz - 5, cz + 6):
            d = math.hypot(x - cx, z - cz)
            for y in range(1, 6):
                rr = 4.4 * math.sqrt(max(0, 1 - ((y - 1) / 4.4) ** 2))
                if rr - 1.0 < d <= rr:
                    k.set(x, y, z, "snow_block" if (y + int(math.atan2(z - cz, x - cx) * 4)) % 3 else "white_concrete")
    # a wide arched doorway toward the outside
    for u in range(-1, 2):
        for v in range(0, 6):
            x, z = at(u, v - 1)
            for y in (1, 2):
                k.clear(x, y, z)
            if u == 0:
                k.clear(x, 3, z)
    x, z = at(0, -5)
    k.set(x, 2, z, "ice")
    for u in (-2, 0, 2):
        x, z = at(u, -2)
        k.chest(x, 1, z, outward(a), False)
    x, z = at(0, -1)
    hang(k, x, z, 3, kind="lantern", reach=4)
