"""Painted Canyon - "The Strata Horn Pueblo".

A terraced adobe pueblo in the colours of the canyon walls - room blocks with protruding vigas on stepped terraces
- with a horn of banded strata bursting from the cap rock of a tall hoodoo and arching down to pour its supplies onto
the pueblo's upper terrace. Mesa outcrops break up the striped plaza and latilla ramadas shade the outer caches.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (hang, plaza_floor, lane_offset, dais, lamp_post, ring_angles, pos_at, outward, inward, patch,
                    frame, catmull)

KEY = "painted_canyon"
TITLE = "The Strata Horn Pueblo - Painted Canyon"

STRATA = ["terracotta", "orange_terracotta", "terracotta", "yellow_terracotta", "brown_terracotta",
          "white_terracotta", "red_terracotta", "orange_terracotta", "light_gray_terracotta"]


def strata(y, x=0, z=0):
    wob = int(1.6 * smooth_noise(x, z, 9, 4))
    return STRATA[(y + wob) % len(STRATA)]


def build():
    k = Build(KEY, TITLE, field="red_sand", fill="red_sandstone", subsoil="terracotta")

    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 14:
            return "cut_red_sandstone" if off > 1.9 else "smooth_red_sandstone"
        if abs(d - 41.5) <= .8:
            return "cut_red_sandstone"
        n = smooth_noise(x, z, 8, 6)
        if n > .7:
            return "red_sand"
        return "terracotta" if n > .4 else ("orange_terracotta" if n > .2 else "red_sandstone")
    plaza_floor(k, floor)
    for x in range(-44, 45):
        for z in range(-44, 45):
            if math.hypot(x, z) > 15 and k.get(x, 0, z) == "red_sand" and hash01(x, 1, z) < .06 and lane_offset(x, z)[0] > 3:
                k.set(x, 1, z, "dead_bush")

    # ---------------------------------------------------------------- pueblo terraces
    def body(x, y, z):
        return "orange_terracotta" if y == 1 else ("terracotta" if y == 2 else "white_terracotta")
    sq = lambda x, z, r: max(abs(x), abs(z) * 1.15) - r
    dais(k, [(14.5, 1), (11.5, 2), (8.5, 3)], body, "red_sandstone_stairs", shape=sq,
         stair_where=lambda x, z, t: lane_offset(x, z)[0] <= 3.0,
         rim_block=lambda x, y, z: "smooth_red_sandstone")
    for x in range(-16, 17):
        for z in range(-16, 17):
            for y in (1, 2, 3):
                if not k.empty(x, y, z) and k.empty(x, y + 1, z) and "terracotta" in k.get(x, y, z):
                    k.set(x, y, z, "packed_mud" if y < 3 else "mud_bricks")
    deck = 4
    # room blocks on the terraces between the lanes: adobe boxes with T-doors and vigas
    for a in ring_angles(4, math.pi / 8):
        for r, _, h in ((10.6, 3, 4),):
            at, along, outax = frame(a, r)
            cx0, cz0 = at(0, 0)
            y0 = max([y for y in range(0, 5) if not k.empty(cx0, y, cz0)] or [0])
            for u in range(-3, 4):
                for v in range(-1, 2):
                    x, z = at(u, v)
                    for y in range(y0 + 1, y0 + h + 1):
                        k.set(x, y, z, "white_terracotta" if y == y0 + h else "orange_terracotta" if hash01(x, y, z) < .2 else "terracotta")
            # T-shaped doorway facing outward
            x, z = at(0, 1)
            k.clear(x, y0 + 1, z)
            k.clear(x, y0 + 2, z)
            for u in (-1, 1):
                x, z = at(u, 1)
                k.clear(x, y0 + 2, z)
            # vigas poking out under the roof
            for u in (-3, -1, 1, 3):
                x, z = at(u, 2)
                k.set(x, y0 + h, z, S("stripped_spruce_log", axis=outax))
            # parapet
            for u in (-3, 3):
                for v in (-1, 1):
                    x, z = at(u, v)
                    k.set(x, y0 + h + 1, z, S("red_sandstone_slab", type="bottom"))

    # ---------------------------------------------------------------- the hoodoo and the strata horn
    hx, hz = -15, 0
    for y in range(1, 19):
        r = 3.2 - 1.2 * math.sin(y / 18 * math.pi) * .8 + .3 * math.sin(y * 1.3)
        for x in range(hx - 4, hx + 5):
            for z in range(hz - 4, hz + 5):
                if math.hypot(x - hx, (z - hz) * 1.1) <= r:
                    k.set(x, y, z, strata(y, x, z))
    for x in range(hx - 5, hx + 6):
        for z in range(hz - 5, hz + 6):
            for y in (19, 20):
                if math.hypot(x - hx, z - hz) <= 4.6 - (y - 19):
                    k.set(x, y, z, "brown_terracotta" if y == 19 else "red_sandstone")
    ctrl = [(-14.0, 21.0, 0), (-9.0, 22.5, 0), (-3.5, 20.5, 0), (1.0, 15.5, 0), (3.5, 10.0, 0), (5.0, 7.5, 0)]
    rad = [1.4, 1.9, 2.5, 3.0, 3.5, 3.9]
    P, R = catmull(ctrl, rad, per=30)

    def horn(t, theta, depth, pos):
        x, y, z = pos
        if y < deck:
            return None
        if t > .96:
            return "red_sandstone" if depth < .6 else "cut_red_sandstone"
        band = int(t * 22 + .6 * math.sin(theta * 2))
        return STRATA[band % len(STRATA)]
    k.sweep(P, R, horn, thickness=1.2)
    # the mouth pours onto the top terrace: a spill of terracotta rubble and pots
    for x, z in ((8, -1), (8, 1), (9, 0), (7, 2), (7, -2)):
        k.set(x, deck, z, "red_sandstone" if (x + z) % 2 else "terracotta")
    k.set(8, deck + 1, 0, S("decorated_pot", facing="east"))

    # ---------------------------------------------------------------- centre chests
    for x, z, f in ((3, -3, "south"), (3, 3, "north"), (0, -3, "south"), (0, 3, "north")):
        k.chest(x, deck, z, f, True)
    for a in ring_angles(8, math.pi / 8):
        at, along, outax = frame(a, 11.0)
        x, z = at(0, 1)
        if k.empty(x, 3, z):
            k.chest(x, 3, z, outward(a), True)
        else:
            x, z = at(3, 0)
            k.chest(x, 3, z, outward(a), True)
    for x, z in ((-3, -6), (-3, 6), (5, -6), (5, 6)):
        hang(k, x, z, deck + 2, reach=10) or lamp_post(k, x, z, deck, "spruce_fence", 2, None, "lantern")

    # ---------------------------------------------------------------- mesas and ramadas
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        ramada(k, a, 31.0)
        x, z = pos_at(a + (.12 if i % 2 else -.12), 22.5)
        mesa(k, x, z, 3 + int(hash01(x, 0, z) * 2))
    for a in ring_angles(8):
        at, _, _ = frame(a, 17.0)
        for u in (-4, 4):
            x, z = at(u, 0)
            lamp_post(k, x, z, 1, "stripped_spruce_log", 2, S("red_sandstone_slab", type="bottom"), "lantern",
                      foot="chiseled_red_sandstone")
    return k


def mesa(k, cx, cz, h):
    for x in range(cx - 4, cx + 5):
        for z in range(cz - 4, cz + 5):
            d = math.hypot((x - cx) * 1.0, (z - cz) * 1.3)
            for y in range(1, h + 1):
                rr = 3.9 - .45 * y + .6 * smooth_noise(x * 2, z * 2, 3, 2)
                if d <= rr:
                    k.set(x, y, z, strata(y + 3, x, z))


def ramada(k, a, r):
    at, along, outax = frame(a, r)
    for u in (-3, 3):
        for v in (-2, 2):
            x, z = at(u, v)
            for y in range(1, 4):
                k.set(x, y, z, S("stripped_spruce_log", axis="y"))
    for u in range(-4, 5):
        for v in (-2, 2):
            x, z = at(u, v)
            k.set(x, 4, z, S("stripped_spruce_log", axis=along))
    for u in range(-4, 5):
        for v in range(-3, 4):
            x, z = at(u, v)
            if abs(v) < 2:
                k.set(x, 4, z, S("stripped_bamboo_block", axis=outax) if u % 2 == 0 else S("bamboo_mosaic_slab", type="top"))
            elif abs(v) == 3 and u % 2 == 0:
                k.set(x, 4, z, S("stripped_bamboo_block", axis=outax))
    for u in (-2, 0, 2):
        x, z = at(u, 1)
        k.chest(x, 1, z, outward(a), False)
    x, z = at(-1, -1)
    k.set(x, 1, z, S("decorated_pot", facing=outward(a)))
    x, z = at(1, -1)
    hang(k, x, z, 3, reach=3)
