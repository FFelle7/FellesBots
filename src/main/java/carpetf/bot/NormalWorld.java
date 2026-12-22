package carpetf.bot;

import carpetf.CarpetF;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.pack.PackActivationType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The vanilla-generated second overworld behind {@code /normal} (dimension {@code carpetf:normal}), and
 * {@code /back}. While a player is "in normal mode" their respawn point is in that world; the one they had before is
 * kept (in the world folder, so it survives restarts) and given back when they return.
 */
public final class NormalWorld {
    public static final ResourceKey<Level> KEY = ResourceKey.create(Registries.DIMENSION,
        Identifier.fromNamespaceAndPath("carpetf", "normal"));
    private static final String FILE = "carpetf_normal.json";
    /** Pets and mounts this close come along. */
    private static final double COMPANION_RANGE = 32;
    private static final int LAND_STEP = 48;
    private static final int LAND_RINGS = 60;
    private static final int SAFE_RADIUS = 16;

    /** A position in some dimension. */
    private record Place(String dimension, double x, double y, double z, float yaw, float pitch) {
        static Place of(ServerPlayer p) {
            return new Place(p.level().dimension().identifier().toString(), p.getX(), p.getY(), p.getZ(), p.getYRot(),
                p.getXRot());
        }

        Vec3 pos() {
            return new Vec3(x, y, z);
        }
    }

    private static final class State {
        /** Set while the player is in normal mode: where they came from. */
        @Nullable Place home;
        /** Their respawn point from before, as JSON (null: none, the world spawn). */
        @Nullable JsonElement homeRespawn;
        /** Where they last were in the normal world. */
        @Nullable Place normal;
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<UUID, State> STATES = new HashMap<>();
    private static @Nullable Path file;

    private NormalWorld() {
    }

    /**
     * Called from the mod initializer. Worlds only get this dimension where something can send players to it:
     * {@code /normal} is a command of the PvP mods built on F-Bots, and without one it would be an unused world in every
     * save. It also stays wherever someone has been in it, so what they built there never goes missing.
     */
    public static void addDimension() {
        FabricLoader loader = FabricLoader.getInstance();
        if (!Boolean.getBoolean("carpetf.normalWorld")
            && loader.getAllMods().stream().map(ModContainer::getMetadata).noneMatch(NormalWorld::usesBots)
            && !usedIn(loader.getGameDir()) && !usedIn(loader.getGameDir().resolve("saves"))) {
            return;
        }
        loader.getModContainer("carpetf").ifPresent(own -> ResourceLoader.registerBuiltinPack(
            Identifier.fromNamespaceAndPath("carpetf", "normal_world"), own, PackActivationType.ALWAYS_ENABLED));
    }

    private static boolean usesBots(ModMetadata mod) {
        return mod.getId().startsWith("riftlands")
            || mod.getDependencies().stream().anyMatch(d -> d.getKind().isPositive() && d.getModId().equals("carpetf"));
    }

    /** Whether one of the worlds in {@code folder} has had a player in the normal world. */
    static boolean usedIn(Path folder) {
        if (!Files.isDirectory(folder)) return false;
        try (DirectoryStream<Path> worlds = Files.newDirectoryStream(folder)) {
            for (Path world : worlds) {
                Path file = world.resolve(FILE);
                // Every world used to get the file; an empty one is just "{}".
                if (Files.isRegularFile(file) && Files.size(file) > 4) return true;
            }
        } catch (IOException | DirectoryIteratorException e) {
            CarpetF.LOGGER.warn("Could not look for worlds in {}; keeping the normal world", folder, e);
            return true;
        }
        return false;
    }

    // --- /normal ---

    /** Into the normal world, or back out of it. @param bringBots also move the loose bots @return an error, or empty */
    public static Optional<String> toggle(ServerPlayer player, boolean bringBots) {
        BotManager manager = BotManager.get();
        if (manager.inMatch(player)) return Optional.of("Leave your current match first.");
        if (!player.isAlive()) return Optional.of("Respawn first.");
        MinecraftServer server = player.level().getServer();
        ServerLevel normal = server.getLevel(KEY);
        if (normal == null) return Optional.of("The normal world did not load. Restart the server with this F-Bots version.");

        ServerLevel from = player.level();
        boolean leaving = from.dimension() == KEY;
        State state = state(player);
        SpawnPoint to = leaving ? home(server, state) : entry(normal, state, player);

        List<Entity> companions = companions(player);
        int petsAndMounts = companions.size();
        player.stopRiding();
        if (!player.teleportTo(to.level(), to.pos().x, to.pos().y, to.pos().z, Set.of(), to.yaw(), to.pitch(), true)) {
            return Optional.of("Could not teleport you.");
        }
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0;
        if (leaving) restore(player);

        for (int i = 0; i < companions.size(); i++) {
            Entity e = companions.get(i);
            Vec3 spot = around(to.level(), to.pos(), i);
            e.teleportTo(to.level(), spot.x, spot.y, spot.z, Set.of(), e.getYRot(), e.getXRot(), true);
        }
        int bots = bringBots ? manager.bringBots(from, to.level(), to.pos(), petsAndMounts) : 0;

        StringBuilder text = new StringBuilder(leaving ? "Back in your world" : "Welcome to the normal world");
        if (bots > 0) text.append(" · ").append(bots).append(bots == 1 ? " bot" : " bots").append(" came along");
        if (!leaving) text.append(" · /normal to go back");
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(text.toString()));
        return Optional.empty();
    }

    private static SpawnPoint entry(ServerLevel normal, State state, ServerPlayer player) {
        Place last = state.normal;
        if (last != null) {
            normal.getChunk(Mth.floor(last.x()) >> 4, Mth.floor(last.z()) >> 4);
            Vec3 pos = last.pos();
            if (BotWorld.blocksMovement(normal, BlockPos.containing(pos).above())) pos = Duel.ground(normal, pos);
            return new SpawnPoint(normal, pos, last.yaw(), last.pitch());
        }
        return new SpawnPoint(normal, land(normal, player.getBlockX(), player.getBlockZ()), player.getYRot(), 0);
    }

    /** The closest dry ground to x/z, so nobody's first visit starts in the middle of an ocean. */
    private static Vec3 land(ServerLevel level, int x, int z) {
        var generator = level.getChunkSource().getGenerator();
        var noise = level.getChunkSource().randomState();
        for (int ring = 0; ring <= LAND_RINGS; ring++) {
            for (int gx = -ring; gx <= ring; gx++) {
                for (int gz = -ring; gz <= ring; gz++) {
                    if (Math.max(Math.abs(gx), Math.abs(gz)) != ring) continue;
                    int px = x + gx * LAND_STEP;
                    int pz = z + gz * LAND_STEP;
                    if (generator.getBaseHeight(px, pz, Heightmap.Types.OCEAN_FLOOR_WG, level, noise)
                        <= level.getSeaLevel() + 1) continue;
                    Vec3 top = top(level, px, pz);
                    BlockPos feet = BlockPos.containing(top);
                    if (BotWorld.solidTop(level, feet.below()) && !BotWorld.isDangerous(level, feet.below())
                        && level.getBlockState(feet).getFluidState().isEmpty()) {
                        return top;
                    }
                }
            }
        }
        return top(level, x, z);
    }

    private static Vec3 top(ServerLevel level, int x, int z) {
        level.getChunk(x >> 4, z >> 4);
        return new Vec3(x + 0.5, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z + 0.5);
    }

    /** Where {@code /normal} takes someone back to: where they came from, else the world spawn. */
    private static SpawnPoint home(MinecraftServer server, State state) {
        Place home = state.home;
        if (home != null) {
            ServerLevel level = level(server, home.dimension());
            if (level != null) return new SpawnPoint(level, home.pos(), home.yaw(), home.pitch());
        }
        LevelData.RespawnData spawn = server.overworld().getRespawnData();
        ServerLevel level = server.overworld();
        BlockPos pos = spawn.globalPos().pos();
        level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
        return new SpawnPoint(level, Duel.ground(level, Vec3.atBottomCenterOf(pos)), spawn.yaw(), spawn.pitch());
    }

    private static @Nullable ServerLevel level(MinecraftServer server, @Nullable String id) {
        Identifier dimension = id == null ? null : Identifier.tryParse(id);
        return dimension == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
    }

    /** The mount the player is on and their pets nearby that aren't told to sit. */
    private static List<Entity> companions(ServerPlayer player) {
        List<Entity> found = new ArrayList<>(player.level().getEntities(player,
            player.getBoundingBox().inflate(COMPANION_RANGE),
            e -> e instanceof TamableAnimal pet && pet.isAlive() && !pet.isOrderedToSit() && pet.getOwner() == player));
        Entity mount = player.getVehicle();
        if (mount != null && !(mount instanceof ServerPlayer) && !found.contains(mount)) found.add(mount);
        return found;
    }

    /** A standing spot in a ring around {@code center}, a different one for each {@code index}. */
    static Vec3 around(ServerLevel level, Vec3 center, int index) {
        double angle = index * 2.39996; // golden angle: no two on top of each other
        double radius = 2.5 + Math.sqrt(index);
        Vec3 at = center.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
        level.getChunk(Mth.floor(at.x) >> 4, Mth.floor(at.z) >> 4);
        return Duel.ground(level, at);
    }

    // --- hooks: changing dimension, teleporting, respawning ---

    /** Called as a player is about to teleport: remembers what's needed to bring them back. */
    public static void beforeTeleport(ServerPlayer player, ServerLevel to) {
        if (player instanceof FakePlayer || file == null) return;
        ServerLevel from = player.level();
        if (from == to) return;
        if (to.dimension() == KEY) {
            State state = state(player);
            if (state.home == null) {
                state.home = Place.of(player);
                ServerPlayer.RespawnConfig config = player.getRespawnConfig();
                state.homeRespawn = config == null ? null
                    : ServerPlayer.RespawnConfig.CODEC.encodeStart(ops(player), config).result().orElse(null);
                save();
            }
        } else if (from.dimension() == KEY) {
            state(player).normal = Place.of(player);
            save();
        }
    }

    /** Called after a player teleported: arriving in the normal world moves the respawn point there. */
    public static void afterTeleport(ServerPlayer player, ServerLevel from) {
        if (player instanceof FakePlayer || file == null || from == player.level()) return;
        if (player.level().dimension() == KEY) setSpawnHere(player);
        else if (player.level().dimension() == Level.OVERWORLD) restore(player);
    }

    /** A death in normal mode that ended up in the other world anyway (the spawn point was lost). */
    public static void afterRespawn(ServerPlayer player) {
        if (player instanceof FakePlayer || file == null) return;
        if (player.level().dimension() == Level.OVERWORLD) restore(player);
    }

    /**
     * Someone was teleported on purpose (a command, the bot menu, /back). Inside the normal world that also becomes
     * where they respawn.
     */
    public static void teleported(Entity entity) {
        if (!(entity instanceof ServerPlayer player) || file == null) return;
        if (player instanceof FakePlayer bot) {
            BotManager.get().teleported(bot);
        } else if (player.level().dimension() == KEY) {
            setSpawnHere(player);
        }
    }

    private static void setSpawnHere(ServerPlayer player) {
        ServerLevel level = player.level();
        BlockPos feet = standBelow(level, BlockPos.containing(player.getX(), player.getY() + 0.01, player.getZ()));
        player.setRespawnPosition(new ServerPlayer.RespawnConfig(
            LevelData.RespawnData.of(level.dimension(), feet, player.getYRot(), 0), true), false);
    }

    /** The first place at or below {@code from} to stand on (someone flying doesn't respawn in mid-air). */
    private static BlockPos standBelow(ServerLevel level, BlockPos from) {
        for (BlockPos feet = from; feet.getY() > level.getMinY(); feet = feet.below()) {
            if (BotWorld.solidTop(level, feet.below()) || !level.getBlockState(feet.below()).getCollisionShape(level, feet.below()).isEmpty()) {
                return BotWorld.isDangerous(level, feet) || BotWorld.isDangerous(level, feet.below()) ? from : feet;
            }
        }
        return from;
    }

    /** Leaves normal mode: the respawn point from before comes back. Does nothing outside normal mode. */
    private static void restore(ServerPlayer player) {
        State state = STATES.get(player.getUUID());
        if (state == null || state.home == null) return;
        ServerPlayer.RespawnConfig config = state.homeRespawn == null ? null
            : ServerPlayer.RespawnConfig.CODEC.parse(ops(player), state.homeRespawn)
                .resultOrPartial(e -> CarpetF.LOGGER.warn("{}'s old respawn point can't be read ({}); they get the world spawn: {}",
                    Duel.name(player), e, state.homeRespawn)).orElse(null);
        player.setRespawnPosition(config, false);
        state.home = null;
        state.homeRespawn = null;
        save();
    }

    // --- /back ---

    /** To where the player last died. @return an error, or empty */
    public static Optional<String> back(ServerPlayer player) {
        if (BotManager.get().inMatch(player)) return Optional.of("Leave your current match first.");
        if (!player.isAlive()) return Optional.of("Respawn first.");
        Optional<GlobalPos> death = player.getLastDeathLocation();
        if (death.isEmpty()) return Optional.of("You haven't died yet.");
        ServerLevel level = player.level().getServer().getLevel(death.get().dimension());
        if (level == null) return Optional.of("The world you died in isn't loaded.");
        Vec3 spot = safeSpot(level, death.get().pos());
        if (spot == null) return Optional.of("There's nowhere safe to stand near your death spot (lava or void).");
        player.stopRiding();
        if (!player.teleportTo(level, spot.x, spot.y, spot.z, Set.of(), player.getYRot(), player.getXRot(), true)) {
            return Optional.of("Could not teleport you.");
        }
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0;
        teleported(player);
        BlockPos at = death.get().pos();
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
            "Back at your death spot (" + at.getX() + " " + at.getY() + " " + at.getZ() + ")"));
        return Optional.empty();
    }

    /** The closest place to {@code death} with room to stand (or swim) and no lava or fire, or null. */
    private static @Nullable Vec3 safeSpot(ServerLevel level, BlockPos death) {
        int y = Mth.clamp(death.getY(), level.getMinY() + 1, level.getMaxY() - 1);
        BlockPos start = new BlockPos(death.getX(), y, death.getZ());
        level.getChunk(start.getX() >> 4, start.getZ() >> 4);
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos feet : BlockPos.betweenClosed(start.offset(-SAFE_RADIUS, -SAFE_RADIUS, -SAFE_RADIUS),
            start.offset(SAFE_RADIUS, SAFE_RADIUS, SAFE_RADIUS))) {
            double distance = feet.distSqr(start);
            if (distance >= bestDistance || feet.getY() <= level.getMinY() || !standable(level, feet)) continue;
            best = feet.immutable();
            bestDistance = distance;
        }
        return best == null ? null : Vec3.atBottomCenterOf(best);
    }

    private static boolean standable(ServerLevel level, BlockPos feet) {
        if (BotWorld.blocksMovement(level, feet) || BotWorld.blocksMovement(level, feet.above())
            || BotWorld.isDangerous(level, feet) || BotWorld.isDangerous(level, feet.above())
            || BotWorld.isDangerous(level, feet.below())) {
            return false;
        }
        return BotWorld.solidTop(level, feet.below())
            || level.getFluidState(feet).is(net.minecraft.tags.FluidTags.WATER);
    }

    // --- saving ---

    private static State state(ServerPlayer player) {
        return STATES.computeIfAbsent(player.getUUID(), id -> new State());
    }

    private static com.mojang.serialization.DynamicOps<JsonElement> ops(ServerPlayer player) {
        return player.registryAccess().createSerializationContext(JsonOps.INSTANCE);
    }

    static void load(MinecraftServer server) {
        STATES.clear();
        file = server.getWorldPath(LevelResource.ROOT).resolve(FILE);
        if (!Files.exists(file)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : root.entrySet()) {
                State state = GSON.fromJson(e.getValue(), State.class);
                if (state != null) STATES.put(UUID.fromString(e.getKey()), state);
            }
        } catch (IOException | RuntimeException e) {
            CarpetF.LOGGER.error("Could not read all of {}", file, e);
            // The next save would wipe the rest: the way home and the old respawn point of everyone in the normal world.
            if (SafeFiles.setAside(file) == null) file = null;
        }
    }

    static void unload() {
        save();
        STATES.clear();
        file = null;
    }

    private static void save() {
        if (file == null) return;
        JsonObject root = new JsonObject();
        STATES.forEach((id, state) -> {
            if (state.home != null || state.normal != null) root.add(id.toString(), GSON.toJsonTree(state));
        });
        // Most worlds never use it, so they don't get a file for it either.
        if (root.isEmpty() && !Files.exists(file)) return;
        try {
            SafeFiles.write(file, GSON.toJson(root), false);
        } catch (IOException e) {
            CarpetF.LOGGER.error("Could not save {}", file, e);
        }
    }
}
