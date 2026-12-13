"""Textured voxel renderer for cornucopia QA (numpy + Pillow, dev-only).

Block shapes and textures come from the real 26.3 client jar (blockstates -> models -> textures), so stairs, slabs,
walls, fences, lanterns and plants render with their actual geometry. Views: orthographic (isometric, plan) and
perspective (eye level). A shadow ray toward the sun gives depth.
"""
from __future__ import annotations

import io
import json
import math
import os
import zipfile
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

import kit

CLIENT_JAR = Path(os.environ.get("MC_CLIENT_JAR", Path(os.environ.get("APPDATA", "")) / ".minecraft/versions/26.3/26.3.jar"))
FACES = ["down", "up", "north", "south", "west", "east"]
NORMALS = {"down": (0, -1, 0), "up": (0, 1, 0), "north": (0, 0, -1), "south": (0, 0, 1), "west": (-1, 0, 0),
           "east": (1, 0, 0)}
# Biome tints (grass, foliage) for tinted faces, approximated from the Relief biome definitions.
TINTS = {
    "default": ((121, 192, 90), (89, 174, 48)),
    "autumn_grove": ((169, 162, 79), (196, 138, 60)), "moorland": ((141, 154, 94), (122, 138, 80)),
    "pale_moor": ((143, 154, 134), (135, 141, 118)), "ice_shelf": ((128, 180, 151), (96, 161, 123)),
    "rift_scar": ((184, 168, 90), (169, 154, 74)), "salt_pan": ((196, 178, 122), (174, 164, 42)),
    "end_rift": ((138, 138, 106), (109, 109, 90)), "lost_spires": ((87, 194, 58), (56, 165, 31)),
    "stone_forest": ((111, 177, 90), (95, 163, 63)), "goldgrass": ((191, 183, 85), (174, 164, 42)),
    "dune_sea": ((191, 183, 85), (174, 164, 42)), "painted_canyon": ((144, 129, 77), (158, 129, 77)),
    "frost_vale": ((128, 180, 151), (96, 161, 123)), "silver_peaks": ((128, 180, 151), (96, 161, 123)),
    "sakura_vale": ((121, 192, 90), (89, 174, 48)), "pine_march": ((134, 183, 131), (104, 164, 100)),
}
FIXED = {"spruce_leaves": (97, 153, 97), "birch_leaves": (128, 167, 85), "lily_pad": (32, 128, 48),
         "water": (63, 118, 228)}
GRASS_TINT = {"grass_block", "short_grass", "tall_grass", "fern", "large_fern", "sugar_cane", "bush", "pink_petals",
              "wildflowers", "potted_fern"}
FOLIAGE_TINT = {"oak_leaves", "jungle_leaves", "acacia_leaves", "dark_oak_leaves", "mangrove_leaves", "vine",
                "leaf_litter", "poplar_leaves"}


class Models:
    def __init__(self, jar=CLIENT_JAR):
        self.z = zipfile.ZipFile(jar)
        self.names = set(self.z.namelist())
        self._json = {}
        self.tex_index = {}
        self.tex = []          # list of (16,16,4) uint8
        self.states = {}       # state string -> list of boxes

    def js(self, path):
        if path not in self._json:
            self._json[path] = json.loads(self.z.read(path)) if path in self.names else None
        return self._json[path]

    def texture(self, ref):
        ref = ref.removeprefix("minecraft:")
        if ref in self.tex_index:
            return self.tex_index[ref]
        path = f"assets/minecraft/textures/{ref}.png"
        if path in self.names:
            im = Image.open(io.BytesIO(self.z.read(path))).convert("RGBA")
            w, h = im.size
            im = im.crop((0, 0, w, w)) if h > w else im
            im = im.resize((16, 16), Image.NEAREST)
            arr = np.asarray(im, np.uint8)
        else:
            arr = np.full((16, 16, 4), (255, 0, 255, 255), np.uint8)
        self.tex_index[ref] = len(self.tex)
        self.tex.append(arr)
        return self.tex_index[ref]

    def model(self, ref):
        ref = ref.removeprefix("minecraft:")
        textures, elements = {}, None
        chain = []
        while ref:
            m = self.js(f"assets/minecraft/models/{ref}.json")
            if m is None:
                break
            chain.append(m)
            ref = m.get("parent", "").removeprefix("minecraft:")
            if ref.startswith("builtin"):
                break
        for m in reversed(chain):
            textures.update(m.get("textures", {}))
            if "elements" in m:
                elements = m["elements"]
        return textures, elements or []

    @staticmethod
    def resolve(textures, key):
        seen = 0
        if isinstance(key, dict):
            key = key.get("sprite", "missingno")
        while key.startswith("#") and seen < 10:
            key = textures.get(key[1:], "missingno")
            if isinstance(key, dict):
                key = key.get("sprite", "missingno")
            seen += 1
        return key

    def boxes(self, state):
        """[(min(3), max(3), {face: (tex, uv(4), tint)}, R(3x3)), ...] in block units, world orientation."""
        if state in self.states:
            return self.states[state]
        name, props = kit.full_state(state)
        if name in ("water", "lava"):
            tex = self.texture(f"block/{name}_still")
            faces = {f: (tex, None, name == "water", f"block/{name}_still") for f in FACES}
            out = [self._place(np.zeros(3), np.array([1, .875, 1]), faces, np.eye(3))]
            self.states[state] = out
            return out
        bs = self.js(f"assets/minecraft/blockstates/{name}.json")
        applies = []
        if bs and "variants" in bs:
            for key, v in bs["variants"].items():
                conds = [c.split("=") for c in key.split(",") if c]
                if all(props.get(k) == val for k, val in conds):
                    applies.append(v[0] if isinstance(v, list) else v)
                    break
        elif bs and "multipart" in bs:
            for part in bs["multipart"]:
                if self._when(part.get("when"), props):
                    a = part["apply"]
                    applies.append(a[0] if isinstance(a, list) else a)
        out = []
        for ap in applies:
            textures, elements = self.model(ap["model"])
            R = rot_matrix(ap.get("x", 0), ap.get("y", 0))
            for el in elements:
                lo = np.array(el["from"], float) / 16
                hi = np.array(el["to"], float) / 16
                rot = el.get("rotation")
                if rot and abs(rot.get("angle", 0)) >= 45 and rot.get("axis") == "y":
                    # crossed planes: make two thin axis-aligned slabs through the centre instead
                    pass
                faces = {}
                for fname, f in el.get("faces", {}).items():
                    tex = self.resolve(textures, f.get("texture", "#missing"))
                    uv = f.get("uv")
                    tint = "tintindex" in f
                    faces[fname] = (self.texture(tex), uv, tint, tex)
                # thicken zero-thickness planes so rays can hit them
                for i in range(3):
                    if hi[i] - lo[i] < .02:
                        m = (hi[i] + lo[i]) / 2
                        lo[i], hi[i] = m - .03, m + .03
                out.append(self._place(lo, hi, faces, R))
        if not out:
            out = []
        self.states[state] = out
        return out

    @staticmethod
    def _when(when, props):
        if when is None:
            return True
        if "OR" in when:
            return any(Models._when(w, props) for w in when["OR"])
        if "AND" in when:
            return all(Models._when(w, props) for w in when["AND"])
        return all(props.get(k) in str(v).split("|") for k, v in when.items())

    @staticmethod
    def _place(lo, hi, faces, R):
        c = np.array([.5, .5, .5])
        corners = np.array([[x, y, z] for x in (lo[0], hi[0]) for y in (lo[1], hi[1]) for z in (lo[2], hi[2])])
        rc = (corners - c) @ R.T + c
        new_faces = {}
        for fname, f in faces.items():
            n = np.array(NORMALS[fname], float) @ R.T
            new_faces[face_of(n)] = (f, fname)
        return rc.min(0), rc.max(0), new_faces, R, lo, hi


def rot_matrix(xdeg, ydeg):
    """Minecraft model rotation: x first, then y (clockwise seen from above)."""
    a = math.radians(xdeg)
    # rotation about X that takes up (+y) toward north (-z) for x=90? Minecraft rotates "x" so that the top goes
    # to the north face for x=90 when looking from the east. Use the right-handed rotation by -angle.
    Rx = np.array([[1, 0, 0], [0, math.cos(a), math.sin(a)], [0, -math.sin(a), math.cos(a)]])
    b = math.radians(ydeg)
    # y=90 takes east (+x) to south (+z)
    Ry = np.array([[math.cos(b), 0, -math.sin(b)], [0, 1, 0], [math.sin(b), 0, math.cos(b)]])
    R = Ry @ Rx
    return np.round(R, 6)


def face_of(n):
    i = int(np.argmax(np.abs(n)))
    s = n[i] > 0
    return [("west", "east"), ("down", "up"), ("north", "south")][i][int(s)]


def auto_uv(face, q):
    """Vanilla automatic UVs for a point q (0..16 model space) on a face."""
    x, y, z = q
    return {"north": (16 - x, 16 - y), "south": (x, 16 - y), "east": (16 - z, 16 - y), "west": (z, 16 - y),
            "up": (x, z), "down": (x, 16 - z)}[face]


def face_uv_range(face, lo, hi):
    a = auto_uv(face, lo * 16)
    b = auto_uv(face, hi * 16)
    return min(a[0], b[0]), min(a[1], b[1]), max(a[0], b[0]), max(a[1], b[1])


class Scene:
    """Dense voxel volume plus per-state geometry tables for the ray caster."""

    def __init__(self, blocks, models, biome="default", ground=True, ground_radius=58):
        self.models = models
        grass, foliage = TINTS.get(biome, TINTS["default"])
        self.grass = np.array(grass, float) / 255
        self.foliage = np.array(foliage, float) / 255
        blocks = dict(blocks)
        if ground:
            # context: the levelled field around the plaza, and soil under it
            field = getattr(self, "field", None)
        xs = [p[0] for p in blocks]
        ys = [p[1] for p in blocks]
        zs = [p[2] for p in blocks]
        self.lo = np.array([min(xs) - 1, min(ys) - 1, min(zs) - 1])
        self.hi = np.array([max(xs) + 2, max(ys) + 2, max(zs) + 2])
        dims = self.hi - self.lo
        self.grid = np.zeros(dims, np.int32)
        states = ["air"]
        index = {"air": 0}
        for p, st in blocks.items():
            if st not in index:
                index[st] = len(states)
                states.append(st)
            self.grid[p[0] - self.lo[0], p[1] - self.lo[1], p[2] - self.lo[2]] = index[st]
        self.states = states
        K = 1
        geo = [models.boxes(s) if s != "air" else [] for s in states]
        K = max(1, max(len(g) for g in geo))
        S = len(states)
        self.nbox = np.zeros(S, np.int32)
        self.bmin = np.zeros((S, K, 3))
        self.bmax = np.zeros((S, K, 3))
        self.ftex = np.full((S, K, 6), -1, np.int32)      # texture index per world face
        self.ftint = np.zeros((S, K, 6), np.int32)        # 0 none, 1 grass, 2 foliage, 3 fixed
        self.fixed = np.ones((S, 3))
        self.Rinv = np.tile(np.eye(3), (S, K, 1, 1))
        self.mlo = np.zeros((S, K, 3))
        self.mhi = np.ones((S, K, 3))
        self.mface = np.zeros((S, K, 6), np.int32)        # world face -> model face index
        self.uvr = np.zeros((S, K, 6, 4))                 # target uv rect
        self.uva = np.zeros((S, K, 6, 4))                 # auto uv rect of the model face
        self.full = np.zeros(S, bool)
        for s, g in enumerate(geo):
            name = kit.parse(states[s])[0]
            self.nbox[s] = len(g)
            if name in FIXED:
                self.fixed[s] = np.array(FIXED[name]) / 255
            for k, (bmin, bmax, faces, R, lo, hi) in enumerate(g):
                self.bmin[s, k], self.bmax[s, k] = bmin, bmax
                self.Rinv[s, k] = R.T
                self.mlo[s, k], self.mhi[s, k] = lo, hi
                for wf, ((tex, uv, tint, texname), mf) in faces.items():
                    fi = FACES.index(wf)
                    self.ftex[s, k, fi] = tex
                    if tint:
                        if name in FIXED:
                            self.ftint[s, k, fi] = 3
                        elif name in GRASS_TINT:
                            self.ftint[s, k, fi] = 1
                        elif name in FOLIAGE_TINT:
                            self.ftint[s, k, fi] = 2
                    self.mface[s, k, fi] = FACES.index(mf)
                    ar = face_uv_range(mf, lo, hi)
                    self.uva[s, k, fi] = ar
                    self.uvr[s, k, fi] = uv if uv else ar
            if len(g) == 1:
                bmin, bmax = g[0][0], g[0][1]
                opaque = all(models.tex[g[0][2][f][0][0]][..., 3].min() > 200 for f in g[0][2]) if g[0][2] else False
                self.full[s] = bool(np.allclose(bmin, 0) and np.allclose(bmax, 1) and len(g[0][2]) == 6 and opaque)
        self.atlas = np.stack(models.tex).astype(np.float32) / 255 if models.tex else np.zeros((1, 16, 16, 4))

    # ------------------------------------------------------------------ ray casting
    def cast(self, O, D, want_detail=True):
        """Returns t, face index, state, box, hit position (local) for each ray (t = inf for a miss)."""
        N = len(O)
        dims = np.array(self.grid.shape)
        lo = self.lo.astype(float)
        P = O - lo
        # clip to the volume
        with np.errstate(divide="ignore", invalid="ignore"):
            inv = 1 / D
            t1 = (0 - P) * inv
            t2 = (dims - P) * inv
        tmin = np.nanmax(np.minimum(t1, t2), axis=1)
        tmax = np.nanmin(np.maximum(t1, t2), axis=1)
        tmin = np.maximum(tmin, 0)
        alive = tmax > tmin
        t_hit = np.full(N, np.inf)
        f_hit = np.zeros(N, np.int32)
        s_hit = np.zeros(N, np.int32)
        k_hit = np.zeros(N, np.int32)
        idx = np.nonzero(alive)[0]
        start = P[idx] + D[idx] * (tmin[idx, None] + 1e-6)
        cell = np.clip(np.floor(start).astype(np.int64), 0, dims - 1)
        d = D[idx]
        step = np.where(d > 0, 1, -1)
        with np.errstate(divide="ignore", invalid="ignore"):
            tdelta = np.abs(1 / d)
            nxt = np.where(d > 0, cell + 1 - P[idx], P[idx] - cell) * tdelta
        nxt = np.where(np.isfinite(nxt), nxt, np.inf)
        tdelta = np.where(np.isfinite(tdelta), tdelta, np.inf)
        tcur = tmin[idx].copy()
        tend = tmax[idx]
        last_axis = np.argmin(np.abs(np.where(np.isfinite(nxt), nxt - tmin[idx, None], np.inf)), axis=1) * 0
        # entry face for the first cell: the face of the volume we came through
        ent = np.argmax(np.stack([t1[idx], t2[idx]]).min(0), axis=1)
        last_axis = ent
        Pi = P[idx]
        for it in range(4 * int(dims.sum())):
            if len(idx) == 0:
                break
            s = self.grid[cell[:, 0], cell[:, 1], cell[:, 2]]
            occ = s > 0
            done = np.zeros(len(idx), bool)
            if occ.any():
                oi = np.nonzero(occ)[0]
                so = s[oi]
                fullm = self.full[so]
                if fullm.any():
                    fi = oi[fullm]
                    ax = last_axis[fi]
                    # face: entering through the min side along +dir means the face toward -dir
                    sg = step[fi, ax]
                    face = np.where(ax == 1, np.where(sg > 0, 0, 1), np.where(ax == 0, np.where(sg > 0, 4, 5),
                                                                              np.where(sg > 0, 2, 3)))
                    gi = idx[fi]
                    t_hit[gi] = tcur[fi]
                    f_hit[gi] = face
                    s_hit[gi] = so[fullm]
                    k_hit[gi] = 0
                    done[fi] = True
                part = ~fullm
                if part.any():
                    pi = oi[part]
                    sp = so[part]
                    th, fh, kh = self._boxes(Pi[pi], d[pi], cell[pi], sp)
                    ok = np.isfinite(th)
                    if ok.any():
                        gi = idx[pi[ok]]
                        t_hit[gi] = th[ok]
                        f_hit[gi] = fh[ok]
                        s_hit[gi] = sp[ok]
                        k_hit[gi] = kh[ok]
                        done[pi[ok]] = True
            # advance
            ax = np.argmin(nxt, axis=1)
            r = np.arange(len(idx))
            tcur = nxt[r, ax]
            cell[r, ax] += step[r, ax]
            nxt[r, ax] += tdelta[r, ax]
            last_axis = ax
            out = (cell < 0).any(1) | (cell >= dims).any(1) | (tcur > tend)
            keep = ~(done | out)
            if not keep.all():
                idx, cell, d, step, tdelta, nxt, tcur, tend, last_axis, Pi = (
                    a[keep] for a in (idx, cell, d, step, tdelta, nxt, tcur, tend, last_axis, Pi))
        hit = P + D * np.where(np.isfinite(t_hit), t_hit, 0)[:, None]
        return t_hit, f_hit, s_hit, k_hit, hit

    def _boxes(self, P, D, cell, s):
        """Intersect rays with the shape boxes of partial blocks in their current cell, alpha-tested."""
        n = len(P)
        K = self.bmin.shape[1]
        best = np.full(n, np.inf)
        bf = np.zeros(n, np.int32)
        bk = np.zeros(n, np.int32)
        base = cell.astype(float)
        with np.errstate(divide="ignore", invalid="ignore"):
            inv = 1 / D
        for k in range(K):
            valid = self.nbox[s] > k
            if not valid.any():
                continue
            bmin = base + self.bmin[s, k]
            bmax = base + self.bmax[s, k]
            with np.errstate(invalid="ignore"):
                ta = (bmin - P) * inv
                tb = (bmax - P) * inv
            tn = np.minimum(ta, tb)
            tf = np.maximum(ta, tb)
            tn = np.where(np.isnan(tn), -np.inf, tn)
            tf = np.where(np.isnan(tf), np.inf, tf)
            tnear = tn.max(1)
            tfar = tf.min(1)
            ax = tn.argmax(1)
            hit = valid & (tfar >= tnear) & (tfar > 0) & (tnear < best)
            if not hit.any():
                continue
            tnear = np.maximum(tnear, 0)
            sg = np.sign(D[np.arange(n), ax])
            face = np.where(ax == 1, np.where(sg > 0, 0, 1), np.where(ax == 0, np.where(sg > 0, 4, 5),
                                                                      np.where(sg > 0, 2, 3)))
            # alpha test
            hi = np.nonzero(hit)[0]
            pos = P[hi] + D[hi] * tnear[hi, None]
            a = self._sample(pos - base[hi], s[hi], np.full(len(hi), k), face[hi])[:, 3]
            good = a > .4
            gi = hi[good]
            best[gi] = tnear[gi]
            bf[gi] = face[gi]
            bk[gi] = k
        return best, bf, bk

    def _sample(self, local, s, k, f):
        """Texture colour (RGBA, 0..1) at a block-local hit point."""
        Rinv = self.Rinv[s, k]
        q = np.einsum("nij,nj->ni", Rinv, local - .5) + .5
        q = np.clip(q, 0, 1) * 16
        mf = self.mface[s, k, f]
        x, y, z = q[:, 0], q[:, 1], q[:, 2]
        u = np.select([mf == 2, mf == 3, mf == 5, mf == 4, mf == 1, mf == 0],
                      [16 - x, x, 16 - z, z, x, x])
        v = np.select([mf == 2, mf == 3, mf == 5, mf == 4, mf == 1, mf == 0],
                      [16 - y, 16 - y, 16 - y, 16 - y, z, 16 - z])
        a = self.uva[s, k, f]
        r = self.uvr[s, k, f]
        su = (u - a[:, 0]) / np.maximum(a[:, 2] - a[:, 0], 1e-6)
        sv = (v - a[:, 1]) / np.maximum(a[:, 3] - a[:, 1], 1e-6)
        tu = r[:, 0] + su * (r[:, 2] - r[:, 0])
        tv = r[:, 1] + sv * (r[:, 3] - r[:, 1])
        iu = np.clip(np.floor(tu - 1e-4).astype(int), 0, 15)
        iv = np.clip(np.floor(tv - 1e-4).astype(int), 0, 15)
        tex = self.ftex[s, k, f]
        col = self.atlas[np.maximum(tex, 0), iv, iu].copy()
        col[tex < 0] = (0, 0, 0, 0)
        tint = self.ftint[s, k, f]
        col[tint == 1, :3] *= self.grass
        col[tint == 2, :3] *= self.foliage
        col[tint == 3, :3] *= self.fixed[s[tint == 3]]
        return col

    def shade(self, O, D, sun=(0.55, 0.78, 0.30), shadows=True):
        sun = np.array(sun, float)
        sun /= np.linalg.norm(sun)
        t, f, s, k, hitp = self.cast(O, D)
        hit = np.isfinite(t)
        N = len(O)
        # sky
        up = D[:, 1]
        sky = np.stack([.62 + .2 * up, .74 + .15 * up, .88 + .1 * up], 1)
        col = np.clip(sky, 0, 1)
        hi = np.nonzero(hit)[0]
        if len(hi):
            cell = np.floor(hitp[hi] - (np.array([NORMALS[FACES[x]] for x in range(6)])[f[hi]] * 1e-4)).astype(int)
            local = hitp[hi] - cell
            c = self._sample(local, s[hi], k[hi], f[hi])[:, :3]
            nrm = np.array([NORMALS[x] for x in FACES], float)[f[hi]]
            facelight = np.array([.5, 1.0, .82, .82, .66, .66])[f[hi]]
            lam = np.clip(nrm @ sun, 0, 1)
            light = .52 * facelight + .55 * lam
            if shadows:
                O2 = hitp[hi] + nrm * 2e-3
                D2 = np.tile(sun, (len(hi), 1))
                ts, *_ = self.cast(O2, D2)
                lit = ~np.isfinite(ts)
                light = np.where(lit, light, .52 * facelight + .08 * lam)
            # gentle aerial perspective with distance
            col[hi] = np.clip(c * light[:, None], 0, 1)
        return col, t

    def render(self, camera, w, h, ss=1):
        W, H = w * ss, h * ss
        O, D = camera.rays(W, H, self)
        col, t = self.shade(O, D)
        img = (col.reshape(H, W, 3) * 255).astype(np.uint8)
        im = Image.fromarray(img)
        if ss > 1:
            im = im.resize((w, h), Image.LANCZOS)
        return im


class Ortho:
    def __init__(self, azimuth, elevation, scale=None, center=None):
        self.az, self.el, self.scale, self.center = azimuth, elevation, scale, center

    def basis(self):
        az, el = math.radians(self.az), math.radians(self.el)
        fwd = -np.array([math.cos(el) * math.cos(az), math.sin(el), math.cos(el) * math.sin(az)])
        right = np.cross(fwd, [0, 1, 0])
        right /= np.linalg.norm(right)
        up = np.cross(right, fwd)
        return fwd, right, up

    def rays(self, W, H, scene):
        fwd, right, up = self.basis()
        c = np.array(self.center if self.center is not None else (scene.lo + scene.hi) / 2, float)
        corners = np.array([[x, y, z] for x in (scene.lo[0], scene.hi[0]) for y in (scene.lo[1], scene.hi[1])
                            for z in (scene.lo[2], scene.hi[2])], float) - c
        span_x = np.abs(corners @ right).max() * 2
        span_y = np.abs(corners @ up).max() * 2
        scale = self.scale or max(span_x / W, span_y / H) * 1.02
        us = (np.arange(W) - W / 2 + .5) * scale
        vs = (H / 2 - np.arange(H) - .5) * scale
        U, V = np.meshgrid(us, vs)
        O = c + U.reshape(-1, 1) * right + V.reshape(-1, 1) * up - fwd * 400
        D = np.tile(fwd, (W * H, 1))
        return O, D


class Persp:
    def __init__(self, eye, target, fov=70):
        self.eye, self.target, self.fov = np.array(eye, float), np.array(target, float), fov

    def rays(self, W, H, scene):
        fwd = self.target - self.eye
        fwd /= np.linalg.norm(fwd)
        right = np.cross(fwd, [0, 1, 0])
        right /= np.linalg.norm(right)
        up = np.cross(right, fwd)
        f = math.tan(math.radians(self.fov) / 2)
        us = (np.arange(W) - W / 2 + .5) / (W / 2) * f
        vs = (H / 2 - np.arange(H) - .5) / (W / 2) * f
        U, V = np.meshgrid(us, vs)
        D = fwd + U.reshape(-1, 1) * right + V.reshape(-1, 1) * up
        D /= np.linalg.norm(D, axis=1, keepdims=True)
        O = np.tile(self.eye, (W * H, 1))
        return O, D


def context_blocks(build, radius=58):
    """The build plus the surrounding levelled field and a little soil, as the arena would place it."""
    blocks = dict(build.blocks)
    field = build.field
    for x in range(-radius, radius + 1):
        for z in range(-radius, radius + 1):
            d = math.hypot(x, z)
            if d > radius + .5:
                continue
            if (x, 0, z) not in blocks:
                blocks[(x, 0, z)] = field
            for y in (-1, -2):
                if (x, y, z) not in blocks:
                    blocks[(x, y, z)] = build.fill
    return blocks


def label(im, text, sub=None):
    d = ImageDraw.Draw(im)
    try:
        font = ImageFont.truetype("arial.ttf", 18)
        small = ImageFont.truetype("arial.ttf", 13)
    except OSError:
        font = small = ImageFont.load_default()
    d.rectangle([0, 0, im.width, 26 if not sub else 44], fill=(20, 22, 26))
    d.text((8, 3), text, fill=(240, 236, 220), font=font)
    if sub:
        d.text((8, 25), sub, fill=(170, 170, 160), font=small)
    return im


_WORKER = {}


def _init_worker(blocks, biome):
    models = Models()
    _WORKER["scene"] = Scene(blocks, models, biome)


def _render_task(task):
    cam, W, H, ss, title, sub = task
    im = _WORKER["scene"].render(cam, W, H, ss)
    return label(im, title, sub).tobytes(), im.size


def views_for(build, views, W, H):
    ext = build.extent()
    top = ext["ymax"]
    raised = [math.hypot(x, z) for (x, y, z) in build.blocks if y > 1]
    close = max(16.0, min(30.0, max(raised) + 2)) if raised else 20
    out = []
    if "wide" in views or "iso" in views:
        out.append((Ortho(45, 34, scale=2 * 60 * 1.05 / W, center=(0, 4, 0)), "the whole plaza"))
    if "iso" in views:
        for az in (45, 135, 225, 315):
            out.append((Ortho(az, 30, scale=2 * close * 1.25 / W, center=(0, top * .38, 0)),
                        f"close isometric from {az} deg"))
    if "plan" in views:
        out.append((Ortho(90, 89.5, scale=2 * 47 / H, center=(0, 0, 0)), "plan, plaza radius 45"))
    if "eye" in views:
        for (ex, ez, name) in ((0, 41, "player eye from the south rim"), (-40, 4, "player eye from the west"),
                               (0, 22, "player eye near the centre, south")):
            out.append((Persp((ex, 2.62, ez), (0, 2.62 + top * .25, 0), fov=78), name))
    return out


def sheet(build, out, models=None, views=("iso", "plan", "eye"), size=(760, 520), ss=1, extra=(), workers=6):
    from concurrent.futures import ProcessPoolExecutor
    W, H = size
    cams = views_for(build, views, W, H) + list(extra)
    tasks = [(cam, W, H, ss, build.title, sub) for cam, sub in cams]
    blocks = context_blocks(build)
    with ProcessPoolExecutor(max_workers=min(workers, len(tasks)), initializer=_init_worker,
                             initargs=(blocks, build.key)) as ex:
        results = list(ex.map(_render_task, tasks))
    tiles = [Image.frombytes("RGB", sz, data) for data, sz in results]
    cols = 3
    rows = (len(tiles) + cols - 1) // cols
    sheet_im = Image.new("RGB", (W * cols, H * rows), (30, 30, 30))
    for i, t in enumerate(tiles):
        sheet_im.paste(t, ((i % cols) * W, (i // cols) * H))
    Path(out).parent.mkdir(parents=True, exist_ok=True)
    sheet_im.save(out)
    return out
