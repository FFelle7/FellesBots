package carpetf.bot;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** TEST ONLY: per-bot behaviour switches set by the bot-vs-bot harness, to compare variants. Empty in normal play. */
public final class Experiments {
    public static final Map<String, Set<String>> FLAGS = new ConcurrentHashMap<>();
    /** Event counters per test bot group (prefix + tier + flags), printed at the end of a tournament. */
    public static final Map<String, java.util.concurrent.atomic.AtomicInteger> COUNTS = new java.util.TreeMap<>();

    public static void count(FakePlayer bot, String event) {
        if (FLAGS.isEmpty()) return;
        Set<String> flags = FLAGS.get(bot.getGameProfile().name());
        String name = bot.getGameProfile().name();
        String group = name.charAt(0) + bot.settings().tier().id() + (flags == null || flags.isEmpty() ? "" : "+" + String.join("+", flags));
        synchronized (COUNTS) {
            COUNTS.computeIfAbsent(group + " " + event, k -> new java.util.concurrent.atomic.AtomicInteger()).incrementAndGet();
        }
    }

    private Experiments() {
    }

    /** f_field_value flags: overrides one number on a test bot's skill (reflection, test only). */
    static void tweak(FakePlayer bot, Skill skill) {
        Set<String> flags = FLAGS.get(bot.getGameProfile().name());
        if (on(bot, "t5nums114") && bot.settings().tier() == Tier.T5) {
            try {
                for (String[] f : new String[][] {{"chargeTarget", "0.62"}, {"chargeSpread", "0.2"}, {"critChance", "0.1"}, {"spacing", "2.65"}}) {
                    java.lang.reflect.Field field = Skill.class.getDeclaredField(f[0]);
                    field.setAccessible(true);
                    field.setFloat(skill, Float.parseFloat(f[1]));
                }
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
        if (flags == null) return;
        for (String flag : flags) {
            if (!flag.startsWith("f_")) continue;
            String[] parts = flag.split("_");
            try {
                java.lang.reflect.Field field = Skill.class.getDeclaredField(parts[1]);
                field.setAccessible(true);
                if (field.getType() == int.class) field.setInt(skill, Integer.parseInt(parts[2]));
                else field.setFloat(skill, Float.parseFloat(parts[2]));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(flag, e);
            }
        }
    }

    /** "engine114": the 1.1.4 combat engine, for old-versus-new comparisons in one tournament (1.1.6). */
    private static final Set<String> ENGINE_114 = Set.of("notactics", "nolapse", "oldfirst", "stapalways", "webanytime",
        "t5nums114", "nooverextend");

    static boolean on(FakePlayer bot, String flag) {
        if (BotOptions.classicEngine() && ENGINE_114.contains(flag)) {
            return true;
        }
        if (FLAGS.isEmpty()) {
            return false;
        }
        Set<String> flags = FLAGS.get(bot.getGameProfile().name());
        return flags != null && (flags.contains(flag) || (flags.contains("engine114") && ENGINE_114.contains(flag)));
    }
}
