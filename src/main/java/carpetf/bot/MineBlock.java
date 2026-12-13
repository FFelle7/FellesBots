package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Mines one block at vanilla speed with the best tool on its hotbar (a better one in the inventory is asked for at
 * the next refill), once the crosshair is on the block, showing the crack animation to other players.
 */
final class MineBlock implements BotAction {
    /** Enough for the hardest block it starts on (300 ticks by hand, like end stone), with time to aim. */
    private static final int MAX_TICKS = 380;
    /** Mining starts once the crosshair is within this many degrees of the block's middle. */
    private static final float ON_BLOCK = 20f;

    private final BotBrain brain;
    private final BlockPos pos;
    private final Block block;
    private float progress;
    private int ticks;
    private int stage = -1;
    /** Ticks spent with the inventory open to fetch a tool. */
    private int inventoryOpen;

    MineBlock(BotBrain brain, BlockPos pos) {
        this.brain = brain;
        this.pos = pos.immutable();
        this.block = brain.bot.level().getBlockState(pos).getBlock();
    }

    @Override
    public boolean tick() {
        FakePlayer bot = brain.bot;
        BlockState state = bot.level().getBlockState(pos);
        // Done once the block is gone or replaced, e.g. a web washed away by water.
        if (!state.is(block) || ++ticks > MAX_TICKS || !bot.isWithinBlockInteractionRange(pos, 0)) {
            cancel();
            return false;
        }
        Vec3 center = Vec3.atCenterOf(pos);
        brain.aim.lookAt(center, bot.skill());
        if (!holdBestTool(state) || angleTo(center) > ON_BLOCK) {
            return true;
        }
        brain.hands.swing();
        float step = state.getDestroyProgress(bot, bot.level(), pos);
        if (step <= 0) {
            cancel();
            return false;
        }
        progress += step;
        if (progress >= 1f) {
            bot.gameMode.destroyBlock(pos);
            cancel();
            return false;
        }
        int now = (int) (progress * 10);
        if (now != stage) {
            stage = now;
            bot.level().destroyBlockProgress(bot.getId(), pos, stage);
        }
        return true;
    }

    /**
     * Holds the fastest tool on the hotbar. A faster one that's only in the inventory is asked for at the next
     * refill. @return true once it's in hand
     */
    private boolean holdBestTool(BlockState state) {
        ItemStack inHotbar = fastest(state, 0, BotHands.HOTBAR);
        ItemStack inInventory = fastest(state, BotHands.HOTBAR, brain.bot.getInventory().getNonEquipmentItems().size());
        // A much better tool in the inventory (a pickaxe for stone): open the inventory and drag it over first, which is
        // far quicker than punching through. Standing still with it open takes the tier's usual time.
        if (inInventory.getDestroySpeed(state) >= inHotbar.getDestroySpeed(state) * 2) {
            Skill skill = brain.bot.skill();
            brain.bot.zza = 0;
            brain.bot.xxa = 0;
            if (++inventoryOpen >= skill.inventoryTicks + skill.itemTicks) {
                inventoryOpen = 0;
                brain.hands.moveToHotbar(s -> s == inInventory);
            }
            return false;
        }
        return brain.hands.hold(s -> s == inHotbar);
    }

    private ItemStack fastest(BlockState state, int from, int to) {
        Inventory inv = brain.bot.getInventory();
        ItemStack best = inv.getItem(inv.getSelectedSlot());
        for (int i = from; i < to; i++) {
            if (inv.getItem(i).getDestroySpeed(state) > best.getDestroySpeed(state)) {
                best = inv.getItem(i);
            }
        }
        return best;
    }

    private float angleTo(Vec3 point) {
        FakePlayer bot = brain.bot;
        Vec3 to = point.subtract(bot.getEyePosition()).normalize();
        return (float) (Math.acos(Mth.clamp(bot.getLookAngle().dot(to), -1, 1)) * Mth.RAD_TO_DEG);
    }

    @Override
    public void cancel() {
        brain.bot.level().destroyBlockProgress(brain.bot.getId(), pos, -1);
    }
}
