package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The biome-specific cornucopias: one prebuilt plaza-and-centrepiece per Riftlands biome, generated and checked
 * offline by {@code tools/cornucopia} and shipped as vanilla structure files in
 * {@code data/carpetf/structure/cornucopia/<biome>.nbt} (so {@code /place template carpetf:cornucopia/<biome>} also
 * shows them). Each file carries a {@code carpetf} compound with the arena origin, the field and fill blocks and the
 * centre and outer chest positions.
 */
final class Cornucopia {
    private Cornucopia() {
    }

    /** One block of a design, relative to the plaza centre (y = 0 is the plaza floor). */
    record Placed(int x, int y, int z, BlockState state) {
    }

    record Design(String biome, String title, List<Placed> blocks, BlockState field, BlockState fill,
                  List<BlockPos> centreChests, List<BlockPos> outerChests, int minY, int maxY) {
    }

    /** Fallbacks for biomes from other world presets or mods, by a word in the biome's name. */
    private static final String[][] KEYWORDS = {
        {"end", "end"}, {"void", "end"},
        {"nether", "nether"}, {"ashen", "nether"}, {"basalt", "nether"}, {"crimson", "nether"}, {"warped", "nether"},
        {"soul", "nether"}, {"ember", "nether"},
        {"ice", "cold"}, {"frozen", "cold"}, {"snow", "cold"}, {"frost", "cold"}, {"silver_peaks", "cold"},
        {"peak", "cold"}, {"slope", "cold"}, {"grove", "cold"},
        {"desert", "desert"}, {"dune", "desert"}, {"badlands", "desert"}, {"mesa", "desert"}, {"canyon", "desert"},
        {"salt", "desert"}, {"savanna", "desert"}, {"goldgrass", "desert"}, {"rift_scar", "desert"},
        {"escarpment", "desert"}, {"beach", "desert"}, {"coast", "desert"},
    };
    static final String DEFAULT = "temperate";

    private static final Map<String, Optional<Design>> CACHE = new ConcurrentHashMap<>();

    /** The design for the arena at {@code centre}: a weighted vote of the biomes over the plaza, or null. */
    static @Nullable Design forSite(ServerLevel level, BlockPos centre) {
        String forced = System.getProperty("carpetf.cornucopia");
        if (forced != null && !forced.isBlank()) {
            Design d = load(forced.trim());
            if (d != null) {
                return d;
            }
        }
        Map<String, Integer> votes = new LinkedHashMap<>();
        votes.merge(designFor(biomeName(level, centre)), 6, Integer::sum);
        for (int ring = 1; ring <= 3; ring++) {
            int r = ring * 13;
            for (int i = 0; i < 8; i++) {
                double a = i * Math.PI / 4 + ring * .3;
                BlockPos p = centre.offset((int) Math.round(Math.cos(a) * r), 0, (int) Math.round(Math.sin(a) * r));
                votes.merge(designFor(biomeName(level, p)), 4 - ring, Integer::sum);
            }
        }
        List<Map.Entry<String, Integer>> ranked = new ArrayList<>(votes.entrySet());
        ranked.sort(Map.Entry.<String, Integer>comparingByValue().reversed());
        for (Map.Entry<String, Integer> e : ranked) {
            Design d = load(e.getKey());
            if (d != null) {
                return d;
            }
        }
        return load(DEFAULT);
    }

    private static String biomeName(ServerLevel level, BlockPos pos) {
        Holder<Biome> biome = level.getBiome(pos);
        return biome.unwrapKey().map(key -> key.identifier().getPath()).orElse("");
    }

    /** The design name for a biome: its own if there is one, else the closest by keyword, else the default. */
    static String designFor(String biome) {
        if (exists(biome)) {
            return biome;
        }
        for (String[] k : KEYWORDS) {
            if (biome.contains(k[0])) {
                return k[1];
            }
        }
        return DEFAULT;
    }

    private static boolean exists(String name) {
        return !name.isEmpty() && name.matches("[a-z0-9_]+")
            && Cornucopia.class.getResource(path(name)) != null;
    }

    private static String path(String name) {
        return "/data/carpetf/structure/cornucopia/" + name + ".nbt";
    }

    static @Nullable Design load(String name) {
        if (!name.matches("[a-z0-9_]+")) {
            return null;
        }
        return CACHE.computeIfAbsent(name, Cornucopia::read).orElse(null);
    }

    private static Optional<Design> read(String name) {
        try (InputStream in = Cornucopia.class.getResourceAsStream(path(name))) {
            if (in == null) {
                return Optional.empty();
            }
            CompoundTag root = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
            ListTag palette = root.getListOrEmpty("palette");
            BlockState[] states = new BlockState[palette.size()];
            for (int i = 0; i < states.length; i++) {
                states[i] = NbtUtils.readBlockState(BuiltInRegistries.BLOCK, palette.getCompoundOrEmpty(i));
            }
            CompoundTag meta = root.getCompoundOrEmpty("carpetf");
            ListTag origin = meta.getListOrEmpty("origin");
            int ox = origin.getIntOr(0, 0), oy = origin.getIntOr(1, 0), oz = origin.getIntOr(2, 0);
            ListTag blocks = root.getListOrEmpty("blocks");
            List<Placed> placed = new ArrayList<>(blocks.size());
            int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
            for (int i = 0; i < blocks.size(); i++) {
                CompoundTag b = blocks.getCompoundOrEmpty(i);
                ListTag pos = b.getListOrEmpty("pos");
                int s = b.getInt("state").orElse(0);
                if (s < 0 || s >= states.length) {
                    continue;
                }
                int y = pos.getIntOr(1, 0) - oy;
                placed.add(new Placed(pos.getIntOr(0, 0) - ox, y, pos.getIntOr(2, 0) - oz, states[s]));
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
            }
            // Supports first: bottom-up, so nothing that needs a block under it is placed before that block.
            placed.sort(Comparator.comparingInt(Placed::y));
            BlockState field = NbtUtils.readBlockState(BuiltInRegistries.BLOCK, meta.getCompoundOrEmpty("field"));
            BlockState fill = NbtUtils.readBlockState(BuiltInRegistries.BLOCK, meta.getCompoundOrEmpty("fill"));
            return Optional.of(new Design(name, meta.getStringOr("title", name), List.copyOf(placed), field, fill,
                chests(meta.getListOrEmpty("centre_chests"), ox, oy, oz),
                chests(meta.getListOrEmpty("outer_chests"), ox, oy, oz), minY, maxY));
        } catch (Exception e) {
            carpetf.CarpetF.LOGGER.warn("Could not load the {} cornucopia", name, e);
            return Optional.empty();
        }
    }

    private static List<BlockPos> chests(ListTag list, int ox, int oy, int oz) {
        List<BlockPos> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            int[] p = list.getIntArray(i).orElse(null);
            if (p != null && p.length == 3) {
                out.add(new BlockPos(p[0] - ox, p[1] - oy, p[2] - oz));
            }
        }
        return out;
    }

    /** For tests and logs: how many designs ship and which biomes they cover. */
    static Map<String, Integer> census(List<String> names) {
        Map<String, Integer> out = new HashMap<>();
        for (String n : names) {
            Design d = load(n);
            out.put(n, d == null ? -1 : d.blocks().size());
        }
        return out;
    }
}
