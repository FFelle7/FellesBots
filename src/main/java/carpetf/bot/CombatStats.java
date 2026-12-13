package carpetf.bot;

import java.util.Optional;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;
import net.minecraft.stats.Stats;
import net.minecraft.world.item.Items;
import net.minecraft.world.effect.MobEffects;

/**
 * Per-match counters. A combo ends on taking a hit, switching opponents or pausing for two seconds; the longest goes
 * on the match kit's leaderboard.
 */
public final class CombatStats {
    private static final class Row {
        final String name;
        UUID target;
        int lastTick, streak, longest, totems, heals;
        Row(String name) { this.name = name; }
    }
    private final Map<UUID, Row> rows = new HashMap<>();
    private final Kit kit;

    public CombatStats(Kit kit) {
        this.kit = kit;
    }

    private Row row(ServerPlayer p) {
        return rows.computeIfAbsent(p.getUUID(), id -> new Row(Duel.name(p)));
    }
    public void breakCombo(ServerPlayer p) { row(p).streak = 0; }
    public void hit(ServerPlayer attacker, ServerPlayer victim) {
        breakCombo(victim);
        Row r = row(attacker);
        int now = attacker.level().getServer().getTickCount();
        if (!victim.getUUID().equals(r.target) || now - r.lastTick > 40) r.streak = 0;
        r.target = victim.getUUID();
        r.lastTick = now;
        r.longest = Math.max(r.longest, ++r.streak);
        Leaderboard.combo(kit, attacker, r.longest);
    }
    public void used(ServerPlayer p, Stat<?> stat, int amount) {
        if (stat.getType() != Stats.ITEM_USED) return;
        Object item = stat.getValue();
        if (item == Items.TOTEM_OF_UNDYING) row(p).totems += amount;
        if (item == Items.GOLDEN_APPLE || item == Items.ENCHANTED_GOLDEN_APPLE ||
            ((item == Items.SPLASH_POTION || item == Items.POTION || item == Items.LINGERING_POTION)
                && (ItemKinds.hasEffect(p.getMainHandItem(), MobEffects.INSTANT_HEALTH)
                    || ItemKinds.hasEffect(p.getOffhandItem(), MobEffects.INSTANT_HEALTH)))) row(p).heals += amount;
    }
    public static <T> String topThree(Stream<T> entries, ToIntFunction<T> score, Function<T, String> name) {
        return entries.filter(entry -> score.applyAsInt(entry) > 0)
            .sorted(Comparator.comparingInt(score).reversed().thenComparing(name))
            .limit(3)
            .map(entry -> name.apply(entry) + " (" + score.applyAsInt(entry) + ")")
            .collect(Collectors.joining(", "));
    }

    public Optional<String> leaders() {
        String combos = topThree(rows.values().stream(), row -> row.longest, row -> row.name);
        return combos.isEmpty() ? Optional.empty() : Optional.of("Top combos (hits) · " + combos);
    }

    public String line(ServerPlayer p) {
        Row r = row(p);
        return Duel.name(p) + " · longest combo " + r.longest + " · totems popped " + r.totems + " · healing items used " + r.heals;
    }
}
