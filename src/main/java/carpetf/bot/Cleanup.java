package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;

/**
 * With nobody to fight, a bot tidies up like players do after a fight: it mines placed blocks (pillars,
 * cobwebs) and scoops up placed water and lava nearby. See {@link PlacedBlocks} for what counts.
 */
final class Cleanup {
    private static final int SEARCH_RADIUS = 16;
    private static final int MAX_DY = 6;
    private static final int SEARCH_EVERY = 20;
    /** A job it gave up on (out of reach, no tool) is skipped this long. */
    private static final int SKIP_TICKS = 600;
    /** Blocks this hard (obsidian, anchors) need a proper tool. */
    private static final float HARD_BLOCK = 20f;

    private final BotBrain brain;
    private final FakePlayer bot;
    private final Map<BlockPos, Integer> skipUntil = new HashMap<>();

    Cleanup(BotBrain brain) {
        this.brain = brain;
        this.bot = brain.bot;
    }

    /** @return true if it started clearing something */
    boolean tick() {
        if (!BotOptions.cleanup() || bot.tickCount % SEARCH_EVERY != 0) {
            return false;
        }
        skipUntil.values().removeIf(until -> until < bot.tickCount);
        BlockPos feet = bot.blockPosition();
        PlacedBlocks.Placed job = PlacedBlocks.near(bot.level(), feet, SEARCH_RADIUS).stream()
            .filter(p -> Math.abs(p.pos().getY() - feet.getY()) <= MAX_DY && !skipUntil.containsKey(p.pos()) && canClear(p))
            .min(Comparator.comparingDouble(p -> p.pos().distSqr(feet)))
            .orElse(null);
        if (job == null) {
            return false;
        }
        // If this one fails, the next search tries something else first.
        skipUntil.put(job.pos(), bot.tickCount + SKIP_TICKS);
        brain.start(new Clear(job));
        return true;
    }

    private boolean canClear(PlacedBlocks.Placed placed) {
        if (placed.liquid()) {
            return brain.hands.has(ItemKinds.EMPTY_BUCKET) || brain.hands.has(ItemKinds::isBuildingBlock);
        }
        Level level = bot.level();
        BlockState state = level.getBlockState(placed.pos());
        float hardness = state.getDestroySpeed(level, placed.pos());
        if (hardness < 0) {
            return false;
        }
        return hardness < HARD_BLOCK || brain.hands.has(s -> s.isCorrectToolForDrops(state) && s.getDestroySpeed(state) > 1);
    }

    /** Walks over, then mines the block or scoops up the liquid (or blocks it off, then mines that block). */
    private final class Clear implements BotAction {
        private static final int MAX_TICKS = 200;
        private final PlacedBlocks.Placed job;
        private @Nullable BotAction step;
        private int ticks;

        Clear(PlacedBlocks.Placed job) {
            this.job = job;
        }

        @Override
        public boolean tick() {
            BlockPos pos = job.pos();
            Level level = bot.level();
            boolean there = job.liquid() ? level.getFluidState(pos).isSource() : level.getBlockState(pos).is(job.block());
            if (++ticks > MAX_TICKS || !there) {
                return false;
            }
            if (step != null) {
                return step.tick();
            }
            if (!bot.isWithinBlockInteractionRange(pos, -0.5)) {
                brain.walkTo(Vec3.atCenterOf(pos));
                return true;
            }
            if (!job.liquid()) {
                step = new MineBlock(brain, pos);
            } else if (brain.hands.ready(ItemKinds.EMPTY_BUCKET)) {
                step = UseItem.scoop(brain, pos);
            } else if (BotWorld.solidTop(level, pos.below()) && brain.hands.ready(ItemKinds::isBuildingBlock)) {
                // No empty bucket: a block placed into the source removes it, and gets mined on a later search.
                step = UseItem.placeAt(brain, ItemKinds::isBuildingBlock, 30, null, () -> pos);
            } else {
                return false;
            }
            return step.tick();
        }

        @Override
        public void cancel() {
            if (step != null) {
                step.cancel();
            }
        }
    }
}
