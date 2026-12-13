"""Shared arena scaffolding so every biome's cornucopia plays the same way.

Gameplay standard (all designs):
  * the plaza is the disc r <= 45 at y = 0; players stand at y = 1;
  * 12 centre chests within r <= 15, reachable from at least four sides by 1-block steps (stairs, slabs or a jump);
  * 24 outer chests in the ring 26 <= r <= 37;
  * 8 radial approach lanes, at least 5 wide, kept clear of cover from r = 16 outwards;
  * cover between the lanes is at most 3 high, broken up, never a closed ring; nothing traps a player.
"""
import math

from kit import (PLAZA, S, stair, slab, log, facing_from, polar, hash01, smooth_noise, DIRS, OPP, CW)

LANE_HALF = 2.6


def lane_offset(x, z, lanes=8, phase=0.0):
    d, a = polar(x, z)
    step = 2 * math.pi / lanes
    rel = (a - phase) % step
    rel = min(rel, step - rel)
    return d * math.sin(rel), rel


def in_lane(x, z, half=LANE_HALF, lanes=8, phase=0.0):
    off, rel = lane_offset(x, z, lanes, phase)
    return off <= half and rel < math.pi / 2


def plaza_floor(k, fn, r=PLAZA):
    for x in range(-r, r + 1):
        for z in range(-r, r + 1):
            d = math.hypot(x, z)
            if d <= r + .5:
                st = fn(x, z, d, math.atan2(z, x))
                if st:
                    k.set(x, 0, z, st)


def in_poly(x, z, n, R, phase=0.0):
    """Inside a regular n-gon with circumradius R (flat sides between vertices at phase + 2pi*i/n)."""
    d, a = polar(x, z)
    step = 2 * math.pi / n
    rel = (a - phase) % step - step / 2
    return d * math.cos(rel) <= R * math.cos(step / 2) + .01


def poly_dist(x, z, n, R, phase=0.0):
    """Signed distance-ish to the n-gon edge (negative inside)."""
    d, a = polar(x, z)
    step = 2 * math.pi / n
    rel = (a - phase) % step - step / 2
    return d * math.cos(rel) - R * math.cos(step / 2)


def dais(k, tiers, body, rim_stair, top=None, shape=None, stair_where=None, rim_block=None):
    """A stepped platform. tiers = [(radius, height), ...] outermost first, heights increasing by 1.

    shape(x, z, r) -> signed distance (<= 0 inside) lets the tiers be polygons or ellipses (default: circle).
    The outermost ring of every tier gets inward stairs where stair_where(x, z, tier) is true (default: all round),
    otherwise rim_block (or body) - a 1-block step a player can still jump.
    """
    shape = shape or (lambda x, z, r: math.hypot(x, z) - r)
    R0 = int(max(r for r, h in tiers)) + 2
    for x in range(-R0, R0 + 1):
        for z in range(-R0, R0 + 1):
            h_here = 0
            rim_here = None
            for i, (r, h) in enumerate(tiers):
                s = shape(x, z, r)
                if s <= .5:
                    h_here = h
                    rim_here = i if s > -.5 else None
            if not h_here:
                continue
            for y in range(1, h_here):
                k.set(x, y, z, body(x, y, z) if callable(body) else body)
            if rim_here is not None and (stair_where is None or stair_where(x, z, rim_here)):
                k.set(x, h_here, z, stair(rim_stair, facing_from(-x, -z)))
                k.auto_stairs.add((x, h_here, z))
            elif rim_here is not None and rim_block:
                k.set(x, h_here, z, rim_block(x, h_here, z) if callable(rim_block) else rim_block)
            else:
                t = top if top is not None else body
                k.set(x, h_here, z, t(x, h_here, z) if callable(t) else t)


def arch_cut(k, cx, cz, y0, half_width, spring, axis, depth, pointed=False, state="cave_air"):
    """Carve an arched opening: |lateral| <= half_width, height spring + curve. axis 'x' or 'z' is the direction of
    travel through it; depth is how far either side of (cx, cz) along that axis."""
    for along in range(-depth, depth + 1):
        for lat in range(-int(half_width) - 1, int(half_width) + 2):
            if abs(lat) > half_width + .01:
                continue
            if pointed:
                # two arcs of radius 2*hw centred on the opposite springing points
                rr = 2 * half_width
                rise = math.sqrt(max(0, rr * rr - (half_width + abs(lat)) ** 2))
            else:
                rise = math.sqrt(max(0, (half_width + .5) ** 2 - lat * lat))
            top = y0 + spring + rise
            for y in range(y0, int(math.floor(top)) + 1):
                x, z = (cx + along, cz + lat) if axis == "x" else (cx + lat, cz + along)
                if state == "cave_air":
                    k.clear(x, y, z)
                else:
                    k.set(x, y, z, state)


def ring_angles(n, phase=0.0):
    return [phase + 2 * math.pi * i / n for i in range(n)]


def pos_at(a, r):
    return round(r * math.cos(a)), round(r * math.sin(a))


def outward(a):
    return facing_from(math.cos(a), math.sin(a))


def inward(a):
    return facing_from(-math.cos(a), -math.sin(a))


def lamp_post(k, x, z, y0, post, height, cap, light, foot=None):
    if foot:
        k.set(x, y0, z, foot)
    for y in range(y0 + (1 if foot else 0), y0 + height):
        k.set(x, y, z, post)
    k.set(x, y0 + height, z, light)
    if cap:
        k.set(x, y0 + height + 1, z, cap)


def hanging_lantern(k, x, y, z, chain="iron_chain", kind="lantern", drop=1):
    for i in range(drop):
        k.set(x, y - i, z, S(chain, axis="y"))
    k.set(x, y - drop, z, S(kind, hanging="true"))


def patch(x, z, scale, seed, lo, hi=1.0):
    v = smooth_noise(x, z, scale, seed)
    return lo <= v < hi


def frame(a, r):
    """Local coordinates round a point on the ring: at(u, v) with u along the tangent and v outward."""
    ca, sa = math.cos(a), math.sin(a)

    def at(u, v):
        return round(r * ca - u * sa + v * ca), round(r * sa + u * ca + v * sa)
    axis_along = "x" if abs(sa) > abs(ca) else "z"
    axis_out = "z" if axis_along == "x" else "x"
    return at, axis_along, axis_out


def catmull(ctrl, rad, per=24):
    """Catmull-Rom spline through control points, with interpolated radii."""
    import numpy as np
    ctrl = np.asarray(ctrl, float)
    rad = np.asarray(rad, float)
    P = np.vstack([ctrl[0] * 2 - ctrl[1], ctrl, ctrl[-1] * 2 - ctrl[-2]])
    Rr = np.concatenate([[rad[0]], rad, [rad[-1]]])
    pts, rr = [], []
    for i in range(1, len(P) - 2):
        for s in np.linspace(0, 1, per, endpoint=False):
            p0, p1, p2, p3 = P[i - 1], P[i], P[i + 1], P[i + 2]
            pts.append(.5 * ((2 * p1) + (-p0 + p2) * s + (2 * p0 - 5 * p1 + 4 * p2 - p3) * s * s +
                             (-p0 + 3 * p1 - 3 * p2 + p3) * s ** 3))
            rr.append(Rr[i] + (Rr[i + 1] - Rr[i]) * s)
    pts.append(P[-2])
    rr.append(Rr[-2])
    return np.array(pts), np.array(rr)


def cone_roof(k, cx, cz, r, y0, height, full, stair_block=None, slab_block=None, thickness=1, r_in=None,
              profile=1.0):
    """A conical (profile 1) or bell-flared (profile > 1) roof from radius r at y0 up to a point at y0 + height."""
    def h(x, z):
        d = math.hypot(x - cx, z - cz)
        if d > r + .5:
            return None
        return y0 + height * (1 - min(1, d / r)) ** (1 / profile) + .5
    return k.heightfield(cx - int(r) - 1, cz - int(r) - 1, cx + int(r) + 1, cz + int(r) + 1, h, full,
                         stair_block, slab_block, thickness=thickness)


def hang(k, x, z, y_lantern, kind="lantern", chain="iron_chain", reach=12):
    """Hang a lantern at y_lantern from the first solid block above it (chain in between). No-op if none."""
    for y in range(y_lantern + 1, y_lantern + reach):
        if not k.empty(x, y, z):
            for yy in range(y_lantern + 1, y):
                k.set(x, yy, z, S(chain, axis="y"))
            k.set(x, y_lantern, z, S(kind, hanging="true"))
            return True
    return False
