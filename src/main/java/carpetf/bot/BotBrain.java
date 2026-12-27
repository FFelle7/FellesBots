package carpetf.bot;

import carpetf.zone.Zones;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Combat AI. Each tick it sets the same inputs a real client would (movement keys, jump, sprint, mouse, attack,
 * right-click), so bots follow vanilla rules: reach, attack cooldown, sprint knockback, crits, line of sight and item
 * cooldowns. It only uses what a player could know: it has to see a player to go after them, and it reads the
 * opponent from what they visibly do.
 *
 * <p>Multi-tick work (eating, potting, placing a web, refilling the hotbar) runs as a {@link BotAction}, which gets
 * the whole tick: while potting, the bot isn't hitting. Item tricks live in {@link Survival} (healing, potions,
 * offhand, shield, water), {@link Traps} (cobwebs), {@link Ranged} (wind charges, pearls) and {@link Tactics}
 * (pillaring, mining, walking around walls).
 */
final class BotBrain {
    private static final double SEARCH_RANGE = 32;
    /** Players this close are noticed without being seen (footsteps, hits). */
    private static final double HEAR_RANGE = 8;
    /** Bots notice each other from further away than they notice people, so they don't stand around out of range. */
    private static final double BOT_SEARCH_RANGE = 48;
    private static final double BOT_HEAR_RANGE = 12;
    /** Someone it lost sight of and gave up on has to be seen again: hearing them behind a wall is not enough for this long. */
    private static final int GIVEN_UP_TICKS = 300;
    /** Further away than this, going after someone is travelling ({@link Roam#travel}); not in duels. */
    private static final double FAR_AWAY = 20;
    /** A target out of sight this long is forgotten. */
    private static final int FORGET_TICKS = 100;
    /** Moving less than this per tick while trying to get closer counts as stuck. */
    private static final double STUCK_SPEED = 0.03;
    /** Falls up to this many blocks don't hurt. */
    private static final int MAX_SAFE_DROP = 3;
    /** Stops this far before lava, fire or a deep drop... */
    private static final double STOP_DISTANCE = 1.0;
    /** ...and doesn't jump or sprint this close to one. */
    private static final double JUMP_DISTANCE = 2.5;
    private static final int MAX_RESISTANCE = 255;
    /** How long someone who hit the bot stays its preferred target. */
    private static final int REVENGE_TICKS = 100;
    /** Ticks from a jump until it's falling, when a hit becomes a crit. */
    private static final int FALL_TICKS = 6;
    /** Ticks between two inventory refills. */
    private static final int REFILL_COOLDOWN = 40;
    /** Blocks per tick a sprinting player covers. */
    private static final double SPRINT_SPEED = 0.28;
    /** Below this health it heals even when it could punish the opponent's healing. */
    private static final float PUNISH_MIN_HEALTH = 8f;
    /** Ticks of reaction time a player saves on an approach they watched coming ({@link Technique#FIRST_HIT}). */
    private static final int ANTICIPATION = 3;
    /** Ticks after being hit in which a counter-hit still trades ({@link Technique#TRADE_BACK}). */
    private static final int TRADE_WINDOW = 4;
    /** Closer than this (feet to feet) a crit is safe: there's no room for their sprint hit to push it away. */
    private static final double POINT_BLANK = 2.2;

    final FakePlayer bot;
    final BotHands hands;
    final Aim aim;
    final RandomSource random = RandomSource.create();
    /** Buckets of water the bot placed and still wants back. */
    final Pickups pickups = new Pickups(this);
    final Survival survival;
    private final Traps traps;
    final WebPlay webPlay;
    private final Ranged ranged;
    private final Archery archery;
    private final Explosives explosives;
    private final Tactics tactics;
    private final GroundRoute groundRoute;
    private final MaceCombat mace;
    private final Cleanup cleanup;
    /** Where it goes with nobody to fight. */
    final Roam roam;
    private final Map<String, Integer> readyAt = new HashMap<>();
    /** For {@link #noticed}: since when, and last checked when, each condition held. */
    private final Map<String, int[]> noticing = new HashMap<>();
    private @Nullable BotAction action;
    private @Nullable ServerPlayer target;
    private @Nullable BotArena arena;
    private int retargetIn;
    private int lastSawTarget;
    private @Nullable ServerPlayer givenUp;
    private int givenUpUntil;
    private int inReachTicks;
    private int strafeTicks;
    private float strafeDir = 1f;
    private int stuckTicks;
    /** Charge the next swing waits for, rolled per swing so timing varies like a human's. */
    private float nextCharge = 1f;
    private boolean critPlanned;
    /** Per swing: worse SMART_CRIT players sometimes jump anyway, which also keeps them hard to read. */
    private boolean critMixUp;
    /** The crit decision used last tick, so movement can sprint into a sprint hit. */
    private boolean critWanted;
    /** How many ticks early or late the next pre-jump is. */
    private int preJumpError;
    /** This swing comes a tick late; the tick its charge was first back. */
    private boolean lateSwing;
    private int readySince = -1;
    /** Missed the W-tap after the last hit, so it walks until the next swing. */
    private boolean sprintBroken;
    private int sTapUntil;
    /** After a crit: keep walking into them for the next one (no-knockback crit chain). */
    private int pressUntil;
    private int jumpAt = -1;
    private int lastHurtTime;
    private Vec3 lastPos = Vec3.ZERO;
    /** What the target held last tick, and when it last switched: a swap resets its attack charge, visibly. */
    private net.minecraft.world.item.@Nullable Item targetItem;
    private int targetSwappedAt = -1000;
    private int observedAt = -1;

    BotBrain(FakePlayer bot) {
        this.bot = bot;
        this.hands = new BotHands(bot);
        this.aim = new Aim(bot, hands, random);
        this.survival = new Survival(this);
        this.traps = new Traps(this);
        this.webPlay = new WebPlay(this);
        this.ranged = new Ranged(this);
        this.archery = new Archery(this);
        this.explosives = new Explosives(this);
        this.mace = new MaceCombat(this);
        this.groundRoute = new GroundRoute(bot);
        this.tactics = new Tactics(this);
        this.cleanup = new Cleanup(this);
        this.roam = new Roam(this);
        this.model = new OpponentModel(bot);
        this.perception = new Perception(bot);
        this.tactical = new TacticalLayer(this);
    }

    /** What it saw of its opponent, a reaction time ago (1.1.5). */
    final Perception perception;
    /** The tactical decision layer (1.1.5). */
    final TacticalLayer tactical;

    private int lapseUntil;
    private int kiteUntil;

    /** In a lapse right now (see Skill#lapsesPer30s). */
    boolean lapsing() {
        return bot.tickCount < lapseUntil;
    }

    /** Form still affects execution, and the classic engine skips these reads. */
    boolean trained(Skill skill, Technique technique) {
        return skill.trained(technique) && TacticalLayer.enabled(bot)
            && !lapsing() && !Experiments.on(bot, "previous");
    }

    boolean sTapping() {
        return bot.tickCount < sTapUntil;
    }

    /** Their shield is visibly down after an axe hit (the shield lowers and the disable sound plays). */
    boolean targetShieldDisabled(ServerPlayer target) {
        ItemStack offhand = target.getOffhandItem();
        return ItemKinds.isShield(offhand) && target.getCooldowns().isOnCooldown(offhand);
    }

    /** The nearest other enemy within 9 blocks (for outnumbered fights), or null. */
    @Nullable ServerPlayer secondEnemy(ServerPlayer target) {
        ServerPlayer best = null;
        double bestSq = 9 * 9;
        BotSettings settings = bot.settings();
        PlayerGrid grid = PlayerGrid.forLevel(bot.level());
        if (grid == null) {
            for (ServerPlayer p : bot.level().players()) {
                if (p == target || p == bot) continue;
                double d = p.distanceToSqr(bot);
                if (d < bestSq && isValidTarget(p) && isEnemy(p, settings)) {
                    bestSq = d;
                    best = p;
                }
            }
            return best;
        }
        int bestOrder = Integer.MAX_VALUE;
        java.util.List<ServerPlayer> all = bot.level().players();
        ArrayList<ServerPlayer> humans = grid.humans();
        for (int i = 0, n = humans.size(); i < n; i++) {
            ServerPlayer p = humans.get(i);
            if (p == target || p == bot) continue;
            double d = p.distanceToSqr(bot);
            if (d > bestSq) continue;
            if (d == bestSq) {
                int ord = PlayerGrid.orderOf(p, all);
                if (ord >= bestOrder) continue;
                if (isValidTarget(p) && isEnemy(p, settings)) {
                    bestSq = d;
                    best = p;
                    bestOrder = ord;
                }
            } else if (isValidTarget(p) && isEnemy(p, settings)) {
                bestSq = d;
                best = p;
                bestOrder = PlayerGrid.orderOf(p, all);
            }
        }
        if (settings.mode() == BotMode.FFA || !Modes.unmanaged() || settings.target() != null) {
            int minCx = Mth.floor(bot.getX() - 9.0) >> PlayerGrid.CELL_SHIFT;
            int maxCx = Mth.floor(bot.getX() + 9.0) >> PlayerGrid.CELL_SHIFT;
            int minCz = Mth.floor(bot.getZ() - 9.0) >> PlayerGrid.CELL_SHIFT;
            int maxCz = Mth.floor(bot.getZ() + 9.0) >> PlayerGrid.CELL_SHIFT;
            for (int cx = minCx; cx <= maxCx; cx++) {
                for (int cz = minCz; cz <= maxCz; cz++) {
                    ArrayList<ServerPlayer> bucket = grid.cell(cx, cz);
                    if (bucket == null) continue;
                    for (int i = 0, n = bucket.size(); i < n; i++) {
                        ServerPlayer p = bucket.get(i);
                        if (p == target || p == bot) continue;
                        double d = p.distanceToSqr(bot);
                        if (d > bestSq) continue;
                        int ord = ((FakePlayer) p).gridOrder;
                        if (d == bestSq && ord >= bestOrder) continue;
                        if (isValidTarget(p) && isEnemy(p, settings)) {
                            bestSq = d;
                            best = p;
                            bestOrder = ord;
                        }
                    }
                }
            }
        }
        return best;
    }

    /** What it has seen of its opponent (1.1.4). */
    final OpponentModel model;

    void tick() {
        lastDecision = "";
        traced = TRACE || !DebugLog.TRACED.isEmpty() || DebugLog.watching(bot);
        BotSettings settings = bot.settings();
        Skill skill = bot.skill();
        releaseKeys();
        jumpReset();
        if (TESTING) record();
        applyInvincibility(settings.invincible());
        arena = BotManager.get().arenaFor(bot);

        if (arena != null && !arena.contains(bot.position())) {
            cancelAction();
            target = null;
            inReachTicks = stuckTicks = 0;
            arena.bringInside(bot);
            PlayerGrid.syncBotPosition(bot);
            lastPos = bot.position();
            return;
        }
        if (settings.mode() == BotMode.IDLE) {
            Mode mode = Modes.of(bot);
            if (mode != null) mode.idleInput(bot);
            return;
        }
        updateTarget(settings);
        model.observe(target, skill);
        perception.record(target);
        // A lapse: a moment of sloppy play (see Skill#lapsesPer30s).
        if (target != null && bot.tickCount >= lapseUntil && !Experiments.on(bot, "nolapse")
            && random.nextFloat() < skill.lapsesPer30s / 600f) {
            lapseUntil = bot.tickCount + 10 + random.nextInt(16);
            Experiments.count(bot, "lapse");
            DebugLog.note(bot, "lapse: sloppy for a moment");
        }
        boolean tacticsOn = target != null && TacticalLayer.enabled(bot) && !lapsing();
        if (tacticsOn) tactical.tick(target, skill);
        if (DebugLog.watching(bot)) DebugLog.second(bot, this);
        if (target != null) {
            watchTotem(target);
            roam.forget();
        } else if (action == null && bot.isBlocking()) {
            // Nobody left to block: walking with the shield up is a crawl.
            bot.stopUsingItem();
        }
        if (Modes.steer(bot, this)) return;
        // TEST ONLY scripted style: a turtle keeps its shield up whenever its own swing isn't ready.
        if (Experiments.on(bot, "turtle") && target != null && bot.distanceTo(target) < 5 && ticksUntilCharged() > 2
            && ItemKinds.isShield(bot.getOffhandItem()) && !bot.getCooldowns().isOnCooldown(bot.getOffhandItem())) {
            if (!bot.isBlocking()) bot.startUsingItem(net.minecraft.world.InteractionHand.OFF_HAND);
        }
        // A deadly fall, or a popped totem, beats whatever it was doing.
        if (target != null && mace.airborne(target, skill)) return;
        boolean busyWithOffhand = action instanceof Refill;
        if (survival.clutch(skill) || (!busyWithOffhand && survival.offhandEmergency(skill))) {
            trace("clutch/offhandEmergency");
            runAction();
            return;
        }
        if (Royale.retreatInward(bot, this)) { trace("retreat"); return; }
        if (target != null && !busyWithOffhand && !(action instanceof ElytraDive) && !Experiments.on(bot, "nodefend") && mace.defend(target, skill)) {
            trace("mace.defend");
            return;
        }
        if (traced && action != null) trace("action " + action.getClass().getSimpleName());
        if (runAction()) {
            return;
        }
        // Sitting in its own cobweb bubble with a diver overhead: the webs stay.
        if (!mace.bubbled() && survival.emergency(skill)) {
            runAction();
            return;
        }
        if (mace.seek(arena, target, skill)) return;
        if (target != null && !Experiments.on(bot, "nolaunch") && mace.engage(target, skill)) {
            runAction();
            return;
        }
        // Take a clean boss melee opening before spending the tick on a web, refill or buff (unless Crystal PvP wants the tick).
        if (skill.perfect() && target != null && bot.getHealth() > skill.healBelow
            && !explosives.wantsCrystalPriority(target, skill)
            && inAttackRange(target) && bot.hasLineOfSight(target)
            && (target.isBlocking() || bot.getAttackStrengthScale(0.5f) >= nextCharge)) {
            aim.track(target, skill);
            move(target, skill);
            melee(target, skill);
            return;
        }
        boolean punish = punishing(skill);
        if (tacticsOn && target != null && !Experiments.on(bot, "notacticheal") && tactical.heal(skill)) {
            trace("tactical heal");
            runAction();
            return;
        }
        if (pickups.tick() || (!punish && refill(skill))) {
            trace("pickup/refill");
            runAction();
            return;
        }
        if (target == null) {
            inReachTicks = 0;
            stuckTicks = 0;
            if (Royale.guide(bot, this)) {
                return;
            }
            survival.maintain(skill);
            if (action == null) {
                cleanup.tick();
            }
            if (action == null && roam.tick(arena)) return;
            runAction();
            return;
        }
        if (bot.distanceTo(target) > 14 && Royale.guide(bot, this)) {
            runAction();
            return;
        }
        if (survival.manageOffhand(skill) || (!punish && (survival.recover(target, skill) || survival.buff(target, skill)))
            || explosives.attack(target, skill)
            || (!Experiments.on(bot, "noweb") && traps.trap(target, skill)) || archery.shoot(target, skill) || ranged.attack(target, skill)) {
            trace("item trick");
            runAction();
            return;
        }
        // A long way off it is a journey, not a fight: round obstacles and down cliffs instead of digging where it stands.
        if (bot.distanceTo(target) > FAR_AWAY && arena == null && settings.target() == null && (Royale.isInRoyale(bot) || Modes.of(bot) == null)) {
            trace("far away");
            stuckTicks = 0;
            roam.travel(target.position());
            return;
        }
        aim.track(target, skill);
        if (!inAttackRange(target) || !bot.hasLineOfSight(target)) {
            if (groundRoute.steer(target.position(), bot.horizontalCollision || stuckTicks >= 4)) {
                trace("route");
                stuckTicks = 0;
                return;
            }
        }
        if (tactics.reach(target, skill, stuckTicks)) {
            stuckTicks = 0;
            runAction();
            return;
        }
        trace(bot.isUsingItem() ? "melee (item in use)" : "melee");
        move(target, skill);
        melee(target, skill);
    }

    private static final boolean TRACE = System.getenv("CARPETF_TRACE") != null;
    private int combo;
    private int lastHitTaken = -100;
    private int lastHitLanded = -100;
    /** TEST ONLY telemetry: inside an exchange (closer than 4 blocks since it last separated past 5.5). */
    private boolean engaged;
    private int engageStart;
    private int hitsThisExchange, takenThisExchange, runFor, runAgainst;
    /** This swing it will click a little out of reach (see {@link Skill#reachMisjudge}). */
    private boolean misjudgedReach;

    private boolean smartJumpReset(Skill skill) {
        return Experiments.on(bot, "smartjr") || (skill.knows(Technique.SMART_JUMP_RESET) && !Experiments.on(bot, "nosmartjr"));
    }

    private boolean hitSelect(Skill skill) {
        return Experiments.on(bot, "hitselect") || (skill.knows(Technique.HIT_SELECT) && !Experiments.on(bot, "nohitselect"));
    }

    private boolean critDeflect(Skill skill) {
        // JUMP_READ: only against someone it has seen jump at it after being hit (they will again).
        boolean read = skill.knows(Technique.JUMP_READ) && !Experiments.on(bot, "nojumpread") && model.jumpsAfterHit() > 0.5f;
        return Experiments.on(bot, "deflect") || read || (skill.knows(Technique.CRIT_DEFLECT) && !Experiments.on(bot, "nodeflect"));
    }

    private boolean comboBreaker(Skill skill) {
        return Experiments.on(bot, "breakcombo") || (skill.knows(Technique.COMBO_BREAK) && !Experiments.on(bot, "nobreak"));
    }

    /** Someone reads {@link #trace} this tick; the texts for it aren't put together for nobody. */
    private boolean traced;

    /** What it decided this tick, for /bot debug. */
    String lastDecision = "";

    /** TEST ONLY: counts which branch of tick() ran (CARPETF_TRACE=1); also the decision /bot debug shows. */
    private void trace(String what) {
        lastDecision = what;
        if (TRACE && target != null) Experiments.count(bot, "tick " + what);
    }

    private static final boolean TESTING = System.getenv("CARPETF_TEST") != null;
    /** TEST ONLY: the last three seconds, for {@link #deathReport}. */
    private final float[] hpHistory = new float[60];
    private final boolean[] eatHistory = new boolean[60];
    private final boolean[] webHistory = new boolean[60];

    private void record() {
        int i = bot.tickCount % 60;
        hpHistory[i] = bot.getHealth() + bot.getAbsorptionAmount();
        if (target != null && target.isAlive()) {
            double gap = bot.distanceTo(target);
            if (!engaged && gap < 4) {
                engaged = true;
                engageStart = bot.tickCount;
                hitsThisExchange = takenThisExchange = 0;
                Experiments.count(bot, "t exchanges");
                // Who closed in: the one moving toward the other faster.
                Vec3 between = target.position().subtract(bot.position()).multiply(1, 0, 1);
                if (between.lengthSqr() > 1.0E-4) {
                    Vec3 dir = between.normalize();
                    double mine = bot.getDeltaMovement().multiply(1, 0, 1).dot(dir);
                    double theirs = -target.getDeltaMovement().multiply(1, 0, 1).dot(dir);
                    if (mine > theirs) Experiments.count(bot, "t initiated exchange");
                }
            } else if (engaged && gap > 5.5) {
                engaged = false;
                // Who left: moving away from the other faster as it ended.
                Vec3 between = target.position().subtract(bot.position()).multiply(1, 0, 1);
                if (between.lengthSqr() > 1.0E-4 && bot.getDeltaMovement().multiply(1, 0, 1).dot(between.normalize()) < -0.05) {
                    Experiments.count(bot, "t disengaged");
                }
                if (hitsThisExchange > takenThisExchange) Experiments.count(bot, "t won exchange");
                else if (hitsThisExchange < takenThisExchange) Experiments.count(bot, "t lost exchange");
            }
            boolean hurtNow = bot.hurtTime > 0 && bot.hurtTime == bot.hurtDuration;
            if (engaged && hurtNow) {
                takenThisExchange++;
                runAgainst = lastHitTaken > lastHitLanded ? runAgainst + 1 : 1;
                if (runAgainst == 3 && Telemetry.on()) Experiments.count(bot, "t comboed (3+ unanswered)");
            }
            boolean ready = inAttackRange(target) && bot.hasLineOfSight(target) && bot.getAttackStrengthScale(0.5f) >= 0.95f
                && aim.onTarget(target, bot.entityInteractionRange()) && !bot.isUsingItem();
            Telemetry.tick(bot, target, bot.isUsingItem() && !bot.isBlocking(), BotWorld.touchingWeb(bot) != null, ready);
        }
        eatHistory[i] = bot.isUsingItem() && !bot.isBlocking();
        webHistory[i] = BotWorld.touchingWeb(bot) != null;
    }

    /** TEST ONLY: what it was doing when it died, counted per tier group. */
    void deathReport() {
        if (!TESTING) return;
        int eating = 0, webbed = 0;
        for (int i = 0; i < 60; i++) {
            if (eatHistory[i]) eating++;
            if (webHistory[i]) webbed++;
        }
        float before = hpHistory[(bot.tickCount + 1) % 60];
        Experiments.count(bot, "dc all");
        Experiments.count(bot, "dc stance " + bot.stance() + (relentless() ? " relentless" : ""));
        Experiments.count(bot, "dc hp 3s ago " + (before <= 8 ? "<=8" : before <= 16 ? "8-16" : before <= 24 ? "16-24" : ">24"));
        if (eating > 15) Experiments.count(bot, "dc was eating");
        if (webbed > 15) Experiments.count(bot, "dc was webbed");
        if (BotWorld.touchingWeb(bot) != null) Experiments.count(bot, "dc webbed now");
        if (bot.isInWater()) Experiments.count(bot, "dc in water");
        if (bot.getCooldowns().isOnCooldown(new ItemStack(net.minecraft.world.item.Items.SHIELD))) Experiments.count(bot, "dc shield disabled");
        if (!hands.onHotbar(ItemKinds::isGoldenApple)) Experiments.count(bot, "dc no gapple on hotbar");
        if (bot.hasEffect(MobEffects.REGENERATION)) Experiments.count(bot, "dc regenerating");
        if (!bot.hasEffect(MobEffects.STRENGTH)) Experiments.count(bot, "dc no strength");
        if (target != null && !target.hasEffect(MobEffects.STRENGTH)) Experiments.count(bot, "dc killer no strength");
        if (action != null) Experiments.count(bot, "dc action " + action.getClass().getSimpleName());
        if (target != null && (BotWorld.isWeb(bot.level(), target.blockPosition())
            || BotWorld.isWeb(bot.level(), target.blockPosition().above()))) Experiments.count(bot, "dc killer webbed");
        if (target != null) Experiments.count(bot, "dc killer hp " + (target.getHealth() <= 8 ? "<=8" : target.getHealth() <= 14 ? "8-14" : ">14"));
    }

    // --- shared with the trick classes ---

    /**
     * Aggressive personalities (4 or 5 of 5, about a third of bots) never let up: pearls from close range, every way up
     * to a target, no backing off to heal, no inventory breaks mid-fight, and they never forget a target.
     */
    boolean relentless() {
        return traits().aggression() >= 4;
    }

    /** Its personality, or for T0 and the boss the extreme its {@link Stance} demands. */
    Personality traits() {
        return switch (bot.stance()) {
            case BERSERK -> new Personality(5, 0, 0);
            case FORTRESS -> new Personality(0, 3, 5);
            case BALANCED -> bot.settings().personality();
        };
    }

    boolean berserk() {
        return bot.stance() == Stance.BERSERK;
    }

    boolean fortress() {
        return bot.stance() == Stance.FORTRESS;
    }

    /**
     * Tier 1 and up keep their personality's pressure but never get careless with healing or refills. Measured in
     * dia-smp (20-minute fights): aggressive T1s that ate in melee and never refilled mid-fight (so Strength ran out
     * after 90 s) died in 26 of 32 fights; disciplined, they beat the old T1 29-11 and T2 29-11.
     */
    boolean disciplined() {
        return (bot.skill().level >= Tier.T1.ordinal() || Experiments.on(bot, "disciplined")) && !Experiments.on(bot, "careless");
    }

    /** Relentless, and careless with healing too; Tier 1 and up keep the pressure but still heal properly. */
    boolean relentlessHealer() {
        return relentless() && !disciplined();
    }

    /** Takes on a teammate's opponent, if it has nobody to fight. @return true if it did */
    boolean assist(ServerPlayer enemy) {
        if (target == enemy || (target != null && bot.distanceToSqr(target) <= 6 * 6)
            || !isValidTarget(enemy) || !isEnemy(enemy, bot.settings())) {
            return false;
        }
        target = enemy;
        lastSawTarget = bot.tickCount;
        survival.onNewTarget();
        return true;
    }

    @Nullable ServerPlayer target() {
        return target;
    }

    Survival survival() {
        return survival;
    }

    Explosives explosives() {
        return explosives;
    }

    void start(BotAction next) {
        cancelAction();
        action = next;
    }

    /** Runs the current action for a tick. @return true if there was one */
    private boolean runAction() {
        if (action == null) {
            return false;
        }
        if (!action.tick()) {
            action = null;
        }
        return true;
    }

    void cancelAction() {
        if (action != null) {
            action.cancel();
            action = null;
        }
    }

    /** @return true if the named trick's cooldown is over */
    boolean ready(String trick) {
        return bot.tickCount >= readyAt.getOrDefault(trick, 0);
    }

    void cooldown(String trick, int ticks) {
        readyAt.put(trick, bot.tickCount + ticks);
    }

    /**
     * Reaction time: true once {@code condition} has held for the skill's reaction time (checked every tick), so a
     * bot reacts to low health or a popped totem as late as a player of its tier would.
     */
    boolean noticed(String what, boolean condition, Skill skill) {
        if (!condition) {
            noticing.remove(what);
            return false;
        }
        int[] since = noticing.get(what);
        if (since == null || since[1] < bot.tickCount - 1) {
            since = new int[] {bot.tickCount, bot.tickCount};
            noticing.put(what, since);
        }
        since[1] = bot.tickCount;
        return bot.tickCount - since[0] >= skill.reactionTicks;
    }

    /** Horizontal distance, ignoring height. */
    double flatDistance(ServerPlayer other) {
        double dx = other.getX() - bot.getX();
        double dz = other.getZ() - bot.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Keeps Resistance 255 (infinite) on an invincible bot, and removes it when the setting is turned off. */
    private void applyInvincibility(boolean invincible) {
        MobEffectInstance current = bot.getEffect(MobEffects.RESISTANCE);
        boolean ours = current != null && current.getAmplifier() == MAX_RESISTANCE;
        if (invincible && !ours) {
            bot.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, MobEffectInstance.INFINITE_DURATION,
                MAX_RESISTANCE, false, false));
        } else if (!invincible && ours) {
            bot.removeEffect(MobEffects.RESISTANCE);
        }
    }

    private void releaseKeys() {
        bot.xxa = 0f;
        bot.zza = 0f;
        bot.setJumping(false);
    }

    // --- inventory ---

    /**
     * Opens the inventory to refill the hotbar, put a totem in the offhand or craft wind charges. Average and worse
     * players do it whenever they're not right next to someone; good players only when they'll be done before the
     * target can sprint into reach (so the faster they are, the closer they can let it get).
     */
    private boolean refill(Skill skill) {
        if (!ready("refill")) {
            return false;
        }
        boolean needed = survival.offhandFromInventory(skill) != null || hands.needsRefill()
            || (skill.knows(Technique.CRAFTING) && (Refill.needsCrafting(this) || Refill.needsPlates(this)));
        boolean safe;
        if (target == null) {
            safe = true;
        } else if (skill.knows(Technique.SAFE_REFILL)) {
            int takes = skill.inventoryTicks + skill.itemTicks * 2;
            double reachedIn = (closestThreat(target) - bot.entityInteractionRange()) / SPRINT_SPEED;
            safe = reachedIn > takes || (!bot.hasLineOfSight(target) && closestThreat(target) >= bot.distanceTo(target));
        } else {
            safe = bot.distanceTo(target) > 3;
        }
        // Relentless bots don't stop for the inventory mid-fight unless the offhand is empty (Tier 1 and up still do,
        // when it's safe: see disciplined()).
        if (relentless() && !disciplined() && target != null && bot.distanceTo(target) < 16
            && survival.offhandFromInventory(skill) == null) {
            safe = false;
        }
        if (!noticed("refill", needed && safe, skill)) {
            return false;
        }
        boolean crystalTotemRefill = explosives.activeKit() && !hands.onHotbar(ItemKinds.TOTEM) && hands.has(ItemKinds.TOTEM);
        cooldown("refill", crystalTotemRefill ? 14 : REFILL_COOLDOWN);
        start(new Refill(this));
        return true;
    }

    /** How long after the opponent's totem pops a {@link Technique#TOTEM_PUNISH} player stays all in. */
    private static final int POP_WINDOW = 100;
    private boolean targetHeldTotem;
    private int targetPoppedAt = -1000;

    /**
     * Watches for the opponent's totem popping, as a player sees it: the totem leaves its hand (or fresh totem
     * absorption + fire resistance appears on a hit if they double-handed / re-totemed immediately).
     */
    private void watchTotem(ServerPlayer target) {
        boolean holds = ItemKinds.TOTEM.test(target.getOffhandItem()) || ItemKinds.TOTEM.test(target.getMainHandItem());
        MobEffectInstance abs = target.getEffect(MobEffects.ABSORPTION);
        boolean freshTotemEffects = abs != null && abs.getAmplifier() >= 1 && abs.getDuration() >= 96
            && target.hasEffect(MobEffects.REGENERATION) && target.hasEffect(MobEffects.FIRE_RESISTANCE);
        if (targetHeldTotem && target.hurtTime > 0
            && ((!holds && target.hasEffect(MobEffects.ABSORPTION) && target.hasEffect(MobEffects.REGENERATION))
                || (freshTotemEffects && bot.tickCount - targetPoppedAt > 15))) {
            targetPoppedAt = bot.tickCount;
            Experiments.count(bot, "saw pop");
        }
        targetHeldTotem = holds;
    }

    /** True shortly after the opponent popped a totem (double-pop window for Crystal PvP). */
    boolean targetJustPopped() {
        return bot.tickCount - targetPoppedAt <= 35;
    }

    /** True when the opponent is visibly not holding a totem in either hand. */
    boolean targetUnhanded() {
        return target != null && !ItemKinds.TOTEM.test(target.getOffhandItem()) && !ItemKinds.TOTEM.test(target.getMainHandItem());
    }

    /** Their totem just popped ({@link Technique#TOTEM_PUNISH}): web them and stay on them before they recover. */
    boolean popWindow(Skill skill) {
        return skill.knows(Technique.TOTEM_PUNISH) && !Experiments.on(bot, "nopopx")
            && bot.tickCount - targetPoppedAt < POP_WINDOW;
    }

    /**
     * The target is eating or drinking: it walks at a fifth of its speed and can't block, so very good players rush
     * it instead of healing or refilling themselves (unless they're low). Also right after its totem pops.
     */
    private boolean punishing(Skill skill) {
        if (target != null && popWindow(skill) && bot.getHealth() > PUNISH_MIN_HEALTH && bot.distanceTo(target) < 10) {
            return true;
        }
        // Berserk rushes a healing opponent at any health and from further away.
        float minHealth = berserk() ? PUNISH_MIN_HEALTH / 2 : PUNISH_MIN_HEALTH;
        return target != null && skill.knows(Technique.PUNISH_HEALING) && target.isUsingItem() && !target.isBlocking()
            && bot.getHealth() > minHealth && bot.distanceTo(target) < (berserk() ? 16 : 10);
    }

    // --- targeting ---

    // A custom mode or zone resolver can observe the number and order of calls.
    private static final boolean EXACT_TARGETING = Boolean.getBoolean("carpetf.exactTargeting");
    static long ordinaryQueries;

    private boolean ordinarySearch(BotSettings settings) {
        if (!EXACT_TARGETING || !bot.level().getServer().isSameThread() || settings.target() != null
                || arena != null || bot.team() != null || Royale.running() || !Modes.unmanaged() || !Zones.unrestricted())
            return false;
        // A custom player can implement observable getters. Do not elide those calls.
        for (ServerPlayer player : bot.level().players()) {
            if (player.getClass() != ServerPlayer.class && player.getClass() != FakePlayer.class) return false;
        }
        return true;
    }

    /**
     * Keeps a target while it's valid and recently seen, and looks for a better one twice a second. A duel opponent
     * is never forgotten: the bot knows who it's fighting and goes after them wherever they run.
     */
    private void updateTarget(BotSettings settings) {
        ServerPlayer threat = bot.allianceThreat();
        if (threat != null && settings.target() == null && isValidTarget(threat)) {
            if (target != threat) {
                cancelAction();
                target = threat;
                lastSawTarget = bot.tickCount;
                survival.onNewTarget();
            }
            return;
        }
        // A squad focuses one target together.
        BotTeam team = bot.hasAlliance() ? bot.team() : null;
        if (team != null && settings.target() == null && team.focus != null && team.focus != target
            && isValidTarget(team.focus) && isEnemy(team.focus, settings) && team.focus.distanceToSqr(bot) < 40 * 40) {
            cancelAction();
            target = team.focus;
            lastSawTarget = bot.tickCount;
            survival.onNewTarget();
        }
        if (target != null) {
            if (!isValidTarget(target) || !isEnemy(target, settings)) {
                target = null;
            } else if (arena != null || settings.target() != null || bot.hasLineOfSight(target)) {
                lastSawTarget = bot.tickCount;
            } else if (bot.tickCount - lastSawTarget > (relentless() ? FORGET_TICKS * 4 : FORGET_TICKS)) {
                givenUp = target;
                givenUpUntil = bot.tickCount + GIVEN_UP_TICKS;
                target = null;
            }
        }
        if (--retargetIn <= 0 || target == null) {
            retargetIn = 10;
            ServerPlayer found = findTarget(settings);
            if (focusFire()) found = focus(settings, found);
            if (found != null && found != target) {
                target = found;
                lastSawTarget = bot.tickCount;
                survival.onNewTarget();
            }
        }
        if (team != null && target != null && (team.focus == null || !isValidTarget(team.focus))) {
            team.focus = target;
        }
    }

    private double closestThreat;
    private int closestThreatAt = -100;

    /**
     * How far the nearest enemy is: its target, or anyone else who could hit it (a second attacker in a 2v1). Good
     * players heal and refill only when nobody can punish it, not just the one they're looking at.
     */
    double closestThreat(ServerPlayer target) {
        double dist = bot.distanceTo(target);
        if (Experiments.on(bot, "noaware")) return dist;
        if (bot.tickCount - closestThreatAt >= 5) {
            closestThreatAt = bot.tickCount;
            closestThreat = Double.MAX_VALUE;
            BotSettings settings = bot.settings();
            boolean ordinary = ordinarySearch(settings);
            boolean canPruneDist = ordinary || (Modes.unmanaged() && Zones.unrestricted());
            PlayerGrid grid = PlayerGrid.forLevel(bot.level());
            if (grid == null) {
                for (ServerPlayer p : bot.level().players()) {
                    if (p == target || p == bot || p.distanceToSqr(bot) > 16 * 16) continue;
                    // distanceTo rounds each axis to float first. Comparing squared doubles would change this minimum.
                    boolean safePrune = canPruneDist && (p.getClass() == FakePlayer.class || p.getClass() == ServerPlayer.class);
                    double distance = safePrune ? bot.distanceTo(p) : 0;
                    if (safePrune && distance >= closestThreat) continue;
                    if (isValidTarget(p) && (isEnemy(p, settings) || (p instanceof FakePlayer other && other.currentTarget() == bot))) {
                        closestThreat = Math.min(closestThreat, safePrune ? distance : bot.distanceTo(p));
                    }
                }
            } else {
                ArrayList<ServerPlayer> humans = grid.humans();
                for (int i = 0, n = humans.size(); i < n; i++) {
                    ServerPlayer p = humans.get(i);
                    if (p == target || p == bot || p.distanceToSqr(bot) > 16 * 16) continue;
                    boolean safePrune = canPruneDist && p.getClass() == ServerPlayer.class;
                    double distance = safePrune ? bot.distanceTo(p) : 0;
                    if (safePrune && distance >= closestThreat) continue;
                    if (isValidTarget(p) && isEnemy(p, settings)) {
                        closestThreat = Math.min(closestThreat, safePrune ? distance : bot.distanceTo(p));
                    }
                }
                int minCx = Mth.floor(bot.getX() - 16.0) >> PlayerGrid.CELL_SHIFT;
                int maxCx = Mth.floor(bot.getX() + 16.0) >> PlayerGrid.CELL_SHIFT;
                int minCz = Mth.floor(bot.getZ() - 16.0) >> PlayerGrid.CELL_SHIFT;
                int maxCz = Mth.floor(bot.getZ() + 16.0) >> PlayerGrid.CELL_SHIFT;
                for (int cx = minCx; cx <= maxCx; cx++) {
                    for (int cz = minCz; cz <= maxCz; cz++) {
                        ArrayList<ServerPlayer> bucket = grid.cell(cx, cz);
                        if (bucket == null) continue;
                        for (int i = 0, n = bucket.size(); i < n; i++) {
                            ServerPlayer p = bucket.get(i);
                            if (p == target || p == bot || p.distanceToSqr(bot) > 16 * 16) continue;
                            double distance = canPruneDist ? bot.distanceTo(p) : 0;
                            if (canPruneDist && distance >= closestThreat) continue;
                            if (isValidTarget(p) && (isEnemy(p, settings) || (((FakePlayer) p).currentTarget() == bot))) {
                                closestThreat = Math.min(closestThreat, canPruneDist ? distance : bot.distanceTo(p));
                            }
                        }
                    }
                }
            }
        }
        return Math.min(dist, closestThreat);
    }

    /** Room for a whole golden apple: they're eating or webbed, or far enough that they can't close in during it. */
    boolean appleOpening(ServerPlayer target) {
        if (closestThreat(target) < bot.distanceTo(target) - 0.5) return false;
        if (target.isUsingItem() && !target.isBlocking()) return true;
        if (BotWorld.isWeb(bot.level(), target.blockPosition())) return true;
        return bot.distanceTo(target) > 9;
    }

    /** Nobody can punish a heal right now: the target's swing was just spent and it is out of reach, or it is busy. */
    boolean healOpening(ServerPlayer target) {
        if (closestThreat(target) < bot.distanceTo(target) - 0.5) return false;
        if (target.isUsingItem() && !target.isBlocking()) return true;
        if (BotWorld.isWeb(bot.level(), target.blockPosition())) return true;
        int sinceSwing = ((SwingTracker) target).carpetf$ticksSinceSwing();
        return sinceSwing < target.getCurrentItemAttackStrengthDelay() * 0.4f && bot.distanceTo(target) > 3.6;
    }

    /**
     * 1.1.6: a jump reset is armed when the hit lands (BotManager.hit), not when move() next notices its hurt timer:
     * move() doesn't run on ticks it eats, refills, steers a route or does an item trick, and those hits never got
     * their reset (only 23-49% of planned resets executed). Executed at the start of the next tick, whatever it does.
     */
    private int jrAt = -100;

    void onHit() {
        if (bot.settings().mode() == BotMode.IDLE && Modes.of(bot) != null) return;
        Skill skill = bot.skill();
        if (Experiments.on(bot, "nojr") || Experiments.on(bot, "oldjr") || random.nextFloat() >= skill.jumpReset) return;
        if (smartJumpReset(skill) && ticksUntilCharged() <= FALL_TICKS + 2) return;
        jrAt = bot.tickCount + Math.round(Math.abs((float) random.nextGaussian()) * skill.timingError);
        if (Telemetry.on()) Experiments.count(bot, "t jr planned");
    }

    private void jumpReset() {
        if (jrAt < 0 || bot.tickCount < jrAt) return;
        if (bot.tickCount <= jrAt + 1 && bot.onGround() && !bot.isUsingItem()) {
            bot.setJumping(true);
            if (Telemetry.on()) Experiments.count(bot, "t jr done");
        }
        if (bot.tickCount >= jrAt + 1) jrAt = -100;
    }

    /**
     * TEST ONLY arbitration log (1.1.6): which system last set the forward/back key this tick, and every time a later
     * system reversed it ("t arb A->B"). Overrides are allowed by order of authority (base < reads < sprint step <
     * lapse < tactical < scripted < line-up < hazard < safety); the log shows how often each happens.
     */
    private String zzaOwner = "";
    private float zzaSeen;

    private void mark(String who) {
        if (!Telemetry.on()) return;
        float now = bot.zza;
        if (!zzaOwner.isEmpty() && Math.signum(now) != Math.signum(zzaSeen)) {
            Experiments.count(bot, "t arb " + zzaOwner + "->" + who);
        }
        if (Math.signum(now) != Math.signum(zzaSeen) || zzaOwner.isEmpty()) zzaOwner = who;
        zzaSeen = now;
    }

    /** After avoidDanger: the safety layer's word is final; a pending jump reset is re-asserted (a hit reaction). */
    void finishInputs() {
        mark("safety");
        zzaOwner = "";
        if (jrAt >= 0 && bot.tickCount <= jrAt + 1 && bot.tickCount >= jrAt && bot.onGround() && !bot.isUsingItem() && !bot.isJumping()) {
            bot.setJumping(true);
            if (Telemetry.on()) Experiments.count(bot, "t arb jr reasserted");
        }
    }

    /** Hits taken in a row without landing one back, if the last was recent (being comboed). */
    int comboAgainst() {
        return bot.tickCount - lastHitTaken < 20 && lastHitTaken > lastHitLanded ? combo : 0;
    }

    /** Outnumbered fights: commit to one enemy instead of turning to whoever hit it last. */
    private boolean focusFire() {
        return Experiments.on(bot, "focus") || (bot.skill().knows(Technique.FOCUS_FIRE) && !Experiments.on(bot, "nofocus"));
    }

    /**
     * With several enemies close by, good players focus one: the weakest within reach, and the one they're already
     * hitting unless another is clearly closer to dying. Spreading hits over two healing opponents kills neither.
     */
    private @Nullable ServerPlayer focus(BotSettings settings, @Nullable ServerPlayer found) {
        if (settings.target() != null) return found;
        ServerPlayer weakest = null;
        float weakestHp = Float.MAX_VALUE;
        int near = 0;
        boolean ordinary = ordinarySearch(settings);
        PlayerGrid grid = PlayerGrid.forLevel(bot.level());
        if (grid == null) {
            for (ServerPlayer p : bot.level().players()) {
                if (ordinary && settings.mode() != BotMode.FFA && p instanceof FakePlayer) continue;
                if (p.distanceToSqr(bot) > 6 * 6 || !isValidTarget(p) || !isEnemy(p, settings)) continue;
                near++;
                float hp = p == target ? model.health() : 20f;
                if (hp < weakestHp) {
                    weakestHp = hp;
                    weakest = p;
                }
                // Only the current target can score below 20. Two enemies satisfy the crowd threshold.
                if (ordinary && near >= 2 && (target == null || weakest == target || model.health() >= 20f)) break;
            }
        } else {
            int weakestOrder = Integer.MAX_VALUE;
            java.util.List<ServerPlayer> all = bot.level().players();
            ArrayList<ServerPlayer> humans = grid.humans();
            for (int i = 0, n = humans.size(); i < n; i++) {
                ServerPlayer p = humans.get(i);
                if (p.distanceToSqr(bot) > 6 * 6 || !isValidTarget(p) || !isEnemy(p, settings)) continue;
                near++;
                float hp = p == target ? model.health() : 20f;
                int ord = PlayerGrid.orderOf(p, all);
                if (hp < weakestHp || (hp == weakestHp && ord < weakestOrder)) {
                    weakestHp = hp;
                    weakest = p;
                    weakestOrder = ord;
                }
            }
            if (!(ordinary && settings.mode() != BotMode.FFA)) {
                int minCx = Mth.floor(bot.getX() - 6.0) >> PlayerGrid.CELL_SHIFT;
                int maxCx = Mth.floor(bot.getX() + 6.0) >> PlayerGrid.CELL_SHIFT;
                int minCz = Mth.floor(bot.getZ() - 6.0) >> PlayerGrid.CELL_SHIFT;
                int maxCz = Mth.floor(bot.getZ() + 6.0) >> PlayerGrid.CELL_SHIFT;
                for (int cx = minCx; cx <= maxCx; cx++) {
                    for (int cz = minCz; cz <= maxCz; cz++) {
                        ArrayList<ServerPlayer> bucket = grid.cell(cx, cz);
                        if (bucket == null) continue;
                        for (int i = 0, n = bucket.size(); i < n; i++) {
                            ServerPlayer p = bucket.get(i);
                            if (p.distanceToSqr(bot) > 6 * 6 || !isValidTarget(p) || !isEnemy(p, settings)) continue;
                            near++;
                            float hp = p == target ? model.health() : 20f;
                            int ord = ((FakePlayer) p).gridOrder;
                            if (hp < weakestHp || (hp == weakestHp && ord < weakestOrder)) {
                                weakestHp = hp;
                                weakest = p;
                                weakestOrder = ord;
                            }
                        }
                    }
                }
            }
        }
        if (near < 2) return found;
        if (target != null && target.isAlive() && target.distanceToSqr(bot) <= 6 * 6 && isValidTarget(target)) {
            float current = model.health();
            // Keep hitting the one it's on unless another is a lot closer to dying.
            if (weakest == null || weakest == target || current <= weakestHp + 6) return target;
        }
        return weakest != null ? weakest : found;
    }

    private @Nullable ServerPlayer findTarget(BotSettings settings) {
        if (settings.target() != null) {
            ServerPlayer named = bot.level().getServer().getPlayerList().getPlayerByName(settings.target());
            return named != null && isValidTarget(named) ? named : null;
        }
        ServerPlayer chosen = Modes.pickTarget(bot);
        if (chosen != null && isValidTarget(chosen)) return chosen;
        // Hit back whoever just hit it, so free-for-alls don't turn into everyone chasing the closest player.
        if (bot.getLastHurtByMob() instanceof ServerPlayer attacker
            && bot.tickCount - bot.getLastHurtByMobTimestamp() < REVENGE_TICKS
            && isValidTarget(attacker) && isEnemy(attacker, settings)) {
            return attacker;
        }
        if (ordinarySearch(settings)) return findOrdinary(settings);
        if (arena != null) {
            return findNearestInArena(settings);
        }
        // In a Royale match the arena is much bigger than a normal 32-block search area, and a teammate's
        // fight is worth joining even without line of sight. Otherwise bots idle once everyone is far away.
        boolean royale = Royale.isInRoyale(bot);
        Set<ServerPlayer> threats = royale ? Royale.teamThreats(bot) : Set.of();
        ServerPlayer guaranteed = null;
        double bound = Double.POSITIVE_INFINITY;
        ArrayList<ServerPlayer> needsSight = null;
        for (ServerPlayer p : bot.level().players()) {
            if (p == bot) continue;
            double d = p.distanceToSqr(bot);
            double maxRange = royale ? Royale.searchRange(p) : searchRange(p);
            if (!(d < bound && d <= maxRange * maxRange)) continue;
            if (!isValidTarget(p) || !isEnemy(p, settings)) continue;
            double hear = p instanceof FakePlayer ? BOT_HEAR_RANGE : HEAR_RANGE;
            if ((d <= hear * hear && (p != givenUp || bot.tickCount > givenUpUntil)) || threats.contains(p)) {
                guaranteed = p;
                bound = d;
                if (bound == 0.0) break;
            } else {
                if (needsSight == null) needsSight = new ArrayList<>();
                needsSight.add(p);
            }
        }
        if (needsSight != null) {
            needsSight.sort(Comparator.comparingDouble(p -> p.distanceToSqr(bot)));
            for (int i = 0, n = needsSight.size(); i < n; i++) {
                ServerPlayer p = needsSight.get(i);
                if (p.distanceToSqr(bot) > bound) break;
                if (bot.hasLineOfSight(p)) return p;
            }
        }
        return guaranteed;
    }

    /** Exact nearest valid enemy in an arena without streaming/sorting all players (expanding-ring grid when >=32 players). */
    private @Nullable ServerPlayer findNearestInArena(BotSettings settings) {
        ServerPlayer best = null;
        double bestSq = Double.POSITIVE_INFINITY;
        PlayerGrid grid = PlayerGrid.forLevel(bot.level());
        if (grid == null) {
            for (ServerPlayer p : bot.level().players()) {
                if (p == bot) continue;
                double d = p.distanceToSqr(bot);
                if (d >= bestSq) continue;
                if (isValidTarget(p) && isEnemy(p, settings)) {
                    bestSq = d;
                    best = p;
                    if (bestSq == 0.0) break;
                }
            }
            return best;
        }
        int bestOrder = Integer.MAX_VALUE;
        java.util.List<ServerPlayer> all = bot.level().players();
        ArrayList<ServerPlayer> humans = grid.humans();
        for (int i = 0, n = humans.size(); i < n; i++) {
            ServerPlayer p = humans.get(i);
            if (p == bot) continue;
            double d = p.distanceToSqr(bot);
            if (d > bestSq) continue;
            if (d == bestSq) {
                int ord = PlayerGrid.orderOf(p, all);
                if (ord >= bestOrder) continue;
                if (isValidTarget(p) && isEnemy(p, settings)) {
                    bestSq = d;
                    best = p;
                    bestOrder = ord;
                }
            } else if (isValidTarget(p) && isEnemy(p, settings)) {
                bestSq = d;
                best = p;
                bestOrder = PlayerGrid.orderOf(p, all);
            }
        }
        int botCx = Mth.floor(bot.getX()) >> PlayerGrid.CELL_SHIFT;
        int botCz = Mth.floor(bot.getZ()) >> PlayerGrid.CELL_SHIFT;
        int maxRing = grid.maxRingFrom(botCx, botCz);
        int gMinCx = grid.minCx();
        int gMaxCx = grid.maxCx();
        int gMinCz = grid.minCz();
        int gMaxCz = grid.maxCz();
        for (int ring = 0; ring <= maxRing; ring++) {
            if (ring >= 1 && best != null) {
                double minDist = (ring - 1) * 16.0;
                if (bestSq < minDist * minDist) {
                    break;
                }
            }
            if (ring == 0) {
                ArrayList<ServerPlayer> bucket = grid.cell(botCx, botCz);
                if (bucket != null) {
                    for (int i = 0, n = bucket.size(); i < n; i++) {
                        ServerPlayer p = bucket.get(i);
                        if (p == bot) continue;
                        double d = p.distanceToSqr(bot);
                        if (d > bestSq) continue;
                        int ord = ((FakePlayer) p).gridOrder;
                        if (d == bestSq && ord >= bestOrder) continue;
                        if (isValidTarget(p) && isEnemy(p, settings)) {
                            bestSq = d;
                            best = p;
                            bestOrder = ord;
                        }
                    }
                }
                continue;
            }
            int x0 = botCx - ring;
            int x1 = botCx + ring;
            int z0 = botCz - ring;
            int z1 = botCz + ring;
            int cxStart = Math.max(x0, gMinCx);
            int cxEnd = Math.min(x1, gMaxCx);
            int czStart = Math.max(z0 + 1, gMinCz);
            int czEnd = Math.min(z1 - 1, gMaxCz);
            // Top and bottom rows of the Chebyshev ring
            if (z0 >= gMinCz && z0 <= gMaxCz) {
                for (int cx = cxStart; cx <= cxEnd; cx++) {
                    ArrayList<ServerPlayer> bucket = grid.cell(cx, z0);
                    if (bucket == null) continue;
                    for (int i = 0, n = bucket.size(); i < n; i++) {
                        ServerPlayer p = bucket.get(i);
                        if (p == bot) continue;
                        double d = p.distanceToSqr(bot);
                        if (d > bestSq) continue;
                        int ord = ((FakePlayer) p).gridOrder;
                        if (d == bestSq && ord >= bestOrder) continue;
                        if (isValidTarget(p) && isEnemy(p, settings)) {
                            bestSq = d;
                            best = p;
                            bestOrder = ord;
                        }
                    }
                }
            }
            if (z1 >= gMinCz && z1 <= gMaxCz) {
                for (int cx = cxStart; cx <= cxEnd; cx++) {
                    ArrayList<ServerPlayer> bucket = grid.cell(cx, z1);
                    if (bucket == null) continue;
                    for (int i = 0, n = bucket.size(); i < n; i++) {
                        ServerPlayer p = bucket.get(i);
                        if (p == bot) continue;
                        double d = p.distanceToSqr(bot);
                        if (d > bestSq) continue;
                        int ord = ((FakePlayer) p).gridOrder;
                        if (d == bestSq && ord >= bestOrder) continue;
                        if (isValidTarget(p) && isEnemy(p, settings)) {
                            bestSq = d;
                            best = p;
                            bestOrder = ord;
                        }
                    }
                }
            }
            // Left and right columns (excluding corners already checked)
            if (x0 >= gMinCx && x0 <= gMaxCx) {
                for (int cz = czStart; cz <= czEnd; cz++) {
                    ArrayList<ServerPlayer> bucket = grid.cell(x0, cz);
                    if (bucket == null) continue;
                    for (int i = 0, n = bucket.size(); i < n; i++) {
                        ServerPlayer p = bucket.get(i);
                        if (p == bot) continue;
                        double d = p.distanceToSqr(bot);
                        if (d > bestSq) continue;
                        int ord = ((FakePlayer) p).gridOrder;
                        if (d == bestSq && ord >= bestOrder) continue;
                        if (isValidTarget(p) && isEnemy(p, settings)) {
                            bestSq = d;
                            best = p;
                            bestOrder = ord;
                        }
                    }
                }
            }
            if (x1 >= gMinCx && x1 <= gMaxCx) {
                for (int cz = czStart; cz <= czEnd; cz++) {
                    ArrayList<ServerPlayer> bucket = grid.cell(x1, cz);
                    if (bucket == null) continue;
                    for (int i = 0, n = bucket.size(); i < n; i++) {
                        ServerPlayer p = bucket.get(i);
                        if (p == bot) continue;
                        double d = p.distanceToSqr(bot);
                        if (d > bestSq) continue;
                        int ord = ((FakePlayer) p).gridOrder;
                        if (d == bestSq && ord >= bestOrder) continue;
                        if (isValidTarget(p) && isEnemy(p, settings)) {
                            bestSq = d;
                            best = p;
                            bestOrder = ord;
                        }
                    }
                }
            }
        }
        return best;
    }

    /** A guaranteed audible candidate bounds the remaining search. Never raycast in encounter order. */
    private @Nullable ServerPlayer findOrdinary(BotSettings settings) {
        ordinaryQueries++;
        boolean humansOnly = settings.mode() != BotMode.FFA;
        ServerPlayer heard = null;
        double bound = Double.POSITIVE_INFINITY;
        ArrayList<ServerPlayer> needsSight = null;
        for (ServerPlayer p : bot.level().players()) {
            if (p == bot || (humansOnly && p instanceof FakePlayer)) continue;
            double distance = p.distanceToSqr(bot);
            if (!(distance < bound && distance <= Mth.square(searchRange(p)))) continue;
            if (!isValidTarget(p) || !isEnemy(p, settings)) continue;
            if (distance <= Mth.square(p instanceof FakePlayer ? BOT_HEAR_RANGE : HEAR_RANGE)
                    && (p != givenUp || bot.tickCount > givenUpUntil)) {
                heard = p;
                bound = distance;
                if (bound == 0) break;
            } else {
                if (needsSight == null) needsSight = new ArrayList<>();
                needsSight.add(p);
            }
        }
        if (needsSight != null) {
            // A tie already in this stable list preceded the winner. Later ties were pruned above.
            needsSight.sort(Comparator.comparingDouble(p -> p.distanceToSqr(bot)));
            for (ServerPlayer p : needsSight) {
                if (p.distanceToSqr(bot) > bound) break;
                if (bot.hasLineOfSight(p)) return p;
            }
        }
        return heard;
    }

    private static double searchRange(ServerPlayer p) {
        return p instanceof FakePlayer ? BOT_SEARCH_RANGE : SEARCH_RANGE;
    }

    private boolean isValidTarget(ServerPlayer p) {
        // Cheap checks first: with hundreds of fighters this runs for every pair (1.1.8 profile).
        if (p == bot || !p.isAlive() || p.isRemoved() || p.level() != bot.level() || p.isCreative() || p.isSpectator()
            || bot.alliedWith(p) || carpetf.spectate.Ghosts.is(p) || !Royale.mayTarget(bot, p) || !Modes.mayTarget(bot, p)) {
            return false;
        }
        String named = bot.settings().target();
        if (named != null && p.getGameProfile().name().equalsIgnoreCase(named)) {
            return true;
        }
        // Someone past its zone's border (the edge of the spawn or an arena) can't be reached: walking at them only
        // pins the bot against the border. Hit them if they're in reach across it, otherwise forget them.
        if (!carpetf.zone.Zones.canReach(bot, p.position(), 0) && p.distanceToSqr(bot) > 3.5 * 3.5) {
            return false;
        }
        if (arena != null) {
            return arena.contains(p.position());
        }
        double search = Royale.isInRoyale(bot) ? Royale.searchRange(p) : searchRange(p) * 1.5;
        return p.distanceToSqr(bot) <= search * search;
    }

    /** A mode's own sides first; then with a named target only that player; otherwise real players, plus other bots in FFA mode. */
    private boolean isEnemy(ServerPlayer p, BotSettings settings) {
        Boolean mode = Modes.isEnemy(bot, p);
        if (mode != null) return mode;
        if (settings.target() != null) {
            return p.getGameProfile().name().equalsIgnoreCase(settings.target());
        }
        return !(p instanceof FakePlayer) || settings.mode() == BotMode.FFA;
    }

    // --- moving ---

    /** Sprints at a spot, turning toward it at its mouse speed and jumping over anything in the way. */
    private int lastBlockedTick = -2;

    /** Ticks walkTo has made no progress, and where it stood last tick. */
    private int walkStuck;
    private Vec3 walkLastPos = Vec3.ZERO;
    private @Nullable MineBlock walkDig;

    void walkTo(Vec3 spot) {
        walkTo(spot, true);
    }

    /** @param dig whether it may mine its way when boxed in */
    void walkTo(Vec3 spot, boolean dig) {
        Skill skill = bot.skill();
        boolean wet = bot.isInWater() || bot.isInLava();
        Vec3 now = bot.position();
        double moved = now.subtract(walkLastPos).horizontalDistance();
        walkLastPos = now;
        walkStuck = (bot.horizontalCollision || moved < STUCK_SPEED) && now.distanceToSqr(spot) > 4 ? walkStuck + 1 : 0;

        // Already digging its way out: keep at it (callers like the border retreat cancel normal actions every tick).
        if (walkDig != null) {
            if (walkDig.tick()) {
                bot.zza = 0;
                return;
            }
            walkDig = null;
            walkStuck = 0;
        }
        // Boxed in (a wall, a hole, a pillar it stands behind) for a while: dig through toward the spot, like a player
        // would when the border is coming. Worse players take a little longer to notice.
        if (dig && walkStuck >= 8 + skill.reactionTicks * 3 && !wet && bot.onGround()) {
            BlockPos wall = tactics.digTowards(spot);
            if (wall != null) {
                walkDig = new MineBlock(this, wall);
                walkStuck = 0;
                walkDig.tick();
                bot.zza = 0;
                return;
            }
        }
        aim.turnTo(hands.yawTo(spot), 0, skill);
        if (!wet && groundRoute.steer(spot, bot.horizontalCollision || walkStuck >= 4 || lastBlockedTick == bot.tickCount - 1)) {
            return;
        }
        bot.zza = 1f;
        if (wet) {
            // Swim at the surface (no sprint-diving) and hold jump: at the shore that climbs out onto the bank.
            bot.setSprinting(false);
            bot.setJumping(true);
            return;
        }
        bot.setSprinting(true);
        bot.setJumping(bot.onGround() && (bot.horizontalCollision || walkStuck >= 2
            || (bot.position().distanceToSqr(spot) > 36 && random.nextFloat() < 0.32f)));
    }

    /** For the tests. */
    String busyWith() {
        return (action == null ? "" : action.getClass().getSimpleName() + " ") + (walkDig == null ? "" : "digging ") + "walkStuck " + walkStuck
            + (lastBlockedTick >= bot.tickCount - 2 ? " held back by danger" : "") + " keys " + bot.zza + "/" + bot.xxa + (bot.isUsingItem() ? " using " + bot.getUseItem().getItem() : "") + " | " + roam;
    }

    /** Until then it accepts falls that hurt but leave it healthy: the only way off a cliff or a pillar. */
    private int boldUntil = -1;

    void bold(int ticks) {
        boldUntil = bot.tickCount + ticks;
    }

    /** Falls it walks into: harmless ones, or when {@link #bold} up to a third of its health. */
    private int acceptedDrop() {
        return bot.tickCount < boldUntil && (target == null || bot.distanceTo(target) > FAR_AWAY) ? MAX_SAFE_DROP + (int) Math.max(0, Math.min(8, bot.getHealth() - 10)) : MAX_SAFE_DROP;
    }

    /** Mining its way somewhere, which takes a while without a pickaxe. */
    boolean digging() {
        return walkDig != null;
    }

    /** Stuck on top of something with no way down: mines the block under its feet. @return true if it started */
    boolean digDown() {
        BlockPos under = bot.blockPosition().below();
        boolean onTop = false;
        for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            for (int far = 1; far <= 3; far++) onTop |= dropAt(bot.blockPosition().relative(side, far));
        }
        if (!onTop) return false;
        if (!tactics.mayDig(under) || BotWorld.isDangerous(bot.level(), under.below()) || BotWorld.isDangerous(bot.level(), under.below(2))) return false;
        walkDig = new MineBlock(this, under);
        walkStuck = 0;
        walkDig.tick();
        bot.zza = 0;
        return true;
    }

    /** Backs away from the target while strafing, e.g. while eating or potting. */
    void backOff() {
        bot.zza = -1f;
        bot.setSprinting(false);
        if (target != null) {
            strafe(bot.skill(), bot.distanceTo(target));
        }
    }

    void move(ServerPlayer target, Skill skill) {
        observe(target);
        double dist = bot.distanceTo(target);
        // A target behind a wall isn't in reach: walk at it, so the bot notices it's stuck and digs through.
        boolean inReach = bot.isWithinEntityInteractionRange(target, 0) && bot.hasLineOfSight(target);

        Personality traits = traits();
        boolean underPressure = bot.getLastHurtByMob() == target
            && bot.tickCount - bot.getLastHurtByMobTimestamp() < REVENGE_TICKS;
        // A stance's spacing is already in its skill. Pressing closer than the edge of reach loses trades (tested: a
        // berserk boss glued to its opponent lost 12-28 with a sword), so berserk pressure is chasing, not crowding.
        double spacing = bot.stance() == Stance.BALANCED ? skill.spacing - 0.09 * traits.aggression() : skill.spacing;
        if (bot.getHealth() < bot.getMaxHealth() * 0.65) spacing += 0.18 * traits.defense();
        // They hold a cobweb: stay out of their placing reach until its own swing is ready to punish the attempt.
        if (skill.knows(Technique.WEB_READ) && !Experiments.on(bot, "nowebread") && ItemKinds.COBWEB.test(target.getMainHandItem())
            && ticksUntilCharged() > 2 && BotWorld.touchingWeb(bot) == null) {
            spacing = Math.max(spacing, 4.3);
        }
        if (bot.tickCount < pressUntil) {
            bot.zza = 1f;
        } else if (bot.tickCount < sTapUntil) {
            // S-tap: let go of W and step back while the target flies, so it can't trade a hit back.
            bot.zza = -1f;
        } else if (!inReach || dist > spacing + 0.3) {
            bot.zza = underPressure || relentless() ? 1f : Math.min(1f, 0.85f + 0.05f * traits.aggression() - 0.07f * traits.chill());
        } else if (dist < spacing - 0.8) {
            // Better players keep the fight at the edge of their reach; worse ones walk into their opponent.
            bot.zza = fortress() ? -1f : -0.5f;
        }
        mark("base");
        if (Experiments.on(bot, "rush") || Experiments.on(bot, "back")) {
            readSpacing(target, skill, dist);
        }
        // They just pulled the axe (against its shield, usually): their charge is gone and an axe recharges slowly.
        if (skill.knows(Technique.AXE_BAIT) && !Experiments.on(bot, "noaxebait") && ItemKinds.isAxe(target.getMainHandItem())
            && bot.tickCount - targetSwappedAt < 12 && ticksUntilCharged() <= 3 && bot.tickCount >= sTapUntil) {
            bot.zza = 1f;
        }
        // Whiff punish: they just swung at air, so their weapon is empty for a moment. With its own charged, step in now.
        if (skill.knows(Technique.WHIFF_PUNISH) && !Experiments.on(bot, "nowhiff") && model.ticksSinceWhiff() <= 8
            && ticksUntilCharged() <= 1 && bot.tickCount >= sTapUntil && dist < 5) {
            bot.zza = 1f;
            mark("whiffpunish");
            Experiments.count(bot, "whiff punish");
            DebugLog.note(bot, "whiff punish: they swung at air");
        }
        // In reach with the swing about to be ready: step into it, so it lands as a sprint hit (full knockback).
        if (skill.knows(Technique.SPRINT_HITS) && !Experiments.on(bot, "nosprinthit") && inReach && !critWanted && bot.zza <= 0 && bot.tickCount >= sTapUntil
            && ticksUntilCharged() <= 2) {
            bot.zza = 1f;
            mark("sprinthit");
        }
        // In a lapse it just walks at them, no strafing, no spacing.
        if (lapsing()) {
            bot.zza = 1f;
            strafeDir = 0;
            strafeTicks = Math.max(strafeTicks, 2);
            mark("lapse");
        }
        // The tactical objective shapes movement (1.1.5); scripted test styles below still override it.
        if (TacticalLayer.enabled(bot) && !lapsing() && !Experiments.on(bot, "notacticmove")) {
            tactical.move(target, skill, dist);
            if (traced) trace("tactic " + tactical.describe());
            if (Telemetry.on()) mark("tactic:" + tactical.objective().name().toLowerCase(java.util.Locale.ROOT));
        }
        // TEST ONLY scripted styles: a rusher always presses in; a jitter strafer flips direction every few ticks.
        if (Experiments.on(bot, "rusher")) {
            bot.zza = 1f;
            sTapUntil = 0;
        }
        if (Experiments.on(bot, "jitter") && dist < 6 && bot.tickCount % (3 + random.nextInt(4)) == 0) {
            strafeDir = random.nextBoolean() ? 1f : -1f;
            strafeTicks = 6;
        }
        // TEST ONLY scripted style: a kiter backs off whenever its own swing isn't ready, and only comes in to hit.
        if (Experiments.on(bot, "kite") && ticksUntilCharged() > 2 && dist < 4.5) {
            bot.zza = -1f;
        }
        // Variants (1.1.6): irregular retreat (not every swing, varying distance, a random wait before coming back),
        // retreat while strafing, and a fake retreat that turns and attacks as the chaser commits.
        if (Experiments.on(bot, "kite2")) {
            if (bot.tickCount >= kiteUntil && ticksUntilCharged() > 2 && dist < 3.5 + random.nextFloat() * 2 && random.nextFloat() < 0.15f) {
                kiteUntil = bot.tickCount + 6 + random.nextInt(14);
            }
            if (bot.tickCount < kiteUntil) bot.zza = -1f;
        }
        if (Experiments.on(bot, "kitestrafe") && ticksUntilCharged() > 2 && dist < 4.5) {
            bot.zza = -1f;
            if (strafeDir == 0) strafeDir = random.nextBoolean() ? 1f : -1f;
        }
        if (Experiments.on(bot, "fakekite")) {
            if (ticksUntilCharged() > 4 && dist < 4.5) bot.zza = -1f;
            else if (ticksUntilCharged() <= 1 && dist < 4.5) bot.zza = 1f;
        }
        mark("scripted");
        strafe(skill, dist);
        if (trained(skill, Technique.INTERCEPT) && !Experiments.on(bot, "noentry")) {
            tactical.intercept(skill, dist, inReach);
        }
        lineUp(target, skill, dist);
        mark("lineup");
        hazardPositioning(target, skill, dist);
        mark("hazard");
        // Vanilla stops the sprint on each hit; re-sprinting (a W-tap) gives the next hit full knockback.
        bot.setSprinting(bot.zza > 0 && !sprintBroken);
        Vec3 now = bot.position();
        double moved = now.subtract(lastPos).horizontalDistance();
        lastPos = now;
        stuckTicks = bot.zza > 0 && !inReach && (bot.horizontalCollision || moved < STUCK_SPEED) ? stuckTicks + 1 : 0;

        // Jump reset: jumping the moment it gets hit cancels part of the knockback. Being late wastes it.
        boolean justHit = bot.hurtTime > lastHurtTime;
        lastHurtTime = bot.hurtTime;
        // Good players change strafe direction when they get hit, so the follow-up combo has to re-track them.
        if (justHit && skill.knows(Technique.READ_AIM) && random.nextFloat() < skill.strafeSkill) {
            strafeTicks = 0;
        }
        // Combo breaking: hit again before it could answer, it strafes out of their crosshair line instead of
        // eating the next one in a straight line.
        if (justHit) {
            combo = bot.tickCount - lastHitTaken < 30 && lastHitTaken > lastHitLanded ? combo + 1 : 1;
            lastHitTaken = bot.tickCount;
        }
        if (justHit && combo >= 2 && comboBreaker(skill)) {
            float away = awayFromCrosshair(target);
            if (away != 0) {
                strafeDir = away;
                strafeTicks = 10;
            }
        }
        // A jump reset leaves it in the air, unable to sprint-hit back. Worth it only when its own swing isn't
        // coming back in time anyway.
        boolean jrWorth = !smartJumpReset(skill) || ticksUntilCharged() > FALL_TICKS + 2;
        if (justHit && jrWorth && random.nextFloat() < skill.jumpReset && !Experiments.on(bot, "nojr") && Experiments.on(bot, "oldjr")) {
            jumpAt = bot.tickCount + Math.round(Math.abs((float) random.nextGaussian()) * skill.timingError);
            if (Telemetry.on()) Experiments.count(bot, "t jr planned");
        }
        if (bot.tickCount == jumpAt && bot.onGround()) {
            bot.setJumping(true);
            if (Telemetry.on()) Experiments.count(bot, "t jr done");
        }
        // Sprint-jumping is the fastest way to close a gap.
        if (!inReach && dist > 5 && bot.isSprinting() && bot.onGround()) {
            if (trained(skill, Technique.COUNTER_ENTRY) && !Experiments.on(bot, "noentrycrit")
                && dist <= 8.5 && ticksUntilCharged() <= FALL_TICKS && canCrit() && !target.isBlocking()) {
                // A closing runner covers another ~1.5 blocks while we rise. Set up a descending first hit.
                double approach = tactical.closingSpeed(skill);
                double contact = (dist - bot.entityInteractionRange() - target.getBbWidth() / 2) / Math.max(0.1, 0.33 + approach);
                if (contact >= FALL_TICKS && contact <= 11) {
                    bot.setJumping(true);
                    critPlanned = true;
                    Experiments.count(bot, "entry crit");
                }
            } else if (random.nextFloat() < 0.25f + skill.strafeSkill * 0.15f) {
                bot.setJumping(true);
            }
        }
        if (bot.horizontalCollision && bot.onGround()) {
            bot.setJumping(true);
        }
        if (bot.isInWater() || bot.isInLava()) {
            bot.setJumping(true);
        }
    }

    private @Nullable ServerPlayer second;
    private int secondCheckedAt = -100;

    private boolean linesUp() {
        return Experiments.on(bot, "lineup") || (bot.skill().knows(Technique.LINE_UP) && !Experiments.on(bot, "nolineup"));
    }

    /**
     * Outnumbered: circles to the far side of its target from the next enemy, so that one is stuck behind the target
     * (out of reach, or blocked) instead of hitting it from the side or the back. How good players survive 2v1s.
     */
    private void lineUp(ServerPlayer target, Skill skill, double dist) {
        if (!linesUp() || dist > 7) return;
        if (bot.tickCount - secondCheckedAt >= 5) {
            secondCheckedAt = bot.tickCount;
            second = secondEnemy(target);
        }
        if (second == null || !second.isAlive()) return;
        Vec3 fromSecond = target.position().subtract(second.position()).multiply(1, 0, 1);
        if (fromSecond.lengthSqr() < 1.0E-4) return;
        // Where it wants to stand: beyond the target, on the line from the second enemy through it.
        Vec3 spot = target.position().add(fromSecond.normalize().scale(Math.max(2.5, dist)));
        Vec3 want = spot.subtract(bot.position()).multiply(1, 0, 1);
        if (want.lengthSqr() < 0.5) return;
        float yaw = bot.getYRot() * Mth.DEG_TO_RAD;
        Vec3 left = new Vec3(Mth.cos(yaw), 0, Mth.sin(yaw));
        double side = left.dot(want.normalize());
        if (Math.abs(side) > 0.2) {
            bot.xxa = side > 0 ? 1f : -1f;
            strafeDir = bot.xxa;
            strafeTicks = Math.max(strafeTicks, 4);
        }
        // The second one is right on it: don't walk backwards into it.
        if (second.distanceToSqr(bot) < 3.5 * 3.5 && bot.zza < 0) {
            Vec3 toSecond = second.position().subtract(bot.position()).multiply(1, 0, 1);
            Vec3 forward = new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw));
            if (toSecond.lengthSqr() > 1.0E-4 && forward.dot(toSecond.normalize()) < -0.3) bot.zza = 0;
        }
    }

    /** How far around a bot it looks for lava and drops: a sprint hit carries a player about this far. */
    private static final int HAZARD_RADIUS = 4;
    private static final double[] HAZARD_COS = new double[16];
    private static final double[] HAZARD_SIN = new double[16];
    static {
        for (int i = 0; i < 16; i++) {
            double angle = i * Math.PI / 8.0;
            HAZARD_COS[i] = Math.cos(angle);
            HAZARD_SIN[i] = Math.sin(angle);
        }
    }
    private @Nullable Vec3 ownHazard;
    private @Nullable Vec3 targetHazard;
    private int hazardsCheckedAt = -100;

    /**
     * Where the nearest lava or deadly drop lies, as a flat vector from {@code from} (shorter = closer), or null. A
     * player sees the edge of the island; this looks along 16 directions out to {@link #HAZARD_RADIUS} blocks.
     */
    private @Nullable Vec3 hazardNear(Vec3 from) {
        Level level = bot.level();
        int most = acceptedDrop() + 1;
        int bestDir = -1;
        int bestD = HAZARD_RADIUS + 1;
        BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();
        net.minecraft.world.level.chunk.LevelChunk cachedChunk = null;
        int cachedCx = Integer.MIN_VALUE;
        int cachedCz = Integer.MIN_VALUE;
        int baseY = Mth.floor(from.y);

        for (int i = 0; i < 16; i++) {
            double cos = HAZARD_COS[i];
            double sin = HAZARD_SIN[i];
            for (int d = 1; d <= HAZARD_RADIUS; d++) {
                if (d >= bestD) break;
                int bx = Mth.floor(from.x + cos * d);
                int bz = Mth.floor(from.z + sin * d);
                int cx = bx >> 4;
                int cz = bz >> 4;
                if (cx != cachedCx || cz != cachedCz) {
                    cachedChunk = level.getChunk(cx, cz);
                    cachedCx = cx;
                    cachedCz = cz;
                }
                mpos.set(bx, baseY, bz);
                net.minecraft.world.level.block.state.BlockState stateAt = cachedChunk.getBlockState(mpos);
                if (BotWorld.isDangerousState(stateAt)) {
                    bestDir = i;
                    bestD = d;
                    break;
                }
                boolean blocked = !stateAt.isAir() && !stateAt.getCollisionShape(level, mpos).isEmpty();
                mpos.set(bx, baseY - 1, bz);
                net.minecraft.world.level.block.state.BlockState stateBelow = cachedChunk.getBlockState(mpos);
                if (BotWorld.isDangerousState(stateBelow)) {
                    bestDir = i;
                    bestD = d;
                    break;
                }
                if (!blocked) {
                    boolean drop = true;
                    if (!stateBelow.getFluidState().isEmpty()
                        || (!stateBelow.isAir() && !stateBelow.getCollisionShape(level, mpos).isEmpty())) {
                        drop = false;
                    } else {
                        for (int down = 2; down <= most; down++) {
                            mpos.set(bx, baseY - down, bz);
                            net.minecraft.world.level.block.state.BlockState st = cachedChunk.getBlockState(mpos);
                            if (BotWorld.isDangerousState(st)) {
                                drop = true;
                                break;
                            }
                            if (!st.getFluidState().isEmpty()
                                || (!st.isAir() && !st.getCollisionShape(level, mpos).isEmpty())) {
                                drop = false;
                                break;
                            }
                        }
                    }
                    if (drop) {
                        bestDir = i;
                        bestD = d;
                        break;
                    }
                } else {
                    break;
                }
            }
        }
        return bestDir < 0 ? null : new Vec3(HAZARD_COS[bestDir] * bestD, 0, HAZARD_SIN[bestDir] * bestD);
    }

    /**
     * Keeps the lava or the drop behind the opponent rather than itself ({@link Technique#HAZARD_SENSE},
     * {@link Technique#HAZARD_PUSH}): with one behind it, it won't step back and strafes away from it; with one behind
     * the target, it circles to the far side, so its hits knock the target toward it.
     */
    private void hazardPositioning(ServerPlayer target, Skill skill, double dist) {
        if (!skill.knows(Technique.HAZARD_SENSE) || Experiments.on(bot, "nohazard") || dist > 8) return;
        if (bot.tickCount - hazardsCheckedAt >= 5) {
            hazardsCheckedAt = bot.tickCount;
            ownHazard = hazardNear(bot.position());
            targetHazard = skill.knows(Technique.HAZARD_PUSH) && Experiments.on(bot, "push") ? hazardNear(target.position()) : null;
        }
        Vec3 away = bot.position().subtract(target.position()).multiply(1, 0, 1);
        if (away.lengthSqr() < 1.0E-4) return;
        away = away.normalize();
        float yaw = bot.getYRot() * Mth.DEG_TO_RAD;
        Vec3 left = new Vec3(Mth.cos(yaw), 0, Mth.sin(yaw));
        if (ownHazard != null) {
            Vec3 h = ownHazard.normalize();
            // Behind it (where their hits push it) or to one side: never back toward it, and slide away from it.
            if (h.dot(away) > -0.2) {
                if (bot.zza < 0) bot.zza = 0;
                if (h.dot(away) > 0.3 && bot.zza == 0 && bot.tickCount >= sTapUntil) bot.zza = 0.6f;
                float side = left.dot(h) > 0 ? -1f : 1f;
                if (Math.abs(left.dot(h)) > 0.15 || bot.xxa == 0) bot.xxa = side;
                if (strafeDir == -side) strafeDir = side;
                return;
            }
        }
        if (targetHazard != null) {
            // Wanted: standing on the far side of the target from the hazard, looking at it across the target.
            Vec3 want = target.position().subtract(targetHazard.normalize().scale(Math.max(dist, 2))).subtract(bot.position()).multiply(1, 0, 1);
            if (targetHazard.normalize().dot(away) > -0.9 && want.lengthSqr() > 0.25) {
                bot.xxa = left.dot(want) > 0 ? 1f : -1f;
            }
        }
    }

    /** Circle-strafes part of the time; good players switch direction more often, so they are harder to track. */
    void strafe(Skill skill, double dist) {
        if (dist >= 6 || Experiments.on(bot, "nostrafe")) {
            return;
        }
        if (--strafeTicks <= 0) {
            strafeDir = random.nextFloat() >= skill.strafeSkill ? 0f : random.nextBoolean() ? 1f : -1f;
            if (strafeDir != 0 && skill.knows(Technique.READ_AIM) && target != null) {
                float away = awayFromCrosshair(target);
                // Good players usually read it; the better they are, the less often they get it wrong.
                if (away != 0 && random.nextFloat() < 0.5f + 0.5f * skill.strafeSkill) {
                    strafeDir = away;
                }
            }
            strafeTicks = 8 + random.nextInt(Math.round(40 - 25 * skill.strafeSkill));
        }
        // Counter-strafe: flip direction just before its own swing is back, so their crosshair is trailing the wrong
        // way when the hit lands (and they whiff the answer).
        if (counterStrafe(skill) && !counterStrafed && target != null && ticksUntilCharged() <= 2 && dist < 4.5) {
            counterStrafed = true;
            strafeDir = strafeDir == 0 ? (random.nextBoolean() ? 1f : -1f) : -strafeDir;
            strafeTicks = 6 + random.nextInt(6);
        }
        bot.xxa = strafeDir;
    }

    private boolean counterStrafed;

    private boolean counterStrafe(Skill skill) {
        return Experiments.on(bot, "cstrafe") || (skill.knows(Technique.COUNTER_STRAFE) && !Experiments.on(bot, "nocstrafe"));
    }

    /**
     * Which way to strafe (1 left, -1 right, 0 no idea) to get further from where the target's crosshair points: a
     * player trailing your strafe has to keep flicking after you.
     */
    private float awayFromCrosshair(ServerPlayer target) {
        Vec3 look = target.getLookAngle().multiply(1, 0, 1);
        Vec3 toBot = bot.position().subtract(target.position()).multiply(1, 0, 1);
        if (look.lengthSqr() < 1.0E-4 || toBot.lengthSqr() < 1.0E-4) {
            return 0;
        }
        look = look.normalize();
        // The part of the bot's offset that sticks out sideways from their aim line.
        Vec3 off = toBot.subtract(look.scale(toBot.dot(look)));
        if (off.lengthSqr() < 0.0025) {
            return 0;
        }
        // Where pressing "left" (xxa = 1) moves the bot, the same way vanilla turns the keys into motion.
        float yaw = bot.getYRot() * Mth.DEG_TO_RAD;
        Vec3 left = new Vec3(Mth.cos(yaw), 0, Mth.sin(yaw));
        return left.dot(off) >= 0 ? 1f : -1f;
    }

    /**
     * Stops instead of walking into lava or fire, or off a drop that would hurt (unless there's water to land
     * in), whatever the bot was doing. Runs after every tick's inputs; knockback can still send it over.
     */
    void avoidDanger() {
        carpetf.zone.Zone zone = arena == null ? carpetf.zone.Zones.of(bot) : null;
        if (zone != null && (zone.level() != bot.level() || zone.isStorm())) zone = null;
        if ((arena != null || zone != null) && bot.settings().mode() != BotMode.IDLE) {
            // An arena's movement area, or the zone it is held in (a duel arena, the spawn): it eases away from the
            // edge instead of running into the border and standing there.
            Vec3 center = arena != null ? arena.center() : zone.center();
            double half = arena != null ? arena.movementHalfWidth() : Math.min(zone.half(), zone.borderHalf());
            double dx = bot.getX() - center.x;
            double dz = bot.getZ() - center.z;
            double yaw = Math.toRadians(bot.getYRot());
            double sin = Math.sin(yaw), cos = Math.cos(yaw);
            double x = bot.xxa * cos - bot.zza * sin;
            double z = bot.zza * cos + bot.xxa * sin;
            if (Math.abs(dx) > half - 3 || Math.abs(dz) > half - 3) {
                x = steerInward(x, dx, half);
                z = steerInward(z, dz, half);
                bot.zza = (float) (z * cos - x * sin);
                bot.xxa = (float) (x * cos + z * sin);
                if (bot.horizontalCollision && bot.onGround()) bot.setJumping(true);
            }
        }
        if (!bot.onGround() || (bot.zza == 0 && bot.xxa == 0)) {
            return;
        }
        // The direction the movement keys push, the same way vanilla turns them into motion.
        float yaw = bot.getYRot() * Mth.DEG_TO_RAD;
        float sin = Mth.sin(yaw);
        float cos = Mth.cos(yaw);
        Vec3 move = new Vec3(bot.xxa * cos - bot.zza * sin, 0, bot.zza * cos + bot.xxa * sin).normalize();
        // Freezing at the edge leaves it standing there to be knocked in: drop just the part of the input that leads
        // into the hazard, keeping the rest.
        if (dangerAt(move, STOP_DISTANCE) && bot.skill().knows(Technique.HAZARD_SENSE) && !Experiments.on(bot, "nohazard")
            && bot.zza != 0 && bot.xxa != 0) {
            Vec3 forwardOnly = new Vec3(-bot.zza * sin, 0, bot.zza * cos).normalize();
            Vec3 sideOnly = new Vec3(bot.xxa * cos, 0, bot.xxa * sin).normalize();
            if (!dangerAt(forwardOnly, STOP_DISTANCE) && !dangerAt(forwardOnly, JUMP_DISTANCE)) {
                bot.xxa = 0;
                return;
            }
            if (!dangerAt(sideOnly, STOP_DISTANCE) && !dangerAt(sideOnly, JUMP_DISTANCE)) {
                bot.zza = 0;
                bot.setSprinting(false);
                return;
            }
        }
        if (dangerAt(move, STOP_DISTANCE)) {
            lastBlockedTick = bot.tickCount;
            bot.zza = 0;
            bot.xxa = 0;
            bot.setSprinting(false);
            bot.setJumping(false);
        } else if (dangerAt(move, JUMP_DISTANCE)) {
            // A sprint-jump or crit hop this close would carry it over the edge.
            bot.setSprinting(false);
            bot.setJumping(false);
        }
    }

    private static double steerInward(double input, double offset, double half) {
        double weight = Mth.clamp((Math.abs(offset) - half + 3) / 2.5, 0, 1);
        return input * (1 - weight) - Math.signum(offset) * weight;
    }

    private boolean dangerAt(Vec3 direction, double distance) {
        BlockPos pos = BlockPos.containing(bot.position().add(direction.scale(distance)));
        return BotWorld.isDangerous(bot.level(), pos) || dropAt(pos);
    }

    /** True if stepping into {@code pos} means falling more than {@link #MAX_SAFE_DROP} blocks onto something hard. */
    private boolean dropAt(BlockPos pos) {
        Level level = bot.level();
        if (BotWorld.blocksMovement(level, pos)) {
            return false;
        }
        for (int down = 1, most = acceptedDrop() + 1; down <= most; down++) {
            BlockPos below = pos.below(down);
            if (BotWorld.isDangerous(level, below)) {
                return true;
            }
            if (!level.getFluidState(below).isEmpty() || BotWorld.blocksMovement(level, below)) {
                return false;
            }
        }
        return true;
    }

    // --- attacking ---

    private void melee(ServerPlayer target, Skill skill) {
        observe(target);
        boolean armed = hands.hold(weaponFor(target, skill));
        boolean ready = armed && bot.getAttackStrengthScale(0.5f) >= swingThreshold(skill);
        if (survival.shieldBlock(target, skill, ready && inAttackRange(target))) {
            return;
        }
        if (armed) {
            attack(target, skill);
        }
    }

    /** Notes the target's hotbar switches, which everyone can see. Runs once a tick at most. */
    private void observe(ServerPlayer target) {
        if (observedAt == bot.tickCount) return;
        observedAt = bot.tickCount;
        net.minecraft.world.item.Item held = target.getMainHandItem().getItem();
        if (held != targetItem) {
            targetItem = held;
            targetSwappedAt = bot.tickCount;
        }
    }

    /** Ticks since the target last swung or switched items, whichever was later: its weapon charges from there. */
    private int targetSinceReset(ServerPlayer target) {
        return Math.min(((SwingTracker) target).carpetf$ticksSinceSwing(), bot.tickCount - targetSwappedAt);
    }

    /** Ticks a shield has to stay up before {@link Technique#BAIT_PROOF} swaps to the axe (5 of them are warm-up). */
    private static final int BAIT_TICKS = 9;

    /** The axe against a raised shield (T4+), else the sword. */
    private Predicate<ItemStack> weaponFor(ServerPlayer target, Skill skill) {
        // SHIELD_READ: it has seen them raise the shield after every hit, so the axe comes out before the shield does.
        if (skill.knows(Technique.SHIELD_READ) && !Experiments.on(bot, "noshieldread") && model.shieldsAfterHit() > 0.6f
            && bot.tickCount - lastHitLanded < 12 && ItemKinds.isShield(target.getOffhandItem()) && hands.onHotbar(ItemKinds::isAxe)
            && !target.getCooldowns().isOnCooldown(target.getOffhandItem())) {
            if (!hands.holding(ItemKinds::isAxe)) {
                Experiments.count(bot, "shield read");
                DebugLog.note(bot, "shield read: they shield after hits, axe ready");
            }
            return ItemKinds::isAxe;
        }
        if (skill.knows(Technique.AXE_VS_SHIELD) && target.isBlocking() && hands.onHotbar(ItemKinds::isAxe)) {
            // A short raise is a bait: swapping throws the sword's charge away and the shield is down again by the time
            // the axe is out. Keep a charged sword until the shield has stayed up; an uncharged one costs nothing.
            boolean bait = skill.knows(Technique.BAIT_PROOF) && !Experiments.on(bot, "nobait")
                && hands.holding(ItemKinds::isSword) && target.getTicksUsingItem() < BAIT_TICKS
                && bot.getAttackStrengthScale(0.5f) > 0.6f;
            if (!bait) {
                if (!hands.holding(ItemKinds::isAxe)) Experiments.count(bot, "axe vs shield");
                return ItemKinds::isAxe;
            }
        }
        // On the ground a mace hits slower and weaker than a sword; only average players swing it anyway.
        if (bot.settings().tier() == Tier.T4 && hands.onHotbar(ItemKinds.MACE)) return ItemKinds.MACE;
        // Axe PvP is fought with the axe: it breaks shields on every swing. Sword mirrors stall behind shields (tested:
        // T2 axe-first beats T2 sword-first 32-8 in the axe kit, with no draws).
        if (bot.settings().kit().name().equals("axe") && !Experiments.on(bot, "swordmain") && hands.onHotbar(ItemKinds::isAxe)) {
            return ItemKinds::isAxe;
        }
        if (explosives.shouldDoubleHand(target, skill)) {
            return ItemKinds.TOTEM;
        }
        return hands.onHotbar(ItemKinds::isSword) ? ItemKinds::isSword : ItemKinds::isAxe;
    }

    private boolean inAttackRange(ServerPlayer target) {
        return bot.isWithinEntityInteractionRange(target, 0);
    }

    private float swingThreshold(Skill skill) {
        if (!trained(skill, Technique.TEMPO_HIT) || Experiments.on(bot, "notempo")) return nextCharge;
        var seen = perception.seen(skill.reactionTicks);
        return tempoThreshold(nextCharge, seen, perception.theirChargeIn(skill.reactionTicks));
    }

    static float tempoThreshold(float normal, Perception.@Nullable Seen seen, int recovery) {
        if (seen == null || seen.webbed() || seen.eating() || seen.blocking() || recovery > 3) return normal;
        // 11.5 / 12.5 on a sword, one tick ahead of the usual full-charge swing.
        return Math.min(0.91f, normal);
    }

    /**
     * Clicks like a player: only once the crosshair is on (or, for worse players, near) the target, at a charge
     * that varies per swing. A click with the crosshair off the hitbox whiffs and wastes the cooldown. Crits come
     * from jumping: worse players hop once the cooldown is back and hit on the way down; better ones jump early so
     * the crit lands the moment it's back.
     */
    private void attack(ServerPlayer target, Skill skill) {
        boolean inReach = inAttackRange(target) && bot.hasLineOfSight(target);
        inReachTicks = inReach ? inReachTicks + 1 : 0;
        boolean crit = critPlanned;
        if (skill.knows(Technique.SMART_CRIT) && !Experiments.on(bot, "critall")) {
            crit = (critPlanned && critPays(target)) || critMixUp;
        }
        if (Experiments.on(bot, "nocrit")) {
            crit = false;
        }
        // A webbed target can't be knocked away anyway, so every hit might as well crit.
        if (skill.knows(Technique.WEB_COMBO) && BotWorld.isWeb(bot.level(), target.blockPosition())) {
            crit = true;
        }
        // Drifting out of reach before it could fall: hit now rather than wait for a crit that never comes. Worse
        // players also just hit back whenever they're hit; the best wait for the free crit on the way down instead
        // (tested: waiting wins 36-14 at boss level, 52-28 at T2, and makes no difference at T3).
        boolean justHit = bot.hurtTime > 0 && bot.hurtTime > bot.hurtDuration - TRADE_WINDOW;
        boolean trade = skill.knows(Technique.TRADE_BACK) && !Experiments.on(bot, "notrade")
            && ((justHit && !skill.knows(Technique.SMART_CRIT)) || slipping(target));
        if (trade) {
            crit = false;
        }
        // Hit-select: they just hit it, and its own swing is back. Answer at once with a sprint hit: it takes less of
        // their knockback and the combo changes hands, instead of waiting in the air for a crit that gets punished.
        if (justHit && bot.getAttackStrengthScale(0.5f) >= 0.9f && hitSelect(skill)) {
            crit = false;
        }
        // Crit-deflect: they are jumping in for a crit and are about to land it. A sprint hit now knocks them out of it.
        if (!target.onGround() && target.getDeltaMovement().y < 0.1 && bot.distanceTo(target) < 3.6
            && bot.getAttackStrengthScale(0.5f) >= 0.9f && critDeflect(skill)) {
            crit = false;
        }
        // Hit-crystal setup: use a sprint hit (maximum Knockback I launch) rather than a stationary crit.
        if (explosives.wantsKnockbackSetup(target, skill)) {
            crit = false;
        }
        critWanted = crit;
        float charge = bot.getAttackStrengthScale(0.5f);
        if (crit && skill.knows(Technique.PRE_JUMP_CRIT) && bot.onGround() && canCrit()
            && bot.distanceTo(target) <= bot.entityInteractionRange() + 1.0) {
            float untilCharged = (nextCharge - charge) * bot.getCurrentItemAttackStrengthDelay();
            if (untilCharged > 0 && untilCharged <= FALL_TICKS + preJumpError) {
                bot.setJumping(true);
            }
        }
        // Reaction time is for surprises: an approach it watched coming, it clicks on (almost) as it enters reach.
        // Progressive (1.1.5): beginners anticipate an approach too, just less (2 ticks instead of 3).
        int anticipation = skill.mastery >= 0.25f ? ANTICIPATION : ANTICIPATION - 1;
        boolean firstHit = skill.knows(Technique.FIRST_HIT) && !Experiments.on(bot, "nofirst")
            && !(Experiments.on(bot, "oldfirst") && skill.level < 0.75f);
        int delay = firstHit ? Math.max(0, skill.reactionTicks - anticipation) : skill.reactionTicks;
        // Late on this swing: one more tick in reach before the click (see Skill#lateChance).
        // Worse players misjudge reach and click a little too early: the swing whiffs and the charge is gone.
        if (!inReach && misjudgedReach && bot.distanceTo(target) <= bot.entityInteractionRange() + skill.reachMisjudge
            && bot.getAttackStrengthScale(0.5f) >= nextCharge && bot.hasLineOfSight(target)) {
            Experiments.count(bot, "reach misjudged");
            Telemetry.swing(bot, false, false, false, false);
            bot.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
            bot.resetAttackStrengthTicker();
            planNextSwing(skill);
            return;
        }
        if (!inReach || inReachTicks < delay || (lateSwing && inReachTicks < 2)) {
            return;
        }
        boolean onTarget = aim.onTarget(target, bot.entityInteractionRange());
        if (!onTarget && angleTo(target) > skill.missWindow) {
            return;
        }
        // Breaking a shield doesn't need a charged axe: any blocked axe hit disables it.
        boolean shieldBreak = skill.knows(Technique.SHIELD_BREAK) && target.isBlocking() && hands.holding(ItemKinds::isAxe);
        if (charge < swingThreshold(skill) && !shieldBreak) {
            readySince = -1;
            return;
        }
        if (readySince < 0) readySince = bot.tickCount;
        if (lateSwing && !shieldBreak && bot.tickCount - readySince < 1) {
            return;
        }
        // A sword hit into a raised shield does nothing and spends the charge: hold it for when the shield drops.
        if (target.isBlocking() && !shieldBreak && skill.knows(Technique.BAIT_PROOF) && !Experiments.on(bot, "nobait")
            && hands.holding(ItemKinds::isSword)) {
            return;
        }
        if (crit && onTarget && canCrit() && !shieldBreak) {
            if (bot.onGround()) {
                // Pre-jumpers who end up on the ground with a full charge just hit; others hop and wait.
                if (!skill.knows(Technique.PRE_JUMP_CRIT)) {
                    bot.setJumping(true);
                    return;
                }
            } else if (bot.getDeltaMovement().y >= 0 || bot.fallDistance <= 0) {
                return;
            } else {
                // Vanilla crits require not sprinting.
                bot.setSprinting(false);
            }
        }
        lowerShield();
        if (!onTarget) Telemetry.swing(bot, false, false, false, false);
        if (onTarget) {
            mace.beforeGroundHit(target, skill);
            boolean critted = !bot.onGround() && bot.fallDistance > 0 && !bot.isSprinting();
            Telemetry.swing(bot, true, critted, bot.isSprinting(), lastHitLanded > lastHitTaken);
            if (engaged && lastHitTaken < engageStart && lastHitLanded < engageStart && Telemetry.on()) {
                Experiments.count(bot, "t opened exchange");
            }
            bot.attack(target);
            lastHitLanded = bot.tickCount;
            explosives.onMeleeHit(target);
            if (engaged) {
                hitsThisExchange++;
                runFor = lastHitTaken < lastHitLanded - 1 && runFor > 0 ? runFor + 1 : 1;
                if (runFor == 3 && Telemetry.on()) Experiments.count(bot, "t combo (3+ unanswered)");
            }
            afterHit(skill, critted);
            // The shield is down for 5 s: stay on them (no S-tap) and crit as soon as the sword is back and charged.
            if (shieldBreak && skill.knows(Technique.DISABLE_FOLLOW_UP) && !Experiments.on(bot, "nofollow")) {
                sTapUntil = 0;
                pressUntil = bot.tickCount + 4;
                critPlanned = true;
            }
        }
        bot.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
        bot.resetAttackStrengthTicker();
        planNextSwing(skill);
    }

    private boolean canCrit() {
        return !bot.isInWater() && !bot.onClimbable() && !bot.isPassenger();
    }

    /**
     * Cooldown spacing: whoever swings first with a charged weapon wins the exchange. With its own swing ready and
     * theirs not, it closes in at once; with theirs ready and its own not, it holds just outside their reach so they
     * have to come to it (and whiff, or eat the counter). How well it reads their rhythm depends on its timing error.
     */
    private void readSpacing(ServerPlayer target, Skill skill, double dist) {
        if (bot.tickCount < sTapUntil || target.isUsingItem()) {
            return;
        }
        float mine = Math.max(0, ticksUntilCharged());
        int sinceSwing = ((SwingTracker) target).carpetf$ticksSinceSwing();
        float theirs = Math.max(0, target.getCurrentItemAttackStrengthDelay() * 0.92f - sinceSwing)
            + (float) random.nextGaussian() * skill.timingError;
        // Feet-to-feet distance at which they can just reach it, plus a step they could take this tick.
        double theirReach = target.entityInteractionRange() + 0.3 + 0.35;
        boolean spacing = false;
        if (mine <= 1 && theirs > 3 && (spacing || Experiments.on(bot, "rush"))) {
            bot.zza = 1f;
        } else if (theirs <= 1 && mine > 2 && dist < theirReach + 0.4 && (spacing || Experiments.on(bot, "back"))) {
            bot.zza = -1f;
        }
    }

    /** Ticks until the held weapon reaches the charge the next swing waits for. */
    float ticksUntilCharged() {
        return (nextCharge - bot.getAttackStrengthScale(0.5f)) * bot.getCurrentItemAttackStrengthDelay();
    }

    /**
     * True when a jump crit can't be punished: the target can't answer it with a sprint hit, or doesn't need to be
     * kept at bay. Everything here is visible to a player: webs, a raised or cooling-down shield, eating, where
     * they look, whether they're in the air, and their swing rhythm.
     */
    private boolean critPays(ServerPlayer target) {
        if (BotWorld.isWeb(bot.level(), target.blockPosition())) return true;
        // Eating or drinking: slowed to a crawl and can't swing.
        if (target.isUsingItem() && !target.isBlocking()) return true;
        // Shield just disabled: the follow-up crit can't be blocked.
        ItemStack offhand = target.getOffhandItem();
        if (ItemKinds.isShield(offhand) && target.getCooldowns().isOnCooldown(offhand)) return true;
        // Already falling (knocked up by their hit): a free crit, no jump needed.
        if (!bot.onGround() && bot.getDeltaMovement().y < 0) return true;
        // Pinned against a wall: their knockback has nowhere to go, so the crit chain can't be escaped.
        if (bot.skill().knows(Technique.WALL_COMBO) && !Experiments.on(bot, "nowall") && webPlay.pinned(target)) return true;
        // In the air themselves: no sprint hit to knock it out of the jump.
        if (!target.onGround()) return true;
        if (bot.distanceTo(target) < (Experiments.on(bot, "pb3") ? 3.0 : Experiments.on(bot, "pb26") ? 2.6 : POINT_BLANK)) return true;
        // Looking away, or their weapon visibly isn't charged: nothing is coming back in time.
        Vec3 toBot = bot.getEyePosition().subtract(target.getEyePosition()).normalize();
        if (target.getLookAngle().dot(toBot) < 0.7) return true;
        int sinceSwing = bot.skill().knows(Technique.AXE_BAIT) && !Experiments.on(bot, "noaxebait")
            ? targetSinceReset(target) : ((SwingTracker) target).carpetf$ticksSinceSwing();
        return sinceSwing < target.getCurrentItemAttackStrengthDelay() * 0.6f;
    }

    /** Rising, and the target will be out of reach before it starts to fall: a crit would never come. */
    private boolean slipping(ServerPlayer target) {
        double vy = bot.getDeltaMovement().y;
        if (bot.onGround() || vy < 0) {
            return false;
        }
        int ticks = Math.min(10, (int) Math.ceil(vy / 0.08) + 1);
        Vec3 mine = bot.getDeltaMovement().multiply(1, 0, 1);
        Vec3 theirs = target.position().subtract(target.xo, target.yo, target.zo).multiply(1, 0, 1);
        Vec3 eye = bot.getEyePosition().add(mine.subtract(theirs).scale(ticks));
        double reach = bot.entityInteractionRange();
        return target.getBoundingBox().distanceToSqr(eye) > reach * reach;
    }

    /** W-tap (re-sprint for full knockback next hit) or S-tap (step back out of reach), as its tier allows. */
    private void afterHit(Skill skill, boolean critted) {
        if (critted && Experiments.on(bot, "nokbcrit")) {
            pressUntil = bot.tickCount + 6;
            sprintBroken = true;
            return;
        }
        sprintBroken = random.nextFloat() >= skill.sprintReset && !Experiments.on(bot, "wtapall");
        // Even relentless players S-tap: it keeps the combo spacing (tested: no S-taps loses 19-41 at T0, 23-37 at T2).
        // With the tactical layer, backing off is its call (SPACE): an S-tap after every hit fought it (1.1.5 ablation:
        // T2 without S-taps beat T2 with them 17-7).
        boolean layerSpaces = TacticalLayer.enabled(bot) && !Experiments.on(bot, "stapalways");
        if (skill.knows(Technique.S_TAP) && random.nextFloat() < skill.sTap && !Experiments.on(bot, "nostap")
            && (!layerSpaces || tactical.objective() == TacticalLayer.Objective.SPACE)) {
            sTapUntil = bot.tickCount + (skill.perfect() ? 3 : 2 + random.nextInt(3));
        }
    }

    private void planNextSwing(Skill skill) {
        counterStrafed = false;
        float late = skill.lateChance;
        if (trained(skill, Technique.TEMPO_HIT)) late *= skill.trained(Technique.INTERCEPT) ? 0.18f : 0.4f;
        lateSwing = !skill.perfect() && !Experiments.on(bot, "nolate") && (random.nextFloat() < late || lapsing());
        misjudgedReach = skill.reachMisjudge > 0 && !Experiments.on(bot, "nomisjudge") && random.nextFloat() < skill.reachMisjudgeChance;
        readySince = -1;
        nextCharge = Mth.clamp(skill.chargeTarget + (float) random.nextGaussian() * skill.chargeSpread, 0.3f, 1f);
        if (Experiments.on(bot, "charge90")) nextCharge = Math.min(nextCharge, 0.9f);
        // TEST ONLY scripted style: a spam-clicker (any charge, never waits for a crit).
        if (Experiments.on(bot, "spam")) nextCharge = 0.3f + random.nextFloat() * 0.25f;
        critPlanned = random.nextFloat() < skill.critChance && !Experiments.on(bot, "spam");
        critMixUp = skill.knows(Technique.SMART_CRIT) && !skill.perfect() && random.nextFloat() < 0.1f * (1 - skill.critChance);
        preJumpError = Math.round((float) random.nextGaussian() * skill.timingError);
    }

    float angleTo(ServerPlayer target) {
        Vec3 toTarget = target.position().add(0, target.getBbHeight() * 0.5, 0).subtract(bot.getEyePosition()).normalize();
        double dot = bot.getLookAngle().dot(toTarget);
        return (float) (Math.acos(Mth.clamp(dot, -1, 1)) * Mth.RAD_TO_DEG);
    }

    /** A raised shield has to come down before the bot can hit. */
    private void lowerShield() {
        if (bot.isUsingItem()) {
            bot.stopUsingItem();
        }
    }
}
