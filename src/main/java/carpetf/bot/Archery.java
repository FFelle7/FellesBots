package carpetf.bot;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

/**
 * Bows and crossbows (every tier). A loaded crossbow is fired at anything past melee reach; loading one or drawing a
 * bow only starts with the target far enough off, since the bot crawls while doing it, and is dropped if they close in.
 * Worse players lead moving targets less and aim looser.
 */
final class Archery {
    /** Starts drawing only past this distance, and gives up below {@link #ABORT_DIST}. */
    private static final double DRAW_DIST = 8;
    private static final double ABORT_DIST = 4.5;
    private static final double SHOT_DIST = 4;
    /** Inside this, a loaded crossbow isn't swapped to against a target running at it. */
    private static final double CLOSE_SHOT_DIST = 7;
    /**
     * A crossbow load (about 25 ticks, crawling) or bow draw only starts against a target running at it from at least
     * this far: a sprinter covers about 7 blocks in that time. Measured: loads started closer were mostly given up,
     * with the melee charge gone, and the side with shorter item cooldowns (the better tier) lost more for it.
     */
    private static final double LOAD_SAFE_DIST = 14;
    private static final double MAX_DIST = 36;
    private static final double BOW_SPEED = 3.0;
    private static final double CROSSBOW_SPEED = 3.15;
    private static final double GRAVITY = 0.05;
    private static final int FULL_DRAW = 20;

    private final BotBrain brain;
    private final FakePlayer bot;
    /** Whether the target held a loaded crossbow last check, and whether the bot noticed it this time. */
    private boolean sawTheirsLoaded;
    private boolean noticedTheirs;

    Archery(BotBrain brain) {
        this.brain = brain;
        this.bot = brain.bot;
    }

    /** @return true if it started shooting or loading */
    boolean shoot(ServerPlayer target, Skill skill) {
        double dist = bot.distanceTo(target);
        if (!skill.knows(Technique.ARCHERY) || Experiments.on(bot, "nobow") || dist < SHOT_DIST || dist > MAX_DIST
            || !brain.ready("shoot") || !bot.hasLineOfSight(target) || facingShield(target)) {
            return false;
        }
        BotHands hands = brain.hands;
        ItemStack projectile = bot.getProjectile(new ItemStack(Items.BOW));
        boolean arrows = !projectile.isEmpty();
        // Quick Charge III crossbow + Slow Falling arrows in Crystal PvP: loads in 0.5s and turns the target into an easy air-crystal!
        boolean slowFallPlay = brain.explosives().activeKit() && skill.knows(Technique.CHAIN_CRYSTAL) && arrows
            && ItemKinds.hasEffect(projectile, net.minecraft.world.effect.MobEffects.SLOW_FALLING)
            && !target.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING)
            && hands.onHotbar(ItemKinds.CROSSBOW);
        double closeShotDist = slowFallPlay ? 4.8 : CLOSE_SHOT_DIST;
        double loadSafeDist = slowFallPlay ? 8.0 : LOAD_SAFE_DIST;
        double drawDist = slowFallPlay ? 5.2 : DRAW_DIST;
        // Someone charging in from close range: swapping to the crossbow resets the melee charge, and they land the
        // first hit. Measured: this one habit made T1/T0/Boss lose to T3 on the axe kit (they had shorter cooldowns, so
        // they did it more). Keep the weapon out instead, unless the crossbow is already in hand.
        Vec3 toBot = bot.position().subtract(target.position()).multiply(1, 0, 1).normalize();
        boolean charging = brain.aim.targetVelocity().multiply(1, 0, 1).dot(toBot) > 0.08;
        if (dist < closeShotDist && charging && !loaded(bot.getMainHandItem())) {
            return false;
        }
        // Their crossbow is loaded and in hand: start crawling through a load now and it gets shot. A player sees the
        // drawn crossbow and keeps moving instead. Worse players miss it more often (rolled once each time they load).
        boolean theirsLoaded = loaded(target.getMainHandItem()) || loaded(target.getOffhandItem());
        if (theirsLoaded && !sawTheirsLoaded) {
            noticedTheirs = skill.perfect() || brain.random.nextFloat() < 0.3f + 0.12f * skill.level;
        }
        sawTheirsLoaded = theirsLoaded;
        if (hands.onHotbar(Archery::loaded)) {
            brain.start(new Shot(target, Archery::loaded, false));
        } else if (theirsLoaded && noticedTheirs && !Experiments.on(bot, "noread")) {
            return false;
        } else if (charging && dist < loadSafeDist) {
            // Loading takes over a second at a crawl; someone sprinting at it closes the gap first. Keep the weapon.
            return false;
        } else if (dist >= drawDist && arrows && hands.ready(ItemKinds.CROSSBOW)) {
            brain.start(new Shot(target, ItemKinds.CROSSBOW, false));
        } else if (dist >= DRAW_DIST && arrows && hands.ready(ItemKinds.BOW)) {
            brain.start(new Shot(target, ItemKinds.BOW, true));
        } else {
            return false;
        }
        // Not scaled by tier: measured, a faster shooting rhythm only shifted which side was mid-load when the other
        // fired (one tick flipped 34-6 into 12-28). Good players shoot at better moments, not more often.
        brain.cooldown("shoot", Experiments.on(bot, "tiershot") ? skill.cooldown(30) : 30);
        return true;
    }

    private static boolean loaded(ItemStack stack) {
        return stack.is(Items.CROSSBOW) && CrossbowItem.isCharged(stack);
    }

    private boolean facingShield(ServerPlayer target) {
        Vec3 toBot = bot.getEyePosition().subtract(target.getEyePosition()).normalize();
        return target.isBlocking() && target.getLookAngle().dot(toBot) > 0.2;
    }

    private final class Shot implements BotAction {
        private static final int MAX_TICKS = 70;
        private final ServerPlayer target;
        private final boolean bow;
        private Predicate<ItemStack> weapon;
        private final float yawError;
        private final float pitchError;
        private int ticks;
        private int aimed;

        Shot(ServerPlayer target, Predicate<ItemStack> weapon, boolean bow) {
            this.target = target;
            this.weapon = weapon;
            this.bow = bow;
            Skill skill = bot.skill();
            this.yawError = (float) brain.random.nextGaussian() * skill.aimError * 0.7f;
            this.pitchError = (float) brain.random.nextGaussian() * skill.aimError * 0.5f;
        }

        @Override
        public boolean tick() {
            Skill skill = bot.skill();
            if (++ticks > MAX_TICKS || brain.target() != target || !target.isAlive()) {
                cancel();
                return false;
            }
            if (!loaded(bot.getMainHandItem()) && bot.distanceTo(target) < ABORT_DIST) {
                Experiments.count(bot, "load given up");
                cancel();
                return false;
            }
            if (!brain.hands.hold(weapon)) {
                brain.aim.track(target, skill);
                return brain.hands.onHotbar(weapon);
            }
            ItemStack held = bot.getMainHandItem();
            if (!bow && !loaded(held)) {
                brain.aim.track(target, skill);
                brain.strafe(skill, 0);
                if (!bot.isUsingItem()) {
                    return brain.hands.use();
                }
                if (bot.getTicksUsingItem() >= CrossbowItem.getChargeDuration(held, bot)) {
                    bot.releaseUsingItem();
                    weapon = Archery::loaded;
                    return loaded(bot.getMainHandItem());
                }
                return true;
            }
            if (bow && !bot.isUsingItem() && !brain.hands.use()) {
                return false;
            }
            boolean onAim = aimAt(skill, bow ? BOW_SPEED : CROSSBOW_SPEED);
            aimed = onAim ? aimed + 1 : 0;
            brain.strafe(skill, 0);
            if (bow) {
                if (bot.getTicksUsingItem() >= FULL_DRAW && onAim) {
                    bot.releaseUsingItem();
                    Experiments.count(bot, "bow shot");
                    return false;
                }
                return true;
            }
            if (aimed >= Math.max(1, skill.reactionTicks - 1)) {
                if (bot.hasLineOfSight(target) && brain.hands.use(InteractionHand.MAIN_HAND)) {
                    Experiments.count(bot, "crossbow shot");
                }
                return false;
            }
            return true;
        }

        /** Turns toward where the arrow has to leave to meet the target. @return true once it's there */
        private boolean aimAt(Skill skill, double speed) {
            Vec3 body = target.position().add(0, target.getBbHeight() * 0.55, 0);
            double flight = body.distanceTo(bot.getEyePosition()) / speed;
            Vec3 velocity = new Vec3(target.getX() - target.xo, 0, target.getZ() - target.zo);
            if (velocity.lengthSqr() == 0) {
                velocity = brain.aim.targetVelocity().multiply(1, 0, 1);
            }
            Vec3 at = body.add(velocity.scale(flight * skill.predict));
            double flat = at.subtract(bot.getEyePosition()).horizontalDistance();
            Float pitch = BotHands.launchPitch(flat, at.y - bot.getEyeY(), speed, GRAVITY);
            if (pitch == null) {
                return false;
            }
            float yaw = brain.hands.yawTo(at) + yawError;
            float wanted = pitch + pitchError;
            brain.aim.turnTo(yaw, wanted, skill);
            return Math.abs(Mth.wrapDegrees(yaw - bot.getYRot())) <= 2f && Math.abs(wanted - bot.getXRot()) <= 2f;
        }

        /** Lowers a half-drawn weapon without firing it. */
        @Override
        public void cancel() {
            if (bot.isUsingItem()) {
                bot.stopUsingItem();
            }
        }
    }
}
