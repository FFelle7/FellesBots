package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Blocks and liquids placed by bots and survival players, so bots with nothing to fight can tidy up after a
 * fight. Creative placements are never tracked, and a player's blocks only count for a few minutes, so bots
 * don't take apart builds. Only kept in memory.
 */
public final class PlacedBlocks {
    /** A player's blocks count as fight debris this long after placing; liquids and bot blocks always do. */
    private static final long PLAYER_BLOCK_TICKS = 5 * 60 * 20;
    private static final int MAX_ENTRIES = 20_000;

    /** @param block what was placed, to tell when it's gone or replaced; null for a liquid */
    record Placed(BlockPos pos, @Nullable Block block, boolean byBot, long tick) {
        boolean liquid() {
            return block == null;
        }
    }

    private static final class LevelIndex {
        /** Insertion order, so the oldest entries go first when full. */
        final LinkedHashMap<BlockPos, Placed> all = new LinkedHashMap<>();
        final Map<Long, Set<BlockPos>> byChunk = new HashMap<>();
    }

    private static final Map<ResourceKey<Level>, LevelIndex> LEVELS = new HashMap<>();

    private PlacedBlocks() {
    }

    /** Called when a player or bot placed a block (block != null) or emptied a bucket (block == null). */
    public static void record(@Nullable LivingEntity placer, Level level, BlockPos pos, @Nullable Block block) {
        if (level.isClientSide() || !(placer instanceof ServerPlayer player) || !player.gameMode.isSurvival()) {
            return;
        }
        LevelIndex index = LEVELS.computeIfAbsent(level.dimension(), k -> new LevelIndex());
        BlockPos at = pos.immutable();
        remove(index, at);
        index.all.put(at, new Placed(at, block, placer instanceof FakePlayer, level.getGameTime()));
        index.byChunk.computeIfAbsent(ChunkPos.pack(at), k -> new HashSet<>()).add(at);
        if (index.all.size() > MAX_ENTRIES) {
            remove(index, index.all.keySet().iterator().next());
        }
    }

    /**
     * Debris still in the world within {@code radius} blocks (horizontally) of {@code center}. Entries for
     * blocks that are gone are dropped along the way.
     */
    static List<Placed> near(Level level, BlockPos center, int radius) {
        LevelIndex index = LEVELS.get(level.dimension());
        List<Placed> found = new ArrayList<>();
        if (index == null) {
            return found;
        }
        int minX = (center.getX() - radius) >> 4;
        int maxX = (center.getX() + radius) >> 4;
        int minZ = (center.getZ() - radius) >> 4;
        int maxZ = (center.getZ() + radius) >> 4;
        List<BlockPos> gone = new ArrayList<>();
        for (int cx = minX; cx <= maxX; cx++) {
            for (int cz = minZ; cz <= maxZ; cz++) {
                Set<BlockPos> inChunk = index.byChunk.get(ChunkPos.pack(cx, cz));
                if (inChunk == null) {
                    continue;
                }
                for (BlockPos pos : inChunk) {
                    Placed placed = index.all.get(pos);
                    if (!stillThere(level, placed)) {
                        gone.add(pos);
                    } else if (Math.abs(pos.getX() - center.getX()) <= radius && Math.abs(pos.getZ() - center.getZ()) <= radius
                        && isDebris(level, placed)) {
                        found.add(placed);
                    }
                }
            }
        }
        gone.forEach(pos -> remove(index, pos));
        return found;
    }

    static void clear() {
        LEVELS.clear();
    }

    private static boolean stillThere(Level level, Placed placed) {
        if (!level.isLoaded(placed.pos())) {
            return true;
        }
        return placed.liquid() ? level.getFluidState(placed.pos()).isSource() : level.getBlockState(placed.pos()).is(placed.block());
    }

    private static boolean isDebris(Level level, Placed placed) {
        return placed.byBot() || placed.liquid() || level.getGameTime() - placed.tick() <= PLAYER_BLOCK_TICKS;
    }

    private static void remove(LevelIndex index, BlockPos pos) {
        if (index.all.remove(pos) == null) {
            return;
        }
        long chunk = ChunkPos.pack(pos);
        Set<BlockPos> inChunk = index.byChunk.get(chunk);
        if (inChunk != null && inChunk.remove(pos) && inChunk.isEmpty()) {
            index.byChunk.remove(chunk);
        }
    }
}
