package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** Block checks shared by the bot's tricks. */
public final class BotWorld {
    private BotWorld() {
    }

    public static boolean isWeb(Level level, BlockPos pos) {
        return level.getBlockState(pos).is(Blocks.COBWEB);
    }

    static @org.jspecify.annotations.Nullable BlockPos touchingWeb(FakePlayer bot) {
        AABB box = bot.getBoundingBox().deflate(1.0E-4);
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
            BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            if (isWeb(bot.level(), pos)) return pos.immutable();
        }
        return null;
    }

    /** Something can be placed or stood on top of this block. */
    public static boolean solidTop(Level level, BlockPos pos) {
        return level.getBlockState(pos).isFaceSturdy(level, pos, Direction.UP);
    }

    public static boolean isFree(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.canBeReplaced() && state.getFluidState().isEmpty();
    }

    public static boolean blocksMovement(Level level, BlockPos pos) {
        return !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    /** No entity is inside this block, so a block can be placed there. */
    public static boolean noEntities(Level level, BlockPos pos) {
        return level.getEntities(null, new AABB(pos)).isEmpty();
    }

    /** Lava, fire, magma or a campfire: never walk into it. */
    public static boolean isDangerous(Level level, BlockPos pos) {
        return isDangerousState(level.getBlockState(pos));
    }

    static boolean isDangerousState(BlockState state) {
        if (state.isAir()) return false;
        return state.is(Blocks.LAVA) || state.is(Blocks.FIRE) || state.is(BlockTags.FIRE)
            || state.is(Blocks.MAGMA_BLOCK) || state.is(BlockTags.CAMPFIRES);
    }

    public static boolean isLava(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.is(Blocks.LAVA) || state.is(Blocks.FIRE);
    }
}
