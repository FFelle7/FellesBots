"""A faithful port of the original RoyaleArena harvest horn (the baseline the new designs replace)."""
import math

from kit import Build, S, stair, PLAZA

KEY = "legacy_harvest"
TITLE = "Harvest Horn (original)"


def horn(out):
    import math as m

    def ring(t):
        u = 1 - t
        x = -14 * u * u * u - 3 * 28 * u * u * t - 3 * 19 * u * t * t + 11 * t * t * t
        y = 15 * u * u * u + 3 * 23 * u * u * t + 3 * 2 * u * t * t + 9.6 * t * t * t
        z = -7 * u * u - 2 * u * t
        dx = -14 * u * u + 18 * u * t + 30 * t * t
        dy = 8 * u * u - 42 * u * t + 7.6 * t * t
        norm = m.hypot(dx, dy)
        return x, y, z, -dy / norm, dx / norm, .42 + 10.4 * t ** 1.65, .46 + 9.3 * t * t

    def put(r, a, radial, axial, finish):
        x, y, z, nx, ny, width, height = r
        vertical = (height + radial) * m.sin(a)
        px = m.floor(x + nx * vertical + ny * axial + .5)
        py = m.floor(y + ny * vertical - nx * axial + .5)
        pz = m.floor(z + (width + radial) * m.cos(a) + .5)
        if py <= 3 or (abs(px) <= 3 and py <= 8 - abs(px) * .55) or (abs(pz) <= 2 and py <= 6 and px >= -12):
            return
        out[(px, py, pz)] = finish

    for i in range(241):
        t = i / 240
        r = ring(t)
        around = max(24, m.ceil(2 * m.pi * (r[5] + 1) * 3))
        for j in range(around):
            a = 2 * m.pi * j / around
            warp, weft = t * 7.2 + a * 7 / (2 * m.pi), t * 7.2 - a * 7 / (2 * m.pi)
            rising, falling = abs(warp - round(warp)) < .14, abs(weft - round(weft)) < .14
            binding = abs(t - .49) < .016 or abs(t - .72) < .014 or t > .963
            base = "dark_oak_planks" if m.sin(a) < -.25 else "stripped_spruce_wood"
            if binding:
                fin = "waxed_weathered_cut_copper" if m.cos(2 * a + .8) < -.45 else "waxed_cut_copper"
            elif rising and (not falling or (int(round(warp + weft)) & 1) == 0):
                fin = "stripped_oak_wood"
            elif falling:
                fin = "bamboo_mosaic"
            else:
                fin = base
            put(r, a, 0, 0, fin)
            if rising or binding:
                put(r, a, .38, 0, fin)
    lip = ring(1)
    for i in range(420):
        a = 2 * m.pi * i / 420
        for strand in range(2):
            phase = 8 * a + strand * m.pi
            for j in range(12):
                b = 2 * m.pi * j / 12
                put(lip, a, .48 + .56 * m.cos(phase) + .55 * m.cos(b), .48 + .65 * m.sin(phase) + .55 * m.sin(b),
                    "raw_gold_block" if strand == 0 else "waxed_cut_copper")


def build():
    k = Build(KEY, TITLE, field="grass_block", fill="dirt")
    for x in range(-PLAZA, PLAZA + 1):
        for z in range(-PLAZA, PLAZA + 1):
            d = math.hypot(x, z)
            if d > PLAZA + .5:
                continue
            a = math.atan2(z, x)
            lane = d * abs(math.sin(4 * a)) / 4
            court = abs(d - 24)
            wear = math.sin(x * .49 + z * .13) + math.cos(z * .37 - x * .21)
            if d < 15 or lane < 2.2 or court < 1.6:
                joint = (x + z) % 7 == 0 and (x - z) % 5 < 3
                fl = "tuff_bricks" if joint else "polished_andesite" if wear > .72 else "stone_bricks"
            elif (lane < 3.2 and d < 39) or court < 2.5:
                fl = "cut_sandstone"
            else:
                stem = d * math.sin(8 * (a - math.pi / 8)) / 8
                grain = (d - 16) % 4
                stalk = 15 < d < 23 and lane > 3 and (abs(stem) < .55 or abs(abs(stem) - grain * .68) < .57)
                fl = "yellow_terracotta" if stalk else "moss_block" if wear > 1.15 else "grass_block"
            k.set(x, 0, z, fl)
    for y in range(1, 4):
        width, depth = 17 - y, 14 - y
        for x in range(-width, width + 1):
            for z in range(-depth, depth + 1):
                ax, az = abs(x), abs(z)
                bevel = width + depth - 5 - ax - az
                if bevel < 0:
                    continue
                rim = ax == width or az == depth or bevel == 0
                if (ax == width and az <= 3) or (az == depth and ax <= 3):
                    inward = ("west" if x > 0 else "east") if ax == width else ("north" if z > 0 else "south")
                    k.set(x, y, z, stair("smooth_sandstone_stairs", inward))
                else:
                    inlay = y == 3 and (ax + az == 8 or (ax == az and ax <= 5))
                    k.set(x, y, z, "yellow_terracotta" if inlay else (
                        ("chiseled_tuff_bricks" if y == 2 else "cut_sandstone") if rim else
                        "smooth_sandstone" if y == 3 else "tuff_bricks"))
    for x in (-19, -13):
        mid = -4 if x == -19 else -2
        top = 10 if x == -19 else 8
        for dz in range(-2, 3):
            for y in range(1, top + 1):
                if abs(dz) < 2 and 2 < y < top - 1:
                    continue
                k.set(x, y, mid + dz, "chiseled_tuff_bricks" if y in (1, top) else
                      "cut_sandstone" if y >= top - 1 else "tuff_bricks")
    shell = {}
    horn(shell)
    for p, b in shell.items():
        k.set(*p, b)
    for x in (-10, 10):
        for z in (-9, 9):
            k.set(x, 4, z, "chiseled_tuff_bricks")
            k.set(x, 5, z, "tuff_brick_wall")
            k.set(x, 6, z, "chiseled_sandstone")
            k.set(x, 7, z, S("ochre_froglight"))
            k.set(x, 8, z, S("cut_sandstone_slab"))
    for i in range(8):
        a = i * math.pi / 4
        x, z = math.floor(.5 + math.cos(a) * 2.6), math.floor(.5 + math.sin(a) * 2.6)
        if (x, z) != (0, 0):
            k.chest(x, 4, z, _face(math.cos(a), math.sin(a)), True)
    for i in range(16):
        a = math.pi / 16 + i * math.pi / 8
        k.chest(math.floor(.5 + math.cos(a) * 24), 1, math.floor(.5 + math.sin(a) * 24), _face(math.cos(a), math.sin(a)), False)
    return k


def _face(dx, dz):
    from kit import facing_from
    return facing_from(dx, dz)
