package carpetf.bot;

import carpetf.CarpetF;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

import net.minecraft.util.RandomSource;

/**
 * Server-wide bot toggles, saved in config/carpetf/options.properties so they survive restarts. In singleplayer the
 * client's screens change them from the render thread while the server thread reads them.
 */
public final class BotOptions {
    private static final String RANDOM_NAMES = "random-names";
    private static final String CLEANUP = "cleanup";
    private static final String EXPLOSIONS = "explosions";
    private static final String RANDOM_TIERS = "random-tiers";

    private static volatile boolean fightRtp;

    public static boolean fightRtp() {
        return fightRtp;
    }

    public static void setFightRtp(boolean value) {
        fightRtp = value;
        save();
    }

    /**
     * 1.1.6: the classic (1.1.4) combat engine for every bot: no tactical layer, no lapses, 1.1.4 first hit, S-taps,
     * routine webs and T5 clicks. Off = the tactical engine. Applies to live bots at once.
     */
    private static volatile boolean classicEngine;

    public static boolean classicEngine() {
        return classicEngine;
    }

    public static void setClassicEngine(boolean value) {
        classicEngine = value;
        save();
        BotManager manager = BotManager.current();
        // Runs right away on the server thread, else as soon as that thread gets to it.
        if (manager != null) manager.server().execute(manager::refreshSkills);
    }

    private static volatile boolean dropLoot;

    public static boolean dropLoot() {
        return dropLoot;
    }

    public static void setDropLoot(boolean value) {
        dropLoot = value;
        save();
    }

    private static volatile boolean randomNames;
    private static volatile boolean cleanup = true;
    private static volatile boolean explosions = true;
    /** The tiers a "random" or "mixed" tier picks from (FFA, Rift Royale). Never empty, and never changed in place. */
    private static volatile Set<Tier> randomTiers = EnumSet.range(Tier.T5, Tier.T0);

    /** The tiers random-tier bots are drawn from, weakest first. */
    public static List<Tier> randomTiers() {
        return List.copyOf(randomTiers);
    }

    public static boolean inRandomTiers(Tier tier) {
        return randomTiers.contains(tier);
    }

    /** Adds or removes a tier from the random pool; the last one can't be removed. @return false if refused */
    public static synchronized boolean toggleRandomTier(Tier tier) {
        Set<Tier> changed = EnumSet.copyOf(randomTiers);
        if (!changed.remove(tier)) {
            changed.add(tier);
        } else if (changed.isEmpty()) {
            return false;
        }
        randomTiers = changed;
        save();
        return true;
    }

    /** A tier for a random-tier bot, from the pool. */
    public static Tier randomTier(RandomSource random) {
        List<Tier> pool = randomTiers();
        return pool.get(random.nextInt(pool.size()));
    }

    /** "Tier 5 to Tier 0", or the list when it has gaps, for menus and chat. */
    public static String randomTiersText() {
        List<Tier> pool = randomTiers();
        boolean contiguous = pool.getLast().ordinal() - pool.getFirst().ordinal() == pool.size() - 1;
        if (pool.size() == 1) {
            return pool.getFirst().displayName;
        }
        if (contiguous && pool.size() > 2) {
            return pool.getFirst().displayName + " to " + pool.getLast().displayName;
        }
        return pool.stream().map(t -> t.displayName).collect(Collectors.joining(", "));
    }

    private BotOptions() {
    }

    /** Bots without a given name get a random player-like name instead of Bot1, Bot2, ... */
    public static boolean randomNames() {
        return randomNames;
    }

    public static void setRandomNames(boolean value) {
        randomNames = value;
        save();
    }

    /** Bots with nobody to fight clean up placed blocks, water and lava nearby. */
    public static boolean cleanup() {
        return cleanup;
    }

    public static void setCleanup(boolean value) {
        cleanup = value;
        save();
    }

    /** Bots carrying end crystals or respawn anchors may place and detonate them outside arenas too. */
    public static boolean explosions() {
        return explosions;
    }

    public static void setExplosions(boolean value) {
        explosions = value;
        save();
    }

    static void load() {
        Path file = file();
        if (!Files.exists(file)) {
            return;
        }
        Properties props = new Properties();
        try (Reader in = Files.newBufferedReader(file)) {
            props.load(in);
        } catch (IOException e) {
            CarpetF.LOGGER.warn("Could not read {}, using defaults", file, e);
            return;
        }
        randomNames = Boolean.parseBoolean(props.getProperty(RANDOM_NAMES, "false"));
        fightRtp = Boolean.parseBoolean(props.getProperty("fight-rtp", "false"));
        dropLoot = Boolean.parseBoolean(props.getProperty("drop-loot", "false"));
        cleanup = Boolean.parseBoolean(props.getProperty(CLEANUP, "true"));
        explosions = Boolean.parseBoolean(props.getProperty(EXPLOSIONS, "true"));
        classicEngine = Boolean.parseBoolean(props.getProperty("classic-engine", "false"));
        Set<Tier> pool = EnumSet.noneOf(Tier.class);
        Arrays.stream(props.getProperty(RANDOM_TIERS, "").split(",")).map(String::trim)
            .forEach(id -> Tier.byId(id).ifPresent(pool::add));
        if (!pool.isEmpty()) {
            randomTiers = pool;
        }
    }

    private static synchronized void save() {
        Properties props = new Properties();
        props.setProperty(RANDOM_NAMES, Boolean.toString(randomNames));
        props.setProperty("fight-rtp", Boolean.toString(fightRtp));
        props.setProperty("drop-loot", Boolean.toString(dropLoot));
        props.setProperty(CLEANUP, Boolean.toString(cleanup));
        props.setProperty(EXPLOSIONS, Boolean.toString(explosions));
        props.setProperty("classic-engine", Boolean.toString(classicEngine));
        props.setProperty(RANDOM_TIERS, randomTiers.stream().map(Tier::id).collect(Collectors.joining(",")));
        Path file = file();
        try {
            Files.createDirectories(file.getParent());
            Path tmp = Files.createTempFile(file.getParent(), "options.", ".tmp");
            try {
                try (Writer out = Files.newBufferedWriter(tmp)) {
                    props.store(out, "F-Bots bot options");
                }
                try { Files.move(tmp, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
                catch (java.nio.file.AtomicMoveNotSupportedException e) { Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
            } finally { Files.deleteIfExists(tmp); }
        } catch (IOException e) {
            CarpetF.LOGGER.warn("Could not save {}", file, e);
        }
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("carpetf").resolve("options.properties");
    }
}
