package carpetf.bot;

import net.minecraft.util.Prediction;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Iterator;
import java.util.function.Predicate;

/**
 * Opening the inventory to drag items to the hotbar, put a totem in the offhand, or craft wind charges, the way
 * players refill. While it's open the bot can't move, look around or hit, so worse players, who are slower at it and
 * open it at worse moments, get punished for it. Good players close it the moment they get hit.
 */
final class Refill implements BotAction {
    /** Breeze rods crafted at once, like a shift-click: 16 rods make a stack of 64 wind charges. */
    private static final int RODS_PER_CRAFT = 16;

    private final BotBrain brain;
    private int ticks;
    private int nextMove;
    private int closeAt = -1;
    private int lastHurtTime;

    Refill(BotBrain brain) {
        this.brain = brain;
        Skill skill = brain.bot.skill();
        nextMove = skill.inventoryTicks / 2 + skill.itemTicks;
        lastHurtTime = brain.bot.hurtTime;
        if (brain.bot.isUsingItem()) {
            brain.bot.stopUsingItem();
        }
    }

    @Override
    public boolean tick() {
        FakePlayer bot = brain.bot;
        Skill skill = bot.skill();
        ticks++;
        // A screen is open: no movement keys, no sprinting, no mouse look.
        bot.zza = 0;
        bot.xxa = 0;
        bot.setSprinting(false);
        boolean hit = bot.hurtTime > lastHurtTime;
        lastHurtTime = bot.hurtTime;
        boolean urgentTotem = bot.getOffhandItem().isEmpty()
            && brain.survival().offhandFromInventory(skill) == ItemKinds.TOTEM;
        if (hit && skill.knows(Technique.SAFE_REFILL) && !urgentTotem) {
            return false;
        }
        if (closeAt >= 0) {
            return ticks < closeAt;
        }
        if (ticks >= nextMove) {
            if (moveOne(skill)) {
                nextMove = ticks + skill.itemTicks;
            } else {
                closeAt = ticks + skill.inventoryTicks - skill.inventoryTicks / 2;
            }
        }
        return true;
    }

    /** One click or drag in the open inventory. @return false if there was nothing left to do */
    private boolean moveOne(Skill skill) {
        BotHands hands = brain.hands;
        // A totem (or shield) into the offhand: hover it and press F.
        Predicate<ItemStack> offhand = brain.survival().offhandFromInventory(skill);
        if (offhand != null) {
            int slot = hands.inventorySlot(offhand);
            if (slot >= 0) {
                hands.swapWithOffhand(slot);
                return true;
            }
        }
        // In Crystal PvP, keep a backup totem on the hotbar for double-handing & instant offhand swaps.
        if (brain.explosives().activeKit() && !hands.onHotbar(ItemKinds.TOTEM) && hands.has(ItemKinds.TOTEM)) {
            if (hands.restock()) {
                return true;
            }
            if (hands.moveToHotbar(ItemKinds.TOTEM)) {
                return true;
            }
        }
        for (Iterator<Predicate<ItemStack>> it = hands.wanted().iterator(); it.hasNext(); ) {
            Predicate<ItemStack> match = it.next();
            it.remove();
            if (hands.moveToHotbar(match)) {
                return true;
            }
        }
        if (hands.restock()) {
            return true;
        }
        return skill.knows(Technique.CRAFTING) && (craftWindCharges(brain) || craftPlates(brain));
    }

    /** Pressure plates crafted at once: 4 plates from 8 planks (2 logs). */
    private static final int PLATES_PER_CRAFT = 4;

    /** Has cobwebs and wood but no pressure plate to put a web on in water (PLATE_WEB). */
    static boolean needsPlates(BotBrain brain) {
        BotHands hands = brain.hands;
        return brain.bot.skill().knows(Technique.PLATE_WEB) && !Experiments.on(brain.bot, "noplateweb")
            && hands.has(ItemKinds.COBWEB) && !hands.has(ItemKinds.PRESSURE_PLATE)
            && (hands.has(ItemKinds.PLANKS) || hands.has(ItemKinds.LOGS))
            // The plates need a free slot (a full kit has none until a potion is thrown or a bucket used up).
            && brain.bot.getInventory().getFreeSlot() >= 0;
    }

    /**
     * Logs into planks, then two planks side by side into a pressure plate, in the 2x2 inventory grid, straight through
     * (the planks stay in the grid, so only the plates need a slot). The real recipe book decides what comes out, so
     * any wood gives its own plate.
     */
    private static boolean craftPlates(BotBrain brain) {
        if (!needsPlates(brain)) {
            return false;
        }
        Inventory inv = brain.bot.getInventory();
        int slot = brain.hands.find(ItemKinds.PLANKS);
        ItemStack plate;
        int crafts;
        if (slot >= 0 && inv.getItem(slot).getCount() >= 2) {
            ItemStack planks = inv.getItem(slot);
            plate = craft(brain, 2, 1, java.util.List.of(planks.copyWithCount(1), planks.copyWithCount(1)));
            if (!ItemKinds.PRESSURE_PLATE.test(plate)) return false;
            crafts = Math.min(PLATES_PER_CRAFT, planks.getCount() / 2);
            planks.shrink(crafts * 2);
        } else {
            int logSlot = brain.hands.find(ItemKinds.LOGS);
            if (logSlot < 0) return false;
            ItemStack logs = inv.getItem(logSlot);
            ItemStack planks = craft(brain, 1, 1, java.util.List.of(logs.copyWithCount(1)));
            if (!ItemKinds.PLANKS.test(planks)) return false;
            plate = craft(brain, 2, 1, java.util.List.of(planks.copyWithCount(1), planks.copyWithCount(1)));
            if (!ItemKinds.PRESSURE_PLATE.test(plate)) return false;
            // A log gives 4 planks, 2 planks a plate: 2 logs for 4 plates.
            int used = Math.min(2, logs.getCount());
            logs.shrink(used);
            crafts = used * planks.getCount() / 2;
        }
        give(brain, plate.copyWithCount(plate.getCount() * crafts));
        Experiments.count(brain.bot, "craft plates");
        brain.hands.want(ItemKinds.PRESSURE_PLATE);
        return true;
    }

    private static ItemStack craft(BotBrain brain, int width, int height, java.util.List<ItemStack> grid) {
        var level = (net.minecraft.server.level.ServerLevel) brain.bot.level();
        var input = net.minecraft.world.item.crafting.CraftingInput.of(width, height, grid);
        return level.recipeAccess().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, level)
            .map(holder -> holder.value().assemble(input)).orElse(ItemStack.EMPTY);
    }

    private static void give(BotBrain brain, ItemStack stack) {
        if (!brain.bot.getInventory().add(stack) && !stack.isEmpty()) {
            brain.bot.drop(stack, false, Prediction.SERVER_ONLY);
        }
    }

    /** Out of wind charges: breeze rods in the crafting grid make 4 each. */
    static boolean needsCrafting(BotBrain brain) {
        return !brain.hands.has(ItemKinds.is(Items.WIND_CHARGE)) && brain.hands.has(ItemKinds.is(Items.BREEZE_ROD));
    }

    private static boolean craftWindCharges(BotBrain brain) {
        if (!needsCrafting(brain)) {
            return false;
        }
        Inventory inv = brain.bot.getInventory();
        ItemStack rods = inv.getItem(brain.hands.find(ItemKinds.is(Items.BREEZE_ROD)));
        int used = Math.min(RODS_PER_CRAFT, rods.getCount());
        rods.shrink(used);
        ItemStack charges = new ItemStack(Items.WIND_CHARGE, used * 4);
        if (!inv.add(charges) && !charges.isEmpty()) {
            brain.bot.drop(charges, false, Prediction.SERVER_ONLY);
        }
        return true;
    }
}
