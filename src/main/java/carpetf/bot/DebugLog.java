package carpetf.bot;

import carpetf.CarpetF;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * /bot debug &lt;name&gt; (operators, 1.1.4): why a bot does what it does. Once a second the watcher gets one line in
 * chat (and the server log): what it is doing and why, its target, distance, health, weapon charge, and what it
 * believes about the opponent (see {@link OpponentModel}); tactical notes (a whiff punished, a shield read) come as
 * they happen. Costs nothing for bots nobody watches.
 */
public final class DebugLog {
    /** Bot name (lower case) to the operator watching it. */
    private static final Map<String, UUID> WATCHERS = new HashMap<>();

    private DebugLog() {
    }

    /** @return true if it is now being watched, false if watching stopped */
    public static boolean toggle(String botName, ServerPlayer watcher) {
        String key = botName.toLowerCase(Locale.ROOT);
        if (watcher.getUUID().equals(WATCHERS.get(key))) {
            WATCHERS.remove(key);
            return false;
        }
        WATCHERS.put(key, watcher.getUUID());
        return true;
    }

    static void clear() {
        WATCHERS.clear();
    }

    /** TEST ONLY: bots whose every tick goes to the log (CARPETF_TRACE_FIGHTS = how many fights to trace). */
    public static final java.util.Set<String> TRACED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    static void traceTick(FakePlayer bot, BotBrain brain) {
        ServerPlayer t = brain.target();
        if (t == null) return;
        CarpetF.LOGGER.info(String.format(Locale.ROOT, "TR %s t=%d d=%.2f me=%.2f them=%d hp=%.1f/%.1f keys=%.1f/%.1f spr=%s gnd=%s dec=%s hurt=%d",
            bot.getGameProfile().name(), bot.tickCount, bot.distanceTo(t), bot.getAttackStrengthScale(0.5f),
            ((SwingTracker) t).carpetf$ticksSinceSwing(), bot.getHealth(), t.getHealth(), bot.zza, bot.xxa, bot.isSprinting() ? "y" : "n",
            bot.onGround() ? "y" : "n", brain.lastDecision, bot.hurtTime));
    }

    static boolean watching(FakePlayer bot) {
        return !WATCHERS.isEmpty() && WATCHERS.containsKey(bot.getGameProfile().name().toLowerCase(Locale.ROOT));
    }

    static void second(FakePlayer bot, BotBrain brain) {
        if (bot.tickCount % 20 != 0) return;
        ServerPlayer target = brain.target();
        String line = target == null
            ? String.format(Locale.ROOT, "%s: no target · %s", bot.getGameProfile().name(), brain.lastDecision)
            : String.format(Locale.ROOT, "%s → %s %.1fm · doing: %s · hp %.0f · charge %.0f%% · thinks: %s",
                bot.getGameProfile().name(), target.getGameProfile().name(), bot.distanceTo(target),
                (TacticalLayer.enabled(bot) ? "[" + brain.tactical.describe() + "] " : "") + (brain.lastDecision.isEmpty() ? "-" : brain.lastDecision), bot.getHealth() + bot.getAbsorptionAmount(),
                bot.getAttackStrengthScale(0.5f) * 100, brain.model.describe());
        send(bot, line, ChatFormatting.GRAY);
    }

    /** A tactical decision worth seeing as it happens. */
    static void note(FakePlayer bot, String what) {
        if (!watching(bot)) return;
        send(bot, bot.getGameProfile().name() + ": " + what, ChatFormatting.AQUA);
    }

    private static void send(FakePlayer bot, String line, ChatFormatting color) {
        CarpetF.LOGGER.info("BOTDEBUG {}", line);
        UUID id = WATCHERS.get(bot.getGameProfile().name().toLowerCase(Locale.ROOT));
        ServerPlayer watcher = id == null ? null : bot.level().getServer().getPlayerList().getPlayer(id);
        if (watcher != null) watcher.sendSystemMessage(Component.literal(line).withStyle(color));
    }
}
