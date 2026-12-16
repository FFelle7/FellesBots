package carpetf.bot;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Per-tick 16x16-block spatial grid of players in a {@link ServerLevel} for exact, lossless neighborhood
 * and nearest-enemy queries in {@link BotBrain} when 32+ players are active in the same level.
 *
 * <p>Real (non-bot) players are kept in a tiny {@link #humans} list scanned unconditionally on every query;
 * {@link FakePlayer} positions are synchronized immediately after movement/teleport via
 * {@link #syncBotPosition(FakePlayer)}. Rebuilt lazily at most once per tick (and on player count change),
 * and cleared on {@link BotManager#stop()} so no {@link ServerLevel} reference is ever retained.
 */
final class PlayerGrid {
    static final int MIN_PLAYERS = 32;
    static final int CELL_SHIFT = 4;

    private static final PlayerGrid INSTANCE = new PlayerGrid();

    private @Nullable ServerLevel level;
    private long gameTime = Long.MIN_VALUE;
    private int playerCount = -1;
    private int generation;
    private int minCx, maxCx, minCz, maxCz;

    private final Long2ObjectOpenHashMap<ArrayList<ServerPlayer>> cells = new Long2ObjectOpenHashMap<>(64);
    private final ArrayList<ArrayList<ServerPlayer>> activeBuckets = new ArrayList<>(64);
    private final ArrayList<ArrayList<ServerPlayer>> bucketPool = new ArrayList<>(64);
    private final ArrayList<ServerPlayer> humans = new ArrayList<>(8);

    private PlayerGrid() {}

    static @Nullable PlayerGrid forLevel(ServerLevel level) {
        List<ServerPlayer> players = level.players();
        int count = players.size();
        if (count < MIN_PLAYERS) {
            return null;
        }
        if (INSTANCE.level != level || INSTANCE.gameTime != level.getGameTime() || INSTANCE.playerCount != count) {
            INSTANCE.rebuild(level, players);
        }
        return INSTANCE;
    }

    static void syncBotPosition(FakePlayer bot) {
        if (INSTANCE.level != bot.level() || bot.gridGen != INSTANCE.generation) {
            return;
        }
        int newCx = Mth.floor(bot.getX()) >> CELL_SHIFT;
        int newCz = Mth.floor(bot.getZ()) >> CELL_SHIFT;
        if (newCx == bot.gridCx && newCz == bot.gridCz) {
            return;
        }
        long oldKey = pack(bot.gridCx, bot.gridCz);
        ArrayList<ServerPlayer> oldBucket = INSTANCE.cells.get(oldKey);
        if (oldBucket != null) {
            for (int i = 0, n = oldBucket.size(); i < n; i++) {
                if (oldBucket.get(i) == bot) {
                    int last = n - 1;
                    if (i != last) {
                        oldBucket.set(i, oldBucket.get(last));
                    }
                    oldBucket.remove(last);
                    break;
                }
            }
        }
        INSTANCE.addToCell(newCx, newCz, bot);
        bot.gridCx = newCx;
        bot.gridCz = newCz;
    }

    static void clear() {
        INSTANCE.releaseBuckets();
        INSTANCE.humans.clear();
        INSTANCE.bucketPool.clear();
        INSTANCE.level = null;
        INSTANCE.gameTime = Long.MIN_VALUE;
        INSTANCE.playerCount = -1;
        INSTANCE.generation++;
    }

    private void releaseBuckets() {
        for (int i = 0, n = activeBuckets.size(); i < n; i++) {
            ArrayList<ServerPlayer> b = activeBuckets.get(i);
            b.clear();
            if (bucketPool.size() < 256) {
                bucketPool.add(b);
            }
        }
        activeBuckets.clear();
        cells.clear();
    }

    private void rebuild(ServerLevel level, List<ServerPlayer> players) {
        releaseBuckets();
        humans.clear();
        this.level = level;
        this.gameTime = level.getGameTime();
        this.playerCount = players.size();
        int gen = ++this.generation;
        this.minCx = Integer.MAX_VALUE;
        this.maxCx = Integer.MIN_VALUE;
        this.minCz = Integer.MAX_VALUE;
        this.maxCz = Integer.MIN_VALUE;

        for (int i = 0, n = players.size(); i < n; i++) {
            ServerPlayer p = players.get(i);
            if (p instanceof FakePlayer bot) {
                int cx = Mth.floor(bot.getX()) >> CELL_SHIFT;
                int cz = Mth.floor(bot.getZ()) >> CELL_SHIFT;
                bot.gridGen = gen;
                bot.gridOrder = i;
                bot.gridCx = cx;
                bot.gridCz = cz;
                addToCell(cx, cz, bot);
            } else {
                humans.add(p);
            }
        }
    }

    private void addToCell(int cx, int cz, ServerPlayer p) {
        if (cx < minCx) minCx = cx;
        if (cx > maxCx) maxCx = cx;
        if (cz < minCz) minCz = cz;
        if (cz > maxCz) maxCz = cz;
        long key = pack(cx, cz);
        ArrayList<ServerPlayer> bucket = cells.get(key);
        if (bucket == null) {
            int poolSize = bucketPool.size();
            bucket = poolSize > 0 ? bucketPool.remove(poolSize - 1) : new ArrayList<>(16);
            cells.put(key, bucket);
            activeBuckets.add(bucket);
        }
        bucket.add(p);
    }

    @Nullable ArrayList<ServerPlayer> cell(int cx, int cz) {
        return cells.get(pack(cx, cz));
    }

    ArrayList<ServerPlayer> humans() {
        return humans;
    }

    int minCx() { return minCx; }
    int maxCx() { return maxCx; }
    int minCz() { return minCz; }
    int maxCz() { return maxCz; }

    int maxRingFrom(int cx, int cz) {
        if (minCx > maxCx) return -1;
        int dx = Math.max(Math.abs(cx - minCx), Math.abs(maxCx - cx));
        int dz = Math.max(Math.abs(cz - minCz), Math.abs(maxCz - cz));
        return Math.max(dx, dz);
    }

    static int orderOf(ServerPlayer p, List<ServerPlayer> allPlayers) {
        if (p instanceof FakePlayer bot && bot.gridGen == INSTANCE.generation) {
            return bot.gridOrder;
        }
        return allPlayers.indexOf(p);
    }

    private static long pack(int cx, int cz) {
        return (((long) cx) << 32) | (cz & 0xFFFF_FFFFL);
    }
}
