"""The Rift Colosseum (F-Bots 1.1.8): default centrepiece for Rift Royale. A massive round colosseum (r = 58, 27 high) with a three-storey arcaded facade, tiered stands, a ring
corridor under the stands and six gates, and in the middle of the arena floor a domed temple on a stepped podium
whose altar carries a beacon (its beam is the landmark seen from across the map).

Chests: 8 in the temple (tier 3, one of them gets the revive beacon), 6 on the arena floor shrines (tier 3) and 18
round the stands' top walkway and in the corridor (tier 2).

Movement standard (checked by Build.walkability): every row of the stands is a 1-block step, the podium has stairs
at 12 aisles, the gates and the corridor are 7 / 5 wide and open at ground level, nothing traps a player.
"""
import math

from kit import Build, S, stair, slab, hash01, smooth_noise, facing_from, polar

R_FACADE = 57.5      # outer face of the facade
R_LOGGIA = 55.3      # inner face of the outer skin (open loggias between here and the inner wall)
R_INNER = 52.0       # inner wall of the facade; stands end here
WALL = 1.2           # inner wall thickness
R_STANDS = 35.5      # stands start here (the podium wall is between R_ARENA and R_STANDS)
R_ARENA = 34.5       # arena floor edge
H_FACADE = 26
STOREYS = (0, 9, 18)          # loggia floor heights
GATES = [math.radians(30 + 60 * i) for i in range(6)]
AISLES = [math.radians(60 * i) for i in range(6)] + [math.radians(15 + 60 * i) for i in range(6)] \
    + [math.radians(45 + 60 * i) for i in range(6)]
GATE_HALF = 3.4
BAYS = 40
CORRIDOR = (46.5, 50.5)       # ring corridor under the stands (r range), y 1..5

TRAVERTINE = ["smooth_sandstone", "smooth_sandstone", "cut_sandstone", "sandstone"]
STAND = ["stone_bricks", "stone_bricks", "stone_bricks", "cracked_stone_bricks", "mossy_stone_bricks", "andesite"]


def ang_dist(a, b):
    d = (a - b) % (2 * math.pi)
    return min(d, 2 * math.pi - d)


def near_gate(x, z, extra=0.0):
    d, a = polar(x, z)
    return any(d * math.sin(min(ang_dist(a, g), math.pi / 2)) <= GATE_HALF + extra and ang_dist(a, g) < math.pi / 2
               for g in GATES)


def stand_height(d):
    """Top of the stands at radius d: 4 at the podium edge, 1 more per block outward, 19 on the top walkway."""
    if d > R_INNER - 1.5:
        return 19
    return min(18, int(d - R_STANDS) + 4)


def travertine(x, y, z):
    if y % 9 == 8:
        return "cut_sandstone"
    v = hash01(x // 2, y, z // 2, 11)
    return TRAVERTINE[int(v * len(TRAVERTINE))]


def stand_block(x, y, z):
    v = smooth_noise(x * 1.7 + y, z * 1.7 - y, 5, 3)
    if v < .12:
        return "mossy_stone_bricks"
    return STAND[int(hash01(x, y, z, 5) * len(STAND))]


def ruined(a, y):
    """The top of the facade has fallen in two places (and crumbles a little everywhere)."""
    broken = 0
    for centre, width, depth in ((math.radians(112), .30, 13), (math.radians(268), .22, 9)):
        t = ang_dist(a, centre) / width
        if t < 1:
            broken = max(broken, int(depth * (1 - t * t)))
    return y > H_FACADE - broken


def build():
    k = Build("colosseum", "The Rift Colosseum", field="grass_block", fill="dirt", subsoil="stone")
    floor(k)
    stands(k)
    facade(k)
    gates(k)
    corridor(k)
    temple(k)
    arena_cover(k)
    walkway_chests(k)
    return k


# ----------------------------------------------------------------------------------------------- arena floor
def floor(k):
    for x in range(-59, 60):
        for z in range(-59, 60):
            d, a = polar(x, z)
            if d > 59.5:
                continue
            if d <= R_ARENA:
                n = smooth_noise(x, z, 7, 21)
                ring = abs(d - 24) < .8 or abs(d - 16) < .6
                spoke = d > 14 and any(d * math.sin(min(ang_dist(a, g), math.pi / 2)) < .7 for g in GATES)
                if ring or spoke:
                    st = "chiseled_sandstone" if hash01(x, 0, z, 2) < .15 else "cut_sandstone"
                elif n < .12:
                    st = "coarse_dirt"
                elif n < .30:
                    st = "sandstone"
                else:
                    st = "smooth_sandstone"
                k.set(x, 0, z, st)
            else:
                k.set(x, 0, z, "polished_andesite" if d < R_INNER else "smooth_stone")


# ----------------------------------------------------------------------------------------------- stands + podium
def stands(k):
    for x in range(-53, 54):
        for z in range(-53, 54):
            d, a = polar(x, z)
            if d <= R_ARENA or d > R_INNER:
                continue
            if d <= R_STANDS:
                # the podium wall: 3 high, faced in travertine, with aisle stairs up from the arena
                top = 3
                for y in range(1, top + 1):
                    k.set(x, y, z, travertine(x, y, z))
                k.set(x, top, z, "polished_andesite")
                continue
            top = stand_height(d)
            for y in range(1, top):
                k.set(x, y, z, stand_block(x, y, z))
            aisle = any(d * math.sin(min(ang_dist(a, g), math.pi / 2)) < 1.2 and ang_dist(a, g) < .5 for g in AISLES)
            if top >= 19:
                k.set(x, top, z, "polished_andesite")
            elif aisle:
                k.set(x, top, z, stair("andesite_stairs", facing_from(x, z)))
            else:
                # seats: a stone-brick step on every row
                k.set(x, top, z, stair("stone_brick_stairs", facing_from(x, z)))
    # aisle stairs up the podium from the arena floor (r 33..36.5)
    for a in AISLES:
        if any(ang_dist(a, g) < .2 for g in GATES):
            continue
        for w in (-1, 0, 1):
            for step, r in enumerate((32.6, 33.6, 34.6)):
                x = round(math.cos(a) * r - math.sin(a) * w)
                z = round(math.sin(a) * r + math.cos(a) * w)
                for y in range(1, step + 1):
                    k.set(x, y, z, "smooth_sandstone")
                k.set(x, step + 1, z, stair("sandstone_stairs", facing_from(math.cos(a), math.sin(a))))
            # a gap in the podium cap so the stair reaches the first row
            r = 35.6
            x = round(math.cos(a) * r - math.sin(a) * w)
            z = round(math.sin(a) * r + math.cos(a) * w)
            k.set(x, 3, z, "polished_andesite")


# ----------------------------------------------------------------------------------------------- facade
def facade(k):
    R = int(R_FACADE) + 1
    for x in range(-R, R + 1):
        for z in range(-R, R + 1):
            d, a = polar(x, z)
            if d <= R_INNER or d > R_FACADE:
                continue
            skin = d > R_LOGGIA
            arc = a * R_FACADE
            bay = ((a / (2 * math.pi)) * BAYS) % 1.0 * 9.0   # 40 equal bays: a 3-wide pier and a 6-wide arch
            for y in range(1, H_FACADE + 2):
                if ruined(a, y):
                    break
                storey = max(i for i, s in enumerate(STOREYS) if y > s)
                base = STOREYS[storey]
                h = y - base
                solid = True
                if skin:
                    # arches: 6 wide, 6 high with a rounded head, in every bay of every storey
                    off = abs(bay - 6.0)
                    if 3.0 < bay < 9.0 and h >= 1:
                        head = 5 + math.sqrt(max(0.0, 9 - (bay - 6.0) ** 2)) * .45
                        if h <= head and off < 2.6:
                            solid = False
                elif d < R_INNER + WALL:
                    solid = True             # the inner wall
                elif base < y <= base + 7:
                    solid = False            # loggias are open behind the arches
                if y == H_FACADE + 1:
                    # crenellated attic
                    solid = skin and int(arc) % 4 < 2
                if solid:
                    if not skin and d >= R_INNER + WALL - 0.01:
                        st = "polished_andesite"
                    elif not skin:
                        st = "stone_bricks" if hash01(x, y, z, 6) < .8 else "cracked_stone_bricks"
                    elif y in (base, base + 8) or y == H_FACADE:
                        st = "cut_sandstone"
                    elif skin and abs(bay - 1.5) < 1.6 and h in (6, 7):
                        st = "chiseled_sandstone"     # pier capitals
                    else:
                        st = travertine(x, y, z)
                    k.set(x, y, z, st)
            # loggia floors for the upper storeys
            if not skin:
                for s in STOREYS[1:]:
                    if not ruined(a, s):
                        k.set(x, s, z, "polished_andesite")
    # doors from the top walkway (y = 19) into the top loggia (floor y = 18), every 30 degrees
    for i in range(12):
        a = math.radians(i * 30 + 15)
        if ruined(a, 20):
            continue
        for w in (-1, 0, 1):
            for r in (52.1, 52.9, 53.6):
                x = round(math.cos(a) * r - math.sin(a) * w)
                z = round(math.sin(a) * r + math.cos(a) * w)
                k.set(x, 19, z, "polished_andesite")
                for y in (20, 21, 22):
                    k.clear(x, y, z)
    # the second loggia (floor 9) gets lanterns; it is reached by the corridor stairs at the gates
    for i in range(24):
        a = math.radians(i * 15 + 7.5)
        x, z = round(math.cos(a) * 53.6), round(math.sin(a) * 53.6)
        for s in STOREYS:
            if not ruined(a, s + 7) and k.empty(x, s + 7, z) is False:
                k.lantern(x, s + 6, z, hanging=True)
    # rubble where the top fell in: outside, low and walkable
    for centre in (math.radians(112), math.radians(268)):
        for i in range(160):
            a = centre + (hash01(i, 1, 9) - .5) * .5
            r = R_FACADE + 1 + hash01(i, 2, 9) * 1.5
            x, z = round(math.cos(a) * r), round(math.sin(a) * r)
            if math.hypot(x, z) > 59.4:
                continue
            k.put(x, 1, z, "cobblestone" if hash01(i, 3, 9) < .4 else "mossy_cobblestone")


# ----------------------------------------------------------------------------------------------- gates
def gates(k):
    for g in GATES:
        c, s = math.cos(g), math.sin(g)
        for r10 in range(int(R_ARENA * 10) - 10, int(R_FACADE * 10) + 25, 3):
            r = r10 / 10
            for w10 in range(-int(GATE_HALF * 10) - 4, int(GATE_HALF * 10) + 5, 3):
                w = w10 / 10
                x, z = round(c * r - s * w), round(s * r + c * w)
                if math.hypot(x, z) > 59.4:
                    continue
                if abs(w) <= GATE_HALF:
                    head = 6 + math.sqrt(max(0.0, GATE_HALF ** 2 - w * w)) * .6
                    k.set(x, 0, z, "polished_andesite" if r > R_ARENA else "cut_sandstone")
                    for y in range(1, int(head) + 1):
                        k.clear(x, y, z)
                elif r > R_STANDS:
                    # gate jambs in chiseled stone
                    for y in range(1, 7):
                        if not k.empty(x, y, z):
                            k.set(x, y, z, "chiseled_stone_bricks" if y % 3 == 0 else "stone_bricks")
        # lanterns over the gate passage
        for r in (40, 48, 56):
            x, z = round(c * r), round(s * r)
            if not k.empty(x, 8, z):
                k.lantern(x, 7, z, hanging=True)


# ----------------------------------------------------------------------------------------------- corridor
def corridor(k):
    r0, r1 = CORRIDOR
    for x in range(-52, 53):
        for z in range(-52, 53):
            d, a = polar(x, z)
            if r0 <= d <= r1:
                for y in range(1, 6):
                    k.clear(x, y, z)
                k.set(x, 0, z, "polished_andesite")
                k.set(x, 6, z, "stone_bricks")
    # doorways from the corridor out to the ground loggia, every 30 degrees between the gates
    for i in range(12):
        a = math.radians(i * 30 + 15)
        if any(ang_dist(a, g) < .3 for g in GATES):
            continue
        for w in (-1, 0, 1):
            for r10 in range(int(r1 * 10), int(R_LOGGIA * 10) + 5, 3):
                r = r10 / 10
                x, z = round(math.cos(a) * r - math.sin(a) * w), round(math.sin(a) * r + math.cos(a) * w)
                k.set(x, 0, z, "polished_andesite")
                for y in range(1, 5):
                    k.clear(x, y, z)
    # lanterns hung from the corridor ceiling
    for i in range(36):
        a = math.radians(i * 10 + 5)
        r = (r0 + r1) / 2
        x, z = round(math.cos(a) * r), round(math.sin(a) * r)
        if not k.empty(x, 6, z):
            k.lantern(x, 5, z, hanging=True)


# ----------------------------------------------------------------------------------------------- temple
def temple(k):
    # podium: three steps up to y = 3, stairs all round
    for x in range(-14, 15):
        for z in range(-14, 15):
            d = math.hypot(x, z)
            if d > 13.5:
                continue
            top = 3 if d <= 10.5 else 2 if d <= 11.5 else 1 if d <= 12.5 else 0
            if top == 0:
                k.set(x, 1, z, stair("quartz_stairs", facing_from(-x, -z)))
                continue
            for y in range(1, top + 1):
                k.set(x, y, z, "smooth_quartz")
            if d > 10.5:
                k.set(x, top + 1, z, stair("quartz_stairs", facing_from(-x, -z)))
            else:
                k.set(x, top, z, "polished_diorite" if hash01(x, 3, z, 4) < .2 else "smooth_quartz")
    # twelve columns at r = 9
    cols = []
    for i in range(12):
        a = math.radians(i * 30)
        x, z = round(math.cos(a) * 9), round(math.sin(a) * 9)
        cols.append((x, z))
        k.set(x, 4, z, "chiseled_quartz_block")
        for y in range(5, 12):
            k.set(x, y, z, S("quartz_pillar", axis="y"))
        k.set(x, 12, z, "chiseled_quartz_block")
    # entablature ring at y = 13..14
    for x in range(-11, 12):
        for z in range(-11, 12):
            d = math.hypot(x, z)
            if 7.5 <= d <= 10.6:
                k.set(x, 13, z, "smooth_quartz")
                if d > 9.6:
                    k.set(x, 14, z, "cut_sandstone" if hash01(x, 14, z) < .5 else "smooth_quartz")
    # dome: a weathered copper shell from y = 14 up to y = 23, oculus at the top
    for x in range(-11, 12):
        for z in range(-11, 12):
            for y in range(14, 25):
                dx, dy, dz = x / 9.6, (y - 14) / 9.5, z / 9.6
                r = math.sqrt(dx * dx + dy * dy + dz * dz)
                if .88 <= r <= 1.02 and math.hypot(x, z) > 1.6:
                    ribs = int((math.degrees(math.atan2(z, x)) + 360) % 30) < 3
                    patina = smooth_noise(x * 2 + y, z * 2 - y, 3, 8)
                    k.set(x, y, z, "oxidized_cut_copper" if ribs else
                          ("oxidized_copper" if patina < .55 else "weathered_copper"))
    # altar with the beacon: a 3x3 iron base under it, so its beam lights up through the oculus
    for x in range(-1, 2):
        for z in range(-1, 2):
            k.set(x, 4, z, "iron_block")
    k.set(0, 5, 0, "beacon")
    for x, z in ((2, 0), (-2, 0), (0, 2), (0, -2)):
        k.set(x, 4, z, stair("quartz_stairs", facing_from(-x, -z)))
    # eight chests round the altar, between it and the columns
    for i in range(8):
        a = math.radians(i * 45 + 22.5)
        x, z = round(math.cos(a) * 5.2), round(math.sin(a) * 5.2)
        k.chest(x, 4, z, facing_from(x, z), True)
    # hanging lanterns between the columns
    for i in range(12):
        a = math.radians(i * 30 + 15)
        x, z = round(math.cos(a) * 8.6), round(math.sin(a) * 8.6)
        k.lantern(x, 12, z, hanging=True)


# ----------------------------------------------------------------------------------------------- arena cover
def arena_cover(k):
    """Between the gate lanes: a broken colonnade with a shrine chest, low walls and fallen drums (max 3 high)."""
    for i in range(6):
        a = math.radians(i * 60)
        c, s = math.cos(a), math.sin(a)
        # shrine: a 3x3 plinth with a chest and two half-columns
        px, pz = round(c * 21), round(s * 21)
        for dx in range(-1, 2):
            for dz in range(-1, 2):
                k.set(px + dx, 1, pz + dz, "cut_sandstone")
        k.set(px, 2, pz, S("chest", facing=facing_from(c, s), type="single"))
        k.centre_chests.append((px, 2, pz))
        for side in (-1, 1):
            qx, qz = round(px - s * 3 * side), round(pz + c * 3 * side)
            h = 2 + int(hash01(i, side, 3) * 2)
            for y in range(1, h + 1):
                k.set(qx, y, qz, S("quartz_pillar", axis="y"))
        # a low broken wall further out, 2 high, 7 long, across the line of sight
        for t in range(-3, 4):
            r = 28.5
            x, z = round(c * r - s * t), round(s * r + c * t)
            h = 2 if abs(t) < 2 or hash01(i, t, 5) < .5 else 1
            for y in range(1, h + 1):
                k.set(x, y, z, stand_block(x, y, z))
        # fallen column drums
        for j in range(3):
            b = a + math.radians(18 + j * 9)
            x, z = round(math.cos(b) * (16.5 + j * 2.5)), round(math.sin(b) * (16.5 + j * 2.5))
            if math.hypot(x, z) > 13.8:
                k.set(x, 1, z, S("quartz_pillar", axis="x" if j % 2 else "z"))


def walkway_chests(k):
    """Twelve chests on the top walkway of the stands and six in the corridor."""
    for i in range(12):
        a = math.radians(i * 30)
        x, z = round(math.cos(a) * 51.2), round(math.sin(a) * 51.2)
        k.chest(x, 20, z, facing_from(-x, -z), False)
    for i in range(6):
        a = math.radians(i * 60)
        x, z = round(math.cos(a) * 50.2), round(math.sin(a) * 50.2)
        k.chest(x, 1, z, facing_from(-x, -z), False)
