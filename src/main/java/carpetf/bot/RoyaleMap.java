package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * The map of a map-mode Rift Royale (1.1.8): chests scattered over the whole map (the closer to the middle the better
 * the loot), points of interest with tier-2 loot, and the unkillable guardians that keep some of them. Nothing is
 * built up front: a chest or a point of interest appears when its chunk loads, so the map costs nothing until
 * someone gets near it. The area is fresh and never used again, so nothing is recorded or restored.
 */
final class RoyaleMap {
    record ChestSite(int x, int z, int tier) {
    }

    static final class Poi {
        final String design;
        final int x;
        final int z;
        final boolean guarded;
        boolean built;
        BlockPos centre = BlockPos.ZERO;
        @Nullable String guardian;
        int lastSeen;
        int index;

        Poi(String design, int x, int z, boolean guarded) {
            this.design = design;
            this.x = x;
            this.z = z;
            this.guarded = guarded;
        }
    }

    private static final String[] DESIGNS = {"poi_tower", "poi_shrine", "poi_camp"};
    /** A pad this wide is levelled for each point of interest. */
    static final int POI_PAD = 14;
    /** Guardians wake when a fighter is this close, and go back to sleep when nobody has been within the second. */
    private static final double WAKE = 64;
    private static final double SLEEP = 110;
    private static final int SLEEP_TICKS = 30 * 20;
    /** A guardian fights anyone this close to its point of interest, chases no further, and is put back past LEASH_MAX. */
    static final double GUARD_RANGE = 26;
    private static final double LEASH = 20;
    private static final double LEASH_MAX = 40;

    private final ServerLevel level;
    private final RoyaleArena arena;
    private final RoyaleLoot loot;
    private final RandomSource random;
    private final BlockPos centre;
    private final int half;
    private final Map<Long, List<ChestSite>> pending = new HashMap<>();
    private final Map<Long, List<BlockPos>> placed = new HashMap<>();
    private final ArrayDeque<Long> loaded = new ArrayDeque<>();
    final List<Poi> pois = new ArrayList<>();
    private final Map<String, Poi> guardians = new HashMap<>();
    private int chestCount;

    RoyaleMap(ServerLevel level, RoyaleArena arena, RoyaleLoot loot, RandomSource random, int size, boolean guarded) {
        this.level = level;
        this.arena = arena;
        this.loot = loot;
        this.random = random;
        this.centre = arena.centre;
        this.half = size / 2;
        planPois(guarded);
        planChests();
    }

    // --- planning ---

    private void planPois(boolean guarded) {
        double scale = (half * 2) / 2500.0;
        int count = Math.clamp(Math.round(8 * scale * scale), 6, 32);
        double spacing = Math.max(180, half * 0.28);
        double inner = RoyaleArena.FLAT_RADIUS + 90;
        double outer = half - 90;
        for (int attempt = 0; attempt < count * 40 && pois.size() < count; attempt++) {
            double a = random.nextDouble() * Math.PI * 2;
            double r = inner + Math.sqrt(random.nextDouble()) * (outer - inner);
            int x = centre.getX() + (int) Math.round(Math.cos(a) * r);
            int z = centre.getZ() + (int) Math.round(Math.sin(a) * r);
            boolean clear = pois.stream().allMatch(p -> Mth.square(p.x - x) + Mth.square(p.z - z) > spacing * spacing);
            if (!clear) continue;
            Poi poi = new Poi(DESIGNS[pois.size() % DESIGNS.length], x, z, guarded && pois.size() % 2 == 0);
            poi.index = pois.size();
            pois.add(poi);
        }
    }

    /** About one chest per 64x64 blocks, none on the arena or a point of interest. */
    private void planChests() {
        int count = (int) Math.round(Mth.square(half * 2 / 64.0));
        double keepOut = RoyaleArena.FLAT_RADIUS + 12;
        for (int i = 0; i < count; i++) {
            int x = centre.getX() + random.nextInt(half * 2 - 48) - (half - 24);
            int z = centre.getZ() + random.nextInt(half * 2 - 48) - (half - 24);
            double d = Math.sqrt(Mth.square(x - centre.getX()) + Mth.square(z - centre.getZ()));
            if (d < keepOut) continue;
            if (pois.stream().anyMatch(p -> Mth.square(p.x - x) + Mth.square(p.z - z) < Mth.square(POI_PAD + 4))) continue;
            double f = d / half;
            int tier = f < 0.25 ? 2 : f < 0.55 ? 1 : 0;
            if (random.nextFloat() < 0.1f) tier = Math.min(2, tier + 1);
            pending.computeIfAbsent(ChunkPos.pack(x >> 4, z >> 4), k -> new ArrayList<>()).add(new ChestSite(x, z, tier));
            chestCount++;
        }
    }

    int chestsPlanned() {
        return chestCount;
    }

    int placedCount() {
        return placed.values().stream().mapToInt(List::size).sum();
    }

    // --- building as chunks load ---

    void chunkLoaded(LevelChunk chunk) {
        long key = chunk.getPos().pack();
        if (pending.containsKey(key)) loaded.add(key);
    }

    /** Places the chests of chunks that loaded, a few chunks a tick, and builds points of interest whose ground is in. */
    void tick(int ticks) {
        for (int i = 0; i < 8 && !loaded.isEmpty(); i++) {
            long key = loaded.poll();
            List<ChestSite> sites = pending.remove(key);
            if (sites == null) continue;
            if (!level.getChunkSource().hasChunk(ChunkPos.getX(key), ChunkPos.getZ(key))) {
                pending.put(key, sites);
                continue;
            }
            for (ChestSite site : sites) placeChest(site);
        }
        if (ticks % 20 == 7) {
            for (Poi poi : pois) {
                if (!poi.built && ready(poi)) build(poi);
            }
        }
    }

    private void placeChest(ChestSite site) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, site.x(), site.z());
        BlockPos pos = new BlockPos(site.x(), y, site.z());
        if (!level.getFluidState(pos.below()).isEmpty() || !level.getFluidState(pos).isEmpty() || y <= level.getMinY() + 1) {
            return;
        }
        Direction facing = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        level.setBlock(pos, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, facing), Block.UPDATE_CLIENTS);
        if (level.getBlockEntity(pos) instanceof ChestBlockEntity chest) {
            loot.fill(chest, site.tier());
            placed.computeIfAbsent(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4), k -> new ArrayList<>()).add(pos);
        }
    }

    private boolean ready(Poi poi) {
        for (int cx = (poi.x - POI_PAD) >> 4; cx <= (poi.x + POI_PAD) >> 4; cx++) {
            for (int cz = (poi.z - POI_PAD) >> 4; cz <= (poi.z + POI_PAD) >> 4; cz++) {
                if (!level.getChunkSource().hasChunk(cx, cz)) return false;
            }
        }
        return true;
    }

    private void build(Poi poi) {
        poi.built = true;
        Cornucopia.Design design = Cornucopia.load(poi.design);
        if (design == null) return;
        BlockPos at = new BlockPos(poi.x, 0, poi.z);
        int floor = arena.poiFloor(at, POI_PAD - 4);
        poi.centre = new BlockPos(poi.x, floor, poi.z);
        for (BlockPos pos : arena.placePoi(design, poi.centre, POI_PAD, 5)) {
            if (level.getBlockEntity(pos) instanceof ChestBlockEntity chest) {
                loot.fill(chest, 2);
                placed.computeIfAbsent(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4), k -> new ArrayList<>()).add(pos);
            }
        }
    }

    // --- what bots look for ---

    /** The nearest chest with something in it within {@code reach} blocks, or null. Empty ones are forgotten. */
    @Nullable BlockPos nearestChest(Vec3 from, double reach, java.util.function.Predicate<BlockPos> skip) {
        int r = (int) Math.ceil(reach / 16);
        int cx = Mth.floor(from.x) >> 4, cz = Mth.floor(from.z) >> 4;
        BlockPos best = null;
        double bestDist = reach * reach;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                List<BlockPos> chests = placed.get(ChunkPos.pack(cx + dx, cz + dz));
                if (chests == null) continue;
                for (Iterator<BlockPos> it = chests.iterator(); it.hasNext(); ) {
                    BlockPos pos = it.next();
                    double d = from.distanceToSqr(Vec3.atCenterOf(pos));
                    if (d >= bestDist || skip.test(pos)) continue;
                    if (!(level.getBlockEntity(pos) instanceof ChestBlockEntity chest) || chest.isEmpty()) {
                        it.remove();
                        continue;
                    }
                    bestDist = d;
                    best = pos;
                }
            }
        }
        return best;
    }

    // --- guardians ---

    boolean isGuardian(String name) {
        return guardians.containsKey(name);
    }

    java.util.Set<String> guardianNames() {
        return guardians.keySet();
    }

    /** Whether a guardian may go after this fighter: only near its point of interest. */
    boolean guardianMayTarget(String guardian, ServerPlayer p) {
        Poi poi = guardians.get(guardian);
        return poi != null && Mth.square(p.getX() - poi.centre.getX() - 0.5) + Mth.square(p.getZ() - poi.centre.getZ() - 0.5)
            <= GUARD_RANGE * GUARD_RANGE;
    }

    /** Wakes guardians when fighters come close, puts them to sleep when nobody has been near for a while. */
    void tickGuardians(int ticks, List<ServerPlayer> fighters, Kit kit) {
        if (ticks % 20 != 3) return;
        BotManager manager = BotManager.get();
        for (Poi poi : pois) {
            if (!poi.guarded || !poi.built) continue;
            double nearest = Double.MAX_VALUE;
            for (ServerPlayer f : fighters) {
                if (f.level() != level) continue;
                nearest = Math.min(nearest, Mth.square(f.getX() - poi.centre.getX()) + Mth.square(f.getZ() - poi.centre.getZ()));
            }
            if (nearest < WAKE * WAKE) poi.lastSeen = ticks;
            if (poi.guardian == null && nearest < WAKE * WAKE) {
                String name = guardianName(manager, poi);
                BotSettings settings = BotSettings.defaults().withKit(kit).withTier(Tier.T0).withMode(BotMode.FFA)
                    .withRespawn(false).withInvincible(true);
                SpawnPoint at = new SpawnPoint(level, Vec3.atBottomCenterOf(poi.centre).add(0, 1, 0), 0, 0);
                if (manager.spawn(name, settings, at).isEmpty()) {
                    poi.guardian = name;
                    guardians.put(name, poi);
                }
            } else if (poi.guardian != null && nearest > SLEEP * SLEEP && ticks - poi.lastSeen > SLEEP_TICKS) {
                manager.remove(poi.guardian);
                guardians.remove(poi.guardian);
                poi.guardian = null;
            }
        }
        if (ticks % 100 == 3) {
            for (String name : guardians.keySet()) {
                FakePlayer bot = manager.player(name);
                if (bot != null) restock(bot);
            }
        }
    }

    private static String guardianName(BotManager manager, Poi poi) {
        String name = "Guardian" + (poi.index + 1);
        for (int i = 2; !manager.nameFree(name); i++) name = "Guardian" + (poi.index + 1) + "_" + i;
        return name;
    }

    /** Infinite rockets, pearls and wind charges. */
    private static void restock(FakePlayer bot) {
        topUp(bot.getInventory(), Items.FIREWORK_ROCKET, 32);
        topUp(bot.getInventory(), Items.ENDER_PEARL, 16);
        topUp(bot.getInventory(), Items.WIND_CHARGE, 32);
        topUp(bot.getInventory(), Items.GOLDEN_APPLE, 32);
    }

    private static void topUp(Inventory inv, Item item, int to) {
        int have = 0;
        ItemStack first = null;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (s.is(item)) {
                have += s.getCount();
                if (first == null) first = s;
            }
        }
        if (have >= to) return;
        if (first != null) {
            first.setCount(Math.min(first.getMaxStackSize(), first.getCount() + to - have));
        } else {
            inv.add(new ItemStack(item, Math.min(to, item.getDefaultMaxStackSize())));
        }
    }

    /**
     * A guardian stays at its point of interest: it walks back when it strays and is put back when it gets far away
     * (an ender pearl, a knockback). @return true if it used the tick
     */
    boolean leash(FakePlayer bot, BotBrain brain) {
        Poi poi = guardians.get(Duel.name(bot));
        if (poi == null) return false;
        Vec3 home = Vec3.atBottomCenterOf(poi.centre).add(0, 1, 0);
        double d = bot.position().subtract(home).horizontalDistance();
        if (d > LEASH_MAX || bot.getY() < home.y - 24) {
            brain.cancelAction();
            Duel.move(bot, new SpawnPoint(level, home, bot.getYRot(), 0));
            return true;
        }
        if (d > LEASH && (brain.target() == null || !guardianMayTarget(Duel.name(bot), brain.target()))) {
            brain.cancelAction();
            brain.roam.travel(home);
            return true;
        }
        return false;
    }

    /** Where an idle guardian wanders: its own point of interest. */
    Roam.@Nullable Area guardArea(String name) {
        Poi poi = guardians.get(name);
        return poi == null ? null : new Roam.Area(poi.centre.getX() + 0.5, poi.centre.getZ() + 0.5, 10, 0);
    }

    void removeGuardians() {
        BotManager manager = BotManager.get();
        guardians.keySet().forEach(manager::remove);
        guardians.clear();
        pois.forEach(p -> p.guardian = null);
    }
}
