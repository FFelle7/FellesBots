package carpetf.bot;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * What the bot has seen of its opponent, a reaction time ago (1.1.5). Every tick it records what any player could see
 * of the target (where it is and how it moves, how long since it swung, whether it eats, blocks, is webbed or in the
 * air) into a short ring buffer; decisions read the entry {@code reactionTicks} old, so a bot cannot respond to
 * something before it could have noticed it. Prediction extrapolates that old observation forward, as well as the tier
 * predicts (a T5 assumes the opponent is still where it saw it; the boss leads it almost perfectly).
 */
final class Perception {
    private static final int SIZE = 24;

    record Seen(Vec3 pos, Vec3 velocity, int sinceSwing, int attackDelay, boolean eating, boolean blocking,
                boolean webbed, boolean airborne, float reach) {
    }

    private final FakePlayer bot;
    private final Seen[] ring = new Seen[SIZE];
    private @Nullable ServerPlayer target;
    private int count;
    private Vec3 lastPos = Vec3.ZERO;

    Perception(FakePlayer bot) {
        this.bot = bot;
    }

    /** Once a tick: what the target looks like right now. */
    void record(@Nullable ServerPlayer target) {
        if (target != this.target) {
            this.target = target;
            count = 0;
            if (target != null) lastPos = target.position();
        }
        if (target == null) return;
        Vec3 pos = target.position();
        Seen seen = new Seen(pos, pos.subtract(lastPos), ((SwingTracker) target).carpetf$ticksSinceSwing(),
            Math.round(target.getCurrentItemAttackStrengthDelay()), target.isUsingItem() && !target.isBlocking(),
            target.isBlocking(), BotWorld.isWeb(bot.level(), target.blockPosition()), !target.onGround(),
            (float) target.entityInteractionRange());
        lastPos = pos;
        ring[count % SIZE] = seen;
        count++;
    }

    /** The target as the bot perceives it now: {@code delay} ticks old (never older than what was recorded). */
    @Nullable Seen seen(int delay) {
        if (count == 0) return null;
        if (Experiments.on(bot, "noperception")) delay = 0;
        int back = Math.min(Math.max(0, delay), Math.min(count, SIZE) - 1);
        return ring[(count - 1 - back) % SIZE];
    }

    /**
     * Where the bot believes the target is right now: the delayed observation moved forward by its velocity, scaled by
     * how well the tier predicts (0 = assumes it hasn't moved).
     */
    Vec3 believedPosition(int delay, float predict) {
        if (Experiments.on(bot, "noperception") && target != null) return target.position();
        Seen s = seen(delay);
        if (s == null) return target == null ? bot.position() : target.position();
        return s.pos().add(s.velocity().multiply(1, 0, 1).scale(delay * predict));
    }

    /** Ticks until the target's weapon looks charged again, from its last seen swing (its rhythm, not its cooldown). */
    int theirChargeIn(int delay) {
        Seen s = seen(delay);
        if (s == null) return 0;
        return Math.max(0, Math.round(s.attackDelay() * 0.92f) - (s.sinceSwing() + delay));
    }
}
