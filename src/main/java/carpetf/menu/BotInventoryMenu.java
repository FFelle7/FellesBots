package carpetf.menu;

import carpetf.bot.BotManager;
import carpetf.bot.FakePlayer;
import carpetf.bot.Modes;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /bot &lt;name&gt; (operators): a bot's whole inventory, read only, with its tier in the title. Kept up to date while open.
 * <pre>
 * row 1: helmet, chestplate, leggings, boots, offhand · info
 * rows 3-5: the inventory (slots 9-35)
 * row 6: the hotbar (the held slot glints)
 * </pre>
 */
public final class BotInventoryMenu extends Menu {
    private final String name;

    public BotInventoryMenu(ServerPlayer player, String name) {
        super(player, 6);
        this.name = name;
        live();
    }

    @Override
    protected boolean allowed() {
        return isAdmin(player);
    }

    @Override
    protected Component title() {
        FakePlayer bot = BotManager.get().player(name);
        if (bot == null) return Component.literal(name + " · gone");
        return Component.literal(bot.getGameProfile().name() + " · " + bot.settings().tier().displayName + " · " + bot.settings().kit().name());
    }

    @Override
    protected void draw() {
        FakePlayer bot = BotManager.get().player(name);
        if (bot == null) {
            icon(22, Icons.of(Items.BARRIER, name + " is gone", ChatFormatting.RED, "Dead and waiting to respawn, or removed."));
            return;
        }
        EquipmentSlot[] armor = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (int i = 0; i < armor.length; i++) icon(i, shown(bot.getItemBySlot(armor[i])));
        icon(4, shown(bot.getOffhandItem()));
        icon(8, info(bot));
        var inventory = bot.getInventory();
        for (int i = 9; i < 36; i++) icon(18 + (i - 9), shown(inventory.getItem(i)));
        int held = inventory.getSelectedSlot();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = shown(inventory.getItem(i));
            if (i == held) {
                if (stack.isEmpty()) stack = Icons.of(Items.STAINED_GLASS_PANE.white(), "Empty hand", ChatFormatting.WHITE);
                stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
                ItemLore lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
                stack.set(DataComponents.LORE, lore.withLineAdded(Icons.plain("In hand", ChatFormatting.GREEN)));
            }
            icon(45 + i, stack);
        }
    }

    /** A copy to show; empty slots are left empty (not filler) so the layout reads like an inventory. */
    private static ItemStack shown(ItemStack stack) {
        return stack.copy();
    }

    private static ItemStack info(FakePlayer bot) {
        var settings = bot.settings();
        List<String> lines = new ArrayList<>();
        lines.add(String.format(Locale.ROOT, "Health %.1f + %.1f absorption", bot.getHealth(), bot.getAbsorptionAmount()));
        lines.add("Tier: " + settings.tier().displayName);
        lines.add("Kit: " + settings.kit().name());
        lines.add("Mode: " + settings.mode().name().toLowerCase(Locale.ROOT)
            + (Modes.titleOf(bot) != null ? " (" + Modes.titleOf(bot) + ")" : ""));
        ServerPlayer target = bot.currentTarget();
        lines.add("Fighting: " + (target == null ? "nobody" : target.getGameProfile().name()));
        lines.add("Food " + bot.getFoodData().getFoodLevel() + " · XP level " + bot.experienceLevel);
        for (MobEffectInstance effect : bot.getActiveEffects()) {
            lines.add(effect.getEffect().value().getDisplayName().getString() + " " + (effect.getAmplifier() + 1)
                + " · " + effect.getDuration() / 20 + "s");
        }
        return Icons.of(Icons.tierItem(settings.tier()), bot.getGameProfile().name(), Icons.tierColor(settings.tier()),
            lines.toArray(String[]::new));
    }
}
