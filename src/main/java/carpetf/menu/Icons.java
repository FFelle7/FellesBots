package carpetf.menu;

import carpetf.bot.BotMode;
import carpetf.bot.Kit;
import carpetf.bot.Tier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.SequencedSet;

/** Menu buttons: items with a name, a few lines of description, and nothing else in the tooltip. */
final class Icons {
    private static final int LINE_WIDTH = 38;
    private static final SequencedSet<DataComponentType<?>> HIDDEN = new LinkedHashSet<>(List.of(
        DataComponents.ATTRIBUTE_MODIFIERS, DataComponents.ENCHANTMENTS, DataComponents.STORED_ENCHANTMENTS,
        DataComponents.POTION_CONTENTS, DataComponents.TRIM, DataComponents.UNBREAKABLE, DataComponents.DYED_COLOR,
        DataComponents.BASE_COLOR));

    private Icons() {
    }

    static ItemStack of(Item item, String name, ChatFormatting color, String... lore) {
        List<Component> lines = new ArrayList<>();
        for (String line : lore) {
            if (line.isEmpty()) {
                lines.add(Component.empty());
            } else {
                for (String wrapped : wrap(line)) {
                    lines.add(plain(wrapped, ChatFormatting.GRAY));
                }
            }
        }
        return of(item, plain(name, color), lines);
    }

    static ItemStack of(Item item, Component name, List<Component> lore) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, name);
        stack.set(DataComponents.LORE, new ItemLore(lore));
        stack.set(DataComponents.TOOLTIP_DISPLAY, new TooltipDisplay(false, HIDDEN));
        return stack;
    }

    /** Glints and says so: the current choice. */
    static ItemStack selected(ItemStack stack) {
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        ItemLore lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
        stack.set(DataComponents.LORE, lore.withLineAdded(Component.empty())
            .withLineAdded(plain("✔ Selected", ChatFormatting.GREEN)));
        return stack;
    }

    /** Adds a hint line at the bottom, e.g. what clicking does. */
    static ItemStack hint(ItemStack stack, String hint) {
        ItemLore lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
        stack.set(DataComponents.LORE, lore.withLineAdded(Component.empty()).withLineAdded(plain(hint, ChatFormatting.YELLOW)));
        return stack;
    }

    static ItemStack filler() {
        ItemStack stack = new ItemStack(Items.STAINED_GLASS_PANE.gray());
        stack.set(DataComponents.TOOLTIP_DISPLAY, new TooltipDisplay(true, new LinkedHashSet<>()));
        return stack;
    }

    static ItemStack back() {
        return of(Items.ARROW, "Back", ChatFormatting.WHITE);
    }

    static ItemStack toggle(Item item, String name, boolean on, String... lore) {
        ItemStack stack = of(item, name + ": " + (on ? "On" : "Off"), on ? ChatFormatting.GREEN : ChatFormatting.RED, lore);
        return hint(on ? selected(stack) : stack, "Click to turn " + (on ? "off" : "on"));
    }

    // --- kits, tiers, modes ---

    static ItemStack kit(Kit kit) {
        return of(kitItem(kit), kit.name(), ChatFormatting.AQUA, kitDescription(kit));
    }

    static Item kitItem(Kit kit) {
        return switch (kit.name()) {
            case "sword" -> Items.DIAMOND_CHESTPLATE;
            case "dia-smp" -> Items.COBWEB;
            case "dia-v2" -> Items.SPLASH_POTION;
            case "axe" -> Items.DIAMOND_AXE;
            case "smp" -> Items.NETHERITE_CHESTPLATE;
            case "vanilla" -> Items.END_CRYSTAL;
            default -> Items.DIAMOND_SWORD;
        };
    }

    static String kitDescription(Kit kit) {
        return switch (kit.name()) {
            case "sword" -> "Diamond sword and Protection IV diamond armor. Pure sword fighting.";
            case "dia-smp" -> "Diamond SMP: shield, totem, golden apples, strength, webs, pearls, wind charges and water.";
            case "dia-v2" -> "Like dia-smp, with healing and turtle master potions and a Fire Aspect II sword.";
            case "axe" -> "Unenchanted diamond armor, sword, axe, bow, crossbow, 6 arrows and a shield.";
            case "smp" -> "Netherite SMP: strength, speed and fire resistance potions, pearls, golden apples, XP, totem and shield.";
            case "vanilla" -> "Crystal PvP: netherite, end crystals, obsidian, respawn anchors, totems, crossbow, mace, spear and elytra.";
            default -> "";
        };
    }

    static ItemStack tier(Tier tier) {
        return of(tierItem(tier), tier.displayName, tierColor(tier), tier.description());
    }

    static Item tierItem(Tier tier) {
        return switch (tier) {
            case T5 -> Items.WOODEN_SWORD;
            case T4 -> Items.STONE_SWORD;
            case T3 -> Items.IRON_SWORD;
            case T2 -> Items.GOLDEN_SWORD;
            case T1 -> Items.DIAMOND_SWORD;
            case T0 -> Items.NETHERITE_SWORD;
            case BOSS -> Items.WITHER_SKELETON_SKULL;
        };
    }

    static ChatFormatting tierColor(Tier tier) {
        return switch (tier) {
            case T5 -> ChatFormatting.GRAY;
            case T4 -> ChatFormatting.WHITE;
            case T3 -> ChatFormatting.GREEN;
            case T2 -> ChatFormatting.AQUA;
            case T1 -> ChatFormatting.LIGHT_PURPLE;
            case T0 -> ChatFormatting.GOLD;
            case BOSS -> ChatFormatting.DARK_PURPLE;
        };
    }

    static Item modeItem(BotMode mode) {
        return switch (mode) {
            case FIGHT -> Items.IRON_SWORD;
            case FFA -> Items.TNT;
            case IDLE -> Items.HAY_BLOCK;
        };
    }

    // --- helpers ---

    static MutableComponent plain(String text, ChatFormatting color) {
        return Component.literal(text).withStyle(s -> s.withItalic(false).withColor(color));
    }

    static void clickSound(ServerPlayer player) {
        player.connection.send(new ClientboundSoundPacket(SoundEvents.UI_BUTTON_CLICK, SoundSource.MASTER,
            player.getX(), player.getY(), player.getZ(), 0.4f, 1f, player.getRandom().nextLong()));
    }

    /** Splits a description into tooltip-width lines. */
    private static List<String> wrap(String text) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (!line.isEmpty() && line.length() + 1 + word.length() > LINE_WIDTH) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (!line.isEmpty()) {
                line.append(' ');
            }
            line.append(word);
        }
        if (!line.isEmpty()) {
            lines.add(line.toString());
        }
        return lines;
    }
}
