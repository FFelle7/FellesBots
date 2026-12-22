package carpetf.bot;

import carpetf.CarpetF;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.ToDoubleFunction;

/**
 * All-time records, one board per kit (mace loadouts are kits of their own), players and bots ranked together.
 * Saved in config/carpetf/leaderboards.json so they survive restarts. Bots keep their tier and personality here, so
 * the ones near the top ({@link BotRoster legends}) can come back playing exactly the same way. The Final Boss is
 * never ranked: it would top every board.
 */
public final class Leaderboard {
    public enum Stat {
        KILLS("kills", "Kills", "kills, all time", e -> e.kills),
        STREAK("streak", "Best streak", "most kills in one life", e -> e.streak),
        WINS("wins", "Wins", "duels, FFAs and royales won", e -> e.wins),
        KD("kd", "K/D", "kills per death, from 10 kills", e -> e.kills < KD_MIN_KILLS ? 0 : e.kd()),
        COMBO("combo", "Longest combo", "hits in a row", e -> e.combo),
        GAUNTLET("gauntlet", "Gauntlet", "deepest stage reached", e -> e.gauntlet);

        public final String id;
        public final String title;
        public final String detail;
        private final ToDoubleFunction<Entry> score;

        Stat(String id, String title, String detail, ToDoubleFunction<Entry> score) {
            this.id = id;
            this.title = title;
            this.detail = detail;
            this.score = score;
        }

        public static Optional<Stat> byId(String id) {
            for (Stat s : values()) if (s.id.equalsIgnoreCase(id)) return Optional.of(s);
            return Optional.empty();
        }

        public double score(Entry e) {
            return score.applyAsDouble(e);
        }

        public String format(Entry e) {
            int n = (int) score(e);
            return switch (this) {
                case KILLS, STREAK -> n + (n == 1 ? " kill" : " kills");
                case WINS -> n + (n == 1 ? " win" : " wins");
                case KD -> String.format(Locale.ROOT, "%.2f K/D", e.kd());
                case COMBO -> n + " hits";
                case GAUNTLET -> "stage " + n;
            };
        }
    }

    /** One fighter on one kit's board. Fields are what Gson saves; {@link #life} only lasts until the next death. */
    public static final class Entry {
        private String name = "";
        private boolean bot;
        private @Nullable String tier;
        private int aggression, chill, defense;
        private int kills, deaths, wins, streak, combo, gauntlet;
        private transient int life;

        public String name() { return name; }
        public boolean bot() { return bot; }
        public Optional<Tier> tier() { return tier == null ? Optional.empty() : Tier.byId(tier); }
        Personality personality() { return new Personality(aggression, chill, defense); }
        public int kills() { return kills; }
        public int deaths() { return deaths; }
        public int wins() { return wins; }
        public double kd() { return kills / (double) Math.max(1, deaths); }
    }

    /** Ranks per page in the menu, and the ranks that make a bot a legend. */
    public static final int PAGE = 10;
    private static final int KD_MIN_KILLS = 10;
    private static final int SAVE_INTERVAL = 100;
    /** Bots per board, and how many of the best in each stat always stay. */
    static final int MAX_BOTS = 1000;
    static final int KEEP_TOP = 100;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type FILE_TYPE = new TypeToken<TreeMap<String, LinkedHashMap<String, Entry>>>() { }.getType();
    /** kit name, then "p:uuid" for players or "b:name" (lower case) for bots. */
    private static Map<String, Map<String, Entry>> boards = new TreeMap<>();
    private static boolean dirty;
    /** False if the file is damaged and couldn't be set aside: saving would wipe the records in it. */
    private static boolean writable = true;
    private static int ticksSinceSave;

    private Leaderboard() {
    }

    // --- recording ---

    /** A kill; also the victim's death. */
    public static void kill(Kit kit, ServerPlayer killer, ServerPlayer victim) {
        carpetf.spectate.Ghosts.noteKill(killer);
        if (killer != victim) {
            entry(kit, killer).ifPresent(e -> {
                e.kills++;
                e.streak = Math.max(e.streak, ++e.life);
            });
        }
        death(kit, victim);
    }

    public static void death(Kit kit, ServerPlayer victim) {
        entry(kit, victim).ifPresent(e -> {
            e.deaths++;
            e.life = 0;
        });
    }

    public static void win(Kit kit, ServerPlayer player) {
        entry(kit, player).ifPresent(e -> e.wins++);
    }

    /** Keeps the longest. */
    public static void combo(Kit kit, ServerPlayer player, int hits) {
        entry(kit, player).ifPresent(e -> e.combo = Math.max(e.combo, hits));
    }

    /** Keeps the deepest. */
    public static void gauntlet(Kit kit, ServerPlayer player, int stage) {
        entry(kit, player).ifPresent(e -> e.gauntlet = Math.max(e.gauntlet, stage));
    }

    /** This fighter's entry, created if new and updated with their current name (and a bot's tier and playstyle). */
    private static Optional<Entry> entry(Kit kit, ServerPlayer p) {
        BotSettings settings = p instanceof FakePlayer bot ? bot.settings() : null;
        if (settings != null && settings.tier() == Tier.BOSS) return Optional.empty();
        Entry e = board(kit.name()).computeIfAbsent(key(p), k -> new Entry());
        e.name = Duel.name(p);
        e.bot = settings != null;
        if (settings != null) {
            e.tier = settings.tier().id();
            e.aggression = settings.personality().aggression();
            e.chill = settings.personality().chill();
            e.defense = settings.personality().defense();
        }
        dirty = true;
        return Optional.of(e);
    }

    private static String key(ServerPlayer p) {
        return p instanceof FakePlayer ? botKey(Duel.name(p)) : "p:" + p.getUUID();
    }

    private static String botKey(String name) {
        return "b:" + name.toLowerCase(Locale.ROOT);
    }

    private static Map<String, Entry> board(String kit) {
        return boards.computeIfAbsent(kit, k -> new LinkedHashMap<>());
    }

    // --- reading ---

    /** Every kit there can be a board for: the kits, their mace loadouts, then old boards of kits no longer loaded. */
    public static List<String> kits() {
        Set<String> names = new LinkedHashSet<>();
        KitRegistry.all().forEach(kit -> names.add(kit.name()));
        KitRegistry.all().forEach(kit -> names.add(KitRegistry.withMace(kit).name()));
        boards.forEach((kit, board) -> {
            if (!board.isEmpty()) names.add(kit);
        });
        return List.copyOf(names);
    }

    public static int size(String kit) {
        return boards.getOrDefault(kit, Map.of()).size();
    }

    /** Everyone with a score in this stat, best first. */
    public static List<Entry> ranked(String kit, Stat stat) {
        return boards.getOrDefault(kit, Map.of()).values().stream()
            .filter(e -> stat.score(e) > 0)
            .sorted(Comparator.comparingDouble(stat::score).reversed().thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER))
            .toList();
    }

    /** This player's entry on the board, if they have one. */
    public static Optional<Entry> entryOf(String kit, ServerPlayer p) {
        return Optional.ofNullable(boards.getOrDefault(kit, Map.of()).get(key(p)));
    }

    /** 1-based rank in this stat, or 0 if not ranked. */
    public static int rank(String kit, Stat stat, ServerPlayer p) {
        return entryOf(kit, p).map(e -> ranked(kit, stat).indexOf(e) + 1).orElse(0);
    }

    /**
     * Bots on the first page of any of this kit's boards, best rank first. Bots without a saved tier (old records)
     * can't come back as they played, so they never count.
     */
    public static List<Entry> legends(String kit) {
        Map<Entry, Integer> best = new LinkedHashMap<>();
        for (Stat stat : Stat.values()) {
            List<Entry> top = ranked(kit, stat);
            for (int i = 0; i < Math.min(PAGE, top.size()); i++) {
                Entry e = top.get(i);
                if (e.bot && e.tier().isPresent()) best.merge(e, i, Math::min);
            }
        }
        return best.entrySet().stream()
            .sorted(Map.Entry.<Entry, Integer>comparingByValue().thenComparing(en -> en.getKey().name))
            .map(Map.Entry::getKey).toList();
    }

    /** One stat's first page as chat text, for /leaderboard &lt;kit&gt; [stat] (works from the console). */
    public static Component show(String kit, Stat stat) {
        MutableComponent out = Component.literal(kit + " · " + stat.title).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
            .append(Component.literal(" (" + stat.detail + ")").withStyle(ChatFormatting.GRAY));
        List<Entry> top = ranked(kit, stat);
        if (top.isEmpty()) return out.append(Component.literal("\n  No records yet").withStyle(ChatFormatting.DARK_GRAY));
        for (int i = 0; i < Math.min(PAGE, top.size()); i++) {
            Entry e = top.get(i);
            out.append(Component.literal("\n  " + (i + 1) + ". ").withStyle(i < 3 ? ChatFormatting.GOLD : ChatFormatting.YELLOW))
                .append(Component.literal(e.name).withStyle(e.bot ? ChatFormatting.AQUA : ChatFormatting.WHITE))
                .append(Component.literal(" · " + stat.format(e)).withStyle(ChatFormatting.GRAY));
        }
        return out;
    }

    /** Clears one kit's board, or every board. */
    public static void reset(Optional<String> kit) {
        if (kit.isPresent()) boards.remove(kit.get());
        else boards.clear();
        dirty = true;
        save();
    }

    // --- saving ---

    /** Called every server tick: writes changes at most every five seconds. */
    public static void tick() {
        if (dirty && ++ticksSinceSave >= SAVE_INTERVAL) save();
    }

    static void load() {
        boards = new TreeMap<>();
        dirty = false;
        writable = true;
        Path file = file();
        if (!Files.exists(file)) {
            migrate();
            return;
        }
        try (Reader in = Files.newBufferedReader(file)) {
            Map<String, Map<String, Entry>> read = GSON.fromJson(in, FILE_TYPE);
            if (read != null) boards = read;
            boards.values().removeIf(Objects::isNull);
            boards.values().forEach(board -> board.values().removeIf(e -> e == null || e.name == null));
            return;
        } catch (IOException | JsonParseException e) {
            CarpetF.LOGGER.warn("Could not read {}, starting empty leaderboards", file, e);
        }
        writable = SafeFiles.setAside(file) != null;
    }

    /** Every bot with a made-up name gets an entry, so without a limit the file (saved every few seconds) only grows. */
    static void trim(Map<String, Entry> board) {
        long extra = board.values().stream().filter(Entry::bot).count() - MAX_BOTS;
        if (extra <= 0) return;
        Set<Entry> best = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Stat stat : Stat.values()) {
            board.values().stream().filter(e -> stat.score(e) > 0)
                .sorted(Comparator.comparingDouble(stat::score).reversed()).limit(KEEP_TOP).forEach(best::add);
        }
        // Oldest first, and a tenth more than needed so this doesn't run on every save.
        long[] left = {extra + MAX_BOTS / 10};
        board.values().removeIf(e -> e.bot && !best.contains(e) && left[0]-- > 0);
    }

    static void save() {
        ticksSinceSave = 0;
        if (!dirty || !writable) return;
        dirty = false;
        Path file = file();
        try {
            boards.values().forEach(Leaderboard::trim);
            SafeFiles.write(file, GSON.toJson(boards, FILE_TYPE), false);
        } catch (IOException e) {
            CarpetF.LOGGER.warn("Could not save {}", file, e);
        }
    }

    /**
     * The first start with per-kit boards: the old bot-only records (wins, kills, combos) and the old roster's tiers
     * and playstyles go onto the default kit's board, so existing legends keep coming back.
     */
    private static void migrate() {
        Properties records = readProperties(dir().resolve("leaderboard.properties"));
        Properties roster = readProperties(dir().resolve("roster.properties"));
        if (records.isEmpty() && roster.isEmpty()) return;
        Map<String, Entry> board = board(KitRegistry.defaultKit().name());
        for (String key : records.stringPropertyNames()) {
            int dot = key.indexOf('.');
            int value = parse(records.getProperty(key));
            if (dot < 0 || value <= 0) continue;
            Entry e = oldBot(board, key.substring(dot + 1));
            switch (key.substring(0, dot)) {
                case "wins" -> e.wins = value;
                case "kills" -> e.kills = value;
                case "combo" -> e.combo = value;
                default -> { }
            }
        }
        for (String name : roster.stringPropertyNames()) {
            String[] parts = roster.getProperty(name).split(",");
            Entry e = board.get(botKey(name));
            if (e == null || parts.length < 4 || Tier.byId(parts[0]).isEmpty()) continue;
            e.tier = Tier.byId(parts[0]).get().id();
            e.aggression = parse(parts[1]);
            e.chill = parse(parts[2]);
            e.defense = parse(parts[3]);
        }
        board.values().removeIf(e -> e.wins + e.kills + e.combo == 0);
        CarpetF.LOGGER.info("Moved {} bots from the old leaderboard onto the {} board", board.size(), KitRegistry.defaultKit().name());
        dirty = true;
        save();
    }

    private static Entry oldBot(Map<String, Entry> board, String name) {
        Entry e = board.computeIfAbsent(botKey(name), k -> new Entry());
        e.name = name;
        e.bot = true;
        return e;
    }

    /** A number from an old file, or 0 if it was hand-edited into something else. */
    private static int parse(String raw) {
        try {
            return Math.max(0, Integer.parseInt(raw.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Properties readProperties(Path file) {
        Properties props = new Properties();
        if (!Files.exists(file)) return props;
        try (Reader in = Files.newBufferedReader(file)) {
            props.load(in);
        } catch (IOException e) {
            CarpetF.LOGGER.warn("Could not read {}", file, e);
        }
        return props;
    }

    private static Path file() {
        return dir().resolve("leaderboards.json");
    }

    private static Path dir() {
        return FabricLoader.getInstance().getConfigDir().resolve("carpetf");
    }
}
