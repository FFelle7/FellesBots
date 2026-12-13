package carpetf.bot;

import net.minecraft.server.level.ServerPlayer;

/**
 * TEST ONLY: combat telemetry for bot-vs-bot runs, counted per test group through {@link Experiments#count} (so it is
 * free in normal play, where no test flags exist). Printed as {@code COUNT <group> t ...} lines; summarise with
 * {@code tools/telemetry.py}.
 * <ul>
 *   <li>swings, hits, whiffs (swung, crosshair off), crits, sprint hits</li>
 *   <li>combo hits: a hit landed while the opponent hasn't hit back since our previous hit</li>
 *   <li>ticks at each distance from the target, ticks webbed, eating, and damage taken while eating</li>
 *   <li>idle ready ticks: in reach, line of sight, crosshair on, weapon charged, and no swing</li>
 * </ul>
 */
final class Telemetry {
    private Telemetry() {
    }

    static boolean on() {
        return !Experiments.FLAGS.isEmpty();
    }

    /** A melee click. */
    static void swing(FakePlayer bot, boolean landed, boolean crit, boolean sprint, boolean combo) {
        if (!on()) return;
        Experiments.count(bot, "t swing");
        if (!landed) {
            Experiments.count(bot, "t whiff");
            return;
        }
        Experiments.count(bot, "t hit");
        if (crit) Experiments.count(bot, "t crit");
        if (sprint) Experiments.count(bot, "t sprint hit");
        if (combo) Experiments.count(bot, "t combo hit");
    }

    /** Once a tick while it has a target. */
    static void tick(FakePlayer bot, ServerPlayer target, boolean eating, boolean webbed, boolean idleReady) {
        if (!on()) return;
        Experiments.count(bot, "t ticks fighting");
        double d = bot.distanceTo(target);
        Experiments.count(bot, d < 2.5 ? "t ticks dist <2.5" : d <= 3.1 ? "t ticks dist 2.5-3.1" : d <= 4.5 ? "t ticks dist 3.1-4.5" : "t ticks dist >4.5");
        if (eating) Experiments.count(bot, "t ticks eating");
        if (webbed) Experiments.count(bot, "t ticks webbed");
        if (idleReady) Experiments.count(bot, "t ticks idle ready");
        if (eating && bot.hurtTime == bot.hurtDuration) Experiments.count(bot, "t hit while eating");
    }
}
