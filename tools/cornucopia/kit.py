"""Cornucopia toolkit: block states, geometry, connection passes, safety checks and .nbt export.

Coordinates are local to the arena: (0, 0, 0) is the centre of the plaza floor. The plaza floor itself is y = 0, so
players stand at y = 1. Everything is deterministic: there is no unseeded randomness anywhere in here.
"""
from __future__ import annotations

import gzip
import json
import math
import struct
from collections import deque
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
DATA = json.loads((HERE / "blockdata.json").read_text())
DATA_VERSION = 5023
PLAZA = 60

DIRS = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}
OPP = {"north": "south", "south": "north", "east": "west", "west": "east", "up": "down", "down": "up"}
CW = {"north": "east", "east": "south", "south": "west", "west": "north"}


# ------------------------------------------------------------------ block states
def S(name, **props):
    """A canonical block-state string: name[k=v,...] with the properties sorted."""
    name = name.removeprefix("minecraft:")
    if not props:
        return name
    return name + "[" + ",".join(f"{k}={str(v).lower()}" for k, v in sorted(props.items())) + "]"


def parse(state):
    if "[" not in state:
        return state, {}
    name, rest = state[:-1].split("[", 1)
    return name, dict(p.split("=") for p in rest.split(","))


def full_state(state):
    """Every property spelled out, defaults filled in. Raises on unknown blocks or values."""
    name, props = parse(state)
    if name not in DATA:
        raise ValueError(f"unknown block {name}")
    info = DATA[name]
    out = dict(info["d"])
    for k, v in props.items():
        if k not in info["p"]:
            raise ValueError(f"{name} has no property {k}")
        if v not in info["p"][k]:
            raise ValueError(f"{name}[{k}={v}] is not valid (allowed {info['p'][k]})")
        out[k] = v
    return name, out


def with_props(state, **extra):
    name, props = parse(state)
    props.update({k: str(v).lower() for k, v in extra.items()})
    return S(name, **props)


def stair(block, facing, half="bottom", shape="straight"):
    return S(block, facing=facing, half=half, shape=shape)


def slab(block, kind="bottom"):
    return S(block, type=kind)


def log(block, axis="y"):
    return S(block, axis=axis)


def facing_from(dx, dz):
    """The horizontal direction closest to the vector (dx, dz)."""
    if abs(dx) >= abs(dz):
        return "east" if dx > 0 else "west"
    return "south" if dz > 0 else "north"


# ------------------------------------------------------------------ block classes
GRAVITY = ("sand", "red_sand", "gravel", "suspicious_sand", "suspicious_gravel", "anvil", "chipped_anvil",
           "damaged_anvil", "dragon_egg", "pointed_dripstone", "scaffolding")
NO_COLLISION = {"air", "short_grass", "tall_grass", "fern", "large_fern", "dandelion", "poppy", "blue_orchid", "allium",
                "azure_bluet", "red_tulip", "orange_tulip", "white_tulip", "pink_tulip", "oxeye_daisy", "cornflower",
                "lily_of_the_valley", "torchflower", "wither_rose", "sunflower", "lilac", "rose_bush", "peony",
                "pink_petals", "wildflowers", "leaf_litter", "dead_bush", "bush", "short_dry_grass", "tall_dry_grass",
                "firefly_bush", "torch", "wall_torch", "soul_torch", "soul_wall_torch", "copper_torch",
                "copper_wall_torch", "redstone_torch", "vine", "glow_lichen", "pale_hanging_moss", "hanging_roots",
                "spore_blossom", "light", "water", "lava", "sugar_cane", "sweet_berry_bush", "cave_vines",
                "cave_vines_plant", "weeping_vines", "weeping_vines_plant", "twisting_vines", "twisting_vines_plant",
                "seagrass", "tall_seagrass", "kelp", "kelp_plant", "nether_sprouts", "crimson_roots", "warped_roots",
                "brown_mushroom", "red_mushroom", "crimson_fungus", "warped_fungus", "golden_dandelion",
                "closed_eyeblossom", "open_eyeblossom", "cactus_flower", "rail", "tripwire", "cobweb",
                "big_dripleaf_stem", "small_dripleaf", "pitcher_plant", "shelf_mushroom"}
SUFFIX_NO_COLLISION = ("_sign", "_wall_sign", "_banner", "_wall_banner", "_button", "_pressure_plate", "_sapling",
                       "_coral", "_coral_fan", "_coral_wall_fan", "_tulip")
PLANTS_ON_SOIL = {"short_grass", "tall_grass", "fern", "large_fern", "dandelion", "poppy", "blue_orchid", "allium",
                  "azure_bluet", "red_tulip", "orange_tulip", "white_tulip", "pink_tulip", "oxeye_daisy",
                  "cornflower", "lily_of_the_valley", "torchflower", "sunflower", "lilac", "rose_bush", "peony",
                  "pink_petals", "wildflowers", "bush", "firefly_bush", "sweet_berry_bush", "azalea",
                  "flowering_azalea", "golden_dandelion", "closed_eyeblossom", "open_eyeblossom", "short_dry_grass",
                  "tall_dry_grass", "dead_bush"}
SOIL = {"grass_block", "dirt", "coarse_dirt", "podzol", "rooted_dirt", "moss_block", "pale_moss_block", "mud",
        "mycelium", "farmland", "muddy_mangrove_roots", "clay"}
DRY_SOIL = SOIL | {"sand", "red_sand", "terracotta", "suspicious_sand"} | {c + "_terracotta" for c in (
    "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "light_gray", "cyan", "purple",
    "blue", "brown", "green", "red", "black")}
FLUIDS = {"water", "lava"}


def is_air(name):
    return name in ("air", "cave_air", "void_air")


def collides(name):
    if name in NO_COLLISION or is_air(name):
        return False
    return not name.endswith(SUFFIX_NO_COLLISION)


def walk_class(state):
    """How a player meets this block: 'free' (walk through), 'low' (step onto, top at +0.5), 'tall' (1.5 high, a
    wall you cannot jump), 'solid' (a full step), with snow layers and carpets folded into free/low."""
    name, props = parse(state)
    if not collides(name):
        return "free"
    if name.endswith("_carpet") or name in ("moss_carpet", "pale_moss_carpet", "lily_pad"):
        return "free"
    if name == "snow":
        return "free" if int(props.get("layers", 1)) <= 2 else "low"
    if name.endswith("_slab"):
        kind = props.get("type", "bottom")
        return "low" if kind == "bottom" else "solid"
    if name.endswith("_stairs"):
        return "low" if props.get("half", "bottom") == "bottom" else "solid"
    if name.endswith(("_fence", "_wall", "_fence_gate")) and not name.endswith("_wall_banner"):
        return "tall"
    if name in ("iron_bars", "copper_bars") or name.endswith(("_pane", "_bars")):
        return "tall"
    if name.endswith("_trapdoor"):
        return "free" if props.get("open") == "true" else "low"
    if name in ("sea_lantern", "jack_o_lantern"):
        return "solid"
    if name in ("lantern", "soul_lantern", "chain", "iron_chain", "end_rod", "lightning_rod", "candle",
                "decorated_pot", "flower_pot", "bell", "campfire", "soul_campfire", "lectern", "brewing_stand") \
            or name.endswith(("_lantern", "_chain", "_candle", "_rod")) or name.startswith("potted_"):
        return "tall"   # small, but a thing you walk around rather than onto
    if name in ("daylight_detector", "stonecutter", "sculk_sensor", "calibrated_sculk_sensor") or name.endswith("_bed"):
        return "low"
    return "solid"


def full_cube(state):
    """An opaque full block: supports anything, blocks water, blocks sight."""
    name, props = parse(state)
    if walk_class(state) != "solid":
        return False
    if name.endswith(("_stairs", "_slab", "_leaves", "glass", "_door", "_trapdoor", "_bed", "chest")):
        return False
    if name in ("chest", "trapped_chest", "ender_chest", "ice", "glass", "tinted_glass", "honey_block",
                "slime_block", "barrier", "hopper", "cauldron", "composter", "anvil", "enchanting_table",
                "grindstone", "lectern", "conduit", "beacon", "pointed_dripstone", "chorus_plant", "chorus_flower",
                "dragon_egg", "cactus", "bamboo", "azalea", "flowering_azalea", "big_dripleaf", "scaffolding",
                "dried_ghast", "creaking_heart", "heavy_core", "vault", "trial_spawner", "spawner") \
            or name.endswith(("_cluster", "_bud", "_skull", "_head", "_pot", "copper_grate", "_shelf")):
        return False
    return True


def solid_top(state):
    """Something can stand on / be placed on top of it (a sturdy upward face)."""
    name, props = parse(state)
    if full_cube(state):
        return True
    if name.endswith("_slab"):
        return props.get("type", "bottom") in ("top", "double")
    if name.endswith("_stairs"):
        return props.get("half", "bottom") == "top"
    return name.endswith("_leaves") or name in ("glass", "tinted_glass", "ice") or name.endswith("stained_glass")


# ------------------------------------------------------------------ the build
class Build:
    def __init__(self, key, title, field="grass_block", fill="dirt", subsoil="stone"):
        self.key = key
        self.title = title
        self.field = field          # the levelled field around the plaza (Java places it)
        self.fill = fill            # what fills under the plaza where the ground is low
        self.subsoil = subsoil
        self.blocks: dict[tuple[int, int, int], str] = {}
        self.centre_chests: list[tuple[int, int, int]] = []
        self.outer_chests: list[tuple[int, int, int]] = []
        self.auto_stairs: set[tuple[int, int, int]] = set()
        self.notes: list[str] = []

    # -- basic access
    def set(self, x, y, z, state):
        if state is None:
            return
        p = (int(x), int(y), int(z))
        if parse(state)[0] in ("air", "void_air"):
            self.blocks.pop(p, None)
        else:
            self.blocks[p] = state

    def get(self, x, y, z):
        return self.blocks.get((int(x), int(y), int(z)), "air")

    def clear(self, x, y, z):
        self.blocks.pop((int(x), int(y), int(z)), None)

    def empty(self, x, y, z):
        return (int(x), int(y), int(z)) not in self.blocks

    def put(self, x, y, z, state):
        """Set only where nothing is yet."""
        if self.empty(x, y, z):
            self.set(x, y, z, state)

    def fill_box(self, x0, y0, z0, x1, y1, z1, state):
        for x in range(min(x0, x1), max(x0, x1) + 1):
            for y in range(min(y0, y1), max(y0, y1) + 1):
                for z in range(min(z0, z1), max(z0, z1) + 1):
                    self.set(x, y, z, state(x, y, z) if callable(state) else state)

    def carve_box(self, x0, y0, z0, x1, y1, z1):
        self.fill_box(x0, y0, z0, x1, y1, z1, "air")

    # -- rings and discs
    def disc(self, y, r, state, cx=0, cz=0, r_in=-1.0):
        R = int(math.ceil(r))
        for x in range(cx - R, cx + R + 1):
            for z in range(cz - R, cz + R + 1):
                d = math.hypot(x - cx, z - cz)
                if r_in < d <= r + 0.5 - 1e-9 or (r_in < 0 and d <= r + .5 - 1e-9):
                    if r_in >= 0 and d <= r_in + .5:
                        continue
                    self.set(x, y, z, state(x, y, z) if callable(state) else state)

    def cylinder(self, cx, cz, r, y0, y1, state, hollow=False, r_in=None):
        for y in range(y0, y1 + 1):
            if hollow:
                self.disc(y, r, state, cx, cz, r_in=(r - 1 if r_in is None else r_in))
            else:
                self.disc(y, r, state, cx, cz)

    def ellipsoid(self, cx, cy, cz, rx, ry, rz, state, shell=None, ymin=None):
        for x in range(int(cx - rx) - 1, int(cx + rx) + 2):
            for y in range(int(cy - ry) - 1, int(cy + ry) + 2):
                if ymin is not None and y < ymin:
                    continue
                for z in range(int(cz - rz) - 1, int(cz + rz) + 2):
                    q = ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 + ((z - cz) / rz) ** 2
                    if q <= 1:
                        if shell is not None:
                            # inside the shell if any neighbour is outside the inner ellipsoid
                            inner = ((x - cx) / max(.5, rx - shell)) ** 2 + ((y - cy) / max(.5, ry - shell)) ** 2 + \
                                ((z - cz) / max(.5, rz - shell)) ** 2
                            if inner <= 1:
                                continue
                        self.set(x, y, z, state(x, y, z) if callable(state) else state)

    def line(self, a, b, state, width=0):
        """A voxel line from a to b (inclusive), optionally fattened to a rod of the given radius."""
        ax, ay, az = a
        bx, by, bz = b
        n = int(max(abs(bx - ax), abs(by - ay), abs(bz - az)) * 2) + 1
        seen = set()
        for i in range(n + 1):
            t = i / n
            x, y, z = ax + (bx - ax) * t, ay + (by - ay) * t, az + (bz - az) * t
            for dx in range(-int(width) - 1, int(width) + 2):
                for dy in range(-int(width) - 1, int(width) + 2):
                    for dz in range(-int(width) - 1, int(width) + 2):
                        if dx * dx + dy * dy + dz * dz <= width * width + 1e-6:
                            p = (round(x + dx), round(y + dy), round(z + dz))
                            if p not in seen:
                                seen.add(p)
                                self.set(*p, state(*p) if callable(state) else state)

    # -- swept tubes (horns, tusks, serpents, pipes)
    def sweep(self, points, radius, material, thickness=1.0, solid=False, step=.2, clip=None, caps=False):
        """Voxelise a tube around a polyline.

        points: (M, 3) array of centreline samples (dense is better). radius: (M,) array.
        material(t, theta, depth, pos) -> state or None, where t is 0..1 along the line, theta the angle round it
        (0 = the frame's 'up'), depth how far inside the surface (0 at the surface) and pos the voxel.
        """
        pts = np.asarray(points, float)
        rad = np.asarray(radius, float)
        # resample evenly by arc length so nearest-sample lookup is smooth
        seg = np.linalg.norm(np.diff(pts, axis=0), axis=1)
        arc = np.concatenate([[0], np.cumsum(seg)])
        total = arc[-1]
        n = max(2, int(total / step) + 1)
        s = np.linspace(0, total, n)
        P = np.stack([np.interp(s, arc, pts[:, i]) for i in range(3)], 1)
        R = np.interp(s, arc, rad)
        T = np.gradient(P, axis=0)
        T /= np.linalg.norm(T, axis=1, keepdims=True) + 1e-12
        # rotation-minimising frame
        up = np.array([0, 1.0, 0]) if abs(T[0, 1]) < .9 else np.array([1.0, 0, 0])
        N = np.zeros_like(T)
        N[0] = up - T[0] * (up @ T[0])
        N[0] /= np.linalg.norm(N[0])
        for i in range(1, n):
            v = N[i - 1] - T[i] * (N[i - 1] @ T[i])
            N[i] = v / (np.linalg.norm(v) + 1e-12)
        B = np.cross(T, N)
        lo = np.floor(P.min(0) - R.max() - 1).astype(int)
        hi = np.ceil(P.max(0) + R.max() + 1).astype(int)
        xs, ys, zs = np.meshgrid(np.arange(lo[0], hi[0] + 1), np.arange(lo[1], hi[1] + 1),
                                 np.arange(lo[2], hi[2] + 1), indexing="ij")
        V = np.stack([xs.ravel(), ys.ravel(), zs.ravel()], 1).astype(float)
        best_d = np.full(len(V), np.inf)
        best_i = np.zeros(len(V), int)
        chunk = 4096
        for c in range(0, len(V), chunk):
            v = V[c:c + chunk]
            # cheap prefilter by bounding distance
            d2 = ((v[:, None, :] - P[None, :, :]) ** 2).sum(2) - (R[None, :] ** 2)
            i = d2.argmin(1)
            best_i[c:c + chunk] = i
            best_d[c:c + chunk] = np.linalg.norm(v - P[i], axis=1) - R[i]
        keep = best_d <= .0
        if not solid:
            keep &= best_d > -thickness
        if not caps:
            # open ends: drop voxels that lie past the first or last cross-section
            along = np.einsum("ij,ij->i", V - P[best_i], T[best_i])
            keep &= ~(((best_i == 0) & (along < -.3)) | ((best_i == n - 1) & (along > .3)))
        for vi in np.nonzero(keep)[0]:
            i = best_i[vi]
            pos = tuple(int(q) for q in V[vi])
            if clip and not clip(*pos):
                continue
            off = V[vi] - P[i]
            theta = math.atan2(off @ B[i], off @ N[i])
            state = material(s[i] / total, theta, -best_d[vi], pos)
            if state:
                self.set(*pos, state)
        return P, R

    # -- architecture
    def column(self, x, z, y0, y1, shaft, base=None, capital=None):
        for y in range(y0, y1 + 1):
            st = shaft
            if base and y == y0:
                st = base
            if capital and y == y1:
                st = capital
            self.set(x, y, z, st)

    def stair_flight(self, x, y, z, facing, steps, width, block, support=None, half_width_axis=None):
        """Bottom-half stairs climbing `steps` blocks toward `facing`, starting at (x,y,z) (first stair there).
        The flight is `width` wide, centred on the start point across the climb direction. Supports fill below."""
        dx, dz = DIRS[facing]
        px, pz = -dz, dx
        out = []
        for i in range(steps):
            for w in range(-(width // 2), width - width // 2):
                sx, sz = x + dx * i + px * w, z + dz * i + pz * w
                self.set(sx, y + i, sz, stair(block, facing))
                if support:
                    for yy in range(y, y + i):
                        self.set(sx, yy, sz, support)
                out.append((sx, y + i, sz))
        return out

    def heightfield(self, x0, z0, x1, z1, height, full, stair_block=None, slab_block=None, thickness=1,
                    base=None, only=None):
        """A roof or mound defined by height(x, z) (float or None). Solid shell down `thickness` blocks under the
        surface, stair or slab on the fractional top where the surface slopes or is level."""
        H = {}
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if only and not only(x, z):
                    continue
                h = height(x, z)
                if h is not None:
                    H[(x, z)] = h
        for (x, z), h in H.items():
            top = math.floor(h)
            frac = h - top
            lo = top - thickness if base is None else base
            if base is None:
                # stay watertight on steep slopes: reach down to the lowest neighbouring surface
                for ddx, ddz in DIRS.values():
                    nh = H.get((x + ddx, z + ddz))
                    if nh is not None:
                        lo = min(lo, math.floor(nh))
            for y in range(lo, top):
                self.set(x, y, z, full(x, y, z) if callable(full) else full)
            if frac >= .45:
                # slope direction = toward the highest neighbour
                best, bd = None, 0
                for d, (ddx, ddz) in DIRS.items():
                    nh = H.get((x + ddx, z + ddz))
                    if nh is not None and nh - h > bd:
                        best, bd = d, nh - h
                if best and stair_block and bd > .25:
                    self.set(x, top, z, stair(stair_block, best))
                elif slab_block:
                    self.set(x, top, z, slab(slab_block))
                else:
                    self.set(x, top, z, full(x, top, z) if callable(full) else full)
        return H

    def chest(self, x, y, z, facing, centre):
        self.set(x, y, z, S("chest", facing=facing, type="single"))
        (self.centre_chests if centre else self.outer_chests).append((int(x), int(y), int(z)))

    def lantern(self, x, y, z, hanging=False, kind="lantern"):
        self.set(x, y, z, S(kind, hanging="true" if hanging else "false"))

    # -- whole-build passes
    def finish(self):
        self._prune_plants()
        self._connect()
        self._persist_leaves()
        self._dedupe_chests()

    def _prune_plants(self):
        """Plants placed early can lose their soil to later work: drop any that would pop off in game."""
        changed = True
        while changed:
            changed = False
            for (x, y, z), st in list(self.blocks.items()):
                name, props = parse(st)
                if name == "snow":
                    under = self.get(x, y - 1, z)
                    if not (full_cube(under) or parse(under)[0].endswith("_leaves") or solid_top(under)) or                             parse(under)[0] in ("ice", "packed_ice", "blue_ice"):
                        if not (y == 1 and under == "air"):
                            del self.blocks[(x, y, z)]
                            changed = True
                    continue
                if name not in PLANTS_ON_SOIL:
                    continue
                below = parse(self.get(x, y - 1, z))[0]
                if props.get("half") == "upper":
                    ok = below == name
                else:
                    ok = below in (DRY_SOIL if name in ("dead_bush", "short_dry_grass", "tall_dry_grass") else SOIL)
                if not ok:
                    del self.blocks[(x, y, z)]
                    changed = True
                    if props.get("half") == "lower" and parse(self.get(x, y + 1, z))[0] == name:
                        del self.blocks[(x, y + 1, z)]

    def _persist_leaves(self):
        for p, st in list(self.blocks.items()):
            name, props = parse(st)
            if name.endswith("_leaves") and props.get("persistent") != "true":
                props["persistent"] = "true"
                self.blocks[p] = S(name, **props)

    def _dedupe_chests(self):
        for lst in (self.centre_chests, self.outer_chests):
            seen = []
            for p in lst:
                if p not in seen and parse(self.get(*p))[0] == "chest":
                    seen.append(p)
            lst[:] = seen

    def _connect(self):
        get = self.get

        def solid(p):
            return full_cube(get(*p))

        for p, st in list(self.blocks.items()):
            name, props = parse(st)
            x, y, z = p
            if name.endswith("_fence") or name.endswith("_pane") or name in ("iron_bars",) or name.endswith("_bars"):
                fence = name.endswith("_fence")
                for d, (dx, dz) in DIRS.items():
                    q = (x + dx, y, z + dz)
                    n = parse(get(*q))[0]
                    ok = solid(q) or n.endswith("_fence_gate") or (
                        n.endswith("_fence") and fence and (n.startswith("nether") == name.startswith("nether"))) or (
                        not fence and (n.endswith("_pane") or n.endswith("_bars") or n == "iron_bars" or
                                       n.endswith("glass") or n.endswith("_wall")))
                    props[d] = "true" if ok else "false"
                self.blocks[p] = S(name, **props)
            elif name.endswith("_wall") and not name.endswith(("_sign", "_banner", "_fan", "_torch", "_head", "_skull")):
                above = get(x, y + 1, z)
                an = parse(above)[0]
                tall_above = full_cube(above) or an.endswith("_wall")
                sides = {}
                for d, (dx, dz) in DIRS.items():
                    q = (x + dx, y, z + dz)
                    n = parse(get(*q))[0]
                    conn = solid(q) or n.endswith("_wall") or n.endswith("_fence_gate") or n.endswith("_pane") \
                        or n.endswith("_bars") or n == "iron_bars"
                    if n.endswith(("_sign", "_banner", "_fan", "_torch", "_head", "_skull")):
                        conn = solid(q)
                    sides[d] = ("tall" if tall_above else "low") if conn else "none"
                props.update(sides)
                straight = (sides["north"] != "none" and sides["south"] != "none" and sides["east"] == "none"
                            and sides["west"] == "none") or (sides["east"] != "none" and sides["west"] != "none"
                                                             and sides["north"] == "none" and sides["south"] == "none")
                props["up"] = "false" if straight and not (an.endswith(("_lantern", "lantern")) or
                                                           an in ("torch", "end_rod", "candle") or
                                                           an.endswith("_candle")) else "true"
                if an.endswith("_wall"):
                    props["up"] = "false" if straight else "true"
                self.blocks[p] = S(name, **props)
            elif name.endswith("_fence_gate"):
                f = props.get("facing", "north")
                l, r = CW[f], OPP[CW[f]]
                inw = any(parse(get(x + DIRS[d][0], y, z + DIRS[d][1]))[0].endswith("_wall") for d in (l, r))
                props["in_wall"] = "true" if inw else "false"
                self.blocks[p] = S(name, **props)
        # stairs flagged for automatic corners
        for p in self.auto_stairs:
            st = self.blocks.get(p)
            if not st or not parse(st)[0].endswith("_stairs"):
                continue
            name, props = parse(st)
            f, half = props.get("facing", "north"), props.get("half", "bottom")
            x, y, z = p

            def facing_at(q):
                s = self.blocks.get(q)
                if not s:
                    return None
                n2, p2 = parse(s)
                if not n2.endswith("_stairs") or p2.get("half", "bottom") != half:
                    return None
                return p2.get("facing", "north")
            fx, fz = DIRS[f]
            left, right = OPP[CW[f]], CW[f]
            front = facing_at((x + fx, y, z + fz))
            back = facing_at((x - fx, y, z - fz))
            lf = facing_at((x + DIRS[left][0], y, z + DIRS[left][1]))
            rf = facing_at((x + DIRS[right][0], y, z + DIRS[right][1]))
            shape = "straight"
            if front == left and rf != f:
                shape = "outer_left"
            elif front == right and lf != f:
                shape = "outer_right"
            elif back == left and lf != f:
                shape = "inner_left"
            elif back == right and rf != f:
                shape = "inner_right"
            props["shape"] = shape
            self.blocks[p] = S(name, **props)

    # -- checks
    def check(self, verbose=True):
        """Validity and safety checks. Returns a dict of findings; problems are listed, not raised."""
        problems = []
        for p, st in self.blocks.items():
            try:
                full_state(st)
            except ValueError as e:
                problems.append(f"{p}: {e}")
        get = self.get
        for (x, y, z), st in self.blocks.items():
            name, props = parse(st)
            below = parse(get(x, y - 1, z))[0]
            if (name in GRAVITY or name.endswith("_concrete_powder")) and name != "pointed_dripstone" and not collides(below):
                # the arena fills the ground under the plaza floor, so y = 0 is always supported
                if not (y == 0 and below == "air" and math.hypot(x, z) <= PLAZA + .5):
                    problems.append(f"falling block {name} at {(x, y, z)} has nothing under it")
            if name in PLANTS_ON_SOIL:
                ok = below in (DRY_SOIL if name in ("dead_bush", "short_dry_grass", "tall_dry_grass") else SOIL)
                if name in ("tall_grass", "large_fern", "sunflower", "lilac", "rose_bush", "peony") and \
                        props.get("half") == "upper":
                    ok = parse(get(x, y - 1, z))[0] == name
                if not ok:
                    problems.append(f"plant {name} at {(x, y, z)} stands on {below}")
            if name.endswith(("lantern",)) and props.get("hanging") == "true":
                if not collides(parse(get(x, y + 1, z))[0]):
                    problems.append(f"hanging lantern at {(x, y, z)} has nothing above")
            if name in FLUIDS:
                for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 0, 1), (0, 0, -1), (0, -1, 0)):
                    q = get(x + dx, y + dy, z + dz)
                    qn = parse(q)[0]
                    if not (full_cube(q) or qn in FLUIDS or qn.endswith(("_slab", "_stairs")) or
                            parse(q)[1].get("waterlogged") == "true"):
                        problems.append(f"{name} at {(x, y, z)} can flow out toward {(x + dx, y + dy, z + dz)} ({qn})")
                        break
            if name == "vine" and not any(props.get(d) == "true" for d in ("north", "south", "east", "west", "up")):
                problems.append(f"vine at {(x, y, z)} attached to nothing")
            if name in ("magma_block", "campfire", "soul_campfire", "fire", "lava", "wither_rose", "sweet_berry_bush",
                        "cactus", "powder_snow", "pointed_dripstone") and y <= 2:
                problems.append(f"hazard {name} at walking height {(x, y, z)}")
        ext = self.extent()
        if ext["max_r"] > PLAZA + .5:
            problems.append(f"blocks reach r={ext['max_r']:.1f}, outside the plaza")
        walk = self.walkability()
        result = dict(problems=problems, extent=ext, **walk)
        if verbose:
            print(f"[{self.key}] {len(self.blocks)} blocks, height {ext['ymin']}..{ext['ymax']}, "
                  f"chests {len(self.centre_chests)} centre / {len(self.outer_chests)} outer")
            print(f"  walk: {walk['reachable']} reachable cells, {walk['traps']} trap cells, "
                  f"unreachable chests {walk['bad_chests']}, centre openness {walk['openness']:.2f} "
                  f"({walk['open_sectors']}/16 sectors)")
            for pr in problems[:25]:
                print("  !", pr)
            if len(problems) > 25:
                print(f"  ! ... {len(problems) - 25} more")
            if walk["trap_examples"]:
                print("  traps e.g.", walk["trap_examples"][:6])
        return result

    def extent(self):
        xs = [p[0] for p in self.blocks]
        ys = [p[1] for p in self.blocks]
        zs = [p[2] for p in self.blocks]
        return dict(xmin=min(xs), xmax=max(xs), ymin=min(ys), ymax=max(ys), zmin=min(zs), zmax=max(zs),
                    max_r=max(math.hypot(p[0], p[2]) for p in self.blocks))

    def walkability(self):
        """Players stand at (x, e, z) where e is the floor height. Moves to a neighbour may climb at most 1.0 (a
        jump) and drop at most 3. Reachable = can get there from the plaza rim; trapped = can get there (by
        walking or by falling) but can never get back to the rim."""
        cls = {}

        def c(x, y, z):
            k = (x, y, z)
            if k not in cls:
                cls[k] = walk_class(self.get(x, y, z))
            return cls[k]

        ext = self.extent()
        ymin, ymax = min(-1, ext["ymin"]), ext["ymax"] + 3
        stands = {}   # (x, z) -> list of floor heights
        for x in range(-PLAZA - 1, PLAZA + 2):
            for z in range(-PLAZA - 1, PLAZA + 2):
                if math.hypot(x, z) > PLAZA + .5:
                    continue
                hs = []
                for y in range(ymin, ymax):
                    k = c(x, y, z)
                    if k == "solid":
                        e = y + 1.0
                        if c(x, y + 1, z) in ("free",) and c(x, y + 2, z) in ("free",):
                            hs.append(e)
                        elif c(x, y + 1, z) == "low" and c(x, y + 2, z) == "free" and c(x, y + 3, z) == "free":
                            pass  # handled by the low block itself
                    elif k == "low":
                        if c(x, y + 1, z) == "free" and c(x, y + 2, z) == "free":
                            hs.append(y + .5)
                stands[(x, z)] = hs
        nodes = [(x, e, z) for (x, z), hs in stands.items() for e in hs]
        index = {n: i for i, n in enumerate(nodes)}
        adj = [[] for _ in nodes]
        for i, (x, e, z) in enumerate(nodes):
            for dx, dz in DIRS.values():
                for e2 in stands.get((x + dx, z + dz), ()):
                    if -40 <= e2 - e <= 1.0:
                        # jumping up a full block needs headroom over the take-off spot
                        if e2 - e > .5 and c(x, math.floor(e) + 2, z) != "free":
                            continue
                        # dropping needs the space above the lower floor to be open up to our height
                        if e2 < e and any(c(x + dx, y, z + dz) != "free"
                                          for y in range(math.floor(e2) + (0 if e2 % 1 else 0), math.floor(e) + 2)
                                          if y >= math.ceil(e2)):
                            continue
                        adj[i].append(index[(x + dx, e2, z + dz)])
        rim = [i for i, (x, e, z) in enumerate(nodes) if math.hypot(x, z) >= PLAZA - 1.5 and abs(e - 1) < .01]
        seen = [False] * len(nodes)
        dq = deque(rim)
        for i in rim:
            seen[i] = True
        while dq:
            i = dq.popleft()
            for j in adj[i]:
                if not seen[j]:
                    seen[j] = True
                    dq.append(j)
        # reverse reachability: who can get back to the rim
        radj = [[] for _ in nodes]
        for i, js in enumerate(adj):
            for j in js:
                radj[j].append(i)
        back = [False] * len(nodes)
        dq = deque(rim)
        for i in rim:
            back[i] = True
        while dq:
            i = dq.popleft()
            for j in radj[i]:
                if not back[j]:
                    back[j] = True
                    dq.append(j)
        # cells a player can end up in: reachable, or below any reachable cell's drop (falls) - approximated by any
        # standing cell that is open to the sky (could be landed on from a jump off the structure)
        traps = []
        for i, (x, e, z) in enumerate(nodes):
            if back[i]:
                continue
            if seen[i]:
                traps.append((x, e, z))
        bad = []
        for p in self.centre_chests + self.outer_chests:
            x, y, z = p
            ok = False
            for dx in range(-2, 3):
                for dz in range(-2, 3):
                    for e in stands.get((x + dx, z + dz), ()):
                        j = index[(x + dx, e, z + dz)]
                        # the bot loots from within 2.5 blocks of the chest centre
                        if seen[j] and back[j] and math.dist((x + dx + .5, e, z + dz + .5), (x + .5, y + .5, z + .5)) <= 2.4:
                            ok = True
            if not ok:
                bad.append(p)
        # openness: of 64 bearings, how many have a walkable route at radius 12 that connects to the rim
        open_b = 0
        sectors = set()
        for k in range(64):
            a = 2 * math.pi * k / 64
            x, z = round(12 * math.cos(a)), round(12 * math.sin(a))
            if any(seen[index[(x, e, z)]] and back[index[(x, e, z)]] for e in stands.get((x, z), ())):
                open_b += 1
                sectors.add(k // 4)
        return dict(reachable=sum(seen), traps=len(traps), trap_examples=traps[:20], bad_chests=bad,
                    openness=open_b / 64, open_sectors=len(sectors))

    # -- export
    def export(self, path):
        self.finish()
        ext = self.extent()
        ox, oy, oz = -ext["xmin"], -ext["ymin"], -ext["zmin"]
        size = (ext["xmax"] - ext["xmin"] + 1, ext["ymax"] - ext["ymin"] + 1, ext["zmax"] - ext["zmin"] + 1)
        palette, pindex, blocks = [], {}, []
        for (x, y, z), st in sorted(self.blocks.items(), key=lambda kv: (kv[0][1], kv[0][2], kv[0][0])):
            name, props = full_state(st)
            key = (name, tuple(sorted(props.items())))
            if key not in pindex:
                pindex[key] = len(palette)
                palette.append(key)
            blocks.append(((x + ox, y + oy, z + oz), pindex[key]))
        w = Nbt()
        w.begin_compound("")
        w.int("DataVersion", DATA_VERSION)
        w.list_int("size", size)
        w.begin_list("palette", 10, len(palette))
        # 26.x structure palettes use lower-case "id" / "properties" (as in the game's own structure files).
        for name, props in palette:
            w.string("id", "minecraft:" + name)
            if props:
                w.begin_compound("properties")
                for k, v in props:
                    w.string(k, v)
                w.end()
            w.end()
        w.begin_list("blocks", 10, len(blocks))
        for pos, st in blocks:
            w.list_int("pos", pos)
            w.int("state", st)
            w.end()
        w.begin_list("entities", 10, 0)
        w.begin_compound("carpetf")
        w.string("biome", self.key)
        w.string("title", self.title)
        w.list_int("origin", (ox, oy, oz))
        for key, st in (("field", self.field), ("fill", self.fill), ("subsoil", self.subsoil)):
            name, props = full_state(st)
            w.begin_compound(key)
            w.string("id", "minecraft:" + name)
            if props:
                w.begin_compound("properties")
                for pk, pv in sorted(props.items()):
                    w.string(pk, pv)
                w.end()
            w.end()
        w.begin_list("centre_chests", 11, len(self.centre_chests))
        for p in self.centre_chests:
            w.raw_int_array((p[0] + ox, p[1] + oy, p[2] + oz))
        w.begin_list("outer_chests", 11, len(self.outer_chests))
        for p in self.outer_chests:
            w.raw_int_array((p[0] + ox, p[1] + oy, p[2] + oz))
        w.end()
        w.end()
        Path(path).parent.mkdir(parents=True, exist_ok=True)
        Path(path).write_bytes(gzip.compress(w.bytes(), mtime=0))
        return dict(size=size, blocks=len(blocks), palette=len(palette))


class Nbt:
    def __init__(self):
        self.out = bytearray()

    def _name(self, kind, name):
        self.out += struct.pack(">B", kind)
        b = name.encode()
        self.out += struct.pack(">H", len(b)) + b

    def begin_compound(self, name):
        self._name(10, name)

    def end(self):
        self.out += b"\x00"

    def int(self, name, v):
        self._name(3, name)
        self.out += struct.pack(">i", v)

    def string(self, name, v):
        self._name(8, name)
        b = v.encode()
        self.out += struct.pack(">H", len(b)) + b

    def list_int(self, name, values):
        self._name(9, name)
        self.out += struct.pack(">Bi", 3, len(values))
        for v in values:
            self.out += struct.pack(">i", v)

    def begin_list(self, name, kind, n):
        self._name(9, name)
        self.out += struct.pack(">Bi", kind, n)

    def raw_int_array(self, values):
        self.out += struct.pack(">i", len(values))
        for v in values:
            self.out += struct.pack(">i", v)

    def bytes(self):
        return bytes(self.out)


# ------------------------------------------------------------------ shared plaza scaffolding
def polar(x, z):
    return math.hypot(x, z), math.atan2(z, x)


def lane_distance(x, z, lanes=8, phase=0.0):
    """Distance (in blocks) from the nearest of `lanes` radial approach lines."""
    d, a = polar(x, z)
    k = lanes / 2
    return d * abs(math.sin(k * (a - phase))) / 1 if lanes else 1e9


def hash01(x, y, z, seed=0):
    """Deterministic per-voxel noise in [0, 1)."""
    h = (x * 73856093) ^ (y * 19349663) ^ (z * 83492791) ^ (seed * 2654435761)
    h = (h ^ (h >> 13)) * 1274126177
    h ^= h >> 16
    return (h & 0xFFFFFF) / 0x1000000


def smooth_noise(x, z, scale, seed=0):
    """Low-frequency value noise in [0, 1) for broad, soft patches (never single-block speckle)."""
    fx, fz = x / scale, z / scale
    x0, z0 = math.floor(fx), math.floor(fz)
    tx, tz = fx - x0, fz - z0
    tx, tz = tx * tx * (3 - 2 * tx), tz * tz * (3 - 2 * tz)
    a = hash01(x0, 0, z0, seed)
    b = hash01(x0 + 1, 0, z0, seed)
    c = hash01(x0, 0, z0 + 1, seed)
    d = hash01(x0 + 1, 0, z0 + 1, seed)
    return (a * (1 - tx) + b * tx) * (1 - tz) + (c * (1 - tx) + d * tx) * tz


def ring_positions(n, r, phase=0.0):
    out = []
    for i in range(n):
        a = phase + 2 * math.pi * i / n
        out.append((a, round(r * math.cos(a)), round(r * math.sin(a))))
    return out


def outward(a):
    return facing_from(math.cos(a), math.sin(a))


def inward(a):
    return facing_from(-math.cos(a), -math.sin(a))
