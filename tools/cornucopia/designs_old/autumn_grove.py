"""Autumn Grove - "The Harvest Horn".

The original woven harvest horn - reeds, walnut and copper bindings with a gold-and-copper lip - now sits on a
stone and poplar harvest deck under eight curved cruck-frame gateways hung with autumn leaves. Poplars in red, orange
and yellow stand between the lanes, leaf litter drifts across the grass and laden harvest wagons carry the caches.
"""
import math

from kit import Build, S, stair, slab, log, facing_from, hash01, smooth_noise
from common import (plaza_floor, lane_offset, dais, lamp_post, hanging_lantern, ring_angles, pos_at, outward,
                    inward, patch, frame, poly_dist)
from legacy_harvest import horn as woven_horn

KEY = "autumn_grove"
TITLE = "The Harvest Horn - Autumn Grove"

LEAVES = ["orange_poplar_leaves", "red_poplar_leaves", "yellow_poplar_leaves"]


def build():
    k = Build(KEY, TITLE, field="grass_block", fill="dirt")

    # ---------------------------------------------------------------- plaza
    def floor(x, z, d, a):
        off, rel = lane_offset(x, z)
        if off <= 2.6 and d > 14:
            if off > 1.9:
                return "mossy_cobblestone" if hash01(x, 0, z) < .5 else "cobblestone"
            return "packed_mud" if hash01(x, 1, z) < .3 else "coarse_dirt"
        if abs(d - 23.5) < 1.0:
            return "stone_bricks" if abs(d - 23.5) < .5 else "mossy_stone_bricks"
        if patch(x, z, 8, 2, .62):
            return "podzol"
        if patch(x, z, 10, 9, .8):
            return "moss_block"
        return "grass_block"
    plaza_floor(k, floor)
    for x in range(-44, 45):
        for z in range(-44, 45):
            d = math.hypot(x, z)
            if 14 < d < 45 and k.get(x, 0, z) in ("grass_block", "podzol", "moss_block"):
                if lane_offset(x, z)[0] < 2.2:
                    continue
                v = smooth_noise(x, z, 5, 13)
                if v > .42 and hash01(x, 1, z, 3) < .7:
                    k.set(x, 1, z, S("leaf_litter", segment_amount=1 + int(hash01(x, 2, z) * 4),
                                     facing=["north", "east", "south", "west"][int(hash01(x, 4, z) * 4)]))

    # ---------------------------------------------------------------- the harvest deck
    def oct_shape(x, z, r):
        return poly_dist(x, z, 8, r / math.cos(math.pi / 8), math.pi / 8)

    def body(x, y, z):
        return "stone_bricks" if smooth_noise(x, z + y * 5, 4, 1) < .6 else "mossy_stone_bricks"

    def stairs_here(x, z, tier):
        return lane_offset(x, z)[0] <= 3.3

    dais(k, [(17.0, 1), (14.0, 2), (11.0, 3)], body, "stone_brick_stairs", shape=oct_shape, stair_where=stairs_here,
         rim_block=lambda x, y, z: "chiseled_stone_bricks" if (x + z) % 5 == 0 else "stone_bricks")
    for x in range(-18, 19):
        for z in range(-18, 19):
            if oct_shape(x, z, 11.0) <= -.5:
                # poplar deck boards running east-west with dark seams
                k.set(x, 3, z, "poplar_planks" if z % 4 else "stripped_poplar_wood")
            for y in (1, 2):
                if k.get(x, y, z) in ("stone_bricks", "mossy_stone_bricks") and k.empty(x, y + 1, z):
                    k.set(x, y, z, "podzol" if (x * 3 + z) % 7 else "coarse_dirt")
    # pumpkins and leaf drifts on the lower terraces, away from the stairs
    for x in range(-18, 19):
        for z in range(-18, 19):
            for y in (1, 2):
                if k.get(x, y, z) in ("podzol", "coarse_dirt") and k.empty(x, y + 1, z):
                    h = hash01(x, y, z, 6)
                    if h < .12:
                        k.set(x, y + 1, z, S("carved_pumpkin", facing=outward(math.atan2(z, x))) if h < .03 else "pumpkin")
                    elif h < .18:
                        k.set(x, y + 1, z, S("jack_o_lantern", facing=outward(math.atan2(z, x))))
                    elif h < .5:
                        k.set(x, y + 1, z, S("leaf_litter", segment_amount=3, facing="north"))

    # ---------------------------------------------------------------- the woven horn and its trestles
    for x in (-19, -13):
        mid = -4 if x == -19 else -2
        top = 10 if x == -19 else 8
        for dz in range(-2, 3):
            for y in range(1, top + 1):
                if abs(dz) < 2 and 2 < y < top - 1:
                    continue
                k.set(x, y, mid + dz, "poplar_wood" if y in (1, top) else
                      "stripped_poplar_wood" if y >= top - 1 else S("poplar_log", axis="y"))
    shell = {}
    woven_horn(shell)
    for p, b in shell.items():
        k.set(*p, b)
    # the spill: hay, pumpkins and melons in two drifts parting round the east stair
    for side in (-1, 1):
        end = 19 if side > 0 else 15
        for x in range(7, end + 1):
            t = (x - 7) / (end - 7)
            mid = side * round(5 + 2 * math.sin(t * math.pi) + t)
            width = round(2.35 * (1 - t))
            for dz in range(-width, width + 1):
                z = mid + dz
                base = max([y for y in range(0, 4) if not k.empty(x, y, z)] or [0])
                if abs(z) <= 3:
                    continue
                layer = 1 + (1 if x < 12 and abs(dz) < width else 0)
                for y in range(1, layer + 1):
                    pat = (x + z * 2 + y) % 9
                    if pat < 3:
                        k.set(x, base + y, z, S("hay_block", axis="x" if (x + dz) % 2 == 0 else "z"))
                    else:
                        k.set(x, base + y, z, "pumpkin" if pat < 6 else "melon")

    # ---------------------------------------------------------------- centre chests
    for a in ring_angles(8, 0):
        x, z = round(2.6 * math.cos(a) + .5) - (1 if math.cos(a) < -.1 else 0), round(2.6 * math.sin(a))
        x, z = math.floor(.5 + math.cos(a) * 2.6), math.floor(.5 + math.sin(a) * 2.6)
        k.chest(x, 4, z, outward(a), True)
    for a in (math.pi / 8 * s for s in (3, -3, 5, -5)):
        x, z = pos_at(a, 12.6)
        k.set(x, 2, z, "chiseled_stone_bricks")
        k.chest(x, 3, z, outward(a), True)
    # lantern standards at the deck corners
    for x in (-9, 9):
        for z in (-8, 8):
            k.set(x, 4, z, "chiseled_stone_bricks")
            k.set(x, 5, z, "poplar_fence")
            k.set(x, 6, z, "poplar_fence")
            k.set(x, 7, z, S("jack_o_lantern", facing="east" if x > 0 else "west"))

    # ---------------------------------------------------------------- cruck gateways on the lanes
    for a in ring_angles(8):
        cruck(k, a, 20.0)
    # autumn poplars between the lanes, and harvest wagons with the outer caches
    for i, a in enumerate(ring_angles(8, math.pi / 8)):
        wagon(k, a, 31.0, i)
        for da, r in ((-.22, 26.0), (.24, 27.5), (.05, 40.0)):
            x, z = pos_at(a + da, r)
            poplar(k, x, z, 9 + int(hash01(x, 0, z) * 5), LEAVES[int(hash01(z, 1, x) * 3)])
    return k


def cruck(k, a, r):
    """Two curved poplar blades meeting over the lane, a collar beam, a lantern and a garland of leaves."""
    at, along, outax = frame(a, r)
    pts = []
    for side in (-1, 1):
        for i in range(0, 41):
            t = i / 40
            # blades rise from the lane edges and curve in to the apex
            u = side * (5.0 * math.cos(t * math.pi / 2) ** .7)
            y = 1 + 10.5 * math.sin(t * math.pi / 2)
            for v in (-1, 0):
                x, z = at(round(u), v)
                k.set(x, round(y), z, S("poplar_wood", axis="y"))
    for u in range(-3, 4):
        x, z = at(u, 0)
        k.set(x, 8, z, S("stripped_poplar_log", axis=along))
        x, z = at(u, -1)
        k.set(x, 8, z, S("stripped_poplar_log", axis=along))
    for u in range(-5, 6):
        for v in (-1, 0):
            x, z = at(u, v)
            top = max([y for y in range(1, 13) if not k.empty(x, y, z)] or [0])
            if top:
                k.set(x, top + 1, z, LEAVES[(u + v) % 3])
    x, z = at(0, 0)
    hanging_lantern(k, x, 7, z, chain="iron_chain", drop=1)
    for u in (-5, 5):
        x, z = at(u, 0)
        k.set(x, 0, z, "chiseled_stone_bricks")


def poplar(k, cx, cz, h, leaf):
    for y in range(1, h):
        k.set(cx, y, cz, S("poplar_log", axis="y"))
    for y in range(4, h + 3):
        rr = 2.3 * math.sin(math.pi * (y - 3) / (h + 1)) + .3
        for x in range(cx - 3, cx + 4):
            for z in range(cz - 3, cz + 4):
                if math.hypot(x - cx, z - cz) <= rr and hash01(x, y, z, 2) < .92:
                    k.put(x, y, z, leaf)
    k.put(cx, h + 3, cz, leaf)


def wagon(k, a, r, i):
    at, along, outax = frame(a, r)
    # bed of the wagon on four wheels, along the ring
    for u in range(-3, 4):
        for v in (-1, 0, 1):
            x, z = at(u, v)
            k.set(x, 2, z, S("spruce_slab", type="top") if abs(v) < 1 else "spruce_planks")
    for u in (-2, 2):
        for v in (-2, 2):
            x, z = at(u, v)
            k.set(x, 1, z, S("dark_oak_trapdoor", facing=outward(a) if v > 0 else inward(a), open="true", half="bottom"))
            x2, z2 = at(u, v // 2)
            k.set(x2, 1, z2, S("stripped_dark_oak_log", axis=outax))
    # sides and the load
    for u in range(-3, 4):
        for v in (-1, 1):
            x, z = at(u, v)
            k.set(x, 3, z, "spruce_fence")
        x, z = at(u, 0)
        k.set(x, 3, z, ["pumpkin", S("hay_block", axis=along), "melon", S("hay_block", axis=along)][(u + i) % 4])
        if abs(u) <= 1:
            k.set(x, 4, z, S("hay_block", axis=along) if u == 0 else "pumpkin")
    # shaft
    for u in (4, 5):
        x, z = at(u, 0)
        k.set(x, 2, z, "spruce_fence")
    # the caches on the inner side, a lamp post at the back
    for u in (-2, 0, 2):
        x, z = at(u, -3)
        k.chest(x, 1, z, inward(a), False)
    x, z = at(-5, -2)
    lamp_post(k, x, z, 1, "spruce_fence", 3, None, S("jack_o_lantern", facing=inward(a)), foot="cobblestone")
