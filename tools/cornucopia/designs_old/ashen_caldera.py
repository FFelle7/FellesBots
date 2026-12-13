"""Ashen Caldera - "The Crucible Horn Foundry".

A foundry of polished blackstone and basalt on the ash plain: an open arcaded hall with two smoking stacks, and
above its casting floor a great crucible horn of blackstone banded in gilded stone, tipped forward on chained
trunnions, pouring a frozen stream of molten gold into the casting basin below. Crimson growth creeps over basalt
outcrops, and forge sheds with glowing hearths hold the outer caches. Nothing that burns is underfoot.
"""
import math

import numpy as np

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (hang, plaza_floor, lane_offset, dais, lamp_post, ring_angles, pos_at, outward, inward, patch,
                    frame, catmull, poly_dist)

KEY = "ashen_caldera"
TITLE = "The Crucible Horn Foundry - Ashen Caldera"


def oct_d(x, z, r):
    return poly_dist(x, z, 8, r / math.cos(math.pi / 8), math.pi / 8)


def build():
    k = Build(KEY, TITLE, field="smooth_basalt", fill="basalt", subsoil="blackstone")

    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 15:
            return "polished_blackstone_bricks" if off < 1.9 else "polished_blackstone"
        if abs(d - 41.5) <= .8:
            return "polished_blackstone"
        n = smooth_noise(x, z, 7, 5)
        if n > .72:
            return "tuff"
        if n < .2:
            return "crimson_nylium"
        return "smooth_basalt" if n > .45 else "blackstone"
    plaza_floor(k, floor)
    for x in range(-44, 45):
        for z in range(-44, 45):
            if k.get(x, 0, z) == "crimson_nylium" and hash01(x, 1, z) < .18 and lane_offset(x, z)[0] > 3:
                k.set(x, 1, z, "crimson_roots")

    # ---------------------------------------------------------------- foundry platform and hall
    def body(x, y, z):
        return "polished_blackstone_bricks" if hash01(x, y, z) < .8 else "cracked_polished_blackstone_bricks"
    dais(k, [(15.5, 1), (12.5, 2)], body, "polished_blackstone_brick_stairs", shape=oct_d,
         stair_where=lambda x, z, t: lane_offset(x, z)[0] <= 3.0,
         rim_block=lambda x, y, z: "gilded_blackstone" if (x * 5 + z) % 11 == 0 else "polished_blackstone")
    for x in range(-16, 17):
        for z in range(-16, 17):
            if oct_d(x, z, 12.5) <= -.5:
                k.set(x, 2, z, "polished_basalt" if (x + z) % 2 else "smooth_basalt")
    deck = 3
    # the casting basin in the middle: a sunken square edged in gilded stone, a pool of 'molten' gold
    for x in range(-3, 4):
        for z in range(-3, 4):
            edge = max(abs(x), abs(z)) == 3
            k.set(x, 2, z, "gilded_blackstone" if edge else "gold_block")
            if not edge:
                k.set(x, 1, z, "shroomlight")
    # the hall: eight blackstone piers and arches on an octagon, a heavy ring beam
    for a in ring_angles(8, math.pi / 8):
        x, z = pos_at(a, 10.6)
        for dx in (0, 1):
            for dz in (0, 1):
                for y in range(deck, deck + 9):
                    k.set(x + dx - (1 if x < 0 else 0), y, z + dz - (1 if z < 0 else 0),
                          "polished_blackstone_bricks" if y % 4 else "chiseled_polished_blackstone")
    for x in range(-12, 13):
        for z in range(-12, 13):
            dd = oct_d(x, z, 11.0)
            if -1.5 <= dd <= .3:
                a = math.atan2(z, x)
                rel = ((a - math.pi / 8) % (math.pi / 4)) - math.pi / 8
                along = math.hypot(x, z) * math.sin(rel)
                rise = math.sqrt(max(0, 3.2 ** 2 - along ** 2))
                for y in range(deck + 6, deck + 11):
                    if y >= deck + 6 + rise - .5 or y >= deck + 9:
                        k.set(x, y, z, "polished_blackstone_bricks" if y < deck + 10 else "polished_blackstone")
    # two chimney stacks on the north and south, with glowing tops
    for ang in (math.pi / 2 + math.pi / 8, -math.pi / 2 - math.pi / 8):
        cx, cz = pos_at(ang, 14.0)
        for y in range(1, 30):
            r = 2.4 - y * .025
            for x in range(cx - 3, cx + 4):
                for z in range(cz - 3, cz + 4):
                    d = math.hypot(x - cx, z - cz)
                    if r - 1.1 < d <= r:
                        k.set(x, y, z, "polished_blackstone_bricks" if y % 6 else "gilded_blackstone")
        for x in range(cx - 1, cx + 2):
            for z in range(cz - 1, cz + 2):
                k.set(x, 29, z, "magma_block" if (x, z) == (cx, cz) else "blackstone")

    # ---------------------------------------------------------------- the crucible horn, tipped to pour
    ctrl = [(-11.0, 27.0, 0), (-8.0, 24.0, 0), (-5.0, 22.0, 0), (-1.5, 20.6, 0), (1.0, 18.2, 0)]
    rad = [1.2, 2.4, 3.5, 4.2, 4.6]
    P, R = catmull(ctrl, rad, per=40)

    def crucible(t, theta, depth, pos):
        if t > .965:
            return "gilded_blackstone"
        if abs((t * 7) % 1 - .5) > .4:
            return "gilded_blackstone"
        if depth > .9:
            return "orange_stained_glass" if t > .6 else "magma_block"
        return "polished_blackstone" if smooth_noise(pos[0] * 2, pos[1] * 2 + pos[2], 3, 4) < .6 else "blackstone"
    k.sweep(P, R, crucible, thickness=1.3)
    # trunnion pylons: two blackstone towers rising through the hall carry the crucible's pivots
    for z in (-6, 6):
        for y in range(deck, 22):
            for dx in (-1, 0):
                k.set(-3 + dx, y, z, "polished_blackstone_bricks" if y % 5 else "gilded_blackstone")
        k.set(-3, 22, z, "iron_block")
        k.set(-4, 22, z, "iron_block")
        for zz in range(min(z, 0) + (1 if z < 0 else 0), max(z, 0) + (0 if z < 0 else 0)):
            pass
    for z in (-5, -4, 4, 5):
        k.set(-3, 21, z, "iron_block")
    # the pour: a twisting stream of gold falling from the lip into the basin
    for y in range(deck, 18):
        x = round(1.0 + .4 * math.sin(y))
        k.set(x, y, 0, "gold_block" if y % 3 else "orange_stained_glass")
        if y < deck + 2:
            k.set(x + 1, y, 0, "raw_gold_block")
    for x, z in ((2, 2), (-2, -2), (2, -2), (-2, 2)):
        hang(k, x, z, deck + 4, kind="soul_lantern", reach=10)

    # ---------------------------------------------------------------- centre chests
    for a in ring_angles(8, 0):
        x, z = pos_at(a, 6.0)
        k.chest(x, deck, z, outward(a), True)
    for a in (math.pi / 8 * s for s in (1, -1, 7, -7)):
        x, z = pos_at(a, 13.8)
        k.chest(x, 2, z, outward(a), True)

    # ---------------------------------------------------------------- outcrops and forge sheds
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        forge(k, a, 31.0)
        for da, r in ((-.24, 22.5), (.23, 24.5)):
            x, z = pos_at(a + da, r)
            outcrop(k, x, z, i)
    for a in ring_angles(8):
        at, _, _ = frame(a, 18.0)
        for u in (-4, 4):
            x, z = at(u, 0)
            lamp_post(k, x, z, 1, "polished_blackstone_wall", 2, None, S("soul_lantern"), foot="gilded_blackstone")
    return k


def outcrop(k, cx, cz, seed):
    for x in range(cx - 3, cx + 4):
        for z in range(cz - 3, cz + 4):
            for y in range(1, 6):
                q = ((x - cx) / 2.6) ** 2 + ((y - .2) / 4.0) ** 2 + ((z - cz) / 2.2) ** 2
                if q <= 1 + .3 * (smooth_noise(x * 3, z * 3 + y * 2, 2, seed) - .5):
                    k.set(x, y, z, S("basalt", axis="y") if hash01(x, y, z) < .7 else "blackstone")
    k.put(cx, 1, cz + 3, "crimson_nylium") if False else None


def forge(k, a, r):
    """A forge shed: blackstone walls, a glowing hearth behind glass, a chain-hung lantern, three caches."""
    at, along, outax = frame(a, r)
    for u in range(-4, 5):
        for v in range(-2, 3):
            x, z = at(u, v)
            if v == -2 or abs(u) == 4:
                for y in range(1, 4):
                    k.set(x, y, z, "polished_blackstone_bricks")
            k.set(x, 4, z, "polished_blackstone_brick_slab" if False else S("polished_blackstone_slab", type="bottom")
                  if abs(u) < 4 and v > -2 else "polished_blackstone_bricks")
    x, z = at(0, -2)
    k.set(x, 2, z, "shroomlight")
    x, z = at(0, -3)
    k.set(x, 2, z, "blackstone")
    for u in (-2, 0, 2):
        x, z = at(u, -1)
        k.chest(x, 1, z, outward(a), False)
    x, z = at(-3, 1)
    k.set(x, 1, z, "anvil")
    x, z = at(0, 1)
    hang(k, x, z, 3, kind="soul_lantern", reach=2)
