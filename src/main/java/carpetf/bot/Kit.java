package carpetf.bot;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A named loadout, slot by slot like an EssentialsX kit: 0-8 hotbar, 9-35 inventory,
 * 36 boots, 37 leggings, 38 chestplate, 39 helmet, 40 offhand. Kits come from {@link KitRegistry}.
 * Also used to keep a player's own inventory while they duel.
 */
public record Kit(String name, List<ItemStack> slots) {
    public static final int SIZE = 41;
    public static final int FIRST_ARMOR_SLOT = 36;
    public static final int OFFHAND_SLOT = 40;

    public Kit {
        List<ItemStack> padded = new ArrayList<>(Collections.nCopies(SIZE, ItemStack.EMPTY));
        for (int i = 0; i < slots.size() && i < SIZE; i++) {
            padded.set(i, slots.get(i).copy());
        }
        slots = List.copyOf(padded);
    }

    /** Everything a player carries right now, armor and offhand included. */
    public static Kit snapshot(String name, ServerPlayer player) {
        Inventory inv = player.getInventory();
        List<ItemStack> items = new ArrayList<>(SIZE);
        for (int i = 0; i < SIZE && i < inv.getContainerSize(); i++) {
            items.add(inv.getItem(i).copy());
        }
        return new Kit(name, items);
    }

    /** Replaces the player's whole inventory, armor and offhand with this kit. */
    public void apply(ServerPlayer player) {
        Inventory inv = player.getInventory();
        inv.clearContent();
        for (int i = 0; i < SIZE && i < inv.getContainerSize(); i++) {
            inv.setItem(i, slots.get(i).copy());
        }
        inv.setSelectedSlot(0);
        player.inventoryMenu.broadcastChanges();
        if (player instanceof FakePlayer bot) {
            bot.onKitApplied();
        }
    }
}
