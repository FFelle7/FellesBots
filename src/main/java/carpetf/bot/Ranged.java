package carpetf.bot;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import static carpetf.bot.ItemKinds.PEARL;
import static carpetf.bot.ItemKinds.WIND_CHARGE;

/** Fighting from a distance and closing gaps: wind charges and ender pearls (T4+). */
final class Ranged {
    private static final double WIND_MIN_DIST = 4;
    private static final double WIND_MAX_DIST = 12;
    private static final double PEARL_MIN_DIST = 16;
    private static final double RELENTLESS_PEARL_DIST = 7;
    private static final double PEARL_MAX_DIST = 48;
    private static final double PEARL_SPEED = 1.5;
    private static final double PEARL_GRAVITY = 0.03;

    private final BotBrain brain;
    private final FakePlayer bot;

    Ranged(BotBrain brain) {
        this.brain = brain;
        this.bot = brain.bot;
    }

    boolean attack(ServerPlayer target, Skill skill) {
        double dist = bot.distanceTo(target);
        return (!Experiments.on(brain.bot, "nopearl") && pearl(target, skill, dist))
            || (!Experiments.on(brain.bot, "nowind") && windCharge(target, skill, dist));
    }

    /**
     * Throws an ender pearl at a far-away target it can see. The arc is worked out like a player would by eye:
     * worse players throw where the target is (and off by their aim error), better ones lead where it's going.
     */
    private boolean pearl(ServerPlayer target, Skill skill, double dist) {
        // Relentless bots pearl from much closer, and straight up onto towers and ledges.
        // Crystal PvP T2+ also pearls onto retreating/healing opponents to maintain crystal pressure.
        boolean relentless = brain.relentless();
        boolean crystalChase = brain.explosives().activeKit() && skill.knows(Technique.CHAIN_CRYSTAL)
            && (brain.targetJustPopped() || (target.isUsingItem() && !target.isBlocking()) || dist >= 9.5);
        boolean above = (relentless || crystalChase) && target.getY() - bot.getY() >= 3 && dist >= 4;
        double minDist = above ? 4
            : crystalChase ? (skill.knows(Technique.COUNTER_CRYSTAL) ? 7 : 8.5)
            : relentless ? RELENTLESS_PEARL_DIST : PEARL_MIN_DIST;
        if (!skill.knows(Technique.PEARL_CHASE) || dist < minDist || dist > PEARL_MAX_DIST || !brain.ready("pearl")
            || !bot.onGround() || !bot.hasLineOfSight(target) || !brain.hands.ready(PEARL)) {
            return false;
        }

        brain.cooldown("pearl", skill.cooldown(relentless || crystalChase ? 60 : 120));
        brain.start(UseItem.throwToward(brain, PEARL, 30, () -> {
            if (brain.target() != target || !target.isAlive() || !bot.hasLineOfSight(target)
                || bot.distanceTo(target) < minDist || bot.distanceTo(target) > PEARL_MAX_DIST) {
                return null;
            }
            Vec3 at = target.position();
            double flat = Math.sqrt(Math.pow(at.x - bot.getX(), 2) + Math.pow(at.z - bot.getZ(), 2));
            Float pitch = BotHands.launchPitch(flat, at.y - bot.getEyeY(), PEARL_SPEED, PEARL_GRAVITY);
            return pitch == null ? null : new float[] {brain.hands.yawTo(at), pitch};
        }, 1.5f));
        return true;
    }

    // Reserve charges for a rush that threatens the bot while it needs breathing room.
    private boolean needsKnockback(ServerPlayer target, Skill skill, double dist) {
        if (brain.target() != target || !target.isAlive() || !target.onGround() || dist < WIND_MIN_DIST || dist > WIND_MAX_DIST
            || !bot.hasLineOfSight(target) || (bot.getHealth() > skill.healBelow && bot.hurtTime == 0)) {
            return false;
        }
        Vec3 towardBot = bot.position().subtract(target.position()).multiply(1, 0, 1).normalize();
        Vec3 step = new Vec3(target.getX() - target.xo, 0, target.getZ() - target.zo);
        return step.horizontalDistanceSqr() < 1 && step.dot(towardBot) > 0.09;
    }

    /** Non-mace wind tricks share one budget, in addition to the actual stack's vanilla cooldown. */
    static boolean windReady(BotBrain brain) {
        if (!brain.ready("wind") || Experiments.on(brain.bot, "nowind")) return false;
        int slot = brain.hands.findHotbar(WIND_CHARGE);
        return slot >= 0 && !brain.bot.getCooldowns().isOnCooldown(brain.bot.getInventory().getItem(slot));
    }

    static int windDelay(Skill skill) {
        return Math.max(120, skill.cooldown(160));
    }

    static void reserveWind(BotBrain brain, Skill skill) {
        brain.cooldown("wind", windDelay(skill));
    }

    /** Interrupts a closing opponent so the bot has time to recover. */
    private boolean windCharge(ServerPlayer target, Skill skill, double dist) {
        if (!skill.knows(Technique.WIND_CHARGE) || !brain.ready("wind") || !needsKnockback(target, skill, dist)
            || !brain.hands.ready(WIND_CHARGE) || !windReady(brain)) {
            return false;
        }
        float yawError = jitter(skill);
        float pitchError = jitter(skill);
        reserveWind(brain, skill);
        brain.start(UseItem.throwToward(brain, WIND_CHARGE, 15, () -> {
            if (!needsKnockback(target, skill, bot.distanceTo(target))) {
                return null;
            }
            Vec3 body = target.position().add(0, target.getBbHeight() * 0.5, 0);
            return new float[] {brain.hands.yawTo(body) + yawError, brain.hands.pitchTo(body) + pitchError};
        }, 3f));
        return true;
    }

    private float jitter(Skill skill) {
        return (brain.random.nextFloat() - 0.5f) * skill.aimError;
    }
}
