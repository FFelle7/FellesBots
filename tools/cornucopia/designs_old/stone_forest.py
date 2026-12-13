"""Stone Forest - "The Ammonite Grotto".

A giant ammonite - Ammon's horn, the fossil cornucopia - stands on edge in a limestone outcrop, its ribbed coils of
calcite, tuff and dripstone opening into a grotto mouth where the best supplies lie. Around it eight karst pinnacles
rise from moss beds, joined over the approach lanes by natural stone arches. Azaleas and ferns fill the hollows and
limestone overhangs shelter the outer caches.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (hang, plaza_floor, lane_offset, dais, lamp_post, ring_angles, pos_at, outward, inward, patch,
                    frame, catmull)

KEY = "stone_forest"
TITLE = "The Ammonite Grotto - Stone Forest"


def lime(x, y, z):
    v = smooth_noise(x + y * 1.5, z - y * .5, 7, 13)
    return "calcite" if v < .62 else ("tuff" if v < .9 else "diorite")


def build():
    k = Build(KEY, TITLE, field="grass_block", fill="dirt", subsoil="tuff")

    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 14:
            return "polished_tuff" if off > 1.9 else ("calcite" if hash01(x, 0, z) < .7 else "tuff")
        n = smooth_noise(x, z, 7, 4)
        if n > .62:
            return "moss_block"
        if n < .18:
            return "rooted_dirt"
        return "grass_block"
    plaza_floor(k, floor)
    for x in range(-44, 45):
        for z in range(-44, 45):
            d = math.hypot(x, z)
            if 14 < d < 44 and k.get(x, 0, z) in ("grass_block", "moss_block") and lane_offset(x, z)[0] > 3:
                h = hash01(x, 1, z, 6)
                if h < .06:
                    k.set(x, 1, z, "fern")
                elif h < .09:
                    k.set(x, 1, z, "oxeye_daisy")
                elif h < .16 and k.get(x, 0, z) == "moss_block":
                    k.set(x, 1, z, "moss_carpet")

    # ---------------------------------------------------------------- limestone outcrop (stepped, mossy ledges)
    def body(x, y, z):
        return lime(x, y, z)
    dais(k, [(15.0, 1), (12.0, 2), (9.0, 3)], body, "tuff_stairs",
         stair_where=lambda x, z, t: lane_offset(x, z)[0] <= 3.0, rim_block=body)
    for x in range(-16, 17):
        for z in range(-16, 17):
            for y in (1, 2, 3):
                if k.get(x, y, z) in ("calcite", "tuff", "diorite") and k.empty(x, y + 1, z) and lane_offset(x, z)[0] > 3:
                    k.set(x, y, z, "moss_block" if smooth_noise(x, z, 4, 8) < .6 else "grass_block")
    deck = 4

    # ---------------------------------------------------------------- the ammonite, standing on edge (x-y plane)
    C = np.array([-1.0, 13.5, 0.0])
    n = 900
    t = np.linspace(0, 1, n)
    turns = 2.6
    phi = -math.pi / 2 - 2 * math.pi * turns * (1 - t)      # outermost whorl ends at the bottom, opening east
    r = 9.4 * np.exp(-1.05 * (1 - t) * 2 * math.pi * turns / (2 * math.pi) * .55)
    pts = np.stack([C[0] + r * np.cos(phi) * -1, C[1] + r * np.sin(phi), np.zeros(n)], 1)
    rad = .5 + 3.6 * t ** 1.4

    def shell(tt, theta, depth, pos):
        x, y, z = pos
        if y < deck:
            return None
        rib = (tt * 60) % 1 < .3
        if tt > .975:
            return "calcite"
        if depth > .9 and tt > .8:
            return "dripstone_block"
        if rib:
            return "dripstone_block" if tt > .5 else "tuff"
        return "calcite" if smooth_noise(x * 2, y * 2, 3, 2) < .7 else "smooth_quartz"
    k.sweep(pts, rad, shell, thickness=1.3)
    # the grotto mouth: clear a walk-in hollow at the open end
    mx, my = pts[-1][0], pts[-1][1]
    for x in range(int(mx) - 4, int(mx) + 5):
        for z in range(-2, 3):
            for y in range(deck, deck + 3):
                if math.hypot(x - mx, (y - my) * .8) < 3.6:
                    k.clear(x, y, z)
    # embed the base in the rock: limestone shoulders either side
    for x in range(-10, 9):
        for z in (-4, -3, 3, 4):
            for y in range(deck, deck + 2 + int(2 * smooth_noise(x, z, 3, 1))):
                if math.hypot(x + 1, z) < 10:
                    k.set(x, y, z, lime(x, y, z))
    for x, z in ((-4, -5), (2, 5), (-6, 5), (4, -5)):
        k.put(x, deck, z, "flowering_azalea" if (x + z) % 2 else "azalea")

    # ---------------------------------------------------------------- centre chests
    gx = round(mx)
    for x, z, f in ((gx - 1, -2, "south"), (gx - 1, 2, "north"), (gx + 2, -2, "south"), (gx + 2, 2, "north")):
        if k.empty(x, deck, z):
            k.chest(x, deck, z, f, True)
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 10.5)
        top = max([y for y in range(0, 6) if not k.empty(x, y, z)] or [0])
        k.chest(x, top + 1, z, outward(a), True)
    for x, z in ((-7, 6), (-7, -6), (5, 6), (5, -6)):
        if len(k.centre_chests) >= 12:
            break
        top = max([y for y in range(0, 8) if not k.empty(x, y, z)] or [0])
        k.chest(x, top + 1, z, "south" if z > 0 else "north", True)
    hang(k, gx, 0, deck + 2, reach=10)

    # ---------------------------------------------------------------- pinnacles and arches
    pin = []
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        x, z = pos_at(a, 21.0)
        h = 12 + int(hash01(i, 0, 1) * 7)
        pinnacle(k, x, z, h, i)
        pin.append((x, z, h))
    for i in range(0, 8, 2):
        (x0, z0, h0), (x1, z1, h1) = pin[i], pin[(i + 1) % 8]
        natural_arch(k, (x0, z0), (x1, z1), min(h0, h1) - 3)
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        overhang(k, a, 33.0)
    for a in ring_angles(8):
        at, _, _ = frame(a, 16.5)
        for u in (-4, 4):
            x, z = at(u, 0)
            lamp_post(k, x, z, 1, "tuff_wall", 2, None, S("lantern"), foot="chiseled_tuff")
    return k


def pinnacle(k, cx, cz, h, seed):
    """A fluted karst tower: wide mossy foot, tapering stepped shaft, sharp crown."""
    for y in range(1, h + 1):
        u = y / h
        r = 3.4 * (1 - u) ** .7 + .6
        for x in range(cx - 4, cx + 5):
            for z in range(cz - 4, cz + 5):
                a = math.atan2(z - cz, x - cx)
                flute = .45 * math.sin(a * 5 + seed)
                if math.hypot(x - cx, z - cz) <= r + flute:
                    k.set(x, y, z, "moss_block" if y <= 2 and hash01(x, y, z) < .5 else lime(x, y, z))
    k.set(cx, h + 1, cz, "calcite")


def natural_arch(k, p0, p1, top):
    (x0, z0), (x1, z1) = p0, p1
    n = 60
    for i in range(n + 1):
        t = i / n
        x = x0 + (x1 - x0) * t
        z = z0 + (z1 - z0) * t
        y = top - 4 + 4 * math.sin(math.pi * t) + 1
        th = 1.6 - .6 * math.sin(math.pi * t)
        for dx in range(-2, 3):
            for dz in range(-2, 3):
                for dy in range(-2, 2):
                    if math.hypot(dx, dz) <= th and -th <= dy <= .2:
                        p = (round(x + dx), round(y + dy), round(z + dz))
                        k.set(*p, lime(*p))


def overhang(k, a, r):
    """A limestone overhang sheltering three caches: back wall, sloping roof, moss on top."""
    at, along, outax = frame(a, r)
    for u in range(-5, 6):
        for v in range(-3, 3):
            x, z = at(u, v)
            if v <= -2 or abs(u) >= 5:
                hh = 4 + int(2 * smooth_noise(x, z, 3, 3))
                for y in range(1, hh + 1):
                    k.set(x, y, z, lime(x, y, z))
            roof = 4 if v >= 0 else 5
            if abs(u) <= 5:
                k.set(x, roof, z, lime(x, roof, z))
                k.set(x, roof + 1, z, "moss_block" if hash01(x, 0, z) < .6 else lime(x, roof + 1, z))
    for u in (-2, 0, 2):
        x, z = at(u, -1)
        k.chest(x, 1, z, outward(a), False)
    x, z = at(0, 1)
    hang(k, x, z, 3, reach=3)
