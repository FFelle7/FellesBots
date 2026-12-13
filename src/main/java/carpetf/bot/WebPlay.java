package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Cobweb, water and block play beyond the basics, the way good SMP players fight with webs:
 * <ul>
 *   <li>{@link Technique#BUCKET_DRAIN}: the opponent pours water to wash out of a web; take it with an empty bucket
 *       so the web stays and the water is gone. With only full buckets, pour one into their water first (two sources
 *       on one block are still one source), which leaves an empty bucket to scoop it with.</li>
 *   <li>{@link Technique#WEB_HOP}: the opponent pulls out a cobweb close by: hop and put a block under its feet.</li>
 *   <li>{@link Technique#WALL_COMBO}: a target pinned against a wall can't be knocked out of a combo, so crit it and
 *       web it there.</li>
 *   <li>Pearling out of a web when low ({@link Technique#PEARL_ESCAPE}).</li>
 * </ul>
 * Everything uses what a player sees: where the water is, what the opponent holds, the blocks around them.
 */
final class WebPlay {
    private final BotBrain brain;
    private final FakePlayer bot;

    WebPlay(BotBrain brain) {
        this.brain = brain;
        this.bot = brain.bot;
    }

    // --- bucket drain ---

    /** @return true if it started draining the opponent's water */
    boolean drain(ServerPlayer target, Skill skill) {
        if (!skill.knows(Technique.BUCKET_DRAIN) || Experiments.on(bot, "nodrain")) return false;
        BlockPos source = theirWater(target);
        if (!brain.noticed("their water", source != null, skill) || !bot.isWithinBlockInteractionRange(source, 0)) {
            return false;
        }
        if (!brain.hands.onHotbar(ItemKinds.EMPTY_BUCKET) && !brain.hands.onHotbar(ItemKinds.WATER_BUCKET)) return false;
        Experiments.count(bot, "drain");
        brain.start(new Drain(source, target));
        return true;
    }

    /** A water source on or right above the opponent: what they poured to wash out of a web (or to stand in). */
    private @Nullable BlockPos theirWater(ServerPlayer target) {
        Level level = bot.level();
        BlockPos feet = target.blockPosition();
        for (BlockPos pos : new BlockPos[] {feet, feet.above(), feet.above(2)}) {
            if (level.getFluidState(pos).isSource() && level.getFluidState(pos).is(net.minecraft.tags.FluidTags.WATER)
                && pos.distToCenterSqr(bot.position()) > 2.25) {
                return pos.immutable();
            }
        }
        return null;
    }

    /** Pours its own water into theirs if it has no empty bucket, then scoops the source. */
    private final class Drain implements BotAction {
        private final BlockPos source;
        private final ServerPlayer target;
        private int ticks;

        Drain(BlockPos source, ServerPlayer target) {
            this.source = source;
            this.target = target;
        }

        @Override
        public boolean tick() {
            Level level = bot.level();
            Skill skill = bot.skill();
            if (++ticks > 25 || !level.getFluidState(source).isSource() || !bot.isWithinBlockInteractionRange(source, 0)) {
                return false;
            }
            brain.aim.lookAt(Vec3.atCenterOf(source), skill);
            BlockHitResult hit = brain.hands.rayTrace(ClipContext.Fluid.SOURCE_ONLY);
            boolean onIt = hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(source);
            if (!brain.hands.onHotbar(ItemKinds.EMPTY_BUCKET)) {
                // Merge: water poured onto a water source changes nothing there, and the bucket comes back empty.
                if (!brain.hands.hold(ItemKinds.WATER_BUCKET) || !onIt) return true;
                BucketItem bucket = (BucketItem) bot.getMainHandItem().getItem();
                if (bucket.emptyContents(bot, level, source, null)) {
                    bot.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BUCKET));
                    Experiments.count(bot, "drain merge");
                }
                return true;
            }
            if (!brain.hands.hold(ItemKinds.EMPTY_BUCKET) || !onIt) return true;
            if (brain.hands.use()) {
                Experiments.count(bot, "drained");
                // Their way out is gone: web them again straight away.
                brain.cooldown("web", 0);
            }
            return false;
        }

        @Override
        public void cancel() {
        }
    }

    // --- web hop ---

    /** The opponent holds a cobweb close by: hop up onto a block of its own so the web lands under it. */
    boolean hop(ServerPlayer target, Skill skill) {
        if (!skill.knows(Technique.WEB_HOP) || Experiments.on(bot, "nohop") || !bot.onGround() || !brain.ready("hop")
            || !ItemKinds.COBWEB.test(target.getMainHandItem()) || bot.distanceTo(target) > 4.2
            || BotWorld.touchingWeb(bot) != null || !brain.hands.onHotbar(ItemKinds::isBuildingBlock)
            || BotWorld.blocksMovement(bot.level(), bot.blockPosition().above(2))
            || !brain.noticed("their web", true, skill)) {
            return false;
        }
        brain.cooldown("hop", skill.cooldown(60));
        Experiments.count(bot, "web hop");
        brain.start(new Hop());
        return true;
    }

    private final class Hop implements BotAction {
        private int ticks;
        private boolean jumped;

        @Override
        public boolean tick() {
            Level level = bot.level();
            if (++ticks > 20 || !brain.hands.onHotbar(ItemKinds::isBuildingBlock)) return false;
            boolean down = brain.aim.lookDown(bot.skill());
            boolean holding = brain.hands.hold(ItemKinds::isBuildingBlock);
            if (!jumped) {
                if (bot.onGround() && holding && bot.getXRot() > 60f) {
                    bot.setJumping(true);
                    jumped = true;
                }
                return true;
            }
            BlockPos below = bot.blockPosition().below();
            if (down && !bot.onGround() && BotWorld.isFree(level, below) && bot.getY() >= below.getY() + 1
                && brain.hands.placeAt(below)) {
                return false;
            }
            return !bot.onGround();
        }

        @Override
        public void cancel() {
        }
    }

    // --- walls ---

    /** True when a wall stands right behind the target (away from the bot): a hit can't knock it out of reach. */
    boolean pinned(ServerPlayer target) {
        Vec3 away = target.position().subtract(bot.position()).multiply(1, 0, 1);
        if (away.lengthSqr() < 1.0E-4) return false;
        away = away.normalize();
        Level level = bot.level();
        for (double d : new double[] {0.7, 1.2}) {
            BlockPos at = BlockPos.containing(target.position().add(away.scale(d)));
            if (BotWorld.blocksMovement(level, at) && BotWorld.blocksMovement(level, at.above())) {
                return true;
            }
        }
        return false;
    }

    // --- pearl out ---

    /**
     * Low and stuck in a web with the opponent close: an ender pearl out, away from them, somewhere it can land.
     * @return true if it started the throw
     */
    boolean pearlOut(@Nullable ServerPlayer target, Skill skill) {
        if (target == null || !skill.knows(Technique.PEARL_ESCAPE) || Experiments.on(bot, "nopearlout")
            || bot.getHealth() > skill.healBelow || bot.distanceTo(target) > 6 || !brain.hands.onHotbar(ItemKinds.PEARL)
            || bot.getCooldowns().isOnCooldown(new ItemStack(Items.ENDER_PEARL)) || !brain.ready("pearl out")) {
            return false;
        }
        float away = brain.hands.yawTo(target.position()) + 180f;
        Float yaw = null;
        for (float off : new float[] {0, 40, -40, 80, -80}) {
            if (landing(away + off)) {
                yaw = away + off;
                break;
            }
        }
        if (yaw == null) return false;
        brain.cooldown("pearl out", 60);
        Experiments.count(bot, "pearl out");
        float pitch = -25f;
        float chosen = yaw;
        brain.start(UseItem.throwToward(brain, ItemKinds.PEARL, 20, () -> new float[] {chosen, pitch}, 6f));
        return true;
    }

    /** Ground about 12 blocks away along a heading, inside the world border, with room to stand. */
    private boolean landing(float yaw) {
        double rad = Math.toRadians(yaw);
        Vec3 at = bot.position().add(-Math.sin(rad) * 12, 0, Math.cos(rad) * 12);
        Level level = bot.level();
        BlockPos column = BlockPos.containing(at);
        if (!carpetf.zone.Zones.borderFor(bot, level, level.getWorldBorder()).isWithinBounds(column)) return false;
        for (int dy = 3; dy >= -4; dy--) {
            BlockPos feet = column.above(dy);
            if (BotWorld.solidTop(level, feet.below()) && BotWorld.isFree(level, feet) && BotWorld.isFree(level, feet.above())
                && !BotWorld.isWeb(level, feet) && !BotWorld.isDangerous(level, feet.below())) {
                return true;
            }
        }
        return false;
    }
}
