"""Wildflower Downs - "The Garland Horn".

A chalk-faced round barrow, cut like the downs' white hill figures, carries a pergola horn: arched birch ribs that
shrink and curl back over the mound, wound with flowering azalea garlands. Flowers spill from the mouth. The plaza is
turf and chalk paths with a chain-garland inlay, wildflower drifts between the lanes and eight birch arbours.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (plaza_floor, in_lane, dais, lamp_post, hanging_lantern, ring_angles, pos_at, outward, inward,
                    lane_offset, patch)

KEY = "wildflower_downs"
TITLE = "The Garland Horn - Wildflower Downs"

CHALK = "calcite"
FLINT = "polished_diorite"
TRIM = "diorite"
TIMBER = "stripped_birch_wood"
BEAM = "stripped_birch_log"
LEAF_A = "flowering_azalea_leaves"
LEAF_B = "azalea_leaves"
FLOWERS = ["wildflowers", "cornflower", "oxeye_daisy", "azure_bluet", "dandelion", "allium"]


def spine():
    """Centreline of the horn: mouth (east, on the deck) back and up into a curl over the west of the mound."""
    ctrl = np.array([
        (8.5, 10.5, 0), (2.0, 10.6, 0), (-4.5, 11.2, 0), (-10.0, 13.4, 0), (-13.4, 17.6, 0.4),
        (-12.6, 22.0, 1.0), (-8.8, 24.2, 1.6), (-5.6, 22.6, 2.0), (-5.4, 19.8, 2.2)])
    rad = np.array([6.6, 6.0, 5.2, 4.1, 3.1, 2.3, 1.6, 1.1, .8])
    # Catmull-Rom through the control points
    pts, rr = [], []
    P = np.vstack([ctrl[0] * 2 - ctrl[1], ctrl, ctrl[-1] * 2 - ctrl[-2]])
    Rr = np.concatenate([[rad[0]], rad, [rad[-1]]])
    for i in range(1, len(P) - 2):
        for s in np.linspace(0, 1, 24, endpoint=False):
            p0, p1, p2, p3 = P[i - 1], P[i], P[i + 1], P[i + 2]
            pts.append(.5 * ((2 * p1) + (-p0 + p2) * s + (2 * p0 - 5 * p1 + 4 * p2 - p3) * s * s +
                             (-p0 + 3 * p1 - 3 * p2 + p3) * s ** 3))
            rr.append(Rr[i] + (Rr[i + 1] - Rr[i]) * s)
    pts.append(P[-2])
    rr.append(Rr[-2])
    return np.array(pts), np.array(rr)


def build():
    k = Build(KEY, TITLE, field="grass_block", fill="dirt")

    # ---------------------------------------------------------------- plaza
    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        lane = off <= 2.6 and d > 14
        if lane:
            edge = off > 1.7
            return TRIM if edge else (FLINT if (x * 7 + z * 3) % 11 == 0 else CHALK)
        for ring, w in ((24.0, 1.2), (41.0, 1.0)):
            if abs(d - ring) <= w:
                return TRIM if abs(d - ring) > w - .5 else CHALK
        # a chain of chalk garland loops between the lanes
        if 16.5 < d < 22.5:
            g = 19.5 + 2.0 * abs(math.sin(8 * a))
            if abs(d - g) < .5:
                return CHALK
        if patch(x, z, 9, 3, .7):
            return "rooted_dirt" if d > 43 else "grass_block"
        return "grass_block"
    plaza_floor(k, floor)

    # wildflower drifts (no collision) in broad single-species patches between the lanes
    for x in range(-44, 45):
        for z in range(-44, 45):
            d = math.hypot(x, z)
            if d < 16 or d > 44 or k.get(x, 0, z) != "grass_block":
                continue
            off, rel = lane_offset(x, z)
            if off < 3.6:
                continue
            v = smooth_noise(x, z, 7, 11)
            if v < .48:
                continue
            species = FLOWERS[int(smooth_noise(x, z, 13, 5) * len(FLOWERS)) % len(FLOWERS)]
            if hash01(x, 1, z, 2) < .62:
                if species == "wildflowers":
                    k.set(x, 1, z, S("wildflowers", flower_amount=1 + int(hash01(x, 2, z) * 4),
                                     facing=["north", "east", "south", "west"][int(hash01(x, 3, z) * 4)]))
                else:
                    k.set(x, 1, z, species)

    # ---------------------------------------------------------------- the barrow
    def body(x, y, z):
        # chalk courses with flint bands, the way downland walls are laid
        return FLINT if y == 1 and (x + z) % 3 == 0 else CHALK

    def stairs_here(x, z, tier):
        off, rel = lane_offset(x, z)
        return off <= 3.2

    dais(k, [(15.4, 1), (12.4, 2), (9.4, 3)], body, "diorite_stairs", top=None,
         stair_where=stairs_here, rim_block=lambda x, y, z: "polished_diorite")
    # turf tops on the lower tiers, a chalk floor on the summit
    for x in range(-16, 17):
        for z in range(-16, 17):
            d = math.hypot(x, z)
            for y, lo, hi in ((1, 12.9, 14.9), (2, 9.9, 11.9)):
                if lo < d <= hi and k.get(x, y, z) in (CHALK, FLINT):
                    off, rel = lane_offset(x, z)
                    k.set(x, y, z, "grass_block" if off > 3.2 else CHALK)
            if d <= 8.9:
                ring = abs(d - 6.5) < .5
                k.set(x, 3, z, TRIM if ring else ("chiseled_quartz_block" if d < 1.5 else CHALK))
    # flowers on the lower terraces, clear of the stairs
    for x in range(-16, 17):
        for z in range(-16, 17):
            for y in (1, 2):
                if k.get(x, y, z) == "grass_block" and k.empty(x, y + 1, z):
                    h = hash01(x, y, z, 9)
                    if h < .30:
                        k.set(x, y + 1, z, ["cornflower", "oxeye_daisy", "azure_bluet"][int(h * 10) % 3])
                    elif h < .42:
                        k.set(x, y + 1, z, S("pink_petals", flower_amount=2 + int(h * 7) % 3))

    # ---------------------------------------------------------------- the horn
    P, R = spine()
    deck = 4    # standing level on the summit
    n_ribs = 11

    def arcade_cut(t, y):
        """Arched openings between the hoops along the foot of the horn."""
        u = (t * n_ribs) % 1
        if not (.16 < u < .84):
            return False
        crown = deck + 2.2 + 1.8 * math.sin(math.pi * (u - .16) / .68) ** .6
        return y <= crown

    def topiary(t, theta, depth, pos):
        x, y, z = pos
        if y < deck:
            return None
        if arcade_cut(t, y):
            return None
        g = (theta / (2 * math.pi) * 2 + t * 5.0) % 1
        garland = min(g, 1 - g) < .085
        if garland and t < .97:
            return "cherry_leaves"
        if t > .975:
            return TIMBER
        return LEAF_A if smooth_noise(x * 2, z * 2 + y * 3, 3, 21) < .42 else LEAF_B

    k.sweep(P, R, topiary, thickness=1.2)

    def hoops(t, theta, depth, pos):
        x, y, z = pos
        if y < deck:
            return None
        u = (t * n_ribs) % 1
        if t > .955 or (t < .62 and (u < .1 or u > .9)):
            return TIMBER
        return None

    k.sweep(P, R + .9, hoops, thickness=1.0)
    # the tip of the curl ends in a blossom bud
    tip = P[-1]
    k.ellipsoid(tip[0], tip[1] - .5, tip[2], 1.6, 1.9, 1.6,
                lambda x, y, z: "cherry_leaves" if (x + y + z) % 3 else LEAF_A)
    # a doubled birch hoop round the mouth, and a wreath of blossom on its face
    mouth_c, mouth_r = P[0], R[0]
    for i in range(720):
        a = 2 * math.pi * i / 720
        for dr, dx, st in ((1.0, 0, TIMBER), (1.0, -1, TIMBER), (1.7, 0, "cherry_leaves"), (1.7, -1, LEAF_A)):
            y = mouth_c[1] + (mouth_r + dr) * math.sin(a)
            z = mouth_c[2] + (mouth_r + dr) * math.cos(a)
            p = (round(mouth_c[0] + dx), round(y), round(z))
            if p[1] >= deck and not (st != TIMBER and k.get(*p) == TIMBER):
                k.set(*p, st)
    # the curl needs a stem: a birch trunk from the second terrace up into the tail
    stem = [(-12.0, 2, 0.0), (-12.6, 6, .3), (-13.2, 10, .6), (-13.4, 14.5, .6)]
    for (ax, ay, az), (bx, by, bz) in zip(stem, stem[1:]):
        k.line((ax, ay, az), (bx, by, bz), "birch_wood", width=.9)
    for y, dz in ((5, -2), (8, 2), (11, -2)):
        k.set(-13, y, dz, LEAF_A)
        k.set(-13, y + 1, dz, LEAF_B)
    # lanterns hung under the crown of the horn, inside
    for x in (-5, -1, 3, 7):
        tops = [y for (px, y, pz) in k.blocks if px == x and pz == 0 and y > deck + 3]
        if tops:
            hanging_lantern(k, x, min(tops) - 1, 0, drop=1)

    # ---------------------------------------------------------------- centre chests
    # eight on the second terrace between the stairs, four in the mouth flanking the aisle
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 11.0)
        k.set(x, 2, z, CHALK)
        k.chest(x, 3, z, outward(a), True)
    for x, z, f in ((5, -3, "south"), (5, 3, "north"), (1, -3, "south"), (1, 3, "north")):
        k.chest(x, deck, z, f, True)

    # flowers spilling from the mouth: two drifts parting round the east stair
    for side in (-1, 1):
        for i in range(0, 9):
            x = 9 + i
            zc = side * (4.6 + .45 * i)
            w = max(.5, 2.0 - .2 * i)
            for z in range(round(zc - w), round(zc + w) + 1):
                if abs(z) <= 3:
                    continue
                col = [y for y in range(0, 5) if not k.empty(x, y, z)]
                top = max(col) if col else 0
                if k.get(x, top, z) not in (CHALK, FLINT, "polished_diorite", "grass_block", "diorite") or                         not k.empty(x, top + 1, z) or any(math.dist((x, z), c[::2]) < 1.5 for c in k.centre_chests):
                    continue
                y = top + 1
                k.set(x, y, z, "moss_block")
                if i < 4 and abs(z - zc) < w - .6:
                    y += 1
                    k.set(x, y, z, "moss_block")
                pick = hash01(x, 5, z, 1)
                kind = "rose_bush" if pick < .35 else "peony" if pick < .6 else "lilac" if pick < .8 else None
                if kind:
                    k.set(x, y + 1, z, S(kind, half="lower"))
                    k.set(x, y + 2, z, S(kind, half="upper"))
                else:
                    k.set(x, y + 1, z, "flowering_azalea")

    # ---------------------------------------------------------------- arbours with the outer chests
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        arbour(k, a, 31.5)

    # ---------------------------------------------------------------- lamp posts at the lane mouths and rim
    festoons(k)
    for a in ring_angles(8):
        for r in (42.5,):
            off = 3.6
            for s in (-1, 1):
                x = round(r * math.cos(a) - s * off * math.sin(a))
                z = round(r * math.sin(a) + s * off * math.cos(a))
                lamp_post(k, x, z, 1, "birch_fence", 3, S("birch_trapdoor", half="bottom"), "pearlescent_froglight",
                          foot="chiseled_quartz_block")
    # low hedges along the rim between the lanes, broken into short runs
    for x in range(-45, 46):
        for z in range(-45, 46):
            d = math.hypot(x, z)
            if 43.2 < d <= 44.4:
                off, rel = lane_offset(x, z)
                if off > 5.5 and (math.degrees(math.atan2(z, x)) % 15) > 4:
                    k.set(x, 1, z, LEAF_B if hash01(x, 0, z) < .7 else LEAF_A)
    return k


def arbour(k, a, r):
    """A birch pergola over three outer chests, with a hedge on its back and a leafy roof."""
    ca, sa = math.cos(a), math.sin(a)
    tang = (-sa, ca)

    def at(u, v):
        # u along the tangent, v outward
        return round(r * ca + u * tang[0] + v * ca), round(r * sa + u * tang[1] + v * sa)
    for u in (-3, 3):
        for v in (-1, 1):
            x, z = at(u, v)
            k.set(x, 1, z, "chiseled_quartz_block")
            for y in (2, 3):
                k.set(x, y, z, BEAM)
    along_axis = "x" if abs(tang[0]) > abs(tang[1]) else "z"
    for u in range(-4, 5):
        for v in (-1, 1):
            x, z = at(u, v)
            if abs(u) <= 4:
                k.set(x, 4, z, S(BEAM, axis=along_axis))
    # a rounded canopy of leaves over the beams, overhanging both sides
    for u in range(-5, 6):
        for v in (-2, -1, 0, 1, 2):
            x, z = at(u, v)
            if abs(u) == 5 and abs(v) == 2:
                continue
            y = 5 if abs(v) <= 1 and abs(u) <= 4 else 4
            if k.empty(x, 4, z) or y == 5:
                k.set(x, y, z, LEAF_A if hash01(x, y, z, 8) < .5 else LEAF_B)
            if abs(v) <= 1 and abs(u) <= 3 and hash01(x, 6, z, 3) < .45:
                k.set(x, 6, z, LEAF_A)
    for u in (-2, 0, 2):
        x, z = at(u, 0)
        k.chest(x, 1, z, outward(a), False)
    x, z = at(-1, 0)
    hanging_lantern(k, x, 4, z, drop=0)
    x, z = at(1, 0)
    hanging_lantern(k, x, 4, z, drop=0)
    # a hedge behind (toward the centre), with a gap in the middle
    for u in range(-4, 5):
        if abs(u) <= 1:
            continue
        x, z = at(u, -2)
        k.set(x, 1, z, LEAF_B)
        if abs(u) >= 3:
            k.set(x, 2, z, LEAF_B)


def festoons(k):
    """Sixteen birch maypoles round the barrow, two at every lane mouth, swagged together with blossom garlands."""
    poles = []
    for a in ring_angles(8):
        for sgn in (-1, 1):
            r, off = 17.5, 3.8
            x = round(r * math.cos(a) - sgn * off * math.sin(a))
            z = round(r * math.sin(a) + sgn * off * math.cos(a))
            poles.append((math.atan2(z, x), x, z))
    poles.sort()
    for _, x, z in poles:
        k.set(x, 1, z, "chiseled_quartz_block")
        for y in range(2, 8):
            k.set(x, y, z, BEAM)
        k.set(x, 8, z, LEAF_A)
        k.set(x, 9, z, "cherry_leaves")
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            k.set(x + dx, 8, z + dz, LEAF_A if (dx + dz) > 0 else "cherry_leaves")
        hanging_lantern(k, x, 7, z, drop=0) if False else None
        k.set(x, 6, z, "pearlescent_froglight")
    for i in range(len(poles)):
        _, x0, z0 = poles[i]
        _, x1, z1 = poles[(i + 1) % len(poles)]
        n = 24
        for j in range(n + 1):
            t = j / n
            x = x0 + (x1 - x0) * t
            z = z0 + (z1 - z0) * t
            sag = 2.2 * math.sin(math.pi * t)
            y = 7.6 - sag
            p = (round(x), round(y), round(z))
            if p[1] >= 5 and k.empty(*p):
                k.set(*p, "cherry_leaves" if j % 4 < 2 else LEAF_A)
