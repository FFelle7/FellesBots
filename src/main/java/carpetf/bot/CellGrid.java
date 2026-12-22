package carpetf.bot;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.util.Mth;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.function.Predicate;

/**
 * Things in 16x16-block columns, for finding the nearest one without looking at all of them. {@link #nearest} gives
 * exactly the answer of a loop over the whole list: the same distances, and on a tie the one that comes first in the
 * list. That matters because the answers decide where mobs appear and whom they attack.
 */
abstract class CellGrid<T> {
    static final int CELL_SHIFT = 4;
    private static final int MAX_POOL = 256;

    private final Long2ObjectOpenHashMap<Bucket<T>> cells = new Long2ObjectOpenHashMap<>(64);
    private final ArrayList<Bucket<T>> active = new ArrayList<>(64);
    private final ArrayList<Bucket<T>> pool = new ArrayList<>(64);
    /** Around every cell used since the last {@link #reset}; cells that emptied since still count. */
    private int minCx, maxCx, minCz, maxCz;

    /** The used area as a flat table (null where nobody is), so a search doesn't hash every cell. Built when first needed. */
    private static final int MAX_TABLE = 4096;
    private Bucket<T>[] table;
    private boolean tabled;
    private int tableWidth;

    /** The best answer so far. A field, so a query creates no objects (the grid is only used by the server thread). */
    private @Nullable T best;
    private double bestSq;

    static final class Bucket<T> extends ArrayList<T> {
        private int cx, cz;

        Bucket() {
            super(16);
        }
    }

    @SuppressWarnings("unchecked")
    CellGrid() {
        table = new Bucket[256];
        reset();
    }

    protected abstract double x(T thing);
    protected abstract double y(T thing);
    protected abstract double z(T thing);
    /** Its place in the full list; the lower one wins a tie. */
    protected abstract int order(T thing);

    static int cellOf(double coordinate) {
        return Mth.floor(coordinate) >> CELL_SHIFT;
    }

    void reset() {
        for (int i = 0, n = active.size(); i < n; i++) {
            Bucket<T> bucket = active.get(i);
            bucket.clear();
            if (pool.size() < MAX_POOL) pool.add(bucket);
        }
        active.clear();
        cells.clear();
        tabled = false;
        minCx = minCz = Integer.MAX_VALUE;
        maxCx = maxCz = Integer.MIN_VALUE;
        best = null;
    }

    void add(int cx, int cz, T thing) {
        if (cx < minCx || cx > maxCx || cz < minCz || cz > maxCz) {
            minCx = Math.min(minCx, cx);
            maxCx = Math.max(maxCx, cx);
            minCz = Math.min(minCz, cz);
            maxCz = Math.max(maxCz, cz);
            tabled = false;
        }
        long key = pack(cx, cz);
        Bucket<T> bucket = cells.get(key);
        if (bucket == null) {
            int pooled = pool.size();
            bucket = pooled > 0 ? pool.remove(pooled - 1) : new Bucket<>();
            bucket.cx = cx;
            bucket.cz = cz;
            cells.put(key, bucket);
            active.add(bucket);
            if (tabled) table[(cz - minCz) * tableWidth + cx - minCx] = bucket;
        }
        bucket.add(thing);
    }

    void move(T thing, int oldCx, int oldCz, int cx, int cz) {
        if (oldCx == cx && oldCz == cz) return;
        Bucket<T> old = cells.get(pack(oldCx, oldCz));
        if (old != null) {
            for (int i = 0, n = old.size(); i < n; i++) {
                if (old.get(i) == thing) {
                    T last = old.remove(n - 1);
                    if (i != n - 1) old.set(i, last);
                    break;
                }
            }
        }
        add(cx, cz, thing);
    }

    @Nullable ArrayList<T> cell(int cx, int cz) {
        return cells.get(pack(cx, cz));
    }

    int minCx() { return minCx; }
    int maxCx() { return maxCx; }
    int minCz() { return minCz; }
    int maxCz() { return maxCz; }

    /** How many rings around this cell reach every used cell, or -1 if there are none. */
    int maxRingFrom(int cx, int cz) {
        if (minCx > maxCx) return -1;
        return Math.max(Math.max(Math.abs(cx - minCx), Math.abs(maxCx - cx)), Math.max(Math.abs(cz - minCz), Math.abs(maxCz - cz)));
    }

    /**
     * The nearest thing that passes {@code test}, like EntityGetter.getNearestPlayer: closer than {@code range}, or at
     * any distance if that is negative. {@code found} is the answer among things that aren't in the grid, or null.
     */
    @Nullable T nearest(double x, double y, double z, double range, @Nullable Predicate<? super T> test, @Nullable T found) {
        best = found;
        bestSq = found != null ? distanceSq(found, x, y, z) : range < 0 ? Double.POSITIVE_INFINITY : range * range;
        if (minCx <= maxCx) search(x, y, z, test);
        T result = best;
        best = null;
        return result;
    }

    @SuppressWarnings("unchecked")
    private void table() {
        if (tabled) return;
        long width = (long) maxCx - minCx + 1, height = (long) maxCz - minCz + 1;
        if (width > MAX_TABLE || height > MAX_TABLE || width * height > MAX_TABLE) return;
        int size = (int) (width * height);
        if (table.length < size) table = new Bucket[size];
        else Arrays.fill(table, null);
        tableWidth = (int) width;
        for (int i = 0, n = active.size(); i < n; i++) {
            Bucket<T> bucket = active.get(i);
            table[(bucket.cz - minCz) * tableWidth + bucket.cx - minCx] = bucket;
        }
        tabled = true;
    }

    /** The cell at a place inside the used area. */
    private @Nullable Bucket<T> at(int cx, int cz) {
        return tabled ? table[(cz - minCz) * tableWidth + cx - minCx] : cells.get(pack(cx, cz));
    }

    private void search(double x, double y, double z, @Nullable Predicate<? super T> test) {
        table();
        // Rings around the used cell closest to the point: from there on, every ring is further away than the last.
        int cx = Math.clamp(cellOf(x), minCx, maxCx), cz = Math.clamp(cellOf(z), minCz, maxCz);
        double boxX = gap(x, minCx, maxCx), boxZ = gap(z, minCz, maxCz);
        // Widely scattered things have mostly empty cells between them; then the list of used cells is shorter.
        int budget = active.size() * 2 + 32;
        int last = Math.max(Math.max(cx - minCx, maxCx - cx), Math.max(cz - minCz, maxCz - cz));
        for (int r = 0; r <= last; r++) {
            int west = cx - r, east = cx + r, north = cz - r, south = cz + r;
            double nearestSide = Double.POSITIVE_INFINITY;
            if (west >= minCx) nearestSide = Math.min(nearestSide, square(gap(x, west, west)) + square(boxZ));
            if (east <= maxCx) nearestSide = Math.min(nearestSide, square(gap(x, east, east)) + square(boxZ));
            if (north >= minCz) nearestSide = Math.min(nearestSide, square(gap(z, north, north)) + square(boxX));
            if (south <= maxCz) nearestSide = Math.min(nearestSide, square(gap(z, south, south)) + square(boxX));
            // Not ">=": something exactly as far away can still come first in the list.
            if (nearestSide > bestSq) return;
            budget -= r == 0 ? 1 : 8 * r;
            if (budget < 0) {
                for (int i = 0, n = active.size(); i < n; i++) scan(active.get(i), x, y, z, test);
                return;
            }
            int fromX = Math.max(west, minCx), toX = Math.min(east, maxCx);
            if (north >= minCz) for (int i = fromX; i <= toX; i++) scan(at(i, north), x, y, z, test);
            if (r == 0) continue;
            if (south <= maxCz) for (int i = fromX; i <= toX; i++) scan(at(i, south), x, y, z, test);
            int fromZ = Math.max(north + 1, minCz), toZ = Math.min(south - 1, maxCz);
            if (west >= minCx) for (int i = fromZ; i <= toZ; i++) scan(at(west, i), x, y, z, test);
            if (east <= maxCx) for (int i = fromZ; i <= toZ; i++) scan(at(east, i), x, y, z, test);
        }
    }

    private void scan(@Nullable Bucket<T> bucket, double x, double y, double z, @Nullable Predicate<? super T> test) {
        if (bucket == null || bucket.isEmpty()
            || square(gap(x, bucket.cx, bucket.cx)) + square(gap(z, bucket.cz, bucket.cz)) > bestSq) return;
        for (int i = 0, n = bucket.size(); i < n; i++) {
            T thing = bucket.get(i);
            double distance = distanceSq(thing, x, y, z);
            boolean better = distance < bestSq || (distance == bestSq && best != null && order(thing) < order(best));
            if (better && (test == null || test.test(thing))) {
                best = thing;
                bestSq = distance;
            }
        }
    }

    /** The same sum in the same order as Entity.distanceToSqr, so both round the same way. */
    private double distanceSq(T thing, double x, double y, double z) {
        double xd = x(thing) - x, yd = y(thing) - y, zd = z(thing) - z;
        return xd * xd + yd * yd + zd * zd;
    }

    /** How far {@code at} is from the cells {@code from}..{@code to} along one axis, 0 inside them. */
    private static double gap(double at, int from, int to) {
        double low = (double) from * (1 << CELL_SHIFT) - at;
        if (low > 0) return low;
        double high = at - ((double) to + 1) * (1 << CELL_SHIFT);
        return Math.max(high, 0);
    }

    private static double square(double v) {
        return v * v;
    }

    private static long pack(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFF_FFFFL);
    }
}
