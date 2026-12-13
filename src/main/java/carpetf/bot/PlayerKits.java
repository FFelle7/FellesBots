package carpetf.bot;

import carpetf.CarpetF;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Kits players save from their own inventory with {@code /ckit}, kept in config/carpetf/custom-kits.json so they
 * survive restarts and new worlds. {@code /kit} gives these and the bundled {@link KitRegistry} kits.
 */
public final class PlayerKits {
    private static final Pattern VALID_NAME = Pattern.compile("[a-z0-9_-]{1,24}");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    /** name -> slot number -> item, as saved. Items that no longer parse are kept in the file, not thrown away. */
    private static final Map<String, JsonObject> KITS = new TreeMap<>();
    /** False if the file exists but couldn't be read: saving would overwrite the kits in it. */
    private static boolean writable = true;

    private PlayerKits() {
    }

    static void load() {
        KITS.clear();
        writable = true;
        Path file = file();
        if (!Files.exists(file)) return;
        try {
            JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject().entrySet()
                .forEach(e -> KITS.put(e.getKey(), e.getValue().getAsJsonObject()));
        } catch (IOException | RuntimeException e) {
            writable = false;
            CarpetF.LOGGER.error("Could not read {}", file, e);
        }
    }

    /** Custom and bundled kit names, for suggestions and the list. */
    public static List<String> names() {
        List<String> names = new ArrayList<>(KITS.keySet());
        names.addAll(KitRegistry.names());
        return names;
    }

    public static List<String> customNames() {
        return List.copyOf(KITS.keySet());
    }

    /** Saves everything the player carries, armor and offhand included. @return what happened, or an error */
    public static Result save(ServerPlayer player, String rawName) {
        String name = rawName.toLowerCase(Locale.ROOT);
        if (!VALID_NAME.matcher(name).matches()) return Result.error("Kit names are 1-24 letters, digits, _ or -.");
        if (name.equals("delete") || KitRegistry.find(name).isPresent()) {
            return Result.error("\"" + name + "\" is taken. Pick another name.");
        }
        if (!writable) return Result.error("The custom kit file is damaged; fix or move it first.");
        DynamicOps<JsonElement> ops = ops(player);
        JsonObject items = new JsonObject();
        List<ItemStack> slots = Kit.snapshot(name, player).slots();
        for (int i = 0; i < slots.size(); i++) {
            ItemStack stack = slots.get(i);
            if (stack.isEmpty()) continue;
            Optional<JsonElement> encoded = ItemStack.CODEC.encodeStart(ops, stack)
                .resultOrPartial(error -> CarpetF.LOGGER.warn("Kit {}: {}", name, error));
            if (encoded.isEmpty()) return Result.error("Couldn't save " + stack.getHoverName().getString() + ".");
            items.add(Integer.toString(i), encoded.get());
        }
        if (items.isEmpty()) return Result.error("Your inventory is empty.");
        JsonObject previous = KITS.put(name, items);
        if (!write()) {
            if (previous == null) KITS.remove(name);
            else KITS.put(name, previous);
            return Result.error("Couldn't write the kit file (see the server log).");
        }
        return Result.ok((previous == null ? "Saved" : "Updated") + " kit " + name + " (" + items.size()
            + " slots). Equip it with /kit " + name);
    }

    public static Result delete(String rawName) {
        String name = rawName.toLowerCase(Locale.ROOT);
        if (!writable) return Result.error("The custom kit file is damaged; fix or move it first.");
        JsonObject removed = KITS.remove(name);
        if (removed == null) return Result.error("There's no custom kit called " + name + ".");
        if (!write()) {
            KITS.put(name, removed);
            return Result.error("Couldn't write the kit file (see the server log).");
        }
        return Result.ok("Deleted kit " + name + ".");
    }

    /** A custom kit as a {@link Kit} (for matches and menus), or empty if there is none or it doesn't load. */
    public static Optional<Kit> kit(String rawName, net.minecraft.core.HolderLookup.Provider registries) {
        String name = rawName.toLowerCase(Locale.ROOT);
        JsonObject items = KITS.get(name);
        if (items == null) return Optional.empty();
        DynamicOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
        List<ItemStack> slots = new ArrayList<>(Collections.nCopies(Kit.SIZE, ItemStack.EMPTY));
        for (Map.Entry<String, JsonElement> e : items.entrySet()) {
            int slot;
            try {
                slot = Integer.parseInt(e.getKey());
            } catch (NumberFormatException ex) {
                return Optional.empty();
            }
            ItemStack stack = ItemStack.CODEC.parse(ops, e.getValue()).result().orElse(null);
            if (stack == null || slot < 0 || slot >= Kit.SIZE) return Optional.empty();
            slots.set(slot, stack);
        }
        return Optional.of(new Kit(name, slots));
    }

    /** Replaces the player's whole inventory with the kit. */
    public static Result equip(ServerPlayer player, String rawName) {
        BotManager manager = BotManager.get();
        if (manager.inMatch(player)) return Result.error("Leave your current match first.");
        if (!player.isAlive() || player.isSpectator()) return Result.error("You can't take a kit right now.");
        String name = rawName.toLowerCase(Locale.ROOT);
        Kit kit = KitRegistry.find(name).orElse(null);
        if (kit == null) {
            JsonObject items = KITS.get(name);
            if (items == null) return Result.error("No kit called " + name + ". /kit lists them.");
            DynamicOps<JsonElement> ops = ops(player);
            List<ItemStack> slots = new ArrayList<>(Collections.nCopies(Kit.SIZE, ItemStack.EMPTY));
            for (Map.Entry<String, JsonElement> e : items.entrySet()) {
                int slot = Integer.parseInt(e.getKey());
                ItemStack stack = ItemStack.CODEC.parse(ops, e.getValue()).result().orElse(null);
                // All or nothing: never wipe an inventory for a kit that can't be given in full.
                if (stack == null || slot < 0 || slot >= Kit.SIZE) {
                    return Result.error("Kit " + name + " has an item this version can't load; nothing changed.");
                }
                slots.set(slot, stack);
            }
            kit = new Kit(name, slots);
        }
        player.closeContainer();
        player.stopUsingItem();
        kit.apply(player);
        return Result.ok("Equipped kit " + name + ".");
    }

    public record Result(boolean success, String message) {
        static Result ok(String message) {
            return new Result(true, message);
        }

        static Result error(String message) {
            return new Result(false, message);
        }
    }

    private static DynamicOps<JsonElement> ops(ServerPlayer player) {
        return player.registryAccess().createSerializationContext(JsonOps.INSTANCE);
    }

    private static boolean write() {
        Path file = file();
        JsonObject root = new JsonObject();
        KITS.forEach(root::add);
        try {
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temp, GSON.toJson(root), StandardCharsets.UTF_8);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            CarpetF.LOGGER.error("Could not save {}", file, e);
            return false;
        }
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("carpetf").resolve("custom-kits.json");
    }
}
