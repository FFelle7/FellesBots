package carpetf.bot;

import carpetf.CarpetF;
import carpetf.mixin.PlayerListInvoker;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * A match replaces a player's inventory, game mode and position. Memory alone isn't enough to give them back: the
 * world autosaves the player with the match's kit, so a crash or a killed process would leave them with that for good.
 * This keeps their own things in the world folder ({@code carpetf_recovery/<uuid>.json}) for as long as a match has
 * them, and hands them back when the player next joins (or respawns) if the match never could.
 *
 * <p>For a mode: {@link #store} before taking anything, {@link #finish} once everything is back.
 */
public final class PlayerRecovery {
    private static final String FOLDER = "carpetf_recovery";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static @Nullable Path folder;

    private PlayerRecovery() {
    }

    static void load(MinecraftServer server) {
        folder = server.getWorldPath(LevelResource.ROOT).resolve(FOLDER);
    }

    static void unload() {
        folder = null;
    }

    /**
     * Keeps everything this player carries, their game mode and where they are. Call it before taking any of it.
     *
     * @return false if it could not be kept; the match must leave the player alone then
     */
    public static boolean store(ServerPlayer player) {
        Path file = file(player.getUUID());
        // Something is still waiting to be given back: that is the player's own, what they carry now may not be.
        if (file == null || pending(player.getUUID())) return false;
        DynamicOps<JsonElement> ops = ops(player);
        JsonObject items = new JsonObject();
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.isEmpty()) continue;
            JsonElement encoded = ItemStack.CODEC.encodeStart(ops, stack)
                .resultOrPartial(error -> CarpetF.LOGGER.warn("Can't keep an item of {}: {}", Duel.name(player), error)).orElse(null);
            if (encoded == null) return false;
            items.add(Integer.toString(i), encoded);
        }
        JsonObject root = new JsonObject();
        root.addProperty("name", Duel.name(player));
        root.addProperty("saved", java.time.Instant.now().toString());
        root.addProperty("dimension", player.level().dimension().identifier().toString());
        root.addProperty("x", player.getX());
        root.addProperty("y", player.getY());
        root.addProperty("z", player.getZ());
        root.addProperty("yaw", player.getYRot());
        root.addProperty("pitch", player.getXRot());
        root.addProperty("gameMode", player.gameMode().getName());
        root.addProperty("selected", inventory.getSelectedSlot());
        root.add("items", items);
        try {
            JsonObject state = new JsonObject();
            state.addProperty("level", player.experienceLevel);
            state.addProperty("progress", player.experienceProgress);
            state.addProperty("total", player.totalExperience);
            state.addProperty("food", player.getFoodData().getFoodLevel());
            state.addProperty("saturation", player.getFoodData().getSaturationLevel());
            state.add("effects", MobEffectInstance.CODEC.listOf()
                .encodeStart(ops, List.copyOf(player.getActiveEffects())).getOrThrow());
            root.add("state", state);
            SafeFiles.write(file, GSON.toJson(root), true);
            return true;
        } catch (IOException | RuntimeException e) {
            CarpetF.LOGGER.error("Could not write {}", file, e);
            return false;
        }
    }

    /** Whether this player's own things are still waiting for them. */
    public static boolean pending(UUID id) {
        Path file = file(id);
        try {
            return file != null && Files.exists(file) && Files.size(file) > 2;
        } catch (IOException e) {
            return true;
        }
    }

    /**
     * The match gave everything back itself. Saves the player first, so there is no moment where neither their saved
     * data nor the recovery file has their things.
     */
    public static void finish(ServerPlayer player) {
        if (!pending(player.getUUID())) return;
        try {
            ((PlayerListInvoker) player.level().getServer().getPlayerList()).carpetf$save(player);
        } catch (RuntimeException e) {
            CarpetF.LOGGER.error("Could not save {}; their things stay in the recovery file", Duel.name(player), e);
            return;
        }
        discard(player.getUUID());
    }

    /** Nothing was taken after all, so there is nothing to give back. */
    public static void discard(UUID id) {
        Path file = file(id);
        if (file == null) return;
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            // Left behind, it would put an old inventory over a newer one at the next join. Empty counts as gone.
            try {
                Files.writeString(file, "{}", StandardCharsets.UTF_8);
            } catch (IOException again) {
                CarpetF.LOGGER.error("Delete {} by hand before this player joins again", file, again);
            }
        }
    }

    // Older recovery files contain only the original inventory and location. Decode new fields
    // before mutating the player so a damaged record cannot leave a half-restored inventory.
    private record State(int level, float progress, int total, int food, float saturation, List<MobEffectInstance> effects) {
        static State read(JsonObject state, DynamicOps<JsonElement> ops) {
            return new State(state.get("level").getAsInt(), state.get("progress").getAsFloat(),
                state.get("total").getAsInt(), state.get("food").getAsInt(), state.get("saturation").getAsFloat(),
                MobEffectInstance.CODEC.listOf().parse(ops, state.get("effects")).getOrThrow());
        }

        void apply(ServerPlayer player) {
            player.setExperienceLevels(level);
            player.experienceProgress = progress;
            player.totalExperience = total;
            player.getFoodData().setFoodLevel(food);
            player.getFoodData().setSaturation(saturation);
            for (MobEffectInstance effect : effects) player.addEffect(effect);
        }
    }

    /** Gives back what {@link #store} kept, all of it or nothing. @return false if there was nothing to give back */
    public static boolean restore(ServerPlayer player) {
        Path file = file(player.getUUID());
        if (file == null || !pending(player.getUUID())) return false;
        Map<Integer, ItemStack> items = new TreeMap<>();
        JsonObject root;
        State state;
        try {
            root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            DynamicOps<JsonElement> ops = ops(player);
            state = root.has("state") ? State.read(root.getAsJsonObject("state"), ops) : null;
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("items").entrySet()) {
                int slot = Integer.parseInt(e.getKey());
                if (slot < 0 || slot >= player.getInventory().getContainerSize()) throw new IllegalStateException("slot " + slot);
                items.put(slot, ItemStack.CODEC.parse(ops, e.getValue()).getOrThrow());
            }
        } catch (IOException | RuntimeException e) {
            CarpetF.LOGGER.error("Could not give {} their things back from {}", Duel.name(player), file, e);
            SafeFiles.setAside(file);
            player.sendSystemMessage(Component.literal("Your things from an interrupted match could not be loaded. They are kept in the world's "
                + FOLDER + " folder; ask an operator.").withStyle(ChatFormatting.RED));
            return false;
        }
        player.stopUsingItem();
        player.closeContainer();
        player.removeAllEffects();
        player.clearFire();
        GameType mode = GameType.byName(text(root, "gameMode"), GameType.SURVIVAL);
        if (player.gameMode() != mode) player.setGameMode(mode);
        Identifier dimension = Identifier.tryParse(text(root, "dimension"));
        ServerLevel level = dimension == null ? null
            : player.level().getServer().getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        if (level != null) {
            Duel.move(player, new SpawnPoint(level, new Vec3(number(root, "x"), number(root, "y"), number(root, "z")),
                (float) number(root, "yaw"), (float) number(root, "pitch")));
        }
        Inventory inventory = player.getInventory();
        inventory.clearContent();
        items.forEach(inventory::setItem);
        int selected = (int) number(root, "selected");
        if (Inventory.isHotbarSlot(selected)) inventory.setSelectedSlot(selected);
        player.inventoryMenu.broadcastChanges();
        if (state != null) state.apply(player);
        player.setHealth(player.getMaxHealth());
        finish(player);
        CarpetF.LOGGER.info("Gave {} their own things back after an interrupted match", Duel.name(player));
        player.sendSystemMessage(Component.literal("A match was interrupted: your own items and place are back.")
            .withStyle(ChatFormatting.GRAY));
        return true;
    }

    /** A player joined or respawned: if a match still owes them their things, they get them on the next tick. */
    public static void check(ServerPlayer player) {
        BotManager manager = BotManager.current();
        if (manager == null || player instanceof FakePlayer || !pending(player.getUUID())) return;
        UUID id = player.getUUID();
        manager.schedule(1, () -> {
            ServerPlayer now = manager.server().getPlayerList().getPlayer(id);
            // Dead: after they respawn. In a match: that one gives them back.
            if (now != null && now.isAlive() && !manager.inMatch(now)) restore(now);
        });
    }

    private static @Nullable Path file(UUID id) {
        return folder == null ? null : folder.resolve(id + ".json");
    }

    private static DynamicOps<JsonElement> ops(ServerPlayer player) {
        return player.registryAccess().createSerializationContext(JsonOps.INSTANCE);
    }

    private static String text(JsonObject root, String key) {
        JsonElement value = root.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    private static double number(JsonObject root, String key) {
        JsonElement value = root.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() ? value.getAsDouble() : 0;
    }
}
