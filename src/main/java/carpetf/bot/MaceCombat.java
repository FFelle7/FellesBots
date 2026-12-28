package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.function.Predicate;

import static carpetf.bot.ItemKinds.COBWEB;
import static carpetf.bot.ItemKinds.MACE;
import static carpetf.bot.ItemKinds.PEARL;
import static carpetf.bot.ItemKinds.WIND_CHARGE;

/**
 * Everything a bot does with a mace. Tier 5 barely uses it; from T4 up it gets more vicious with
 * every tier (see the MACE_* techniques on {@link Technique}):
 * <ul>
 *   <li>T3: wind charge at its feet, smash on the way down, and rough pearl catches</li>
 *   <li>T2: jumps as the charge goes off for a higher launch, steers to where the target will be, smashes at the last
 *       tick in reach for the deepest fall, rides Wind Burst rebounds into new smashes, picks Density or Breach by the
 *       height, webs the target before launching, and blocks or cobweb-bubbles incoming smashes</li>
 *   <li>T1: stun slams through shields (axe then mace in one tick), breach swaps (sword charge and damage, mace
 *       enchantments), and pearl catches (pearl at the target, then a launch, landing it high above them)</li>
 *   <li>T0: a second wind charge near the ground when a launch would miss, and elytra dives</li>
 *   <li>Final Boss: all of it, every time, on the exact tick</li>
 * </ul>
 * Everything uses vanilla mechanics and the same item cooldowns as players. Timed tricks (same-tick swaps, the launch
 * jump) fail now and then at T1 and T0, like for the best humans.
 */
final class MaceCombat {
    private static final int NOTICE_RADIUS = 25;
    private static final int SCAN_INTERVAL = 10;
    private static final double GRAVITY = 0.08;
    private static final double DRAG = 0.98;
    /** Free blocks needed above its head to launch. */
    private static final int HEADROOM = 6;
    /** Above this fall a Density mace out-damages a Breach one through diamond and netherite armor. */
    private static final double DENSITY_FALL = 5;
    /** Rising this fast means it's been launched: wind charge, Wind Burst rebound or a pearl catch. */
    private static final double LAUNCHED_SPEED = 0.6;

    private final BotBrain brain;
    private final FakePlayer bot;
    private @Nullable ItemEntity spotted;
    private int nextScan;
    /** In the air on purpose, to smash. */
    private boolean flying;
    private boolean smashedThisFlight;
    private int relaunches;
    private int relaunchThrownAt = -100;
    /** It cobweb-bubbled against a dive: don't wash the webs away while the diver is still overhead. */
    private int bubbleUntil;
    /** When the target was last seen shooting upward (a wind-charge launch). */
    private int diverLaunchedAt = -1000;
    private int observedDiver = -1;
    private boolean diveCounterSpent;
    private int lastDefendCount = -1000;
    private boolean flightInReach;
    /** This flight is its own attack (launch, pearl catch, tower), not a knock-up. */
    private boolean ownFlight;
    private int ownPendingAt = -1000;
    private double flightMinFlat = 99;
    private String noSwingWhy = "";
    /** Test counters: when this flight started, its last speed, and whether something (a wind charge) knocked it. */
    private int flightStart;
    private Vec3 lastVelocity = Vec3.ZERO;
    private boolean knocked;

    MaceCombat(BotBrain brain) {
        this.brain = brain;
        this.bot = brain.bot;
        nextScan = Math.floorMod(bot.getId(), SCAN_INTERVAL);
    }

    // --- items ---

    private int level(ItemStack stack, ResourceKey<Enchantment> enchantment) {
        return ItemKinds.enchantLevel(bot.level(), stack, enchantment);
    }

    private Predicate<ItemStack> density() {
        return s -> MACE.test(s) && level(s, Enchantments.DENSITY) > 0;
    }

    private Predicate<ItemStack> breach() {
        return s -> MACE.test(s) && level(s, Enchantments.BREACH) > 0;
    }

    /** The mace to smash with after a fall of {@code fall} blocks. */
    private Predicate<ItemStack> maceFor(double fall, Skill skill) {
        if (skill.knows(Technique.MACE_SWITCH)) {
            if (fall >= DENSITY_FALL && brain.hands.onHotbar(density())) {
                return density();
            }
            if (fall < DENSITY_FALL && brain.hands.onHotbar(breach())) {
                return breach();
            }
        }
        return MACE;
    }

    /** How often a same-tick trick (stun slam, breach swap, launch jump) comes out wrong. */
    private static float missChance(Skill skill) {
        return skill.timingError * 0.25f;
    }

    // --- picking one up (bot FFA) ---

    private boolean nearbyMace(ItemEntity item, @Nullable BotArena arena) {
        return item.isAlive() && item.level() == bot.level() && MACE.test(item.getItem())
            && bot.distanceToSqr(item) <= NOTICE_RADIUS * NOTICE_RADIUS
            && (arena == null || arena.contains(item.position()));
    }

    boolean seek(@Nullable BotArena arena, @Nullable ServerPlayer enemy, Skill skill) {
        if (bot.getHealth() <= skill.healBelow) return false;
        if (bot.tickCount >= nextScan) {
            nextScan = bot.tickCount + SCAN_INTERVAL;
            spotted = null;
            if (!brain.hands.has(MACE)) {
                double best = Double.POSITIVE_INFINITY;
                for (ItemEntity item : bot.level().getEntitiesOfClass(ItemEntity.class,
                    bot.getBoundingBox().inflate(NOTICE_RADIUS), item -> nearbyMace(item, arena))) {
                    double distance = bot.distanceToSqr(item);
                    if (distance < best && bot.hasLineOfSight(item)) {
                        spotted = item;
                        best = distance;
                    }
                }
            }
        }
        if (spotted != null && !nearbyMace(spotted, arena)) spotted = null;
        ItemEntity drop = spotted;
        if (drop == null && arena != null && bot.settings().tier() != Tier.T5) drop = arena.maceGoal(bot);
        if (drop == null || brain.hands.has(MACE)) return false;
        if (bot.getBoundingBox().inflate(0.75, 0.5, 0.75).intersects(drop.getBoundingBox())) {
            if (drop.hasPickUpDelay()) return false;
            var inventory = bot.getInventory();
            if (inventory.getFreeSlot() < 0) {
                // Trade a pack slot for the prize; leave the displaced stack on the ground.
                int slot = inventory.getNonEquipmentItems().size() - 1;
                ItemStack displaced = inventory.getItem(slot);
                ItemEntity discarded = bot.createItemStackToDrop(displaced.copy(), false, false);
                if (discarded == null || !bot.level().addFreshEntity(discarded)) return false;
                inventory.removeItemNoUpdate(slot);
            }
            drop.playerTouch(bot);
            brain.hands.ready(MACE);
            return true;
        }
        if (enemy != null && bot.distanceTo(enemy) < 4 && bot.hurtTime > 0) return false;
        brain.walkTo(drop.position());
        return true;
    }

    // --- going up ---

    /** How far from the target it starts a launch: further at better tiers, which steer better in the air. */
    private static double launchRange(Skill skill) {
        return 4 + Math.max(0, skill.level - Tier.T4.ordinal()) * 1.2;
    }

    /**
     * Starts a mace attack from the ground if one is on: an elytra dive from far away (T0+), a pearl catch from mid
     * range (T1+), or a wind-charge launch up close (T3+, after webbing the target at T2+).
     *
     * @return true if it started one (as the brain's action)
     */
    boolean engage(ServerPlayer target, Skill skill) {
        if (!skill.knows(Technique.MACE_LAUNCH) || !bot.onGround() || !brain.hands.onHotbar(MACE)
            || bot.getHealth() <= skill.healBelow || !bot.hasLineOfSight(target)
            || BotWorld.touchingWeb(bot) != null) {
            return false;
        }
        double dist = bot.distanceTo(target);
        // Smashing a raised shield is wasted, unless it can stun slam through it.
        boolean shieldUp = target.isBlocking() && !(skill.knows(Technique.STUN_SLAM) && brain.hands.onHotbar(ItemKinds::isAxe));
        if (shieldUp) {
            return false;
        }
        // A target in a cobweb bubble can't be hit: cut it open first (T1+), then go.
        BlockPos web = bubbleOf(target);
        if (web != null) {
            if (!skill.knows(Technique.STUN_SLAM) || !bot.isWithinBlockInteractionRange(web, 0)) {
                return false;
            }
            brain.start(new MineBlock(brain, web));
            return true;
        }
        // With the target already in the air, good players stay down: hit it out of the air, or launch once it lands.
        if (skill.knows(Technique.MACE_DEFENSE) && !target.onGround() && target.getY() - bot.getY() > 1.5) {
            return false;
        }
        if (skill.knows(Technique.ELYTRA_DIVE) && !Experiments.on(bot, "nodive") && dist >= 12 && dist <= 48 && brain.ready("elytra dive")
            && ElytraDive.ready(brain) && headroom(12)) {
            brain.cooldown("elytra dive", skill.cooldown(400));
            Experiments.count(bot, "elytra dive");
            brain.start(new ElytraDive(brain, this, target));
            return true;
        }
        if (skill.knows(Technique.PEARL_CATCH) && !Experiments.on(bot, "nopearlcatch") && dist >= 8 && dist <= pearlCatchRange(skill) && brain.ready("pearl catch")
            && brain.hands.onHotbar(PEARL) && brain.hands.onHotbar(WIND_CHARGE) && headroom(HEADROOM)
            && !bot.getCooldowns().isOnCooldown(new ItemStack(Items.ENDER_PEARL))) {
            brain.cooldown("pearl catch", skill.cooldown(200));
            Experiments.count(bot, "pearl catch");
            brain.start(new PearlCatch(target));
            return true;
        }
        // The boss and T0 only go up when the smash will land: the target webbed, eating, shield down, or right
        // next to it. A whiffed launch hands the opponent free hits.
        boolean sure = BotWorld.isWeb(bot.level(), target.blockPosition()) || dist <= 3.2;
        if ((skill.knows(Technique.SURE_SMASH) || brain.trained(skill, Technique.DIVE_INTERCEPT))
            && !Experiments.on(bot, "nosure")) {
            ItemStack shield = target.getOffhandItem();
            sure |= (target.isUsingItem() && !target.isBlocking())
                || (ItemKinds.isShield(shield) && target.getCooldowns().isOnCooldown(shield));
            if (!sure) {
                return false;
            }
        } else if (((skill.perfect() && !brain.berserk()) || brain.fortress()) && !sure) {
            return false;
        }
        // No wind charges at all, but blocks: a quick tower to drop from.
        if (!brain.hands.has(WIND_CHARGE) && brain.ready("tower drop") && dist <= 3.5 && headroom(5)
            && brain.hands.ready(ItemKinds::isBuildingBlock)) {
            brain.cooldown("tower drop", skill.cooldown(60));
            brain.start(new TowerDrop(target));
            return true;
        }
        if (!brain.ready("mace launch") || dist > launchRange(skill) || !brain.hands.onHotbar(WIND_CHARGE)
            || bot.getCooldowns().isOnCooldown(new ItemStack(Items.WIND_CHARGE)) || !headroom(HEADROOM)) {
            return false;
        }
        // Web them first, so they can't step out from under the smash.
        if (skill.knows(Technique.WEB_SLAM) && !Experiments.on(bot, "nowebslam") && target.onGround() && dist > 1.2 && dist < 3.8 && brain.ready("web slam")
            && brain.hands.onHotbar(COBWEB) && BotWorld.isFree(bot.level(), target.blockPosition())
            && !BotWorld.isWeb(bot.level(), target.blockPosition()) && BotWorld.solidTop(bot.level(), target.blockPosition().below())) {
            brain.cooldown("web slam", skill.cooldown(160));
            brain.start(UseItem.placeAt(brain, COBWEB, 6 + skill.switchTicks + skill.reactionTicks, null,
                () -> target.isAlive() && bot.distanceTo(target) <= BotHands.BLOCK_REACH ? target.blockPosition() : null));
            return true;
        }
        brain.cooldown("mace launch", skill.cooldown(40));
        Experiments.count(bot, "launch" + (sure ? " sure" : " unsure") + (BotWorld.isWeb(bot.level(), target.blockPosition()) ? " webbed" : ""));
        brain.start(new Launch(target));
        return true;
    }

    /** The web of a cobweb bubble the target sits in (its head one first), or null. */
    private @Nullable BlockPos bubbleOf(ServerPlayer target) {
        BlockPos feet = target.blockPosition();
        if (BotWorld.isWeb(bot.level(), feet.above())) {
            return feet.above();
        }
        return BotWorld.isWeb(bot.level(), feet) && !target.onGround() ? feet : null;
    }

    /** Longest pearl catch it trusts itself to land: T3 only from fairly close, T1 and up from across a field. */
    private static double pearlCatchRange(Skill skill) {
        return Math.min(28, 16 + Math.max(0, skill.level - Tier.T4.ordinal()) * 4);
    }

    private boolean headroom(int blocks) {
        BlockPos feet = bot.blockPosition();
        for (int y = 2; y <= blocks; y++) {
            if (BotWorld.blocksMovement(bot.level(), feet.above(y))) {
                return false;
            }
        }
        return true;
    }

    /** Throwing a wind charge at its own feet and, at T2+, jumping the tick it goes off for a higher launch. */
    private final class Launch implements BotAction {
        private final ServerPlayer target;
        private int ticks;
        private int thrownAt = -1;
        private final int jumpDelay;

        Launch(ServerPlayer target) {
            this.target = target;
            Skill skill = bot.skill();
            // The charge goes off right under it as it's thrown: jumping on that same tick adds the jump to the blast.
            boolean timed = skill.knows(Technique.JUMP_LAUNCH) && brain.random.nextFloat() >= missChance(skill);
            // Jumping the tick after the throw adds most (about 9 blocks instead of 7); mistimed, it adds little.
            this.jumpDelay = timed ? 1 : skill.knows(Technique.JUMP_LAUNCH) ? (brain.random.nextBoolean() ? 0 : 3) : -1;
        }

        @Override
        public boolean tick() {
            Skill skill = bot.skill();
            if (++ticks > 30 || !target.isAlive()) {
                return false;
            }
            if (thrownAt < 0) {
                if (!bot.onGround()) {
                    return false;
                }
                boolean ready = brain.hands.hold(WIND_CHARGE);
                brain.aim.lookDown(skill);
                approach(target, 2.0);
                if (ready && bot.getXRot() >= 75f && brain.hands.use()) {
                    thrownAt = ticks;
                    flying = true;
                    ownPendingAt = bot.tickCount;
                    smashedThisFlight = false;
                    relaunches = 0;
                    if (jumpDelay == 0) {
                        bot.setJumping(true);
                    }
                }
                return true;
            }
            int since = ticks - thrownAt;
            if (since == jumpDelay && bot.onGround()) {
                bot.setJumping(true);
            }
            approach(target, 1.0);
            holdFlightWeapon(skill, 8);
            // The flight takes over once it's rising.
            return since < 4 || bot.onGround();
        }
    }

    /**
     * The smash without wind charges: looks down, jumps and places a block under itself at the top of each jump, two
     * or three blocks up (higher at better tiers), then steps off toward the target. Anything over 1.5 blocks smashes.
     */
    private final class TowerDrop implements BotAction {
        private final ServerPlayer target;
        private final int height;
        private final double startY;
        private int ticks;
        private int placed;

        TowerDrop(ServerPlayer target) {
            this.target = target;
            this.height = bot.skill().knows(Technique.MACE_LEAD) ? 3 : 2;
            this.startY = bot.getY();
        }

        @Override
        public boolean tick() {
            Skill skill = bot.skill();
            if (++ticks > 80 || !target.isAlive() || !brain.hands.onHotbar(ItemKinds::isBuildingBlock)) {
                return false;
            }
            if (placed < height) {
                boolean down = brain.aim.lookDown(skill);
                boolean holding = brain.hands.hold(ItemKinds::isBuildingBlock);
                if (!down || !holding) {
                    return true;
                }
                if (bot.onGround()) {
                    bot.setJumping(true);
                    return true;
                }
                BlockPos below = bot.blockPosition().below();
                if (BotWorld.isFree(bot.level(), below) && bot.getY() >= below.getY() + 1 && brain.hands.placeAt(below)) {
                    placed++;
                }
                return true;
            }
            // On top: off the edge toward the target; the flight takes over once it drops.
            brain.aim.track(target, skill);
            holdFlightWeapon(skill, height);
            steer(target.position());
            bot.setJumping(bot.onGround());
            flying = true;
            smashedThisFlight = false;
            return bot.onGround() && bot.getY() > startY + 1;
        }
    }

    /**
     * Pearl catch: an ender pearl at the target, then straight away a wind charge at its own feet. It's still rising
     * from the launch when the pearl lands, and a pearl keeps the thrower's momentum, so it arrives high above the
     * target and comes down on them.
     */
    private final class PearlCatch implements BotAction {
        private static final double PEARL_SPEED = 1.5;
        private static final double PEARL_GRAVITY = 0.03;
        private final ServerPlayer target;
        private int ticks;
        private boolean pearled;
        private int pearledAt = -1;
        private int thrownAt = -1;
        /** Worse players throw the pearl a little off... */
        private final float pitchError;
        /** ...and are a few ticks slow getting the wind charge out after it, so they arrive lower. */
        private final int windDelay;
        /** Only players who know the launch jump add a jump to it. */
        private final boolean jump;

        PearlCatch(ServerPlayer target) {
            this.target = target;
            Skill skill = bot.skill();
            boolean clean = brain.random.nextFloat() >= missChance(skill);
            this.pitchError = (float) brain.random.nextGaussian() * skill.aimError * 0.6f;
            this.windDelay = clean ? 0 : 1 + brain.random.nextInt(Math.max(1, Math.round(skill.timingError * 2)));
            this.jump = skill.knows(Technique.JUMP_LAUNCH) && clean;
        }

        @Override
        public boolean tick() {
            Skill skill = bot.skill();
            if (++ticks > 40 || !target.isAlive()) {
                return false;
            }
            if (!pearled) {
                if (!bot.onGround()) {
                    return false;
                }
                Float pitch = BotHands.launchPitch(brain.flatDistance(target), target.getY() - bot.getEyeY(), PEARL_SPEED, PEARL_GRAVITY);
                if (pitch == null) {
                    return false;
                }
                boolean ready = brain.hands.hold(PEARL);
                boolean aimed = brain.aim.turnTo(brain.hands.yawTo(target.position()), pitch + pitchError, skill);
                if (ready && aimed && brain.hands.use()) {
                    pearled = true;
                    pearledAt = ticks;
                }
                return true;
            }
            if (thrownAt < 0 && ticks - pearledAt <= windDelay) {
                brain.aim.lookDown(skill);
                return true;
            }
            if (thrownAt < 0) {
                boolean ready = brain.hands.hold(WIND_CHARGE);
                brain.aim.lookDown(skill);
                if (ready && bot.getXRot() >= 75f && bot.onGround() && brain.hands.use()) {
                    thrownAt = ticks;
                    flying = true;
                    ownPendingAt = bot.tickCount;
                    smashedThisFlight = false;
                    relaunches = 0;
                }
                return true;
            }
            if (jump && ticks - thrownAt == 1 && bot.onGround()) {
                bot.setJumping(true);
            }
            holdFlightWeapon(skill, 12);
            return ticks - thrownAt < 4;
        }
    }

    // --- in the air ---

    /**
     * Steers and smashes while airborne with a mace. Handles launches, Wind Burst rebounds, pearl catches, and drops
     * from anywhere high above the target.
     *
     * @return true if it used the tick
     */
    boolean airborne(ServerPlayer target, Skill skill) {
        if (!bot.onGround() && bot.tickCount - ownPendingAt < 6) {
            ownFlight = true;
            ownPendingAt = -1000;
            flightStart = bot.tickCount;
            knocked = false;
        }
        Vec3 velocity = bot.getDeltaMovement();
        if (ownFlight && bot.tickCount - flightStart > 4 && bot.tickCount - relaunchThrownAt > 3
            && velocity.subtract(lastVelocity).length() > 0.4) {
            knocked = true;
        }
        lastVelocity = velocity;
        if (bot.onGround() && ownPendingAt > 0 && bot.tickCount - ownPendingAt >= 6) {
            Experiments.count(bot, "launch never left the ground");
            ownPendingAt = -1000;
        }
        if (bot.onGround() || bot.isInWater() || bot.isInLava() || BotWorld.touchingWeb(bot) != null) {
            if (ownFlight && !smashedThisFlight) {
                String why = target.isBlocking() ? "blocked" : BotWorld.isWeb(bot.level(), target.blockPosition().above()) ? "bubble"
                    : flightInReach ? "in reach falling, no swing: " + noSwingWhy
                    : "descent min dist " + (flightMinFlat < 3.5 ? "<3.5" : flightMinFlat < 5 ? "<5" : flightMinFlat < 8 ? "<8" : "8+");
                Experiments.count(bot, "miss " + why + (knocked ? " (knocked)" : ""));
            }
            ownFlight = false;
            flightInReach = false;
            flightMinFlat = 99;
            noSwingWhy = "";
            flying = false;
            return false;
        }
        if (bot.isFallFlying() || bot.settings().tier() == Tier.T5 || !brain.hands.onHotbar(MACE)) {
            return false;
        }
        if (bot.getDeltaMovement().y > LAUNCHED_SPEED) {
            // A Wind Burst rebound counts as a new flight only for players who keep chaining.
            if (smashedThisFlight && !skill.knows(Technique.WIND_BURST_POGO)) {
                return false;
            }
            flying = true;
        }
        double height = bot.getY() - target.getY();
        boolean dropping = height > 2.5 && bot.getDeltaMovement().y < 0;
        double flat = brain.flatDistance(target);
        if (!(flying || dropping) || flat > 14 || height < -1) {
            return false;
        }
        brain.cancelAction();
        int ticksDown = ticksToFall(height - 1.5);
        // Where to come down: where it is (T3), or where it's going (T2+).
        Vec3 landing = target.position();
        boolean intercept = brain.trained(skill, Technique.DIVE_INTERCEPT) && !Experiments.on(bot, "nodrift");
        Vec3 drift = intercept ? drift(skill) : Vec3.ZERO;
        if (intercept) {
            landing = landing.add(drift.scale(Math.min(ticksDown, 10) * skill.predict));
            // Air steering changes velocity slowly. Subtract the horizontal travel already committed.
            Vec3 momentum = bot.getDeltaMovement().multiply(1, 0, 1);
            landing = landing.subtract(momentum.scale(Math.min(ticksDown, 6)));
        } else if (skill.knows(Technique.MACE_LEAD)) {
            Vec3 step = new Vec3(target.getX() - target.xo, 0, target.getZ() - target.zo);
            if (step.lengthSqr() < 1) {
                landing = landing.add(step.scale(Math.min(ticksDown, 20) * skill.predict));
            }
        }
        // The target is building a cobweb bubble: a web on its head stops the smash, and one under the diver eats the fall.
        BlockPos targetFeet = target.blockPosition();
        boolean bubbling = skill.knows(Technique.BUBBLE_DIVE) && Experiments.on(bot, "bubbledive")
            && (BotWorld.isWeb(bot.level(), targetFeet) || BotWorld.isWeb(bot.level(), targetFeet.above()));
        boolean headWebbed = BotWorld.isWeb(bot.level(), targetFeet.above());
        if (bubbling && headWebbed) {
            Vec3 side = bot.position().subtract(target.position()).multiply(1, 0, 1);
            side = side.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : side.normalize();
            landing = target.position().add(side.scale(1.5));
        }
        boolean steerFlight = !smashedThisFlight || skill.knows(Technique.WIND_BURST_POGO);
        if (!intercept && steerFlight) steer(landing);
        boolean launching = relaunch(target, skill, flat, height);
        if (!launching) brain.aim.track(target, skill);
        // Movement is relative to the final yaw, especially important when crossing above the target.
        if (intercept && steerFlight) steer(landing);
        if (launching) return true;
        double fall = bot.fallDistance + Math.max(0, height - 1.5);
        holdFlightWeapon(skill, fall);

        boolean inReach = bot.isWithinEntityInteractionRange(target, 0);
        if (bot.getDeltaMovement().y < 0) flightMinFlat = Math.min(flightMinFlat, Math.sqrt(target.getBoundingBox().distanceToSqr(bot.getEyePosition())));
        if (inReach && bot.getDeltaMovement().y < 0) {
            flightInReach = true;
            noSwingWhy = !MaceItem.canSmashAttack(bot) ? "no fall" : !brain.aim.onTarget(target, bot.entityInteractionRange()) ? "aim"
                : !brain.ready("mace smash") ? "cooldown" : "waiting last tick";
        }
        if (!inReach || !MaceItem.canSmashAttack(bot) || !brain.aim.onTarget(target, bot.entityInteractionRange())
            || !brain.ready("mace smash")) {
            return true;
        }
        // Good players wait for the last tick in reach: every block fallen adds damage.
        boolean wait = skill.knows(Technique.MACE_LEAD) && !Experiments.on(bot, "nowait");
        // ...unless the target could hit it out of the air first: facing it with a charged weapon (tested: smashing
        // at once then wins 31-16 at boss level and 30-20 at T2).
        if (wait && skill.knows(Technique.SAFE_SMASH) && threatens(target)) {
            wait = false;
        }
        // Half a bubble: the head web is a moment away, so the smash goes in now or never.
        if (bubbling) {
            wait = false;
        }
        if (wait && !lastTickInReach(target, drift)) {
            return true;
        }
        smash(target, skill);
        return true;
    }

    /** The target is looking at it with a charged weapon, so hanging in its reach gets the diver hit first. */
    private boolean threatens(ServerPlayer target) {
        Vec3 toBot = bot.getEyePosition().subtract(target.getEyePosition()).normalize();
        int sinceSwing = ((SwingTracker) target).carpetf$ticksSinceSwing();
        return target.getLookAngle().dot(toBot) > 0.8 && sinceSwing >= target.getCurrentItemAttackStrengthDelay() * 0.8f;
    }

    /** Ticks to fall {@code drop} blocks from its current speed. */
    private int ticksToFall(double drop) {
        double y = 0;
        double vy = bot.getDeltaMovement().y;
        for (int t = 1; t <= 80; t++) {
            vy = (vy - GRAVITY) * DRAG;
            y += vy;
            if (-y >= drop) {
                return t;
            }
        }
        return 80;
    }

    /** Ignore teleports. A reversal shortens the lead, so a last-second dodge doesn't send us past them. */
    private Vec3 drift(Skill skill) {
        var seen = brain.perception.seen(skill.reactionTicks);
        var older = brain.perception.seen(skill.reactionTicks + 1);
        if (seen == null || older == null) return Vec3.ZERO;
        Vec3 v = seen.velocity().multiply(1, 0, 1);
        if (v.lengthSqr() > 0.49) return Vec3.ZERO;
        return v.dot(older.velocity()) < 0 ? v.scale(0.35) : v;
    }

    /** True if next tick it would be out of reach, or on the ground: smash now. */
    private boolean lastTickInReach(ServerPlayer target, Vec3 drift) {
        Vec3 velocity = bot.getDeltaMovement();
        Vec3 next = bot.getEyePosition().add(velocity.x, (velocity.y - GRAVITY) * DRAG, velocity.z);
        double reach = bot.entityInteractionRange();
        boolean stillInReach = target.getBoundingBox().distanceToSqr(next.subtract(drift)) < reach * reach;
        boolean landing = bot.getY() + (velocity.y - GRAVITY) * DRAG <= groundBelow() + 0.1;
        return !stillInReach || landing;
    }

    private double groundBelow() {
        Vec3 feet = bot.position();
        BlockHitResult ground = bot.level().clip(new ClipContext(feet, feet.add(0, -64, 0),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, bot));
        return ground.getType() == HitResult.Type.BLOCK ? ground.getLocation().y : feet.y - 64;
    }

    /** Moves the horizontal keys toward a point, whichever way it's looking, with the air control vanilla allows. */
    private void steer(Vec3 to) {
        Vec3 offset = to.subtract(bot.position()).multiply(1, 0, 1);
        if (offset.lengthSqr() < 0.04) {
            return;
        }
        Vec3 dir = offset.normalize();
        double yaw = Math.toRadians(bot.getYRot());
        double forward = dir.z * Math.cos(yaw) - dir.x * Math.sin(yaw);
        double strafe = dir.x * Math.cos(yaw) + dir.z * Math.sin(yaw);
        double scale = Math.min(1, offset.length());
        bot.zza = (float) (forward * scale);
        bot.xxa = (float) (strafe * scale);
        bot.setSprinting(bot.zza > 0.3f);
    }

    /** Walks toward the target until this close, keeping its head where it is. */
    private void approach(ServerPlayer target, double close) {
        if (brain.flatDistance(target) > close) {
            steer(target.position());
        }
    }

    /**
     * In the air: the mace that suits the fall (T2+), or the sword for breach swappers, who keep the sword's fast
     * charge and swap to the mace on the hit.
     */
    private void holdFlightWeapon(Skill skill, double fall) {
        if (skill.knows(Technique.BREACH_SWAP) && brain.hands.onHotbar(ItemKinds::isSword)) {
            brain.hands.hold(ItemKinds::isSword);
        } else {
            brain.hands.hold(maceFor(fall, skill));
        }
    }

    /**
     * T0+: falling toward the ground without the target in reach, a wind charge thrown down just above the ground
     * bounces it straight back up for another try.
     */
    private boolean relaunch(ServerPlayer target, Skill skill, double flat, double height) {
        if (!skill.knows(Technique.DOUBLE_LAUNCH) || relaunches >= 2 || bot.getDeltaMovement().y > -0.2
            || !brain.hands.onHotbar(WIND_CHARGE) || bot.getCooldowns().isOnCooldown(new ItemStack(Items.WIND_CHARGE))) {
            return false;
        }
        double aboveGround = bot.getY() - groundBelow();
        boolean missing = flat > 2.5 && flat < 6 && height < 4 && bubbleOf(target) == null;
        if (aboveGround > 2.5 || aboveGround < 0.3 || !missing || bot.tickCount - relaunchThrownAt < 10) {
            return false;
        }
        boolean ready = brain.hands.hold(WIND_CHARGE);
        brain.aim.lookDown(skill);
        if (ready && bot.getXRot() >= 70f && brain.hands.use()) {
            relaunches++;
            relaunchThrownAt = bot.tickCount;
        }
        return true;
    }

    /**
     * The hit. A raised shield gets an axe first, in the same tick, so the shield is down when the smash lands (stun
     * slam). Breach swappers hold the sword until now and swap on the hit. Worse players just swing the mace.
     */
    private void smash(ServerPlayer target, Skill skill) {
        double fall = bot.fallDistance;
        Predicate<ItemStack> mace = maceFor(fall, skill);
        boolean clean = brain.random.nextFloat() >= missChance(skill);
        if (target.isBlocking()) {
            if (!skill.knows(Technique.STUN_SLAM) || !brain.hands.onHotbar(ItemKinds::isAxe)) {
                return;
            }
            brain.hands.holdNow(ItemKinds::isAxe);
            hit(target);
            if (!clean) {
                // The swap came a tick late: the shield is down, but the fall is spent on the axe.
                finishSwing();
                return;
            }
        }
        if (!brain.hands.holding(mace)) {
            boolean swap = skill.knows(Technique.BREACH_SWAP) || target.isBlocking() || clean;
            if (!swap || !brain.hands.holdNow(mace)) {
                return;
            }
        }
        hit(target);
        Experiments.count(bot, "smash " + (fall >= 10 ? "big" : fall >= 4 ? "mid" : "small"));
        finishSwing();
        smashedThisFlight = true;
        brain.cooldown("mace smash", 4);
        Cinema.smash(bot, target, fall);
    }

    private void hit(ServerPlayer target) {
        if (bot.isUsingItem()) {
            bot.stopUsingItem();
        }
        // Crits need the sprint off.
        bot.setSprinting(false);
        bot.attack(target);
        bot.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
    }

    private void finishSwing() {
        bot.resetAttackStrengthTicker();
    }

    // --- on the ground ---

    /**
     * Breach swap on the ground (T1+): a charged sword hit, swapped to the Breach mace in the same tick, lands with the
     * sword's damage and charge but pierces armor like Breach. Called right before a sword hit.
     */
    void beforeGroundHit(ServerPlayer target, Skill skill) {
        if (skill.knows(Technique.BREACH_SWAP) && !target.isBlocking() && brain.hands.holding(ItemKinds::isSword)
            && brain.hands.onHotbar(breach()) && brain.random.nextFloat() >= missChance(skill)) {
            brain.hands.holdNow(breach());
        }
    }

    // --- being smashed ---

    /** True while it's sitting in its own cobweb bubble with a diver still overhead. */
    boolean bubbled() {
        ServerPlayer target = brain.target();
        if (bot.tickCount < bubbleUntil && target != null && !target.onGround() && brain.flatDistance(target) < 8) {
            bubbleUntil = bot.tickCount + 20;
        }
        return bot.tickCount < bubbleUntil;
    }

    /**
     * Counter a visible dive. T3+ read the landing before spending a charge. A shield, bubble, escape or
     * sidestep remains available if the landing is late, obstructed or out of reach.
     *
     * @return true if it used the tick
     */
    boolean defend(ServerPlayer target, Skill skill) {
        if (!incoming(target, skill)) {
            return false;
        }
        // In reach already: hit it out of the air with whatever is charged, like a player would.
        if (skill.knows(Technique.MACE_DEFENSE) && bot.isWithinEntityInteractionRange(target, 0)
            && !(bot.isUsingItem() && bot.getUsedItemHand() == InteractionHand.OFF_HAND)) {
            return false;
        }
        int impact = impactTicks(target);
        if (bot.tickCount - lastDefendCount > 40) {
            lastDefendCount = bot.tickCount;
            Experiments.count(bot, "defend start");
        }
        boolean bubble = skill.knows(Technique.MACE_DEFENSE) && brain.hands.onHotbar(COBWEB);
        boolean shield = skill.knows(Technique.MACE_DEFENSE) && ItemKinds.isShield(bot.getOffhandItem())
            && !bot.getCooldowns().isOnCooldown(bot.getOffhandItem());
        // The attacker could stun slam a shield if they carry an axe, which better players assume.
        boolean stunnable = skill.knows(Technique.STUN_SLAM) && brain.hands.has(ItemKinds::isAxe);
        brain.cancelAction();
        // One counter per dive. A second throw could knock the diver out of the web.
        if (diveCounterSpent) {
            sidestep(target, skill, impact);
            return true;
        }
        if (bubble && skill.knows(Technique.LANDING_WEB) && !brain.lapsing() && brain.ready("web")
            && !Experiments.on(bot, "noweb") && BotWorld.touchingWeb(bot) == null) {
            if (landingWeb(skill)) return true;
            // Keep watching the launch until the descent gives a useful read. Start moving if directly underneath.
            if (impact > 7 || observedStep().y > 0) {
                brain.aim.track(target, skill);
                if (brain.flatDistance(target) < 1.5 && !Experiments.on(bot, "nododge")) dodge(target, skill);
                return true;
            }
        }
        // No viable web in time. A wind charge into a falling diver can still blow it off course.
        boolean counterFirst = skill.knows(Technique.STUN_SLAM) || brain.random.nextFloat() < 0.4f;
        if (counterFirst && windCounter(target, skill, impact)) {
            if (brain.trained(skill, Technique.DIVE_INTERCEPT) && !Experiments.on(bot, "nododge")) {
                dodge(target, skill);
            }
            return true;
        }
        if (bubble && (stunnable || !shield) && webBubble(skill, impact)) {
            return true;
        }
        if (shield && impact >= 5) {
            brain.aim.track(target, skill);
            if (!bot.isUsingItem()) {
                brain.hands.use(InteractionHand.OFF_HAND);
            }
            return true;
        }
        if (bot.isUsingItem() && bot.getUsedItemHand() == InteractionHand.OFF_HAND && impact < 5) {
            // Too late to raise it now, but one already up stays up.
            brain.aim.track(target, skill);
            return true;
        }
        if (pearlAway(target, skill, impact)) {
            return true;
        }
        sidestep(target, skill, impact);
        return true;
    }

    /**
     * A wind charge thrown into the diver on its way down knocks it off course (and out of reach), aimed where it will
     * be when the charge gets there. @return true if it used the tick
     */
    private boolean windCounter(ServerPlayer target, Skill skill, int impact) {
        if (!skill.knows(Technique.MACE_DEFENSE) || !Ranged.windReady(brain)) {
            return false;
        }
        double dist = bot.distanceTo(target);
        if (dist < 3 || dist > 18 || impact < 2 + skill.switchTicks || !bot.hasLineOfSight(target)) {
            return false;
        }
        Vec3 step = observedStep();
        if (step.y >= 0 || step.horizontalDistanceSqr() > 1) return false;
        Vec3 at = target.position().add(0, target.getBbHeight() * 0.5, 0).add(step.scale(dist / 1.5 * skill.predict));
        boolean ready = brain.hands.hold(WIND_CHARGE);
        brain.aim.lookAt(at, skill);
        boolean aimed = Math.abs(Mth.wrapDegrees(brain.hands.yawTo(at) - bot.getYRot())) < 4
            && Math.abs(brain.hands.pitchTo(at) - bot.getXRot()) < 4;
        if (ready && aimed && brain.hands.use()) {
            diveCounterSpent = true;
            Ranged.reserveWind(brain, skill);
            Experiments.count(bot, "wind counter");
        }
        return true;
    }

    /** No webs or shield to stop the dive: an ender pearl away from under it, if there's time to turn and throw. */
    private boolean pearlAway(ServerPlayer target, Skill skill, int impact) {
        if (!skill.knows(Technique.MACE_DEFENSE) || !brain.hands.onHotbar(PEARL)
            || bot.getCooldowns().isOnCooldown(new ItemStack(Items.ENDER_PEARL)) || impact < 2 + skill.switchTicks) {
            return false;
        }
        float away = brain.hands.yawTo(target.position()) + 180f;
        boolean ready = brain.hands.hold(PEARL);
        boolean aimed = brain.aim.turnTo(away, -25f, skill);
        if (ready && aimed) {
            brain.hands.use();
        }
        return true;
    }

    private Vec3 observedStep() {
        var seen = brain.perception.seen(0);
        return seen == null ? Vec3.ZERO : seen.velocity();
    }

    private boolean incoming(ServerPlayer target, Skill skill) {
        if (target.getId() != observedDiver || target.onGround()) {
            observedDiver = target.getId();
            diverLaunchedAt = -1000;
            diveCounterSpent = false;
        }
        if (!skill.knows(Technique.MACE_LAUNCH) || target.onGround() || target.isFallFlying()) {
            return false;
        }
        double targetDy = observedStep().y;
        boolean launched = targetDy > LAUNCHED_SPEED && targetDy < 3;
        double height = target.getY() - bot.getY();
        boolean readsLaunch = skill.knows(Technique.MACE_DEFENSE);
        // Judge their visible weapon or a witnessed launch. A mace in our own backpack says nothing about them.
        boolean threat = MACE.test(target.getMainHandItem())
            || (readsLaunch && (launched || bot.tickCount - diverLaunchedAt < 60));
        boolean nearby = (height > 2 || (readsLaunch && targetDy > 0.5)) && height < 48 && brain.flatDistance(target) < 7;
        if (!threat || (!launched && !nearby) || !bot.hasLineOfSight(target)
            || (!bot.onGround() && bot.getY() - groundBelow() > 1.5)) return false;
        if (launched) diverLaunchedAt = bot.tickCount;
        return nearby;
    }

    /** Ticks until the diver is low enough to hit it. */
    private int impactTicks(ServerPlayer target) {
        double drop = target.getY() - (bot.getY() + 2.5);
        double y = 0;
        double vy = observedStep().y;
        for (int t = 1; t <= 80; t++) {
            vy = (vy - GRAVITY) * DRAG;
            y += vy;
            if (-y >= drop) {
                return t;
            }
        }
        return 80;
    }

    /**
     * Extrapolate only what the bot saw a reaction time ago. Check the first floor crossed, even on steps,
     * and stop if that landing cannot be webbed. A course change after the click can still beat the trap.
     */
    static @Nullable BlockPos predictLanding(Perception.Seen seen, Skill skill, Vec3 eye, AABB body,
                                              Predicate<BlockPos> solidTop) {
        Vec3 v = seen.velocity();
        if (!skill.knows(Technique.LANDING_WEB) || !seen.airborne() || seen.webbed()
            || v.y > 0.05 || v.y < -3 || v.horizontalDistanceSqr() > 0.49) return null;
        double y = seen.pos().y, vy = v.y;
        double lead = 0, speed = skill.predict;
        for (int tick = 1; tick <= skill.reactionTicks + 10; tick++) {
            vy = (vy - GRAVITY) * DRAG;
            double nextY = y + vy;
            lead += speed;
            speed *= 0.94; // Air drag, with some input from a player still steering.
            for (int floor = Mth.floor(y); floor >= nextY; floor--) {
                BlockPos spot = BlockPos.containing(seen.pos().x + v.x * lead, floor, seen.pos().z + v.z * lead);
                if (!solidTop.test(spot.below())) continue;
                Vec3 face = Vec3.atBottomCenterOf(spot);
                if (tick - skill.reactionTicks <= skill.switchTicks
                    || body.inflate(0.15).intersects(new AABB(spot))
                    || eye.distanceToSqr(face) > BotHands.BLOCK_REACH * BotHands.BLOCK_REACH) return null;
                return spot;
            }
            y = nextY;
            if (y < eye.y - BotHands.BLOCK_REACH) break;
        }
        return null;
    }

    private boolean landingWeb(Skill skill) {
        var seen = brain.perception.seen(skill.reactionTicks);
        if (seen == null || seen == brain.perception.seen(0) || !bot.onGround() || observedStep().y > 0) return false;
        Vec3 eye = bot.getEyePosition();
        BlockPos spot = predictLanding(seen, skill, eye, bot.getBoundingBox().expandTowards(bot.getDeltaMovement()),
            support -> BotWorld.solidTop(bot.level(), support));
        if (spot == null || !BotWorld.isFree(bot.level(), spot) || BotWorld.isDangerous(bot.level(), spot)
            || !bot.isWithinBlockInteractionRange(spot.below(), 0)) return false;
        Vec3 face = Vec3.atBottomCenterOf(spot).add(0, -0.01, 0);
        BlockHitResult hit = bot.level().clip(new ClipContext(eye, face, ClipContext.Block.OUTLINE,
            ClipContext.Fluid.NONE, bot));
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(spot.below())
            || hit.getDirection() != Direction.UP) return false;

        if (bot.isUsingItem()) bot.stopUsingItem();
        boolean ready = brain.hands.hold(COBWEB);
        if (!brain.aim.lookAt(face, skill) || !ready) return true;
        if (!brain.hands.placeAt(spot) || !BotWorld.isWeb(bot.level(), spot)) {
            // A rejected click already used this tick. Fall back next tick instead of turning and clicking twice.
            brain.cooldown("web", 10);
            return true;
        }
        diveCounterSpent = true;
        brain.cooldown("web", skill.cooldown(60));
        Experiments.count(bot, "landing web");
        return true;
    }

    /** A web at its feet, then one at its head, so a diver can't reach it. */
    private boolean webBubble(Skill skill, int impact) {
        BlockPos feet = bot.blockPosition();
        BlockPos head = feet.above();
        boolean feetDone = BotWorld.isWeb(bot.level(), feet);
        boolean headDone = BotWorld.isWeb(bot.level(), head);
        if (feetDone && headDone) {
            bubbleUntil = bot.tickCount + 30;
            return true;
        }
        int needs = (feetDone ? 1 : 2) * (skill.switchTicks + 2);
        if (impact < needs && !feetDone) {
            return false;
        }
        BlockPos next = feetDone ? head : feet;
        if (!BotWorld.isFree(bot.level(), next)) {
            return false;
        }
        // A bubble only covers a player standing in the middle of the block: centre up first if there's time.
        Vec3 centre = Vec3.atBottomCenterOf(feet);
        if (!feetDone && bot.position().subtract(centre).horizontalDistance() > 0.15 && impact > needs + 2) {
            steer(centre);
            bot.setSprinting(false);
            brain.aim.lookDown(skill);
            return true;
        }
        if (!bot.onGround() && !feetDone) {
            brain.aim.lookDown(skill);
            return true;
        }
        boolean ready = brain.hands.hold(COBWEB);
        // Looking straight down at the block under it (or at the web at its feet) places the next web.
        brain.aim.lookDown(skill);
        if (ready && bot.getXRot() >= 80f && brain.hands.placeAt(next)) {
            bubbleUntil = bot.tickCount + 30;
        }
        return true;
    }

    /** Strafe across the incoming flight line. Keep the same side until this dive is over. */
    private int dodgeAt = -100;
    private int diver;
    private Vec3 escape = Vec3.ZERO;

    private void dodge(ServerPlayer target, Skill skill) {
        if (diver != target.getId() || bot.tickCount - dodgeAt > 5) {
            diver = target.getId();
            Vec3 v = drift(skill);
            Vec3 away = bot.position().subtract(target.position()).multiply(1, 0, 1);
            Vec3 side = new Vec3(-v.z, 0, v.x).normalize();
            if (v.lengthSqr() < 0.005) side = new Vec3(-away.z, 0, away.x).normalize();
            if (side.lengthSqr() < 0.01) side = new Vec3(1, 0, 0);
            if (side.dot(away) < 0) side = side.scale(-1);
            escape = side.add(away.normalize().scale(0.65)).normalize();
            Experiments.count(bot, "dodge dive");
        }
        dodgeAt = bot.tickCount;
        steer(bot.position().add(escape.scale(4)));
    }

    /** Steps out from under the diver as late as its tier dares; the diver can barely steer in the air. */
    private void sidestep(ServerPlayer target, Skill skill, int impact) {
        int late = skill.perfect() ? 8 : 10 + Math.round(skill.timingError * 3);
        brain.aim.track(target, skill);
        if (brain.trained(skill, Technique.DIVE_INTERCEPT) && !Experiments.on(bot, "nododge")) {
            dodge(target, skill);
            return;
        }
        if (impact > late && skill.knows(Technique.MACE_DEFENSE)) {
            return;
        }
        Vec3 away = bot.position().subtract(target.position()).multiply(1, 0, 1);
        if (away.lengthSqr() < 0.01) {
            away = new Vec3(Mth.cos(bot.getYRot() * Mth.DEG_TO_RAD), 0, Mth.sin(bot.getYRot() * Mth.DEG_TO_RAD));
        }
        // Sideways relative to the diver beats running straight back.
        Vec3 side = new Vec3(-away.z, 0, away.x).normalize().scale(brain.random.nextBoolean() ? 1 : -1);
        steer(bot.position().add(away.normalize().add(side).scale(4)));
        bot.setSprinting(true);
        if (bot.onGround()) {
            bot.setJumping(skill.knows(Technique.MACE_DEFENSE));
        }
    }

    /** The elytra dive calls this to finish with a smash. */
    void diveSmash(ServerPlayer target, Skill skill) {
        flying = true;
        smashedThisFlight = false;
        if (bot.isWithinEntityInteractionRange(target, 0) && MaceItem.canSmashAttack(bot)
            && brain.aim.onTarget(target, bot.entityInteractionRange())) {
            smash(target, skill);
        }
    }

    Predicate<ItemStack> diveMace(Skill skill) {
        return maceFor(DENSITY_FALL + 1, skill);
    }
}
