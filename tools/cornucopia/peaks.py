"""Shared arena generator with six outer peaks, a bridge ring and six central chests."""
import math

from kit import Build, S, hash01, smooth_noise
from common import plaza_floor, lane_offset, ring_angles, pos_at, outward


class Style:
    def __init__(self, key, title, field, fill, floor, lane, rock, cap, wood, rail, lantern, crown, accent=None,
                 subsoil="stone", rim_plants=None):
        self.__dict__.update(locals())


def _rock(style, x, y, z):
    v = hash01(x // 2, y // 3, z // 2, 3)
    a = smooth_noise(x * 1.3 + y * .5, z * 1.3 - y * .4, 4, 7)
    if style.accent and a < .14:
        return style.accent
    return style.rock[int(v * len(style.rock))]


def massif(k, style, cx, cz, base_r, height, seed, arches):
    """A blocky sculpted mass: 3 leaning sub-spires fused together, stepped every 3 blocks; arches cut through."""
    subs = [(0.0, 0.0, 1.0, 1.0)]
    for i in range(2):
        a = 2 * math.pi * hash01(seed, i, 1)
        subs.append((math.cos(a) * base_r * .45, math.sin(a) * base_r * .45, .65, .55 + .25 * hash01(seed, i, 2)))
    rockset = set(style.rock) | ({style.accent} if style.accent else set())
    for (ox, oz, rs, hs) in subs:
        h = int(height * hs)
        lean = (hash01(seed, int(ox * 7), 3) - .5) * .3, (hash01(seed, int(oz * 7), 4) - .5) * .3
        for y in range(1, h + 1):
            t = y / h
            yb = (y // 3) * 3
            r = base_r * rs * (1 - .74 * t ** 1.5) + .6
            R = int(r) + 4
            px, pz = cx + ox + lean[0] * y, cz + oz + lean[1] * y
            for x in range(int(px) - R, int(px) + R + 1):
                for z in range(int(pz) - R, int(pz) + R + 1):
                    dx, dz = x - px, z - pz
                    a = math.atan2(dz, dx)
                    lump = 1.8 * smooth_noise(a * 2.2 + seed * 3, yb / 4.0, 1, seed) - .7
                    if math.hypot(dx, dz) <= r + lump:
                        k.set(x, y, z, _rock(style, x, y, z))
    for (ax, az, half, hgt) in arches:
        for s in range(-int(base_r) - 8, int(base_r) + 9):
            for w in range(-int(half) - 1, int(half) + 2):
                top = hgt + math.sqrt(max(0, (half + .5) ** 2 - w * w)) * 1.4
                if abs(w) > half + .3:
                    continue
                x, z = round(cx + ax * s - az * w), round(cz + az * s + ax * w)
                for y in range(1, int(top) + 1):
                    k.clear(x, y, z)
    # caps: thick on the summits, on broad ledges elsewhere (never a speckle on single blocks)
    R = int(base_r) + 8
    for x in range(cx - R, cx + R + 1):
        for z in range(cz - R, cz + R + 1):
            col = [y for y in range(1, height + 2) if k.get(x, y, z) in rockset]
            if not col:
                continue
            for y in col:
                if not k.empty(x, y + 1, z):
                    continue
                n = sum(k.get(x + dx, y, z + dz) in rockset or k.get(x + dx, y, z + dz) == style.cap
                        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
                if y == col[-1] and y > height * .45 or n >= 3:
                    k.set(x, y, z, style.cap)
                    if y > height * .6 and k.get(x, y - 1, z) in rockset:
                        k.set(x, y - 1, z, style.cap)
    return round(cx), round(cz)


def crown(k, style, x, y, z, seed, size=1.0):
    kind = style.crown
    tops = [yy for yy in range(y - 12, y + 12) if not k.empty(x, yy, z)]
    y = (max(tops) + 1) if tops else y
    if kind == "ice":
        for i in range(6):
            a = 2 * math.pi * i / 6 + seed
            ox, oz = round(math.cos(a) * 2 * size), round(math.sin(a) * 2 * size)
            h = int((5 + 6 * hash01(seed, i, 1)) * size)
            for s in range(h):
                w = 1 if s < h * .25 else 0
                for dx in range(-w, w + 1):
                    for dz in range(-w, w + 1):
                        k.set(x + ox + dx, y + s - 1, z + oz + dz,
                              "blue_ice" if s < h * .35 else ("packed_ice" if s < h * .7 else "light_blue_stained_glass"))
    elif kind == "tree":
        for s in range(int(6 * size)):
            k.set(x, y + s, z, S("oak_log", axis="y"))
        k.ellipsoid(x, y + 6 * size, z, 5 * size, 3 * size, 5 * size,
                    lambda a, b, c: "oak_leaves" if hash01(a, b, c, seed) < .85 else "azalea_leaves")
    elif kind == "fungus":
        for s in range(int(5 * size)):
            k.set(x, y + s, z, S("crimson_stem", axis="y"))
        k.ellipsoid(x, y + 5 * size, z, 5 * size, 2.5 * size, 5 * size,
                    lambda a, b, c: "shroomlight" if hash01(a, b, c, seed) < .1 else "nether_wart_block",
                    ymin=int(y + 4 * size))
        for i in range(10):
            a = 2 * math.pi * i / 10
            px, pz = round(x + math.cos(a) * 4.5 * size), round(z + math.sin(a) * 4.5 * size)
            for d in range(1, 3 + i % 3):
                k.put(px, int(y + 4 * size) - d, pz, "weeping_vines_plant" if d < 2 + i % 3 else "weeping_vines")
    elif kind == "chorus":
        for i in range(5):
            a = 2 * math.pi * i / 5 + seed
            ox, oz = round(math.cos(a) * 2 * size), round(math.sin(a) * 2 * size)
            h = int((4 + 5 * hash01(seed, i, 2)) * size)
            for s in range(h):
                k.set(x + ox, y + s - 1, z + oz, "purpur_pillar" if s < h - 2 else "amethyst_block")
            k.set(x + ox, y + h - 1, z + oz, S("end_rod", facing="up"))
            k.ellipsoid(x + ox, y + h - 3, z + oz, 1.6, 1.6, 1.6, "amethyst_block")
    elif kind == "mesa":
        for dx in range(-4, 5):
            for dz in range(-4, 5):
                if math.hypot(dx, dz) <= 4.3:
                    k.set(x + dx, y, z + dz, "smooth_red_sandstone")
                    k.set(x + dx, y - 1, z + dz, "red_terracotta")
        k.set(x, y + 1, z, "dead_bush") if False else None


def bridge(k, style, a, b, y, sag=3.0, tower=True):
    (x0, z0), (x1, z1) = a, b
    L = math.hypot(x1 - x0, z1 - z0)
    n = int(L * 2) + 1
    ux, uz = (x1 - x0) / L, (z1 - z0) / L
    px, pz = -uz, ux
    for i in range(n + 1):
        t = i / n
        x, z = x0 + (x1 - x0) * t, z0 + (z1 - z0) * t
        yy = round(y - sag * math.sin(math.pi * t))
        for w in (-1, 0, 1):
            q = (round(x + px * w), yy, round(z + pz * w))
            if k.empty(*q) or k.get(*q).endswith("_slab") or "planks" in k.get(*q):
                k.set(*q, S(style.wood + "_slab", type="top") if i % 4 else style.wood + "_planks")
        for w in (-2, 2):
            q = (round(x + px * w), yy + 1, round(z + pz * w))
            if k.empty(*q):
                k.set(*q, style.rail)
        if i % 8 == 4:
            q = (round(x), yy - 1, round(z))
            if k.empty(*q):
                k.set(*q, S("iron_chain", axis="y"))
                k.set(q[0], q[1] - 1, q[2], S(style.lantern, hanging="true"))
    if tower:
        # a ladder tower at the bridge's low point: a log post from the ground with ladders on its outer face
        x, z = round((x0 + x1) / 2 + px * 3), round((z0 + z1) / 2 + pz * 3)
        top = round(y - sag)
        face = "south" if pz > .5 else "north" if pz < -.5 else ("east" if px > 0 else "west")
        dx, dz = {"north": (0, -1), "south": (0, 1), "east": (1, 0), "west": (-1, 0)}[face]
        for yy in range(1, top + 1):
            k.set(x, yy, z, S(style.wood + "_log", axis="y") if style.wood not in ("crimson", "warped") else
                  S(style.wood + "_stem", axis="y"))
            k.set(x + dx, yy, z + dz, S("ladder", facing=face))
        for w in (-1, 0, 1):
            k.set(round(x - px * 1 + px * 0), top, round(z - pz * 1), S(style.wood + "_slab", type="top"))


def build(style):
    """1.0.7: a bigger, rounder centre. Plaza radius 60, a larger central massif with a three-way crossing hall,
    six outer peaks on a circle joined by a ring of bridges, six lanes through their arches, exactly six chests."""
    k = Build(style.key, style.title, field=style.field, fill=style.fill, subsoil=style.subsoil)
    phase = math.pi / 6

    def floor(x, z, d, a):
        off, _ = lane_offset(x, z, lanes=6, phase=phase)
        if off <= 2.6 and d > 26:
            return style.lane[int(hash01(x, 0, z) * len(style.lane))]
        # a paved ring road at the foot of the outer peaks makes the circle read from above
        if 51.5 <= d <= 54.5:
            return style.lane[int(hash01(x, 1, z) * len(style.lane))]
        return style.floor[int(smooth_noise(x, z, 9, 3) * len(style.floor)) % len(style.floor)]
    plaza_floor(k, floor)

    axes = [(math.cos(a), math.sin(a), 6.5, 11) for a in (phase, phase + math.pi / 3, phase + 2 * math.pi / 3)]
    centre = massif(k, style, 0, 0, 12.5, 74, 1, axes)
    crown(k, style, 0, 72, 0, 1, 1.7)
    outer = []
    for i, a in enumerate(ring_angles(6, phase)):
        x, z = pos_at(a, 40)
        h = 46 + int(hash01(i, 0, 7) * 12)
        massif(k, style, x, z, 7.5, h, i + 2, [(math.cos(a), math.sin(a), 4.5, 10)])
        crown(k, style, x, h, z, i + 2, 1.1)
        outer.append(((x, z), h))
    for (p, h) in outer:
        bridge(k, style, centre, p, 38, sag=4.0, tower=False)
    for i in range(6):
        (p, h), (q, h2) = outer[i], outer[(i + 1) % 6]
        bridge(k, style, p, q, min(h, h2) - 14, sag=4.5)

    # exactly six chests, in the crossing hall, one between each pair of passages
    for a in ring_angles(6, 0):
        x, z = pos_at(a, 4.5)
        k.chest(x, 1, z, outward(a), True)
    for a in ring_angles(3, phase):
        x, z = pos_at(a, 1.5)
        k.set(x, 1, z, S(style.lantern))
    return k
