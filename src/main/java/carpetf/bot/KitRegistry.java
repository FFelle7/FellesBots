package carpetf.bot;

import carpetf.CarpetF;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The kits, bundled in the jar (carpetf/kits.yml): sword, dia-smp, dia-v2, axe, smp and vanilla (crystal). The
 * sword and dia kits also have a mace version: a Density
 * mace with Wind Burst on the hotbar, plus a Breach mace, an elytra and rockets in the inventory. Duels with the
 * mace, and every Final Boss fight, give both sides the mace version.
 */
public final class KitRegistry {
    private static final String FILE = "/carpetf/kits.yml";
    private static final String DEFAULT = "dia-smp";
    /** Slots the mace loadout takes over in each kit. It only replaces spare copies of things (a second XP stack...). */
    private static final String MACE_LOADOUT = """
        kits:
          dia-smp:
            items:
            - slot:4 mace 1 density:5 wind_burst:1 unbreaking:3 mending:1
            - slot:27 strong_strength_splash_potion 1
            - slot:26 mace 1 breach:4 unbreaking:3 mending:1
            - slot:25 elytra 1 unbreaking:3 mending:1
            - slot:34 firework_rocket 32 flight:2
          dia-v2:
            items:
            - slot:4 mace 1 density:5 wind_burst:1 unbreaking:3 mending:1
            - slot:27 strong_healing_splash_potion 1
            - slot:26 mace 1 breach:4 unbreaking:3 mending:1
            - slot:24 elytra 1 unbreaking:3 mending:1
            - slot:25 firework_rocket 32 flight:2
          sword:
            items:
            - slot:1 mace 1 density:5 wind_burst:1 unbreaking:3 mending:1
            - slot:2 wind_charge 64
            - slot:3 mace 1 breach:4 unbreaking:3 mending:1
            - slot:9 elytra 1 unbreaking:3 mending:1
            - slot:10 firework_rocket 32 flight:2
        """;
    private static final String MACE_SUFFIX = " + mace";
    /** Replaced as a whole on every server start, never changed: the client's screens read them from another thread. */
    private static volatile Map<String, Kit> kits = Map.of();
    private static volatile Map<String, Kit> maceKits = Map.of();

    private KitRegistry() {
    }

    /** Loads the kits. Items are built against the server's registries, so this runs on server start. */
    public static void load(MinecraftServer server) {
        Map<String, Kit> loaded = new LinkedHashMap<>();
        KitParser parser = new KitParser(server.registryAccess());
        try (InputStream in = KitRegistry.class.getResourceAsStream(FILE)) {
            if (in == null) {
                throw new IOException("missing " + FILE);
            }
            loaded.putAll(parser.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), "kits.yml"));
        } catch (IOException e) {
            CarpetF.LOGGER.error("Could not load the kits", e);
        }
        Map<String, Kit> maces = new LinkedHashMap<>();
        parser.parse(MACE_LOADOUT, "mace loadout").forEach((name, loadout) -> {
            Kit base = loaded.get(name);
            if (base == null) {
                return;
            }
            List<ItemStack> slots = new ArrayList<>(base.slots());
            for (int i = 0; i < loadout.slots().size(); i++) {
                if (!loadout.slots().get(i).isEmpty()) {
                    slots.set(i, loadout.slots().get(i));
                }
            }
            maces.put(name, new Kit(name + MACE_SUFFIX, slots));
        });
        maceKits = Collections.unmodifiableMap(maces);
        kits = Collections.unmodifiableMap(loaded);
        parser.warnings().forEach(w -> CarpetF.LOGGER.warn("Kits: {}", w));
    }

    public static Optional<Kit> find(String name) {
        return Optional.ofNullable(kits.get(name.toLowerCase(Locale.ROOT)));
    }

    public static Collection<Kit> all() {
        return kits.values();
    }

    public static List<String> names() {
        return List.copyOf(kits.keySet());
    }

    /** Compact command argument, e.g. dia-v2+mace. Unsupported variants must never silently spawn the base kit. */
    public static Optional<Kit> findSpawnKit(String raw) {
        String name = raw.toLowerCase(Locale.ROOT);
        if (!name.endsWith("+mace")) return find(name);
        return Optional.ofNullable(maceKits.get(name.substring(0, name.length() - "+mace".length())));
    }

    public static List<String> spawnNames() {
        List<String> names = new ArrayList<>(kits.keySet());
        maceKits.keySet().forEach(name -> names.add(name + "+mace"));
        return List.copyOf(names);
    }

    /** The kit's mace version (the kit itself if it already is one, or has none). */
    public static Kit withMace(Kit kit) {
        return maceKits.getOrDefault(kit.name(), kit);
    }

    public static boolean hasMaceVersion(Kit kit) {
        return maceKits.containsKey(kit.name());
    }

    public static boolean hasMace(Kit kit) {
        return kit.name().endsWith(MACE_SUFFIX);
    }

    public static Kit defaultKit() {
        return find(DEFAULT).orElseGet(() -> kits.values().stream().findFirst().orElse(new Kit(DEFAULT, List.of())));
    }

    /** The next kit after (or before) this one, for cycling through them in menus. */
    public static Kit cycle(Kit kit, int step) {
        List<Kit> all = List.copyOf(kits.values());
        if (all.isEmpty()) {
            return kit;
        }
        int index = Math.max(0, all.stream().map(Kit::name).toList().indexOf(kit.name()));
        return all.get(Math.floorMod(index + step, all.size()));
    }
}
