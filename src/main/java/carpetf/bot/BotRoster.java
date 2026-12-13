package carpetf.bot;

import net.minecraft.util.RandomSource;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Legends: bots on the first page of any of a kit's leaderboards. They always come back for that kit, with the name,
 * tier and personality they made the board with, so players meet the bots they've seen at the top. They only fill
 * part of a match, though: the rest are fresh bots, so new ones keep getting their chance to climb.
 */
public final class BotRoster {
    /** At most this share of a match's bot slots go to legends. */
    private static final float LEGEND_SHARE = 0.6f;
    /** How often a duel against a bot is against a legend instead. */
    private static final float DUEL_CHANCE = 0.5f;

    public record Legend(String name, Tier tier, Personality personality) {
    }

    private BotRoster() {
    }

    /**
     * The legends who fill a match's bot slots: all of them if they fit in the legends' share, otherwise the
     * best-ranked half of that share plus a random pick of the others.
     *
     * @param tier the match's tier, or null for the random tiers picked in the menu
     * @param free whether a name is free to use
     */
    public static List<Legend> lineup(Kit kit, @Nullable Tier tier, int slots, Predicate<String> free, RandomSource random) {
        return lineup(kit, tier == null ? BotOptions::inRandomTiers : tier::equals, slots, free, random);
    }

    static List<Legend> lineup(Kit kit, Predicate<Tier> allowed, int slots, Predicate<String> free, RandomSource random) {
        List<Legend> fitting = fitting(kit, allowed, free);
        int room = Math.round(slots * LEGEND_SHARE);
        if (fitting.size() <= room) {
            return fitting;
        }
        int best = (room + 1) / 2;
        List<Legend> lineup = new ArrayList<>(fitting.subList(0, best));
        List<Legend> rest = new ArrayList<>(fitting.subList(best, fitting.size()));
        while (lineup.size() < room) {
            lineup.add(rest.remove(random.nextInt(rest.size())));
        }
        return lineup;
    }

    /** Half the time, a free legend of this kit and tier to duel instead of a fresh bot. Never the Final Boss. */
    public static Optional<Legend> duelOpponent(Kit kit, Tier tier, Predicate<String> free, RandomSource random) {
        if (tier == Tier.BOSS || random.nextFloat() >= DUEL_CHANCE) {
            return Optional.empty();
        }
        List<Legend> options = fitting(kit, tier::equals, free);
        return options.isEmpty() ? Optional.empty() : Optional.of(options.get(random.nextInt(options.size())));
    }

    /** This kit's legends (best-ranked first) whose tier fits the match and whose name nobody is using. */
    private static List<Legend> fitting(Kit kit, Predicate<Tier> allowed, Predicate<String> free) {
        return Leaderboard.legends(kit.name()).stream()
            .map(e -> new Legend(e.name(), e.tier().orElseThrow(), e.personality()))
            .filter(l -> l.tier() != Tier.BOSS && allowed.test(l.tier()))
            .filter(l -> free.test(l.name()))
            .toList();
    }
}
