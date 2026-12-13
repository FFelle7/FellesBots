"""Voidscar Expanse (end_rift) - "The Void Horn".

A ring of obsidian and end-stone-brick arches stands on the scarred end-stone ground, crying obsidian weeping at
their keystones. Above the central dais floats the void horn - purpur and end stone banded with amethyst, ringed by
end rods - its mouth lowered over the dais where the treasure lies, held up by three slender purpur pylons. Chorus
groves, amethyst geodes and purpur shrines with the outer caches surround it.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (hang, plaza_floor, lane_offset, dais, lamp_post, ring_angles, pos_at, outward, inward, patch,
                    frame, catmull, poly_dist)

KEY = "end_rift"
TITLE = "The Void Horn - Voidscar Expanse"


def build():
    k = Build(KEY, TITLE, field="end_stone", fill="end_stone", subsoil="end_stone")

    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 15:
            return "end_stone_bricks" if off < 1.9 else "purpur_block"
        if abs(d - 41.5) <= .8:
            return "purpur_block"
        scar = abs(smooth_noise(x, z, 11, 3) - .5) < .02
        if scar and d > 15:
            return "obsidian"
        n = smooth_noise(x, z, 6, 8)
        return "end_stone" if n < .6 else ("calcite" if n < .8 else "smooth_basalt")
    plaza_floor(k, floor)

    # ---------------------------------------------------------------- the dais
    def body(x, y, z):
        return "end_stone_bricks"
    dais(k, [(14.5, 1), (11.5, 2)], body, "end_stone_brick_stairs",
         stair_where=lambda x, z, t: lane_offset(x, z)[0] <= 3.0,
         rim_block=lambda x, y, z: "purpur_block" if (x + z) % 2 else "end_stone_bricks")
    for x in range(-15, 16):
        for z in range(-15, 16):
            d = math.hypot(x, z)
            if d <= 11.0:
                ring = abs(d - 6.5) < .5 or abs(d - 9.5) < .5
                k.set(x, 2, z, "obsidian" if ring else ("purpur_block" if (x + z) % 2 else "end_stone_bricks"))
    deck = 3

    # ---------------------------------------------------------------- the arch ring at r 19 (on the lanes)
    for a in ring_angles(8):
        at, along, outax = frame(a, 19.5)
        for u in range(-5, 6):
            x, z = at(u, 0)
            for y in range(1, 12):
                rise = math.sqrt(max(0, 4.3 ** 2 - u * u))
                if y <= 4 + rise and abs(u) <= 4:
                    continue
                if y > 11:
                    continue
                k.set(x, y, z, "obsidian" if abs(u) == 5 or y == 11 else "end_stone_bricks")
        x, z = at(0, 0)
        k.set(x, 10, z, "crying_obsidian")
        k.set(x, 12, z, S("end_rod", facing="up"))

    # ---------------------------------------------------------------- the floating void horn
    ctrl = [(4.5, 10.5, 0), (1.0, 13.0, 0), (-3.5, 15.5, 1.5), (-7.0, 19.0, 3.0), (-6.5, 24.0, 2.0),
            (-2.5, 26.0, 0), (.5, 24.0, -1.0)]
    rad = [4.0, 3.6, 3.0, 2.4, 1.8, 1.2, .7]
    P, R = catmull(ctrl, rad, per=30)

    def void(t, theta, depth, pos):
        if t > .965:
            return "crying_obsidian" if hash01(*pos) < .3 else "obsidian"
        if abs((t * 9) % 1 - .5) > .42:
            return "amethyst_block"
        if depth > .8:
            return "purpur_pillar" if False else "purpur_block"
        return "purpur_block" if math.sin(theta * 2 + t * 9) > -.2 else "end_stone_bricks"
    k.sweep(P, R, void, thickness=1.2)
    # end rods bristling from the amethyst bands
    for i in range(0, len(P), 10):
        t = i / (len(P) - 1)
        if abs((t * 9) % 1 - .5) > .42 and t < .9:
            p = P[i]
            for ang in (math.pi / 2, math.pi / 2 + 2.1, math.pi / 2 - 2.1):
                q = p + np.array([0, math.sin(ang), math.cos(ang)]) * (R[i] + 1)
                face = "up" if math.sin(ang) > .5 else ("south" if math.cos(ang) > 0 else "north")
                k.put(round(q[0]), round(q[1]), round(q[2]), S("end_rod", facing=face))
    # three slender pylons holding it
    for (x, z, top) in ((-4, -4, 14), (-6, 5, 17), (5, -5, 10)):
        for y in range(deck, top):
            k.set(x, y, z, S("purpur_pillar", axis="y"))
        k.set(x, top, z, "end_stone_bricks")
    # glow inside the mouth
    hang(k, 2, 0, deck + 3, kind="lantern", chain="iron_chain", reach=12)
    k.set(0, 2, 0, "sea_lantern") if False else k.set(0, 2, 0, "pearlescent_froglight")

    # ---------------------------------------------------------------- centre chests
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 8.0)
        k.chest(x, deck, z, outward(a), True)
    for x, z, f in ((5, -2, "south"), (5, 2, "north"), (2, -2, "south"), (2, 2, "north")):
        k.chest(x, deck, z, f, True)

    # ---------------------------------------------------------------- chorus groves, geodes and shrines
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        shrine(k, a, 31.5)
        x, z = pos_at(a - .22, 25.0)
        chorus(k, x, z, i)
        x, z = pos_at(a + .22, 23.0)
        geode(k, x, z, i)
    return k


def chorus(k, cx, cz, seed):
    """A chorus plant on its end-stone foot, branching, with flowers at the tips."""
    k.set(cx, 0, cz, "end_stone")
    stems = {(cx, 1, cz)}
    tips = [(cx, 1, cz)]
    h = 4 + int(hash01(seed, 0, 1) * 3)
    for y in range(2, h + 1):
        stems.add((cx, y, cz))
    for i, (dx, dz) in enumerate(((1, 0), (-1, 0), (0, 1), (0, -1))):
        if hash01(seed, i, 2) < .6:
            by = 2 + int(hash01(seed, i, 3) * (h - 2))
            stems.add((cx + dx, by, cz + dz))
            for y in range(by + 1, by + 3):
                stems.add((cx + dx, y, cz + dz))
            tips.append((cx + dx, by + 3, cz + dz))
    tips.append((cx, h + 1, cz))
    for p in stems:
        k.set(*p, "chorus_plant")
    for p in tips[1:]:
        k.set(*p, S("chorus_flower", age=5))
    # chorus plant connections
    for (x, y, z) in stems:
        props = {}
        for d, (dx, dy, dz) in {"north": (0, 0, -1), "south": (0, 0, 1), "east": (1, 0, 0), "west": (-1, 0, 0),
                                "up": (0, 1, 0), "down": (0, -1, 0)}.items():
            n = k.get(x + dx, y + dy, z + dz)
            props[d] = "true" if n.startswith("chorus") or (d == "down" and n == "end_stone") else "false"
        k.set(x, y, z, S("chorus_plant", **props))


def geode(k, cx, cz, seed):
    for x in range(cx - 3, cx + 4):
        for z in range(cz - 3, cz + 4):
            for y in range(1, 5):
                q = ((x - cx) / 2.6) ** 2 + ((y - .5) / 2.6) ** 2 + ((z - cz) / 2.6) ** 2
                if q <= 1:
                    k.set(x, y, z, "smooth_basalt" if q > .75 else ("calcite" if q > .5 else "amethyst_block"))
    # a cracked side showing the crystals
    for y in range(1, 3):
        k.clear(cx + 2, y, cz)
    k.set(cx + 1, 1, cz, S("amethyst_cluster", facing="up"))


def shrine(k, a, r):
    at, along, outax = frame(a, r)
    for u in range(-4, 5):
        for v in range(-2, 3):
            x, z = at(u, v)
            if v == -2 or abs(u) == 4:
                for y in range(1, 4):
                    k.set(x, y, z, S("purpur_pillar", axis="y") if abs(u) == 4 else "purpur_block")
            k.set(x, 4, z, S("purpur_slab", type="bottom") if abs(u) < 4 and v > -2 else "purpur_block")
    for u in (-4, 4):
        x, z = at(u, 2)
        k.set(x, 5, z, S("end_rod", facing="up"))
    for u in (-2, 0, 2):
        x, z = at(u, -1)
        k.chest(x, 1, z, outward(a), False)
    x, z = at(0, 1)
    hang(k, x, z, 3, kind="lantern", reach=2)
