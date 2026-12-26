package carpetf.bot;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/**
 * The tactical decision layer (1.1.5): instead of a fixed order of "if this, do that", every few ticks the bot scores
 * a small set of objectives against the situation as it perceives it (a reaction time late, see {@link Perception}),
 * what it remembers of this opponent ({@link OpponentModel}) and what its kit allows, and commits to the best one.
 * Execution stays with the systems that already work: the objective only shapes movement (and starts a heal); aiming
 * and clicking are still {@link BotBrain#melee}.
 *
 * <p>How well a bot does this is its {@link Skill#mastery}: how often it re-decides (T5 every 10 ticks, the boss every
 * 2), how noisy its scoring is (a T5 often picks the second-best thing), and how accurately it judges the opponent's
 * weapon charge and reach. Commitment and hysteresis keep it from flipping every tick; a few events (being hit,
 * the opponent starting to eat, very low health) interrupt a commitment at once.
 *
 * <p>Objectives:
 * <ul>
 *   <li>ATTACK: go in; it will be charged when it gets there, or they can't answer.</li>
 *   <li>SPACE: hold just outside their reach while its own weapon recharges (cooldown spacing). The counter to kiting:
 *       never walk into their reach with an empty swing.</li>
 *   <li>PUNISH: an opening it saw (a whiff, eating, a web, a disabled shield): go in now.</li>
 *   <li>BAIT (from T2 knowledge): step to the edge of their reach to draw a swing, then step out and punish the whiff.</li>
 *   <li>DISENGAGE: low with healing in the kit and no opening, or two charged enemies on it: back off to make room.</li>
 *   <li>HEAL: room to heal (distance, or they're busy): heal now, not only at a fixed health.</li>
 *   <li>REENGAGE: back in after healing, timed to their spent swing.</li>
 *   <li>DEFEND: they're charged and in reach and it isn't: stand and let the shield logic block.</li>
 *   <li>REPOSITION: outnumbered: put the second enemy behind the first (see {@link BotBrain} line-up).</li>
 * </ul>
 */
final class TacticalLayer {
    enum Objective { ATTACK, SPACE, PUNISH, BAIT, DISENGAGE, HEAL, REENGAGE, DEFEND, REPOSITION }

    private static final float SWITCH_MARGIN = 0.2f;

    private final BotBrain brain;
    private final FakePlayer bot;
    private Objective objective = Objective.ATTACK;
    private int decidedAt = -100;
    private int committedUntil;
    private float current;
    /** Multi-step: what it means to do next (after a bait: punish; after disengaging: heal, then re-engage). */
    private @Nullable Objective next;
    private int nextUntil;
    private int baitPhase;
    private int stopStarted = -100;
    private float spacingSlack;
    private int lastHurt;
    private final Map<Objective, Float> scores = new EnumMap<>(Objective.class);
    /**
     * 1.1.6 outcome evaluation: how each objective has gone against this opponent (damage dealt minus taken while it
     * was the objective, faded by memory). Biases later choices, the more the higher the mastery: a boss whose spacing
     * keeps losing exchanges stops relying on it; a T5 barely learns.
     */
    private final float[] outcomeSum = new float[Objective.values().length];
    private final float[] outcomeWeight = new float[Objective.values().length];
    private float startSelfHp, startTheirHp;
    private @Nullable ServerPlayer outcomeTarget;

    TacticalLayer(BotBrain brain) {
        this.brain = brain;
        this.bot = brain.bot;
    }

    static boolean enabled(FakePlayer bot) {
        return (bot.skill().knows(Technique.TACTICS) && !Experiments.on(bot, "notactics")) || Experiments.on(bot, "tactics");
    }

    Objective objective() {
        return objective;
    }

    /** Once a tick with a target: re-decide when due, or when something it can't ignore happened. */
    void tick(ServerPlayer target, Skill skill) {
        int now = bot.tickCount;
        if (target != outcomeTarget) {
            stopStarted = -100;
            java.util.Arrays.fill(outcomeSum, 0f);
            java.util.Arrays.fill(outcomeWeight, 0f);
            openOutcome(target);
        }
        boolean hurt = bot.hurtTime > lastHurt;
        lastHurt = bot.hurtTime;
        int cadence = Math.max(2, Math.round(10 - 8 * skill.mastery));
        // A ready swing in reach interrupts spacing: holding back would throw the attack window away (1.1.6).
        boolean readyInReach = objective == Objective.SPACE && brain.ticksUntilCharged() <= 1 && bot.distanceTo(target) <= 3.3;
        boolean interrupt = hurt || bot.getHealth() <= 6 || readyInReach
            || (objective == Objective.SPACE && brain.perception.theirChargeIn(skill.reactionTicks) > 6);
        if (now - decidedAt < cadence && !interrupt) return;
        decidedAt = now;
        score(target, skill);
        for (Map.Entry<Objective, Float> e : scores.entrySet()) e.setValue(e.getValue() + learned(e.getKey(), skill));
        Objective best = objective;
        float bestScore = -9;
        for (Map.Entry<Objective, Float> e : scores.entrySet()) {
            // Worse players misjudge which option is best.
            float noisy = e.getValue() + (float) brain.random.nextGaussian() * (1 - skill.mastery) * 0.3f;
            if (noisy > bestScore) {
                bestScore = noisy;
                best = e.getKey();
            }
        }
        float stay = scores.getOrDefault(objective, -9f);
        boolean noCommit = Experiments.on(bot, "nocommit");
        boolean committed = now < committedUntil && !interrupt && !noCommit;
        if (best != objective && !committed && bestScore > stay + (noCommit ? 0 : SWITCH_MARGIN)) {
            switchTo(best, bestScore, skill);
        } else {
            current = stay;
        }
        if (Telemetry.on()) Experiments.count(bot, "t obj " + objective.name().toLowerCase(Locale.ROOT));
    }

    private void closeOutcome(Skill skill) {
        if (outcomeTarget == null || Experiments.on(bot, "nooutcome")) return;
        float dealt = startTheirHp - brain.model.health();
        float taken = startSelfHp - (bot.getHealth() + bot.getAbsorptionAmount());
        float result = Math.max(-1f, Math.min(1f, (dealt - taken) / 8f));
        float fade = 1f - 1f / (3f + 30f * skill.mastery);
        int i = objective.ordinal();
        outcomeSum[i] = outcomeSum[i] * fade + result;
        outcomeWeight[i] = outcomeWeight[i] * fade + 1f;
        if (Telemetry.on()) Experiments.count(bot, "t outcome " + objective.name().toLowerCase(Locale.ROOT) + (result > 0.05f ? " good" : result < -0.05f ? " bad" : " even"));
    }

    private void openOutcome(ServerPlayer target) {
        outcomeTarget = target;
        startSelfHp = bot.getHealth() + bot.getAbsorptionAmount();
        startTheirHp = brain.model.health();
    }

    private float learned(Objective o, Skill skill) {
        int i = o.ordinal();
        if (outcomeWeight[i] < 2f || Experiments.on(bot, "nooutcome")) return 0f;
        // Steeply mastery-dependent (1.1.6): boss 0.7, T1 0.46, T2 0.22, T3 0.04. Measured at 0.35 x mastery^2: boss vs T1
        // 77% with it, 67% without (48 fights each).
        float m2 = skill.mastery * skill.mastery;
        float strength = Experiments.on(bot, "weakoutcome") ? 0.35f * m2 : 0.7f * m2 * m2;
        return strength * (outcomeSum[i] / outcomeWeight[i]);
    }

    private void switchTo(Objective o, float score, Skill skill) {
        closeOutcome(skill);
        if (DebugLog.watching(bot)) {
            DebugLog.note(bot, "tactic " + objective + " -> " + o + String.format(Locale.ROOT, " (%.2f) %s", score, scoresText()));
        }
        objective = o;
        current = score;
        committedUntil = bot.tickCount + (o == Objective.BAIT ? 8 : o == Objective.DISENGAGE ? 12 : 8);
        baitPhase = 0;
        spacingSlack = (float) (brain.random.nextFloat() - 0.5f) * (1 - skill.mastery) * 1.2f;
        if (o == Objective.BAIT) setNext(Objective.PUNISH, 20);
        if (o == Objective.DISENGAGE && brain.survival.canHeal()) setNext(Objective.HEAL, 30);
        if (o == Objective.HEAL) setNext(Objective.REENGAGE, 40);
        if (outcomeTarget != null) openOutcome(outcomeTarget);
        if (Telemetry.on()) Experiments.count(bot, "t switch");
    }

    private void setNext(Objective o, int ticks) {
        next = o;
        nextUntil = bot.tickCount + ticks;
    }

    private String scoresText() {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<Objective, Float> e : scores.entrySet()) {
            if (e.getValue() > 0.05f) b.append(e.getKey().name().toLowerCase(Locale.ROOT)).append(String.format(Locale.ROOT, "=%.2f ", e.getValue()));
        }
        return b.toString().trim();
    }

    // --- evaluation ---

    private void score(ServerPlayer target, Skill skill) {
        scores.clear();
        int delay = skill.reactionTicks;
        Perception.Seen seen = brain.perception.seen(delay);
        Vec3 there = brain.perception.believedPosition(delay, skill.predict);
        double dist = bot.position().distanceTo(there);
        float theirReach = (seen == null ? 3f : seen.reach()) + 0.3f;
        // Its read of their charge: off by a couple of ticks at T3, almost exact at the top.
        float theirs = brain.perception.theirChargeIn(delay) + (float) brain.random.nextGaussian() * (1 - skill.mastery) * 3f;
        float mine = Math.max(0, brain.ticksUntilCharged());
        double arrive = Math.max(0, (dist - 2.9) / 0.28);
        float hp = bot.getHealth() + bot.getAbsorptionAmount();
        boolean heals = brain.survival.canHeal();
        boolean opening = seen != null && (seen.eating() || seen.webbed()
            || brain.model.ticksSinceWhiff() <= 8 + delay || brain.targetShieldDisabled(target));
        // Overextension: they're closing in while their swing is still visibly recharging (a lapse, a bad approach).
        // Recognised from T2 (OVEREXTEND_PUNISH); its own swing must be ready to cash it in.
        if (!opening && seen != null && skill.knows(Technique.OVEREXTEND_PUNISH) && !Experiments.on(bot, "nooverextend")
            && theirs > 4 && mine <= 1 && dist < theirReach + 1.5) {
            Vec3 toBot = bot.position().subtract(seen.pos()).multiply(1, 0, 1);
            if (toBot.lengthSqr() > 1.0E-4 && seen.velocity().multiply(1, 0, 1).dot(toBot.normalize()) > 0.08) {
                opening = true;
                if (Telemetry.on()) Experiments.count(bot, "t overextension seen");
            }
        }
        ServerPlayer second = brain.secondEnemy(target);
        boolean outnumbered = second != null && second.distanceTo(bot) < 7;
        boolean knowsSpacing = skill.knows(Technique.COOLDOWN_SPACING) && !Experiments.on(bot, "nospacing");

        // ATTACK: arrive charged, or they can't answer in time.
        float attack = 0.5f;
        if (mine <= arrive + 1) attack += 0.35f;
        if (knowsSpacing && theirs + 1 < mine && dist < theirReach + 1.2) attack -= 0.6f * skill.mastery;
        scores.put(Objective.ATTACK, attack);

        // SPACE: its weapon would still be recharging when it got there.
        if (knowsSpacing && mine > arrive + 1 && dist < theirReach + 2.5) {
            scores.put(Objective.SPACE, 0.55f + 0.35f * skill.mastery + (theirs <= 2 ? 0.15f : 0));
        }

        // Patience against retreaters (1.1.6): it has seen them back off after trades and they're moving away now.
        // Chasing a retreating opponent hands them the first hit when they turn; hold just outside their reach and make
        // them come in. Works against any kiting style (the model learns the habit, not the script).
        if (knowsSpacing && seen != null && brain.model.backsOffAfterHit() > 0.45f && !Experiments.on(bot, "nopatience")) {
            Vec3 toMe = bot.position().subtract(seen.pos()).multiply(1, 0, 1);
            double closing = toMe.lengthSqr() > 1.0E-4 ? seen.velocity().multiply(1, 0, 1).dot(toMe.normalize()) : 0;
            if (closing < -0.05 && dist < theirReach + 3) {
                scores.put(Objective.SPACE, Math.max(scores.getOrDefault(Objective.SPACE, 0f), 0.7f + 0.4f * skill.mastery));
                scores.put(Objective.ATTACK, attack - 0.3f * skill.mastery);
                if (Telemetry.on()) Experiments.count(bot, "t patience");
            }
        }
        // PUNISH: an opening it has seen.
        if (opening) scores.put(Objective.PUNISH, 0.95f + (mine <= arrive + 1 ? 0.2f : 0));

        // BAIT: it has seen them swing too early (whiffs), its own swing isn't ready, and they aren't.
        if (skill.knows(Technique.BAIT) && mine > 4 && theirs <= 1 && brain.model.whiffRate() > 0.15f && dist < theirReach + 2) {
            scores.put(Objective.BAIT, 0.45f + brain.model.whiffRate());
        }

        // DISENGAGE / HEAL / REENGAGE (only with healing in the kit).
        if (heals) {
            float low = skill.healBelow + 2 - hp;
            if (low > 0 && !opening && dist < 5) scores.put(Objective.DISENGAGE, 0.4f + Math.min(0.6f, low / 8f));
            // Room to heal is judged on where it last saw them, and the prediction must agree (prediction alone can
            // overshoot a chaser; 1.1.5 skill test: T4 ate in reach 6/12 until this).
            double seenDist = seen == null ? dist : bot.position().distanceTo(seen.pos());
            boolean room = (Math.min(dist, seenDist) > 4.2 && bot.distanceTo(target) > 3.5)
                || (seen != null && (seen.eating() || seen.webbed()));
            if (hp <= skill.healBelow + 2 && room && !bot.hasEffect(net.minecraft.world.effect.MobEffects.REGENERATION)) {
                scores.put(Objective.HEAL, 0.7f + Math.min(0.5f, (skill.healBelow + 2 - hp) / 10f));
            }
        }
        if (next == Objective.REENGAGE && bot.tickCount < nextUntil && hp > skill.healBelow) {
            scores.put(Objective.REENGAGE, 0.6f + (theirs > 3 ? 0.3f : 0));
        }
        if (next == Objective.PUNISH && bot.tickCount < nextUntil && opening) {
            scores.put(Objective.PUNISH, scores.getOrDefault(Objective.PUNISH, 0f) + 0.2f);
        }

        // DEFEND: they're charged and on it, its own swing is far off, and it has a shield.
        if (brain.survival.hasShield() && theirs <= 1 && dist < theirReach && mine > 4) {
            scores.put(Objective.DEFEND, 0.55f);
        }

        // Combo escape (1.1.6): hit twice without answering means it is losing the exchange; get out and reset. Noticing
        // it scales with mastery (a T5 notices 40% of the time, the boss always). Telemetry showed T5 comboed (3+
        // unanswered hits) in 25% of exchanges against T4, every other tier 1-3%, and T5 left only 40% of exchanges.
        if (brain.comboAgainst() >= 2 && !Experiments.on(bot, "nocomboescape")
            && brain.random.nextFloat() < 0.4f + 0.6f * skill.mastery && mine > 2) {
            scores.put(Objective.DISENGAGE, Math.max(scores.getOrDefault(Objective.DISENGAGE, 0f), 0.85f));
            if (Telemetry.on()) Experiments.count(bot, "t combo escape");
        }
        // Outnumbered: reposition (line them up), or get out when two charged enemies are on it.
        if (outnumbered) {
            scores.put(Objective.REPOSITION, 0.55f + 0.2f * skill.mastery);
            if (second.distanceTo(bot) < 4 && dist < 4 && theirs <= 2 && mine > 3) {
                scores.put(Objective.DISENGAGE, Math.max(scores.getOrDefault(Objective.DISENGAGE, 0f), 0.75f));
            }
        }
    }

    // --- execution ---

    /** Shapes this tick's movement for the objective (after the usual movement rules ran). */
    void move(ServerPlayer target, Skill skill, double dist) {
        int delay = skill.reactionTicks;
        Perception.Seen seen = brain.perception.seen(delay);
        float theirReach = (seen == null ? 3f : seen.reach()) + 0.3f;
        switch (objective) {
            case SPACE -> {
                // Just outside their reach, so their swing can't land and ours is ready when we step in.
                double hold = theirReach + 0.35 + spacingSlack;
                if (brain.ticksUntilCharged() <= 1 && dist <= theirReach + 0.6) {
                    bot.zza = 1f;
                } else if (dist < hold - 0.15) {
                    bot.zza = -1f;
                } else if (dist > hold + 0.35) {
                    bot.zza = 0.6f;
                } else {
                    bot.zza = 0f;
                }
            }
            case BAIT -> {
                // In to the edge of their reach (they swing), then straight back out (it whiffs).
                if (baitPhase == 0 && dist > theirReach - 0.2) {
                    bot.zza = 1f;
                } else {
                    baitPhase = 1;
                    bot.zza = -1f;
                }
            }
            case DISENGAGE -> brain.backOff();
            case DEFEND -> bot.zza = 0f;
            case ATTACK, PUNISH, REENGAGE -> {
                if (!brain.sTapping()) bot.zza = 1f;
            }
            case HEAL, REPOSITION -> {
            }
        }
    }

    /** Signed radial speed from a reaction-delayed sample. Never extrapolate a pearl teleport. */
    double closingSpeed(Skill skill) {
        Perception.Seen seen = brain.perception.seen(skill.reactionTicks);
        if (seen == null || seen.velocity().horizontalDistanceSqr() > 0.64) return 0;
        Vec3 offset = seen.pos().subtract(bot.position()).multiply(1, 0, 1);
        double flat = offset.horizontalDistance();
        return flat < 1 ? 0 : -seen.velocity().dot(offset) / flat;
    }

    /** Adjust the final step before crowd positioning and terrain safety get the last word. */
    void intercept(Skill skill, double dist, boolean inReach) {
        if (dist > 5.8 || dist < 2.4 || objective == Objective.HEAL || objective == Objective.DISENGAGE
            || objective == Objective.REPOSITION || objective == Objective.DEFEND || brain.sTapping()) return;
        int delay = skill.reactionTicks;
        Perception.Seen seen = brain.perception.seen(delay);
        if (seen == null || seen.blocking() || seen.eating() || seen.webbed()) return;
        double closing = closingSpeed(skill);
        int theirs = brain.perception.theirChargeIn(delay);
        float mine = brain.ticksUntilCharged();
        double gap = dist - (bot.entityInteractionRange() + 0.3);
        // Brake for at most three ticks, then commit. Two opponents waiting for entry must not deadlock.
        int elapsed = bot.tickCount - stopStarted;
        if (skill.trained(Technique.STOP_HIT) && !inReach && mine <= 1 && theirs <= 2 && bot.onGround()
            && closing > 0.10 && gap < (skill.trained(Technique.COUNTER_ENTRY) ? 0.64 : 0.4)
            && (elapsed < 3 || elapsed >= 10)) {
            if (elapsed >= 10) stopStarted = bot.tickCount;
            bot.zza = gap < 0.2 ? -1f : 0f;
            bot.xxa *= 0.35f;
            Experiments.count(bot, "stop hit");
        } else if (mine <= 2 && !inReach && (closing < 0.04 || theirs > 2)) {
            bot.zza = 1f;
            bot.xxa *= 0.2f;
        } else if (mine > 2 && theirs + 1 < mine && gap < 0.55) {
            bot.zza = -1f;
            bot.xxa *= 0.35f;
        }
    }

    /** The HEAL objective starts a heal (potion or apple) if it can. @return true if it started one */
    boolean heal(Skill skill) {
        if (objective != Objective.HEAL) return false;
        // A potion fits any gap; an apple only a real window (1.1.6, see Survival.recover).
        ServerPlayer target = brain.target();
        boolean appleOk = !Experiments.on(bot, "appleonly") || target == null || brain.appleOpening(target)
            || bot.getHealth() <= 6;
        boolean started = brain.survival.healNow(skill, appleOk);
        if (started) {
            Experiments.count(bot, "tactical heal");
            DebugLog.note(bot, "heal: room to heal now");
        }
        return started;
    }

    String describe() {
        return objective.name().toLowerCase(Locale.ROOT) + (next != null && bot.tickCount < nextUntil ? " then " + next.name().toLowerCase(Locale.ROOT) : "");
    }
}
