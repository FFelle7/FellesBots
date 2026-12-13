"""Silver Peaks - "The Ram's Horn Citadel".

A crenellated mountain sanctuary of pale stone, iron and calcite, crowned by two colossal ram's horns that spring
from its keep and curl outward north and south, their growth ridges silver against the snow. Players pass under the
curls. Snow-capped crags break up the high plaza; slate-roofed refuges hold the outer caches.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (hang, plaza_floor, lane_offset, dais, lamp_post, ring_angles, pos_at, outward, inward, patch,
                    frame, poly_dist)

KEY = "silver_peaks"
TITLE = "The Ram's Horn Citadel - Silver Peaks"


def oct_d(x, z, r):
    return poly_dist(x, z, 8, r / math.cos(math.pi / 8), math.pi / 8)


def build():
    k = Build(KEY, TITLE, field="snow_block", fill="stone", subsoil="stone")

    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 14:
            return "polished_andesite" if off > 1.9 else ("stone_bricks" if hash01(x, 0, z) < .7 else "cracked_stone_bricks")
        if abs(d - 41) <= .8:
            return "polished_diorite"
        n = smooth_noise(x, z, 8, 5)
        return "snow_block" if n > .45 else ("stone" if n > .25 else "andesite")
    plaza_floor(k, floor)

    # ---------------------------------------------------------------- the terrace and keep
    def body(x, y, z):
        return "stone_bricks" if hash01(x, y, z) < .75 else "polished_andesite"
    dais(k, [(16.0, 1), (13.0, 2), (10.0, 3)], body, "stone_brick_stairs", shape=oct_d,
         stair_where=lambda x, z, t: lane_offset(x, z)[0] <= 3.0,
         rim_block=lambda x, y, z: "chiseled_stone_bricks" if (x + z) % 4 == 0 else "polished_diorite")
    for x in range(-17, 18):
        for z in range(-17, 18):
            if oct_d(x, z, 10.0) <= -.5:
                k.set(x, 3, z, "polished_diorite" if (x + z) % 2 else "calcite")
            for y in (1, 2):
                if k.get(x, y, z) in ("stone_bricks", "polished_andesite") and k.empty(x, y + 1, z):
                    k.set(x, y, z, "snow_block" if hash01(x, y, z, 4) < .55 else "stone_bricks")
    deck = 4
    # keep: a low octagonal crenellated ring wall with eight wide gates
    for x in range(-8, 9):
        for z in range(-8, 9):
            dd = oct_d(x, z, 7.5)
            if -.9 < dd <= .2:
                if lane_offset(x, z)[0] <= 2.2:
                    continue
                for y in range(deck, deck + 3):
                    k.set(x, y, z, "stone_bricks" if y < deck + 2 else "polished_andesite")
                if (x + z) % 2 == 0:
                    k.set(x, deck + 3, z, "stone_brick_wall")
    # gate towers on the cardinal lanes
    for a in ring_angles(4):
        at, along, outax = frame(a, 7.5)
        for u in (-3, 3):
            x, z = at(u, 0)
            for y in range(deck, deck + 7):
                for dx in (0,):
                    k.set(x, y, z, "chiseled_stone_bricks" if y % 3 == 0 else "stone_bricks")
            k.set(x, deck + 7, z, "iron_block")
            k.set(x, deck + 8, z, "lightning_rod")
        for u in range(-2, 3):
            x, z = at(u, 0)
            k.set(x, deck + 5, z, "polished_andesite")
            k.set(x, deck + 6, z, "stone_brick_wall" if u % 2 else "polished_andesite")
        x, z = at(0, 0)
        hang(k, x, z, deck + 3, reach=4)

    # ---------------------------------------------------------------- the ram's horns
    for side in (-1, 1):
        ram_horn(k, side)
    # the boss between them: a carved stone crown
    for x in range(-2, 3):
        for z in range(-2, 3):
            if abs(x) + abs(z) <= 3:
                k.set(x, deck, z, "chiseled_stone_bricks")
    k.set(0, deck + 1, 0, "iron_block")
    k.set(0, deck + 2, 0, "chiseled_stone_bricks")

    # ---------------------------------------------------------------- centre chests
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 5.2)
        k.chest(x, deck, z, outward(a), True)
    for a in (math.pi / 8 * s for s in (3, -3, 5, -5)):
        x, z = pos_at(a, 11.8)
        k.chest(x, 3, z, outward(a), True)

    # ---------------------------------------------------------------- crags and refuges
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        refuge(k, a, 31.5)
        for da, r in ((-.23, 22.5), (.24, 24.5)):
            x, z = pos_at(a + da, r)
            crag(k, x, z, 2.2 + hash01(x, 0, z) * 1.6)
    for a in ring_angles(8):
        at, _, _ = frame(a, 18.0)
        for u in (-4, 4):
            x, z = at(u, 0)
            lamp_post(k, x, z, 1, "andesite_wall", 2, S("snow", layers=2), "lantern", foot="chiseled_stone_bricks")
    return k


def ram_horn(k, side):
    """A logarithmic ram's horn springing from the keep and curling outward (north for side -1, south for +1)."""
    n = 500
    t = np.linspace(0, 1, n)
    C = np.array([0.0, 17.0, side * 9.0])
    out = np.array([0.0, 0.0, side * 1.0])
    up = np.array([0.0, 1.0, 0.0])
    lat = np.array([1.0, 0.0, 0.0])
    phi = -math.pi * .85 + 2 * math.pi * 1.25 * t          # start low and inward, curl up and over
    r = 12.0 * np.exp(-1.35 * t)
    pts = C[None, :] + (np.cos(phi) * r)[:, None] * (-out)[None, :] + (np.sin(phi) * r)[:, None] * up[None, :] \
        + (2.5 * t * side)[:, None] * lat[None, :] * 0 + (np.sin(t * math.pi) * 2.5)[:, None] * lat[None, :]
    rad = 3.3 * (1 - t) ** .8 + .5

    def horn(tt, theta, depth, pos):
        x, y, z = pos
        if y < 4:
            return None
        ridge = (tt * 26) % 1
        if ridge < .18:
            return "polished_tuff" if tt < .85 else "iron_block"
        if ridge < .28:
            return "tuff"
        return "calcite" if smooth_noise(x + y, z * 2, 3, 2) < .6 else "smooth_quartz"
    k.sweep(pts, rad, horn, solid=True)


def crag(k, cx, cz, r):
    for x in range(int(cx - r) - 1, int(cx + r) + 2):
        for z in range(int(cz - r) - 1, int(cz + r) + 2):
            for y in range(1, int(r * 2) + 2):
                q = ((x - cx) / r) ** 2 + ((y - .5) / (r * 1.5)) ** 2 + ((z - cz) / (r * .8)) ** 2
                if q <= 1 + .3 * (smooth_noise(x * 3, z * 3 + y * 4, 2, 9) - .5):
                    top = q > .55 and y > r
                    k.set(x, y, z, "snow_block" if top else ("stone" if hash01(x, y, z) < .6 else "andesite"))


def refuge(k, a, r):
    """A stone refuge hut with a steep slate roof, open toward the outside."""
    at, along, outax = frame(a, r)
    for u in range(-4, 5):
        for v in range(-2, 3):
            x, z = at(u, v)
            wall = abs(u) == 4 or v == -2
            if wall:
                for y in range(1, 4):
                    k.set(x, y, z, "stone_bricks" if hash01(x, y, z) < .7 else "cobblestone")
    for u in range(-5, 6):
        for v in range(-3, 4):
            x, z = at(u, v)
            y = 6 - abs(v)
            if abs(v) == 0:
                k.set(x, 6, z, S("deepslate_tile_slab", type="bottom"))
            else:
                ux, uz = (math.cos(a), math.sin(a))
                f = facing_from(-ux, -uz) if v > 0 else facing_from(ux, uz)
                k.set(x, y, z, S("deepslate_tile_stairs", facing=f))
            if abs(u) == 4 and abs(v) < 3:
                for yy in range(4, y):
                    k.set(x, yy, z, "stone_bricks")
            if abs(v) <= 2 and abs(u) <= 4:
                k.set(x, y + 1, z, S("snow", layers=2)) if abs(v) > 0 else None
    for u in (-2, 0, 2):
        x, z = at(u, -1)
        k.chest(x, 1, z, outward(a), False)
    x, z = at(0, 1)
    hang(k, x, z, 3, reach=4)
