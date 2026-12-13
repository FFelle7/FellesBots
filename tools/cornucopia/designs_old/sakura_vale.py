"""Sakura Vale - "The Conch Pagoda".

A five-storey pagoda of cherry wood, white plaster and dark tile rises from a stone terrace. Before it, on a cherry
cradle, lies a giant horagai - the conch-shell horn - cream and umber with a blush-pink mouth and a gold mouthpiece
bound in red cord. Vermilion torii mark the eight approaches, stone lanterns line them, and cherry trees, koi
ponds and tea pavilions fill the garden between.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise, DIRS
from common import (plaza_floor, lane_offset, dais, lamp_post, hanging_lantern, ring_angles, pos_at, outward,
                    inward, patch, frame, poly_dist)

KEY = "sakura_vale"
TITLE = "The Conch Pagoda - Sakura Vale"

VERMILION = "red_concrete"
TILE = "deepslate_tiles"
TILE_STAIR = "deepslate_tile_stairs"
TILE_SLAB = "deepslate_tile_slab"
PLASTER = "smooth_quartz"
WOOD = "cherry_planks"
POST = "stripped_mangrove_log"


def hip_roof(k, cx, cz, half, y0, flare=True):
    """A square hipped roof of dark tiles with upturned corners. half = eave half-width."""
    for x in range(cx - half, cx + half + 1):
        for z in range(cz - half, cz + half + 1):
            ring = half - max(abs(x - cx), abs(z - cz))
            y = y0 + ring // 2
            dx, dz = x - cx, z - cz
            if ring % 2 == 0:
                f = facing_from(-dx, 0) if abs(dx) >= abs(dz) else facing_from(0, -dz)
                k.set(x, y, z, stair(TILE_STAIR, f))
                k.auto_stairs.add((x, y, z))
            else:
                k.set(x, y, z, TILE)
            for yy in range(y0, y):
                if ring > 1:
                    k.put(x, yy, z, TILE)
    top = y0 + half // 2
    if flare:
        for sx in (-1, 1):
            for sz in (-1, 1):
                x, z = cx + sx * half, cz + sz * half
                k.set(x, y0 + 1, z, S(TILE_SLAB, type="bottom"))
                k.set(x - sx, y0 + 1, z - sz, S(TILE_SLAB, type="bottom")) if False else None
    return top


def build():
    k = Build(KEY, TITLE, field="grass_block", fill="dirt")

    # ---------------------------------------------------------------- plaza: raked gravel walks and petal lawns
    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 13:
            if off > 1.9:
                return "polished_andesite"
            return "gravel"
        if abs(d - 41.5) <= .8:
            return "polished_andesite" if abs(d - 41.5) > .4 else "gravel"
        if patch(x, z, 9, 8, .78):
            return "moss_block"
        return "grass_block"
    plaza_floor(k, floor)
    for x in range(-45, 46):
        for z in range(-45, 46):
            if k.get(x, 0, z) == "gravel":
                k.set(x, -1, z, "dirt")
            d = math.hypot(x, z)
            if 14 < d < 45 and k.get(x, 0, z) in ("grass_block", "moss_block") and lane_offset(x, z)[0] > 3:
                if smooth_noise(x, z, 5, 4) > .45 and hash01(x, 1, z) < .7:
                    k.set(x, 1, z, S("pink_petals", flower_amount=1 + int(hash01(x, 2, z) * 4),
                                     facing=["north", "east", "south", "west"][int(hash01(x, 3, z) * 4)]))

    # ---------------------------------------------------------------- stone terrace
    def oct_shape(x, z, r):
        return poly_dist(x, z, 8, r / math.cos(math.pi / 8), math.pi / 8)

    def body(x, y, z):
        return "stone_bricks" if hash01(x, y, z, 1) < .8 else "mossy_stone_bricks"

    dais(k, [(15.0, 1), (12.0, 2)], body, "stone_brick_stairs", shape=oct_shape,
         stair_where=lambda x, z, t: lane_offset(x, z)[0] <= 3.0,
         rim_block=lambda x, y, z: "polished_andesite")
    for x in range(-16, 17):
        for z in range(-16, 17):
            if oct_shape(x, z, 12.0) <= -.5:
                k.set(x, 2, z, "polished_andesite" if (x + z) % 2 else "andesite")
            elif oct_shape(x, z, 15.0) <= -.5 and k.get(x, 1, z) in ("stone_bricks", "mossy_stone_bricks"):
                k.set(x, 1, z, "moss_block")
    deck = 3

    # ---------------------------------------------------------------- the pagoda
    tiers = [(4, 5), (4, 4), (3, 4), (3, 4), (2, 4)]   # (half-width of the storey, height)
    y = deck
    for i, (hw, h) in enumerate(tiers):
        for x in range(-hw, hw + 1):
            for z in range(-hw, hw + 1):
                edge = max(abs(x), abs(z)) == hw
                corner = abs(x) == hw and abs(z) == hw
                for yy in range(y, y + h):
                    if corner:
                        k.set(x, yy, z, S(POST, axis="y"))
                    elif edge and i > 0:
                        mid = abs(x) <= 1 and abs(z) == hw or abs(z) <= 1 and abs(x) == hw
                        if yy == y + h - 1:
                            k.set(x, yy, z, WOOD)
                        elif mid and yy in (y + 1, y + 2):
                            f = facing_from(x, 0) if abs(x) == hw else facing_from(0, z)
                            k.set(x, yy, z, S("spruce_trapdoor", facing=f, half="bottom", open="true"))
                            k.set(x, yy, z, "spruce_planks" if False else S("cherry_fence"))
                        else:
                            k.set(x, yy, z, PLASTER)
                    elif edge and i == 0:
                        # the ground storey is open: posts at the corners and thirds, a lintel on top
                        if (abs(x) == 2 or abs(z) == 2) and edge and yy < y + h - 1:
                            pass
                        if yy == y + h - 1:
                            k.set(x, yy, z, WOOD)
                if i > 0 or True:
                    k.set(x, y + h, z, WOOD if max(abs(x), abs(z)) < hw else S("cherry_slab", type="top"))
        # ground floor columns at the thirds
        if i == 0:
            for c in (-hw, hw):
                for m in (-2, 2):
                    for yy in range(y, y + h - 1):
                        k.set(c, yy, m, S(POST, axis="y"))
                        k.set(m, yy, c, S(POST, axis="y"))
        roof_half = hw + 3 if i == 0 else hw + 2
        hip_roof(k, 0, 0, roof_half, y + h, flare=True)
        y = y + h + 1 + (1 if i == 0 else 0)
    # the sorin spire
    for yy in range(y, y + 7):
        k.set(0, yy, 0, "waxed_oxidized_copper" if yy < y + 2 else ("gold_block" if yy % 2 else "waxed_oxidized_cut_copper"))
    k.set(0, y + 7, 0, "lightning_rod")
    # under the pagoda: an open hall with lanterns
    for x, z in ((-2, -2), (2, -2), (-2, 2), (2, 2)):
        hanging_lantern(k, x, deck + 4, z, drop=0)

    # ---------------------------------------------------------------- the horagai conch
    conch(k)

    # ---------------------------------------------------------------- centre chests
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 2.9)
        k.chest(x, deck, z, outward(a), True)
    for a in (math.pi / 8 * s for s in (3, -3, 5, -5)):
        x, z = pos_at(a, 10.0)
        k.chest(x, deck, z, outward(a), True)

    # ---------------------------------------------------------------- torii, lanterns, ponds, trees, pavilions
    for a in ring_angles(8):
        torii(k, a, 22.0)
        for r in (16.5, 36.5):
            at, _, _ = frame(a, r)
            for u in (-4, 4):
                x, z = at(u, 0)
                toro(k, x, z)
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        teahouse(k, a, 32.0)
        x, z = pos_at(a - .18, 22.0)
        cherry(k, x, z, 6, seed=i)
        x, z = pos_at(a + .2, 40.0)
        cherry(k, x, z, 5, seed=i + 9)
        if i % 2 == 0:
            pond(k, a + .02, 23.5)
    return k


def conch(k):
    """A horagai lying east-west on a cherry cradle: a spindle shell with a stepped spire, shoulder knobs, a brown
    spiral suture, a long pink-lipped aperture facing south, and a gold mouthpiece bound in red cord at the apex."""
    x0, x1 = 1.0, 16.5          # siphonal canal tip (west) .. spire apex (east)
    yc, Rmax = 8.6, 5.2
    L = x1 - x0

    def prof(s):
        if s < .22:
            return .8 + (Rmax - .8) * math.sin(s / .22 * math.pi / 2) ** 1.3
        if s < .52:
            return Rmax
        u = (s - .52) / .48
        whorl = .5 * abs(math.sin(u * 5 * math.pi))
        return max(.4, (Rmax - .6) * (1 - u) ** 1.1 + .4 + whorl * (1 - u))
    for x in range(int(x0) - 1, int(x1) + 2):
        s = (x + .5 - x0) / L
        if not 0 <= s <= 1:
            continue
        r = prof(s)
        for y in range(int(yc - r) - 1, int(yc + r) + 2):
            for z in range(-int(r) - 2, int(r) + 3):
                d = math.hypot(y - yc, z)
                if not (r - 1.3 < d <= r + .2):
                    continue
                th = math.atan2(y - yc, z)       # 0 = south (+z), pi/2 = up
                # the aperture: a long slit on the south side of the body whorl
                if .06 < s < .5 and -.55 < th < .75:
                    continue
                if y < 3:
                    continue
                if s > .5:
                    suture = ((s - .5) * 10 + th / (2 * math.pi)) % 1
                    st = "brown_terracotta" if suture < .14 else ("calcite" if suture < .6 else "smooth_quartz")
                else:
                    band = ((s * 9) + th / (2 * math.pi) * .5) % 1
                    st = "brown_terracotta" if band < .1 else ("white_terracotta" if band < .22 else "calcite")
                k.set(x, y, z, st)
    # pink interior seen through the aperture, and a flared pink lip round it
    for x in range(int(x0), int(x0 + .5 * L) + 1):
        s = (x + .5 - x0) / L
        r = prof(s)
        for y in range(int(yc - r), int(yc + r) + 1):
            for z in range(-int(r) - 2, int(r) + 3):
                d = math.hypot(y - yc, z)
                th = math.atan2(y - yc, z)
                if r - 2.2 < d <= r - 1.3 and y >= 3:
                    k.set(x, y, z, "pink_terracotta")
                if .06 < s < .5 and r + .2 < d <= r + 1.3 and (abs(th + .55) < .25 or abs(th - .75) < .25) and y >= 3:
                    k.set(x, y, z, "pink_terracotta")
    # knobs round the shoulder
    for i in range(10):
        th = 2 * math.pi * i / 10
        x = round(x0 + .52 * L)
        y, z = round(yc + (Rmax + .8) * math.sin(th)), round((Rmax + .8) * math.cos(th))
        if y >= 3 and not (-.55 < th < .75):
            k.set(x, y, z, "smooth_quartz")
            k.set(x - 1, y, z, "calcite")
    # gold mouthpiece and red cord with tassels at the apex
    k.set(17, 9, 0, "gold_block")
    k.set(18, 9, 0, "gold_block")
    for yy in range(6, 9):
        k.set(17, yy, 1, "red_wool")
        k.set(17, yy, -1, "red_wool")
    k.set(17, 5, 1, "gold_block")
    k.set(17, 5, -1, "gold_block")
    # cherry cradle: two trestles under the shell
    for cx in (5, 12):
        for z in (-3, 3):
            for y in range(3, 5):
                k.set(cx, y, z, S("stripped_cherry_log", axis="y"))
        for z in range(-3, 4):
            k.put(cx, 5 if abs(z) > 1 else 4, z, S("stripped_cherry_log", axis="z"))


def torii(k, a, r):
    at, along, outax = frame(a, r)
    for u in (-4, 4):
        x, z = at(u, 0)
        k.set(x, 0, z, "polished_andesite")
        for y in range(1, 8):
            k.set(x, y, z, VERMILION)
    for u in range(-5, 6):
        x, z = at(u, 0)
        k.set(x, 6, z, VERMILION if abs(u) <= 4 else S("red_concrete"))  # nuki
    for u in range(-6, 7):
        x, z = at(u, 0)
        k.set(x, 8, z, "polished_blackstone")
        k.set(x, 7, z, VERMILION if abs(u) <= 5 else "air")
        if abs(u) == 6:
            k.set(x, 9, z, S("polished_blackstone_slab", type="bottom"))
    x, z = at(0, 0)
    k.set(x, 7, z, "black_concrete")
    hanging_lantern(k, x, 5, z, drop=0)


def toro(k, x, z):
    """A stone lantern."""
    k.set(x, 1, z, "stone_bricks")
    k.set(x, 2, z, "andesite_wall")
    k.set(x, 3, z, "lantern")
    k.set(x, 4, z, S("stone_brick_slab", type="bottom"))


def cherry(k, cx, cz, h, seed=0):
    for y in range(1, h):
        k.set(cx, y, cz, S("cherry_log", axis="y"))
    br = [(2, 1), (-2, 1), (1, -2), (-1, 2)]
    for i, (dx, dz) in enumerate(br):
        k.set(cx + dx // 2, h - 1, cz + dz // 2, "cherry_wood")
        k.set(cx + dx, h, cz + dz, "cherry_wood")
    for x in range(cx - 5, cx + 6):
        for z in range(cz - 5, cz + 6):
            for y in range(h - 1, h + 4):
                q = ((x - cx) / 4.6) ** 2 + ((y - h - 1) / 2.0) ** 2 + ((z - cz) / 4.6) ** 2
                if q <= 1 and hash01(x, y, z, seed) < .9:
                    k.put(x, y, z, "cherry_leaves")


def pond(k, a, r):
    at, along, outax = frame(a, r)
    for u in range(-4, 5):
        for v in range(-3, 4):
            dd = (u / 4.2) ** 2 + (v / 2.8) ** 2
            if dd > 1.25:
                continue
            x, z = at(u, v)
            if dd > .7:
                k.set(x, 0, z, "mossy_cobblestone" if hash01(x, 0, z) < .5 else "andesite")
                if hash01(x, 5, z) < .25:
                    k.set(x, 1, z, "moss_carpet")
            else:
                k.set(x, -1, z, "clay")
                k.set(x, -2, z, "dirt")
                k.set(x, 0, z, "water")
                if hash01(x, 2, z) < .25:
                    k.set(x, 1, z, "lily_pad")


def teahouse(k, a, r):
    at, along, outax = frame(a, r)
    for u in range(-3, 4):
        for v in range(-2, 3):
            x, z = at(u, v)
            k.set(x, 0, z, "polished_andesite" if (u + v) % 2 else "andesite")
    for u in (-3, 3):
        for v in (-2, 2):
            x, z = at(u, v)
            for y in range(1, 4):
                k.set(x, y, z, S(POST, axis="y"))
    for u in range(-3, 4):
        for v in (-2, 2):
            x, z = at(u, v)
            k.set(x, 4, z, WOOD)
    for v in range(-2, 3):
        for u in (-3, 3):
            x, z = at(u, v)
            k.set(x, 4, z, WOOD)
    cx, cz = at(0, 0)
    # small hipped roof over it (rectangular: run it as a square of half 4)
    hip_roof(k, cx, cz, 4, 5, flare=True)
    for u in (-2, 0, 2):
        x, z = at(u, 1)
        k.chest(x, 1, z, outward(a), False)
    x, z = at(0, -1)
    hanging_lantern(k, x, 4, z, drop=0)
