package carpetf.bot;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The bot's mouse. Every head movement goes through here, at a speed its tier allows: there are no instant snaps,
 * not to a target, not to the ground to throw a potion, not to a block to place a web. Bots react to where the
 * target was a moment ago (good players lead it), turn with a limited mouse speed that eases in like a flick, and
 * their crosshair wanders a little. Against a target that strafes hard the crosshair trails behind and swings miss,
 * the way they do for real players.
 */
final class Aim {
    /** How quickly crosshair wander drifts back to the target (per tick). */
    private static final float WANDER_DECAY = 0.85f;
    /** Turns the wander's random steps into a steady spread of about {@link Skill#aimError} degrees. */
    private static final float WANDER_STEP = 0.4f;
    /** A target that moved this far (squared) since the last look, e.g. a pearl, gets a fresh flick. */
    private static final double TELEPORT_DIST_SQR = 64;
    /** A turn counts as done once the crosshair is this close, in degrees. */
    private static final float SETTLED = 1.5f;
    /** The tail of a flick never crawls slower than this share of the max mouse speed. */
    private static final float MIN_STEP = 0.3f;

    private final FakePlayer bot;
    private final BotHands hands;
    private final RandomSource random;
    private @Nullable LivingEntity target;
    /** Where the bot thinks the target is, trailing its real position. */
    private Vec3 seen = Vec3.ZERO;
    private Vec3 lastActual = Vec3.ZERO;
    private Vec3 velocity = Vec3.ZERO;
    private float wanderYaw;
    private float wanderPitch;

    Aim(FakePlayer bot, BotHands hands, RandomSource random) {
        this.bot = bot;
        this.hands = hands;
        this.random = random;
    }

    /** Moves the crosshair one tick closer to the target's upper body. */
    void track(LivingEntity target, Skill skill) {
        Vec3 actual = target.position().add(0, target.getBbHeight() * 0.75, 0);
        if (target != this.target || seen.distanceToSqr(actual) > TELEPORT_DIST_SQR) {
            this.target = target;
            seen = actual;
            velocity = Vec3.ZERO;
        } else {
            velocity = actual.subtract(lastActual);
            seen = seen.add(actual.subtract(seen).scale(skill.trackRate));
        }
        lastActual = actual;
        // Perception lags behind a moving target by about this many ticks; good players lead to make up for it.
        double lag = (1 - skill.trackRate) / Math.max(0.05, skill.trackRate);
        Vec3 aimPoint = seen.add(velocity.multiply(1, 0, 1).scale(skill.predict * lag));
        if (bot.brain().trained(skill, Technique.EDGE_AIM) && !Experiments.on(bot, "noedge")) {
            Vec3 eye = bot.getEyePosition();
            double reach = bot.entityInteractionRange();
            double distance = eye.distanceToSqr(aimPoint);
            if (distance > (reach - 0.2) * (reach - 0.2) && distance < (reach + 1) * (reach + 1)) {
                aimPoint = edgePoint(eye, aimPoint, target.getBbWidth(), target.getBbHeight());
            }
        }
        wander(skill);
        turnTo(hands.yawTo(aimPoint) + wanderYaw, hands.pitchTo(aimPoint) + wanderPitch, skill);
    }

    /** Closest interior point of the tracked box, with small margins for drift. onTarget still tests the real ray. */
    static Vec3 edgePoint(Vec3 eye, Vec3 point, double width, double height) {
        double half = width * 0.42;
        return new Vec3(Mth.clamp(eye.x, point.x - half, point.x + half),
            Mth.clamp(eye.y, point.y - height * 0.66, point.y + height * 0.20),
            Mth.clamp(eye.z, point.z - half, point.z + half));
    }

    /** Turns one tick toward a point. @return true once the crosshair is on it */
    boolean lookAt(Vec3 point, Skill skill) {
        return turnTo(hands.yawTo(point), hands.pitchTo(point), skill);
    }

    /**
     * Turns one tick toward a direction, at the tier's mouse speed. @return true once the crosshair is within a
     * degree or two of it
     */
    boolean turnTo(float yaw, float pitch, Skill skill) {
        float dYaw = Mth.wrapDegrees(yaw - bot.getYRot());
        float dPitch = Mth.clamp(pitch, -90f, 90f) - bot.getXRot();
        float stepYaw = step(dYaw, skill);
        float stepPitch = step(dPitch, skill);
        hands.setRotation(bot.getYRot() + stepYaw, bot.getXRot() + stepPitch);
        return Math.abs(dYaw - stepYaw) <= SETTLED && Math.abs(dPitch - stepPitch) <= SETTLED;
    }

    /** Looking at its own feet, e.g. to throw a potion or pour water. */
    boolean lookDown(Skill skill) {
        return turnTo(bot.getYRot(), 90f, skill);
    }

    /**
     * True if the crosshair is on the target's hitbox within {@code reach}, i.e. a click would hit. Like a real
     * client's crosshair it stops at the first block outline in the way, so nobody hits through a cobweb.
     */
    boolean onTarget(Entity target, double reach) {
        Vec3 eye = bot.getEyePosition();
        if (target.getBoundingBox().contains(eye)) {
            return true;
        }
        Vec3 end = eye.add(bot.getLookAngle().scale(reach));
        Vec3 hit = target.getBoundingBox().clip(eye, end).orElse(null);
        if (hit == null) {
            return false;
        }
        BlockHitResult block = bot.level().clip(new ClipContext(eye, hit, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, bot));
        return block.getType() == HitResult.Type.MISS || block.getLocation().distanceToSqr(eye) >= hit.distanceToSqr(eye) - 1.0E-4;
    }

    /** How fast the target was last seen moving, in blocks per tick. */
    Vec3 targetVelocity() {
        return velocity;
    }

    private void wander(Skill skill) {
        wanderYaw = wanderYaw * WANDER_DECAY + (float) random.nextGaussian() * skill.aimError * WANDER_STEP;
        wanderPitch = wanderPitch * WANDER_DECAY + (float) random.nextGaussian() * skill.aimError * WANDER_STEP * 0.6f;
    }

    /** One tick of mouse movement: eases in like a flick, capped at the tier's max speed. */
    private static float step(float diff, Skill skill) {
        float wanted = Math.max(Math.abs(diff) * skill.turnGain, Math.min(Math.abs(diff), skill.maxTurn * MIN_STEP));
        return Math.copySign(Math.min(wanted, skill.maxTurn), diff);
    }
}
