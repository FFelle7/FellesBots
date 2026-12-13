package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Using an item the way a player does, over several ticks: switch to it on the hotbar, move the mouse to where it
 * has to go, then click. Worse players are slower at every step, and the whole time the bot isn't hitting anyone,
 * which is what makes potting, webbing and pearling a real trade-off instead of a free action.
 */
final class UseItem implements BotAction {
    enum Step { AIMING, DONE, FAILED }

    /** One tick of aiming; clicks only once {@code ready} (the item is in hand). */
    @FunctionalInterface
    interface Aiming {
        Step tick(Skill skill, boolean ready);
    }

    /** Throws are clicked once the head is pitched at least this far down. */
    private static final float THROW_DOWN_PITCH = 75f;

    private final BotBrain brain;
    private final Predicate<ItemStack> item;
    private final int timeout;
    private final @Nullable Runnable movement;
    private final Aiming aiming;
    private int ticks;

    UseItem(BotBrain brain, Predicate<ItemStack> item, int timeout, @Nullable Runnable movement, Aiming aiming) {
        this.brain = brain;
        this.item = item;
        this.timeout = timeout;
        this.movement = movement;
        this.aiming = aiming;
    }

    @Override
    public boolean tick() {
        if (++ticks > timeout || !brain.hands.onHotbar(item)) {
            return false;
        }
        if (movement != null) {
            movement.run();
        }
        boolean ready = brain.hands.hold(item);
        return aiming.tick(brain.bot.skill(), ready) == Step.AIMING;
    }

    /** Throws the item at its own feet: splash potions, XP bottles, a wind charge to launch itself. */
    static UseItem throwDown(BotBrain brain, Predicate<ItemStack> item, @Nullable Runnable movement, Runnable onThrown) {
        return new UseItem(brain, item, 40, movement, (skill, ready) -> {
            brain.aim.lookDown(skill);
            if (!ready || brain.bot.getXRot() < THROW_DOWN_PITCH) {
                return Step.AIMING;
            }
            if (!brain.hands.use()) {
                return Step.FAILED;
            }
            onThrown.run();
            return Step.DONE;
        });
    }

    /**
     * Throws the item in a direction worked out each tick (ender pearls, wind charges at a target).
     *
     * @param direction {yaw, pitch}, or null to give up
     * @param tolerance degrees off the direction at which it lets go
     */
    static UseItem throwToward(BotBrain brain, Predicate<ItemStack> item, int timeout,
                               Supplier<float @Nullable []> direction, float tolerance) {
        return new UseItem(brain, item, timeout, null, (skill, ready) -> {
            float[] wanted = direction.get();
            if (wanted == null) {
                return Step.FAILED;
            }
            brain.aim.turnTo(wanted[0], wanted[1], skill);
            boolean aimed = Math.abs(net.minecraft.util.Mth.wrapDegrees(wanted[0] - brain.bot.getYRot())) <= tolerance
                && Math.abs(wanted[1] - brain.bot.getXRot()) <= tolerance;
            if (!ready || !aimed) {
                return Step.AIMING;
            }
            return brain.hands.use() ? Step.DONE : Step.FAILED;
        });
    }

    /**
     * Places the item so it ends up at a block that may change each tick (a cobweb on a target's feet), clicking
     * only once the crosshair is on a face that puts it there.
     *
     * @param spot where it should go, or null to give up
     */
    static UseItem placeAt(BotBrain brain, Predicate<ItemStack> item, int timeout, @Nullable Runnable movement,
                           Supplier<@Nullable BlockPos> spot) {
        return new UseItem(brain, item, timeout, movement, (skill, ready) -> {
            BlockPos pos = spot.get();
            if (pos == null) {
                return Step.FAILED;
            }
            brain.aim.lookAt(Vec3.atCenterOf(pos.below()).add(0, 0.5, 0), skill);
            return ready && brain.hands.placeAt(pos) ? Step.DONE : Step.AIMING;
        });
    }

    /**
     * Looks down and pours a water bucket on the ground below, once {@code when} allows (a clutch waits until the
     * ground is close enough). The water is scooped back up after {@code pickUpAfter} ticks.
     */
    static UseItem pourWater(BotBrain brain, int timeout, int pickUpAfter, BooleanSupplier when) {
        return new UseItem(brain, ItemKinds.WATER_BUCKET, timeout, null, (skill, ready) -> {
            brain.aim.lookDown(skill);
            if (!ready || brain.bot.getXRot() < 60f || !when.getAsBoolean()) {
                return Step.AIMING;
            }
            BlockHitResult hit = brain.hands.rayTrace(ClipContext.Fluid.NONE);
            if (hit.getType() != HitResult.Type.BLOCK) {
                return Step.AIMING;
            }
            if (!brain.hands.use()) {
                return Step.FAILED;
            }
            brain.pickups.add(hit.getBlockPos().relative(hit.getDirection()), pickUpAfter);
            return Step.DONE;
        });
    }

    static UseItem washWeb(BotBrain brain, BlockPos web) {
        return new UseItem(brain, ItemKinds.WATER_BUCKET, 30, null, (skill, ready) -> {
            FakePlayer bot = brain.bot;
            if (!BotWorld.isWeb(bot.level(), web) || !bot.isWithinBlockInteractionRange(web, 0)) return Step.FAILED;
            brain.aim.lookAt(Vec3.atCenterOf(web), skill);
            if (!ready) return Step.AIMING;
            var bucket = (net.minecraft.world.item.BucketItem) bot.getMainHandItem().getItem();
            BlockPos source = web;
            if (!bot.level().getBlockState(web).canBeReplaced(net.minecraft.world.level.material.Fluids.WATER)) {
                source = web.above();
                if (!BotWorld.isFree(bot.level(), source)) return Step.FAILED;
            }
            if (!bucket.emptyContents(bot, bot.level(), source, null)) return Step.FAILED;
            bot.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.BUCKET));
            brain.pickups.add(source, 2);
            return Step.DONE;
        });
    }

    /** Scoops a water or lava source back into an empty bucket. */
    static UseItem scoop(BotBrain brain, BlockPos source) {
        return new UseItem(brain, ItemKinds.EMPTY_BUCKET, 30, null, (skill, ready) -> {
            if (!brain.bot.level().getFluidState(source).isSource() || !brain.bot.isWithinBlockInteractionRange(source, 0)) {
                return Step.FAILED;
            }
            brain.aim.lookAt(Vec3.atCenterOf(source), skill);
            BlockHitResult hit = brain.hands.rayTrace(ClipContext.Fluid.SOURCE_ONLY);
            if (!ready || hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(source)) {
                return Step.AIMING;
            }
            return brain.hands.use() ? Step.DONE : Step.FAILED;
        });
    }
}
