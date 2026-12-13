"""Sunlit Escarpment - "The Armillary Sundial".

A sun observatory on the warm cliffs: a round granite terrace laid out as a great sundial, its hour lines inlaid in
gold and its gnomon a golden horn that rises along the north-south meridian at the angle of the pole and opens over
the dial. Three great copper armillary rings - horizon, meridian and equator - stand around it. Hour stones ring the
plaza, and copper-roofed sun pergolas shade the outer caches.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (hang, plaza_floor, lane_offset, dais, lamp_post, ring_angles, pos_at, outward, inward, patch,
                    frame, catmull)

KEY = "sunlit_escarpment"
TITLE = "The Armillary Sundial - Sunlit Escarpment"


def build():
    k = Build(KEY, TITLE, field="grass_block", fill="dirt")

    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 15:
            return "smooth_sandstone" if off > 1.9 else ("cut_sandstone" if hash01(x, 0, z) < .8 else "sandstone")
        if abs(d - 25) <= .9:
            return "polished_granite"
        if abs(d - 41.5) <= .8:
            return "terracotta"
        n = smooth_noise(x, z, 8, 9)
        return "coarse_dirt" if n > .7 else "grass_block"
    plaza_floor(k, floor)
    for x in range(-44, 45):
        for z in range(-44, 45):
            d = math.hypot(x, z)
            if 15 < d < 44 and k.get(x, 0, z) == "grass_block" and lane_offset(x, z)[0] > 3:
                h = hash01(x, 1, z, 4)
                if smooth_noise(x, z, 6, 2) > .5 and h < .45:
                    k.set(x, 1, z, "short_dry_grass" if h < .3 else "dandelion")

    # ---------------------------------------------------------------- the dial terrace
    def body(x, y, z):
        return "granite" if hash01(x, y, z) < .6 else "polished_granite"
    dais(k, [(15.5, 1), (12.5, 2)], body, "granite_stairs", stair_where=lambda x, z, t: lane_offset(x, z)[0] <= 3.0,
         rim_block=lambda x, y, z: "cut_sandstone" if (x + z) % 3 else "chiseled_sandstone")
    for x in range(-16, 17):
        for z in range(-16, 17):
            d = math.hypot(x, z)
            if d <= 12.0:
                a = math.atan2(z, x)
                # hour lines every 15 degrees across the southern half of the dial, gold numeral stones at the rim
                hour = abs(((a - math.pi / 2) % (math.pi / 12)) - math.pi / 24)
                on_line = d * math.sin(min(hour, math.pi / 12 - hour)) < .45 and d > 3 and z > -2
                ring = abs(d - 10.8) < .5
                k.set(x, 2, z, "gold_block" if on_line and d > 7.5 else ("smooth_sandstone" if on_line else (
                    "polished_granite" if ring else ("smooth_red_sandstone" if d < 3 else "cut_sandstone" if (x + z) % 2 else "smooth_sandstone"))))
            elif d <= 15.0 and k.get(x, 1, z) in ("granite", "polished_granite"):
                k.set(x, 1, z, "polished_granite")
    deck = 3

    # ---------------------------------------------------------------- the gnomon horn: along the meridian
    # rises from the dial centre toward the north at ~50 degrees, opens back over the dial
    ctrl = [(0.0, 6.0, 5.5), (0.0, 5.2, 2.5), (0.0, 6.5, -1.5), (0.0, 11.5, -6.5), (0.0, 17.5, -10.5),
            (0.0, 23.0, -12.5), (0.0, 26.0, -12.0)]
    rad = [3.0, 2.6, 2.1, 1.6, 1.2, .8, .5]
    P, R = catmull(ctrl, rad, per=30)

    def gold(t, theta, depth, pos):
        x, y, z = pos
        if y < deck:
            return None
        if t < .04:
            return "gold_block"
        if abs((t * 8) % 1 - .5) > .42:
            return "waxed_cut_copper"
        return "gold_block" if math.sin(theta) > -.4 else "raw_gold_block"
    k.sweep(P, R, gold, thickness=1.0)
    # pylon carrying the high end
    for y in range(deck, 21):
        for x in (-4, 4):
            k.set(x, y, -12, "polished_granite" if y % 4 else "chiseled_sandstone")
    for x in range(-4, 5):
        k.set(x, 21, -12, "chiseled_sandstone" if abs(x) == 4 else "polished_granite")
        k.set(x, 22, -12, S("smooth_sandstone_slab", type="bottom") if abs(x) != 0 else "gold_block")
    k.set(0, 27, -12, "lightning_rod")

    # ---------------------------------------------------------------- armillary rings
    ring_r = 13.0
    cy = deck + 7.0
    for i in range(1440):
        a = 2 * math.pi * i / 1440
        # horizon ring: slightly raised, walkable under its arches
        pts = [
            (ring_r * math.cos(a), cy + 0, ring_r * math.sin(a)),                    # horizon
            (0.0 + ring_r * math.sin(a) * 0, cy + ring_r * math.sin(a), ring_r * math.cos(a)),  # meridian (N-S plane)
        ]
        # equator: tilted 50 degrees about the east-west axis
        tilt = math.radians(40)
        ex = ring_r * math.cos(a)
        ey = ring_r * math.sin(a) * math.sin(tilt)
        ez = ring_r * math.sin(a) * math.cos(tilt)
        pts.append((ex, cy + ey, ez))
        for j, (x, y, z) in enumerate(pts):
            p = (round(x), round(y), round(z))
            if p[1] < deck + 3:
                continue
            if j == 0 and lane_offset(p[0], p[2])[0] < 3.2:
                pass
            k.set(*p, ("waxed_exposed_cut_copper", "waxed_cut_copper", "waxed_weathered_cut_copper")[j])
    # granite piers carry the horizon ring where it crosses the diagonals
    for a in ring_angles(4, math.pi / 4):
        x, z = pos_at(a, ring_r)
        for y in range(deck, int(cy)):
            k.set(x, y, z, "chiseled_sandstone" if y == int(cy) - 1 else "polished_granite")

    # ---------------------------------------------------------------- centre chests
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 9.0)
        k.chest(x, deck, z, outward(a), True)
    for a in ring_angles(4, math.pi / 4):
        x, z = pos_at(a, 5.0)
        k.chest(x, deck, z, outward(a), True)

    # ---------------------------------------------------------------- hour stones and sun pergolas
    for i, a in enumerate(ring_angles(12, math.pi / 12)):
        x, z = pos_at(a, 37.0)
        if lane_offset(x, z)[0] < 4:
            continue
        for y in range(1, 5):
            k.set(x, y, z, "chiseled_sandstone" if y == 4 else "cut_sandstone")
        k.set(x, 5, z, "gold_block" if i % 3 == 0 else S("smooth_sandstone_slab", type="bottom"))
    for a in ring_angles(8, math.pi / 8):
        pergola(k, a, 29.5)
    for a in ring_angles(8):
        at, _, _ = frame(a, 18.0)
        for u in (-4, 4):
            x, z = at(u, 0)
            lamp_post(k, x, z, 1, "granite_wall", 2, None, S("copper_lantern"), foot="chiseled_sandstone")
    return k


def pergola(k, a, r):
    at, along, outax = frame(a, r)
    for u in (-4, 0, 4):
        for v in (-2, 2):
            x, z = at(u, v)
            k.set(x, 1, z, "chiseled_sandstone")
            for y in (2, 3):
                k.set(x, y, z, "orange_terracotta" if y == 2 else "cut_sandstone")
    for u in range(-5, 6):
        for v in range(-3, 4):
            x, z = at(u, v)
            if abs(v) <= 2:
                k.set(x, 4, z, "waxed_cut_copper" if abs(v) == 2 or u % 2 == 0 else S("waxed_cut_copper_slab", type="bottom"))
            if abs(v) == 3 and u % 2 == 0:
                k.set(x, 4, z, S("waxed_cut_copper_slab", type="bottom"))
    for u in (-2, 0, 2):
        x, z = at(u, 1)
        k.chest(x, 1, z, outward(a), False)
    for u in (-2, 2):
        x, z = at(u, -1)
        hang(k, x, z, 3, kind="copper_lantern", reach=3)
