package carpetf.bot;

import carpetf.CarpetF;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Remembers what every block in a match's area looked like before the match touched it (placed, mined, blown up,
 * burnt, flooded), and puts it all back when the match ends, or after every round. Only kept in memory.
 * A rolling journal (spawn, persistent FFAs) instead puts back each change once it is old enough.
 */
public final class BlockJournal {
    /** A runaway match (lava flooding a forest) stops being recorded past this many blocks. */
    private static final int MAX_BLOCKS = 250_000;
    private static final Map<ResourceKey<Level>, List<BlockJournal>> ACTIVE = new HashMap<>();
    private static int quiet;

    private record Entry(BlockState state, long tick) {
    }

    private final ServerLevel level;
    private final ResourceKey<Level> dimension;
    private final int minX, maxX, minZ, maxZ;
    private final boolean clearDrops;
    private final Map<BlockPos, Entry> original = new LinkedHashMap<>();
    private boolean full;
    private final long startedAt;
    private final Set<UUID> preexisting = new HashSet<>();
    /** Set while a gradual restore is under way: the newest-first order being worked through. */
    private List<BlockPos> restoreOrder;
    private int restoreIndex;

    private BlockJournal(ServerLevel level, int minX, int minZ, int maxX, int maxZ, boolean clearDrops) {
        this.level = level;
        this.dimension = level.dimension();
        this.minX = minX;
        this.maxX = maxX;
        this.minZ = minZ;
        this.maxZ = maxZ;
        this.clearDrops = clearDrops;
        this.startedAt = level.getGameTime();
        // Tick age alone cannot distinguish a fresh drop on this same tick, or one in an idle chunk.
        level.getEntities((Entity) null, area(), e -> e instanceof EndCrystal || (clearDrops && isDrop(e)))
            .forEach(e -> preexisting.add(e.getUUID()));
    }

    /**
     * Starts recording every block change within {@code radius} blocks (horizontally, all heights) of {@code center}.
     *
     * @param clearDrops also remove dropped items, XP and stuck arrows there when restoring
     */
    public static BlockJournal start(ServerLevel level, Vec3 center, int radius, boolean clearDrops) {
        int x = (int) Math.floor(center.x), z = (int) Math.floor(center.z);
        return startBox(level, x - radius, z - radius, x + radius, z + radius, clearDrops);
    }

    /** Starts recording every block change in a box (inclusive block coordinates, all heights). */
    public static BlockJournal startBox(ServerLevel level, int minX, int minZ, int maxX, int maxZ, boolean clearDrops) {
        BlockJournal journal = new BlockJournal(level, minX, minZ, maxX, maxZ, clearDrops);
        ACTIVE.computeIfAbsent(level.dimension(), k -> new ArrayList<>()).add(journal);
        return journal;
    }

    /** True if changes at this spot are being recorded, so blowing it up leaves no lasting damage. */
    static boolean records(Level level, BlockPos pos) {
        List<BlockJournal> journals = ACTIVE.get(level.dimension());
        if (journals == null) return false;
        for (BlockJournal journal : journals) {
            if (!journal.full && journal.covers(pos)) return true;
        }
        return false;
    }

    /** Called before any block in the world changes (see LevelMixin). */
    public static void beforeChange(Level level, BlockPos pos) {
        if (ACTIVE.isEmpty() || quiet > 0 || level.isClientSide()) {
            return;
        }
        List<BlockJournal> journals = ACTIVE.get(level.dimension());
        if (journals == null) return;
        for (int i = 0, n = journals.size(); i < n; i++) {
            BlockJournal journal = journals.get(i);
            if (journal.covers(pos)) {
                journal.record(pos);
            }
        }
    }

    /** Runs {@code changes} without any journal recording them (building an arena, a wall...). */
    public static void unrecorded(Runnable changes) {
        quiet++;
        try {
            changes.run();
        } finally {
            quiet--;
        }
    }

    private boolean covers(BlockPos pos) {
        return pos.getX() >= minX && pos.getX() <= maxX && pos.getZ() >= minZ && pos.getZ() <= maxZ;
    }

    private void record(BlockPos pos) {
        if (full || restoreOrder != null || original.containsKey(pos)) {
            return;
        }
        if (original.size() >= MAX_BLOCKS) {
            full = true;
            CarpetF.LOGGER.warn("Match area changed more than {} blocks; later changes won't be undone", MAX_BLOCKS);
            return;
        }
        original.put(pos.immutable(), new Entry(level.getBlockState(pos), level.getGameTime()));
    }

    /** Whether the journal hit its limit (some changes weren't recorded and won't be undone). */
    public boolean isFull() {
        return full;
    }

    /** How many blocks it would put back. */
    public int size() {
        return original.size();
    }

    /** Whether it is still recording (not restored yet). */
    public boolean active() {
        List<BlockJournal> journals = ACTIVE.get(dimension);
        return journals != null && journals.contains(this);
    }

    private void stopRecording() {
        List<BlockJournal> journals = ACTIVE.get(dimension);
        if (journals != null) {
            journals.remove(this);
            if (journals.isEmpty()) ACTIVE.remove(dimension);
        }
    }

    /** Puts every recorded block back and stops recording. Safe to call more than once. */
    public void restore() {
        if (restoreOrder == null && !active()) {
            return;
        }
        while (!restoreGradually(Integer.MAX_VALUE)) {
            // all in one go
        }
    }

    /**
     * Puts back up to {@code perTick} blocks, newest first, and stops recording. Call every tick until it returns true;
     * the drops and crystals are cleared on the last call.
     */
    public boolean restoreGradually(int perTick) {
        if (restoreOrder == null) {
            if (!active()) return true;
            stopRecording();
            AABB area = area();
            // End crystals placed during the match (placed ones have no base plate) go with it.
            level.getEntitiesOfClass(EndCrystal.class, area, crystal -> !crystal.showsBottom() && createdDuringMatch(crystal))
                .forEach(EndCrystal::discard);
            // Empty containers first, so breaking them doesn't spill their contents everywhere.
            for (BlockPos pos : original.keySet()) {
                BlockEntity entity = level.getBlockEntity(pos);
                if (entity instanceof net.minecraft.world.Clearable clearable) {
                    clearable.clearContent();
                }
            }
            restoreOrder = new ArrayList<>(original.keySet());
            restoreIndex = restoreOrder.size() - 1;
        }
        quiet++;
        try {
            // Newest first, so a block changed several times ends on its very first state.
            for (int done = 0; restoreIndex >= 0 && done < perTick; restoreIndex--, done++) {
                BlockPos pos = restoreOrder.get(restoreIndex);
                level.setBlock(pos, original.get(pos).state(), Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
            }
            if (restoreIndex >= 0) return false;
            if (clearDrops) clearDrops(area());
            if (!original.isEmpty()) {
                CarpetF.LOGGER.debug("Restored {} blocks after a match", original.size());
            }
        } finally {
            quiet--;
        }
        original.clear();
        restoreOrder = null;
        return true;
    }

    /**
     * Rolling restore: puts back every change older than {@code ticks}, except where {@code defer} says not yet (a
     * player standing next to it). The journal keeps recording. @return how many blocks were put back
     */
    public int restoreOlderThan(int ticks, Predicate<BlockPos> defer) {
        long cutoff = level.getGameTime() - ticks;
        List<BlockPos> due = new ArrayList<>();
        for (Iterator<Map.Entry<BlockPos, Entry>> it = original.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<BlockPos, Entry> e = it.next();
            // Insertion order is change order, so everything after the first young entry is young too.
            if (e.getValue().tick() > cutoff) break;
            if (!defer.test(e.getKey())) due.add(e.getKey());
        }
        if (due.isEmpty()) return 0;
        quiet++;
        try {
            for (int i = due.size() - 1; i >= 0; i--) {
                BlockPos pos = due.get(i);
                BlockEntity entity = level.getBlockEntity(pos);
                if (entity instanceof net.minecraft.world.Clearable clearable) clearable.clearContent();
                level.setBlock(pos, original.remove(pos).state(), Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
            }
        } finally {
            quiet--;
        }
        if (full && original.size() < MAX_BLOCKS) full = false;
        return due.size();
    }

    private AABB area() {
        return new AABB(minX, level.getMinY(), minZ, maxX + 1, level.getMaxY(), maxZ + 1);
    }

    private static boolean isDrop(Entity e) {
        return e instanceof ItemEntity || e instanceof ExperienceOrb || e instanceof Projectile;
    }

    private boolean createdDuringMatch(Entity e) {
        return !preexisting.contains(e.getUUID()) && e.tickCount <= level.getGameTime() - startedAt + 1;
    }

    private void clearDrops(AABB area) {
        level.getEntities((Entity) null, area, e -> isDrop(e) && createdDuringMatch(e)).forEach(Entity::discard);
    }

    /** Server stopping: forget everything (the world is saved as is). */
    public static void clearAll() {
        ACTIVE.clear();
    }
}
