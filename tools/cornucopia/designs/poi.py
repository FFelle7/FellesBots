"""Rift Royale points of interest (F-Bots 1.1.8): small landmarks scattered over the map with better (tier 2) loot,
some guarded by an unkillable bot that never leaves. Each stays inside r = 12 so it fits on a levelled pad.

    poi_tower   a ruined watchtower with a stair inside and a chest on the top
    poi_shrine  a raised rift shrine: broken pillars round an amethyst spire
    poi_camp    a palisaded camp with three tents
"""
import math

from kit import Build, S, stair, slab, hash01, facing_from, polar


def _stone(x, y, z):
    v = hash01(x, y, z, 31)
    return "mossy_stone_bricks" if v < .25 else "cracked_stone_bricks" if v < .4 else "stone_bricks"


def pad(k, r, top, edge):
    for x in range(-r, r + 1):
        for z in range(-r, r + 1):
            d = math.hypot(x, z)
            if d <= r + .5:
                k.set(x, 0, z, edge if d > r - 1.5 else top(x, z) if callable(top) else top)


def tower():
    k = Build("poi_tower", "Ruined Watchtower", field="grass_block", fill="dirt")
    pad(k, 11, lambda x, z: "gravel" if hash01(x, 0, z, 2) < .2 else "coarse_dirt", "cobblestone")
    # a 9x9 shell up to the top floor (y = 13), a parapet with crenels, one corner fallen in
    for x in range(-4, 5):
        for z in range(-4, 5):
            if not (abs(x) == 4 or abs(z) == 4):
                continue
            broken = x >= 2 and z >= 2
            top = 15 if (x + z) % 2 == 0 else 14
            if broken:
                top = 9 + int(hash01(x, 2, z, 5) * 3)
            for y in range(1, top + 1):
                k.set(x, y, z, _stone(x, y, z))
            if abs(x) == 4 and abs(z) == 4 and not broken:
                k.set(x, top, z, "chiseled_stone_bricks")
    # arrow slits
    for y in (5, 9):
        for x, z in ((0, -4), (-4, 0), (4, 0)):
            k.clear(x, y, z)
            k.clear(x, y + 1, z)
    # door on the south side
    for y in (1, 2, 3):
        k.clear(0, y, 4)
    k.set(0, 4, 4, stair("stone_brick_stairs", "south", half="top"))
    # a stair climbing round the inside walls
    path = [(-3, 3), (-3, 2), (-3, 1), (-3, 0), (-3, -1), (-3, -2), (-3, -3), (-2, -3), (-1, -3), (0, -3), (1, -3),
            (2, -3), (3, -3), (3, -2), (3, -1), (3, 0), (3, 1), (3, 2)]
    for i, (x, z) in enumerate(path):
        y = 1 + i * 12 // (len(path) - 1)
        nx, nz = path[min(i + 1, len(path) - 1)]
        for yy in range(1, y):
            k.set(x, yy, z, _stone(x, yy, z))
        k.set(x, y, z, stair("stone_brick_stairs", facing_from(nx - x, nz - z) if i < len(path) - 1 else "west"))
    # the top floor at y = 13, open over the stair's end
    for x in range(-3, 4):
        for z in range(-3, 4):
            if (x, z) in ((3, 2), (3, 1), (3, 0)):
                continue
            k.set(x, 13, z, "spruce_planks")
    k.chest(-2, 1, 2, "east", True)
    k.chest(-1, 14, -1, "south", True)
    k.lantern(1, 14, -2)
    # rubble round the foot, heaviest under the fallen corner
    for i in range(46):
        a = hash01(i, 1, 7) * 2 * math.pi if i < 26 else math.radians(45) + (hash01(i, 1, 7) - .5) * 1.2
        r = 5.5 + hash01(i, 2, 7) * 3.5
        x, z = round(math.cos(a) * r), round(math.sin(a) * r)
        k.put(x, 1, z, "mossy_cobblestone" if i % 3 else slab("cobblestone_slab"))
    return k


def shrine():
    k = Build("poi_shrine", "Rift Shrine", field="grass_block", fill="dirt")
    pad(k, 11, "stone", "cobblestone")
    for x in range(-8, 9):
        for z in range(-8, 9):
            d = math.hypot(x, z)
            if d <= 8.5:
                k.set(x, 1, z, "polished_deepslate" if d < 7.5 else stair("deepslate_brick_stairs", facing_from(-x, -z)))
                if d < 7.5:
                    k.set(x, 1, z, "deepslate_tiles" if (x + z) % 2 == 0 else "polished_deepslate")
    # broken pillars
    for i in range(8):
        a = math.radians(i * 45)
        x, z = round(math.cos(a) * 6.5), round(math.sin(a) * 6.5)
        h = 3 + int(hash01(i, 1, 3) * 4)
        for y in range(2, 2 + h):
            k.set(x, y, z, "deepslate_bricks" if y % 3 else "chiseled_deepslate")
    # the spire: crying obsidian core with amethyst
    for y in range(2, 11):
        w = 1 if y < 6 else 0
        for x in range(-w, w + 1):
            for z in range(-w, w + 1):
                k.set(x, y, z, "crying_obsidian" if (x + y + z) % 3 else "obsidian")
    k.set(0, 11, 0, "amethyst_block")
    k.set(0, 12, 0, S("amethyst_cluster", facing="up"))
    for x, z in ((2, 0), (-2, 0), (0, 2), (0, -2)):
        k.set(x, 2, z, S("amethyst_cluster", facing="up"))
    for i in range(3):
        a = math.radians(i * 120 + 30)
        x, z = round(math.cos(a) * 4), round(math.sin(a) * 4)
        k.chest(x, 2, z, facing_from(x, z), True)
    for i in range(4):
        a = math.radians(i * 90 + 45)
        x, z = round(math.cos(a) * 3.5), round(math.sin(a) * 3.5)
        k.lantern(x, 2, z, kind="soul_lantern")
    return k


def camp():
    k = Build("poi_camp", "Raider Camp", field="grass_block", fill="dirt")
    pad(k, 11, lambda x, z: "coarse_dirt" if hash01(x, 0, z, 3) < .5 else "dirt_path" if hash01(x, 1, z, 3) < .3 else "podzol", "coarse_dirt")
    # palisade ring r = 10 with two gaps
    for i in range(72):
        a = math.radians(i * 5)
        if min(abs(math.degrees(a) - 90), abs(math.degrees(a) - 270)) < 14:
            continue
        x, z = round(math.cos(a) * 10), round(math.sin(a) * 10)
        h = 3 + (i % 2)
        for y in range(1, h + 1):
            k.set(x, y, z, S("spruce_log", axis="y"))
        k.set(x, h + 1, z, "spruce_fence")
    # three tents: wool ridges over a frame
    for t, (cx, cz) in enumerate(((-4, -3), (4, -3), (0, 4))):
        colour = ("white_wool", "brown_wool", "red_wool")[t]
        for dz in range(-2, 3):
            for dx in range(-2, 3):
                y = 3 - abs(dx)
                k.set(cx + dx, y, cz + dz, colour)
        for dz in (-2, 2):
            for y in range(1, 3):
                k.set(cx, y, cz + dz, "spruce_fence" if dz == -2 else "air")
        k.chest(cx, 1, cz, "south" if cz < 0 else "north", True)
    # a lantern post in the middle, barrels and hay
    for y in range(1, 4):
        k.set(0, y, 0, "spruce_fence")
    k.lantern(0, 4, 0)
    for x, z in ((6, 3), (-6, 3), (7, -1)):
        k.set(x, 1, z, S("barrel", facing="up"))
    k.set(-7, 1, -1, S("hay_block", axis="y"))
    return k


def build():
    return tower()


DESIGNS = {"poi_tower": tower, "poi_shrine": shrine, "poi_camp": camp}
