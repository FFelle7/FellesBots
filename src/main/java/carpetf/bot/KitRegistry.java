package carpetf.bot;

import carpetf.CarpetF;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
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
    private static final Map<String, Kit> KITS = new LinkedHashMap<>();
    private static final Map<String, Kit> MACE_KITS = new LinkedHashMap<>();

    private KitRegistry() {
    }

    /** Loads the kits. Items are built against the server's registries, so this runs on server start. */
    public static void load(MinecraftServer server) {
        KITS.clear();
        KitParser parser = new KitParser(server.registryAccess());
        try (InputStream in = KitRegistry.class.getResourceAsStream(FILE)) {
            if (in == null) {
                throw new IOException("missing " + FILE);
            }
            KITS.putAll(parser.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), "kits.yml"));
        } catch (IOException e) {
            CarpetF.LOGGER.error("Could not load the kits", e);
        }
        MACE_KITS.clear();
        parser.parse(MACE_LOADOUT, "mace loadout").forEach((name, loadout) -> {
            Kit base = KITS.get(name);
            if (base == null) {
                return;
            }
            List<ItemStack> slots = new ArrayList<>(base.slots());
            for (int i = 0; i < loadout.slots().size(); i++) {
                if (!loadout.slots().get(i).isEmpty()) {
                    slots.set(i, loadout.slots().get(i));
                }
            }
            MACE_KITS.put(name, new Kit(name + MACE_SUFFIX, slots));
        });
        parser.warnings().forEach(w -> CarpetF.LOGGER.warn("Kits: {}", w));
    }

    public static Optional<Kit> find(String name) {
        return Optional.ofNullable(KITS.get(name.toLowerCase(Locale.ROOT)));
    }

    public static Collection<Kit> all() {
        return KITS.values();
    }

    public static List<String> names() {
        return List.copyOf(KITS.keySet());
    }

    /** The kit's mace version (the kit itself if it already is one, or has none). */
    public static Kit withMace(Kit kit) {
        return MACE_KITS.getOrDefault(kit.name(), kit);
    }

    public static boolean hasMaceVersion(Kit kit) {
        return MACE_KITS.containsKey(kit.name());
    }

    public static boolean hasMace(Kit kit) {
        return kit.name().endsWith(MACE_SUFFIX);
    }

    public static Kit defaultKit() {
        return find(DEFAULT).orElseGet(() -> KITS.values().stream().findFirst().orElse(new Kit(DEFAULT, List.of())));
    }

    /** The next kit after (or before) this one, for cycling through them in menus. */
    public static Kit cycle(Kit kit, int step) {
        List<Kit> kits = List.copyOf(KITS.values());
        if (kits.isEmpty()) {
            return kit;
        }
        int index = Math.max(0, names().indexOf(kit.name()));
        return kits.get(Math.floorMod(index + step, kits.size()));
    }
}
