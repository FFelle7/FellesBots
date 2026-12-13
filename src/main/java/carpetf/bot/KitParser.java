package carpetf.bot;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Unit;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.minecraft.world.item.equipment.trim.TrimMaterial;
import net.minecraft.world.item.equipment.trim.TrimPattern;
import net.minecraft.core.component.DataComponents;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads kits in the EssentialsX kits.yml line format: {@code slot:0 diamond_sword 1 sharpness:5}.
 */
final class KitParser {
    private static final Pattern KIT_HEADER = Pattern.compile("^(\\s*)([A-Za-z0-9_.+-]+):\\s*$");
    private static final Pattern ITEM = Pattern.compile("^\\s*-\\s+(.*)$");
    private static final List<String> RESERVED_KEYS = List.of("kits", "items", "delay");
    private static final List<String> POTION_SUFFIXES = List.of("_splash_potion", "_lingering_potion", "_tipped_arrow", "_potion");

    private final HolderLookup.Provider registries;
    private final List<String> warnings = new ArrayList<>();

    KitParser(HolderLookup.Provider registries) {
        this.registries = registries;
    }

    List<String> warnings() {
        return Collections.unmodifiableList(warnings);
    }

    /** @param source file name used in warnings */
    Map<String, Kit> parse(String text, String source) {
        Map<String, List<ItemStack>> kits = new LinkedHashMap<>();
        String kit = null;
        List<String> lines = joinContinuations(text);
        for (String line : lines) {
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            Matcher header = KIT_HEADER.matcher(line);
            if (header.matches() && !RESERVED_KEYS.contains(header.group(2).toLowerCase(Locale.ROOT))) {
                kit = header.group(2).toLowerCase(Locale.ROOT);
                kits.put(kit, new ArrayList<>(Collections.nCopies(Kit.SIZE, ItemStack.EMPTY)));
                continue;
            }
            Matcher item = ITEM.matcher(line);
            if (item.matches() && kit != null) {
                parseItemLine(unquote(item.group(1)), kits.get(kit), source + " kit " + kit);
            }
        }
        Map<String, Kit> result = new LinkedHashMap<>();
        kits.forEach((name, items) -> result.put(name, new Kit(name, items)));
        return result;
    }

    /** Joins YAML line continuations: a quoted value ending in a backslash, or a plain value wrapped onto the next line. */
    private static List<String> joinContinuations(String text) {
        List<String> out = new ArrayList<>();
        String[] raw = text.replace("\r\n", "\n").split("\n");
        for (int i = 0; i < raw.length; i++) {
            StringBuilder line = new StringBuilder(raw[i]);
            boolean quoted = ITEM.matcher(raw[i]).matches() && raw[i].strip().substring(1).strip().startsWith("\"");
            while (i + 1 < raw.length) {
                String next = raw[i + 1];
                if (quoted && line.toString().endsWith("\\")) {
                    line.setLength(line.length() - 1);
                    line.append(next.strip());
                } else if (quoted && !line.toString().strip().endsWith("\"")) {
                    line.append(next.strip());
                } else if (!quoted && ITEM.matcher(raw[i]).matches() && isWrappedPlain(next)) {
                    line.append(' ').append(next.strip());
                } else {
                    break;
                }
                i++;
            }
            out.add(line.toString());
        }
        return out;
    }

    private static boolean isWrappedPlain(String next) {
        String s = next.strip();
        return !s.isEmpty() && !s.startsWith("-") && !s.startsWith("#") && !KIT_HEADER.matcher(next).matches()
            && !s.contains(": ") && next.length() - next.stripLeading().length() >= 6;
    }

    private static String unquote(String value) {
        String v = value.strip();
        if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
            v = v.substring(1, v.length() - 1).replace("\\r", "").replace("\\n", "").replace("\\\"", "\"");
        }
        return v;
    }

    private void parseItemLine(String line, List<ItemStack> slots, String where) {
        List<String> tokens = new ArrayList<>(Arrays.asList(line.split("\\s+")));
        int slot = -1;
        if (!tokens.isEmpty() && tokens.getFirst().toLowerCase(Locale.ROOT).startsWith("slot:")) {
            slot = parseInt(tokens.removeFirst().substring(5), -1);
        }
        if (slot < 0) {
            slot = slots.indexOf(ItemStack.EMPTY);
        }
        if (slot < 0 || slot >= Kit.SIZE || tokens.isEmpty()) {
            warnings.add(where + ": bad slot in '" + line + "'");
            return;
        }
        int target = slot;
        parsePlain(tokens, where).ifPresent(s -> slots.set(target, s));
    }

    // --- plain lines ---

    private Optional<ItemStack> parsePlain(List<String> tokens, String where) {
        String id = stripNamespace(tokens.getFirst().toLowerCase(Locale.ROOT));
        Optional<ItemStack> base = potionItem(id).or(() -> identifier(id).flatMap(BuiltInRegistries.ITEM::getOptional)
            .filter(item -> item != Items.AIR).map(ItemStack::new));
        if (base.isEmpty()) {
            warnings.add(where + ": unknown item " + id);
            return Optional.empty();
        }
        ItemStack stack = base.get();
        int metaStart = 1;
        if (tokens.size() > 1 && tokens.get(1).matches("\\d+")) {
            stack.setCount(Math.max(1, Math.min(parseInt(tokens.get(1), 1), stack.getMaxStackSize())));
            metaStart = 2;
        }
        for (String meta : tokens.subList(metaStart, tokens.size())) {
            applyMeta(stack, meta, where);
        }
        return Optional.of(stack);
    }

    /** Essentials potion names such as strong_healing_splash_potion. */
    private Optional<ItemStack> potionItem(String id) {
        for (String suffix : POTION_SUFFIXES) {
            if (id.endsWith(suffix) && id.length() > suffix.length()) {
                Optional<Holder.Reference<Potion>> potion = identifier(id.substring(0, id.length() - suffix.length()))
                    .flatMap(BuiltInRegistries.POTION::get);
                if (potion.isPresent()) {
                    Item item = switch (suffix) {
                        case "_splash_potion" -> Items.SPLASH_POTION;
                        case "_lingering_potion" -> Items.LINGERING_POTION;
                        case "_tipped_arrow" -> Items.TIPPED_ARROW;
                        default -> Items.POTION;
                    };
                    return Optional.of(PotionContents.createItemStack(item, potion.get()));
                }
            }
        }
        return Optional.empty();
    }

    private void applyMeta(ItemStack stack, String meta, String where) {
        int colon = meta.indexOf(':');
        if (colon <= 0) {
            warnings.add(where + ": ignored '" + meta + "'");
            return;
        }
        String key = meta.substring(0, colon).toLowerCase(Locale.ROOT);
        String value = meta.substring(colon + 1);
        switch (key) {
            case "name" -> stack.set(DataComponents.CUSTOM_NAME,
                Component.literal(value.replace('_', ' ')).withStyle(s -> s.withItalic(false)));
            case "unbreakable" -> {
                if (Boolean.parseBoolean(value)) {
                    stack.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
                }
            }
            case "basecolor" -> stack.set(DataComponents.BASE_COLOR, dyeColor(value));
            case "flight" -> stack.set(DataComponents.FIREWORKS, new Fireworks(parseInt(value, 1), List.of()));
            case "trim" -> applyTrim(stack, value, where);
            case "effect" -> applyEffect(stack, value, where);
            default -> applyEnchantment(stack, key, value, where);
        }
    }

    private void applyEnchantment(ItemStack stack, String key, String value, String where) {
        Optional<Holder.Reference<Enchantment>> enchantment = registries.lookupOrThrow(Registries.ENCHANTMENT)
            .get(ResourceKey.create(Registries.ENCHANTMENT, identifier(key).orElse(Identifier.withDefaultNamespace("none"))));
        int level = parseInt(value, 0);
        if (enchantment.isEmpty() || level <= 0) {
            warnings.add(where + ": ignored '" + key + ":" + value + "'");
            return;
        }
        stack.enchant(enchantment.get(), level);
    }

    /** trim:pattern|material, as Essentials writes it. */
    private void applyTrim(ItemStack stack, String value, String where) {
        String[] parts = value.split("\\|");
        if (parts.length != 2) {
            warnings.add(where + ": bad trim '" + value + "'");
            return;
        }
        Optional<Holder.Reference<TrimPattern>> pattern = registries.lookupOrThrow(Registries.TRIM_PATTERN)
            .get(ResourceKey.create(Registries.TRIM_PATTERN, identifier(parts[0]).orElse(Identifier.withDefaultNamespace("none"))));
        Optional<Holder.Reference<TrimMaterial>> material = registries.lookupOrThrow(Registries.TRIM_MATERIAL)
            .get(ResourceKey.create(Registries.TRIM_MATERIAL, identifier(parts[1]).orElse(Identifier.withDefaultNamespace("none"))));
        if (pattern.isEmpty() || material.isEmpty()) {
            warnings.add(where + ": unknown trim '" + value + "'");
            return;
        }
        stack.set(DataComponents.TRIM, new ArmorTrim(material.get(), pattern.get()));
    }

    /** effect:id:level:ticks adds a custom potion effect, e.g. effect:strength:2:9600 for 8 minutes of Strength II. */
    private void applyEffect(ItemStack stack, String value, String where) {
        String[] parts = value.split(":");
        Optional<Holder.Reference<MobEffect>> effect = identifier(parts[0]).flatMap(BuiltInRegistries.MOB_EFFECT::get);
        if (effect.isEmpty()) {
            warnings.add(where + ": unknown effect '" + value + "'");
            return;
        }
        int level = parts.length > 1 ? parseInt(parts[1], 1) : 1;
        int ticks = parts.length > 2 ? parseInt(parts[2], 600) : 600;
        PotionContents current = stack.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY);
        stack.set(DataComponents.POTION_CONTENTS,
            current.withEffectAdded(new MobEffectInstance(effect.get(), ticks, Math.max(0, level - 1))));
    }

    private static DyeColor dyeColor(String value) {
        if (!value.matches("\\d+")) {
            return DyeColor.byName(value.toLowerCase(Locale.ROOT), DyeColor.WHITE);
        }
        // Essentials writes the dye's texture color as a decimal RGB number.
        int rgb = parseInt(value, 0);
        DyeColor best = DyeColor.WHITE;
        long bestDist = Long.MAX_VALUE;
        for (DyeColor color : DyeColor.values()) {
            int c = color.getTextureDiffuseColor();
            long dr = ((c >> 16) & 0xFF) - ((rgb >> 16) & 0xFF);
            long dg = ((c >> 8) & 0xFF) - ((rgb >> 8) & 0xFF);
            long db = (c & 0xFF) - (rgb & 0xFF);
            long dist = dr * dr + dg * dg + db * db;
            if (dist < bestDist) {
                bestDist = dist;
                best = color;
            }
        }
        return best;
    }

    private static Optional<Identifier> identifier(String id) {
        return Optional.ofNullable(Identifier.tryParse(id.toLowerCase(Locale.ROOT)));
    }

    private static String stripNamespace(String id) {
        return id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id;
    }

    private static int parseInt(String s, int fallback) {
        try {
            return Integer.parseInt(s.strip());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
