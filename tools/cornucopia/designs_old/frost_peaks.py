"""Frost Peaks - a mountain-scale centrepiece: four huge sculpted snowy rock
spires around a tall central peak, crowned with blue ice crystals, linked by sagging rope-and-plank bridges with
hanging lanterns and ladders. Players fight under arches, between the pillars and up on the bridges."""
import math

from kit import Build, S, hash01, smooth_noise
from common import plaza_floor, lane_offset, ring_angles, pos_at, outward, inward

KEY = "frost_peaks"
TITLE = "Frost Peaks"

ROCK = ["stone", "andesite", "stone", "cobblestone", "polished_andesite", "stone", "tuff"]


def rock(x, y, z):
    v = smooth_noise(x * 1.7 + y * .6, z * 1.7 - y * .4, 3, 7)
    if v < .12:
        return "mossy_cobblestone"
    return ROCK[int(hash01(x // 2, y // 3, z // 2, 3) * len(ROCK))]


def peak(k, cx, cz, base_r, height, seed, arch_axis=None):
    """A chunky sculpted spire: stacked noisy lumps, wide at the foot, narrowing, leaning slightly; snow on every
    exposed top; an ice-crystal crown. If arch_axis is set, a walk-through arch is cut through its foot."""
    lean = (hash01(seed, 1, 0) - .5) * .25, (hash01(seed, 2, 0) - .5) * .25
    tops = {}
    for y in range(1, height + 1):
        t = y / height
        r = base_r * (1 - .72 * t ** 1.15) + 1.2 * math.sin(y * .45 + seed) * (1 - t)
        ox, oz = lean[0] * y, lean[1] * y
        R = int(r) + 3
        for x in range(int(cx + ox) - R, int(cx + ox) + R + 1):
            for z in range(int(cz + oz) - R, int(cz + oz) + R + 1):
                dx, dz = x - cx - ox, z - cz - oz
                a = math.atan2(dz, dx)
                # chunky ledges: radius steps in 3-block bands and lobes round the spire
                lobe = 1.3 * smooth_noise(a * 3 + seed * 5, y / 3.0, 1, seed)
                band = .8 * smooth_noise(a * 2, (y // 3) * 1.0, 1, seed + 9)
                if math.hypot(dx, dz) <= r + lobe + band:
                    k.set(x, y, z, rock(x, y, z))
                    tops[(x, z)] = y
    # arch through the foot
    if arch_axis is not None:
        ax, az = arch_axis
        for s in range(-int(base_r) - 3, int(base_r) + 4):
            for w in range(-3, 4):
                h = 7 + math.sqrt(max(0, 3.5 ** 2 - w * w)) * 1.2
                x = round(cx + ax * s - az * w)
                z = round(cz + az * s + ax * w)
                for y in range(1, int(h) + 1):
                    k.clear(x, y, z)
    # snow on every top surface and on ledges facing the sky
    for (x, y, z), st in list(k.blocks.items()):
        if y > 4 and k.empty(x, y + 1, z) and st in ROCK + ["mossy_cobblestone"] and math.hypot(x - cx, z - cz) < base_r + 6:
            k.set(x, y, z, "snow_block")
            if hash01(x, y, z, 5) < .5:
                k.set(x, y + 1, z, S("snow", layers=1 + int(hash01(x, y, z, 6) * 3)))
            if hash01(x, y, z, 8) < .06 and k.empty(x, y - 1, z + 1):
                pass
    # icicles hanging off overhangs
    for (x, y, z), st in list(k.blocks.items()):
        if y > 8 and k.empty(x, y - 1, z) and math.hypot(x - cx, z - cz) < base_r + 4 and hash01(x, y, z, 11) < .25:
            k.set(x, y - 1, z, "packed_ice")
            if hash01(x, y, z, 12) < .5 and k.empty(x, y - 2, z):
                k.set(x, y - 2, z, "ice")
    # ice crystal crown
    tx, tz = round(cx + lean[0] * height), round(cz + lean[1] * height)
    for i in range(5):
        a = 2 * math.pi * i / 5 + seed
        L = 6 + int(hash01(seed, i, 4) * 6)
        bx, bz = tx + round(math.cos(a) * 1.5), tz + round(math.sin(a) * 1.5)
        for s in range(L):
            x = round(bx + math.cos(a) * s * .25)
            z = round(bz + math.sin(a) * s * .25)
            st = "light_blue_stained_glass" if s > L * .5 else ("blue_ice" if s % 2 else "packed_ice")
            for dx in (0, 1) if s < L * .4 else (0,):
                k.set(x + dx, height + s - 1, z, st)
    return tx, tz


def bridge(k, a, b, y, sag=3.0):
    """A rope bridge: spruce slab deck one wide plus fence rails, sagging, chains and lanterns hanging under it."""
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
            k.set(*q, S("spruce_slab", type="top") if w == 0 or i % 3 else "stripped_spruce_log")
        for w in (-2, 2):
            q = (round(x + px * w), yy + 1, round(z + pz * w))
            k.set(*q, "spruce_fence")
        if i % 7 == 3:
            q = (round(x), yy - 1, round(z))
            k.set(q[0], q[1], q[2], S("iron_chain", axis="y"))
            k.set(q[0], q[1] - 1, q[2], S("lantern", hanging="true"))
        if i % 11 == 6:
            q = (round(x + px), yy - 1, round(z + pz))
            for d in range(1, 7):
                if q[1] - d < 2:
                    break
                k.set(q[0], q[1] - d + 1, q[2], S("ladder", facing="north"))


def build():
    k = Build(KEY, TITLE, field="snow_block", fill="dirt")

    def floor(x, z, d, a):
        off, _ = lane_offset(x, z)
        if off <= 2.2 and d > 20:
            return "stone_bricks" if (x + z) % 5 else "cracked_stone_bricks"
        n = smooth_noise(x, z, 9, 3)
        if d > 38:
            return "grass_block" if n > .55 else "snow_block"
        return "snow_block" if n < .75 else "packed_ice"
    plaza_floor(k, floor)

    peaks = []
    peaks.append(peak(k, 0, 0, 7.5, 46, 1, arch_axis=(1, 0)))
    for i, a in enumerate(ring_angles(4, math.pi / 4)):
        x, z = pos_at(a, 21)
        h = 30 + int(hash01(i, 0, 7) * 10)
        peaks.append((peak(k, x, z, 6.0, h, i + 2, arch_axis=(-math.sin(a), math.cos(a))), h))
    centre = peaks[0]
    # bridges: centre shoulder to each outer peak, and around the ring
    outer = peaks[1:]
    for (p, h) in outer:
        bridge(k, centre, p, 24, sag=3.5)
    for i in range(4):
        (p, h), (q, h2) = outer[i], outer[(i + 1) % 4]
        bridge(k, p, q, min(h, h2) - 10, sag=4.0)

    # chests: 12 round the central peak foot, 24 in the outer ring between lanes
    for a in ring_angles(12, math.pi / 12):
        x, z = pos_at(a, 12.5)
        k.chest(x, 1, z, outward(a), True)
    for a in ring_angles(24, math.pi / 24):
        x, z = pos_at(a, 33)
        if not k.empty(x, 1, z):
            x, z = pos_at(a, 36)
        k.chest(x, 1, z, outward(a), False)
    # spruces round the rim
    for i, a in enumerate(ring_angles(10, .2)):
        x, z = pos_at(a, 41)
        if lane_offset(x, z)[0] < 4:
            continue
        for y in range(1, 9):
            k.set(x, y, z, S("spruce_log", axis="y"))
        for y in range(3, 11):
            r = (11 - y) * .45
            for dx in range(-3, 4):
                for dz in range(-3, 4):
                    if (dx, dz) != (0, 0) and math.hypot(dx, dz) <= r:
                        k.put(x + dx, y, z + dz, "spruce_leaves")
    return k
