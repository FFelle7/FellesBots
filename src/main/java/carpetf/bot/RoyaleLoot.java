package carpetf.bot;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * What's in the Rift Royale chests, in four tiers: 0 on the outskirts, 1 further in, 2 near the middle and at the
 * points of interest, 3 in the centrepiece. The best chests upgrade the match's loadout and replenish its supplies.
 */
final class RoyaleLoot {
    private record Entry(int weight, Supplier<ItemStack> item) {
    }

    static final int TIERS = 4;

    private final RandomSource random;
    private final HolderGetter<Enchantment> enchantments;
    private final List<List<Entry>> pools = new ArrayList<>();
    private final List<Supplier<ItemStack>> centreGear = new ArrayList<>();

    /** @param light a plain sword-and-armor kit (beast): modest upgrades instead of god apples and netherite */
    RoyaleLoot(ServerLevel level, RandomSource random, boolean light, Kit kit) {
        this.random = random;
        this.enchantments = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        for (int i = 0; i < TIERS; i++) pools.add(new ArrayList<>());
        if (light) {
            lightPools();
        } else {
            fullPools();
        }
        centrePool(kit, light);
    }

    private void add(int tier, int weight, Supplier<ItemStack> item) {
        pools.get(tier).add(new Entry(weight, item));
    }

    private void lightPools() {
        add(0, 12, () -> new ItemStack(Items.GOLDEN_APPLE));
        add(0, 10, () -> new ItemStack(Items.COOKED_BEEF, 8));
        add(0, 6, () -> gear(Items.IRON_SWORD, Enchantments.SHARPNESS, 2));
        add(0, 5, () -> gear(Items.IRON_SPEAR, Enchantments.LUNGE, 1));
        add(0, 5, () -> gear(Items.IRON_CHESTPLATE, Enchantments.PROTECTION, 2));
        add(0, 5, () -> gear(Items.IRON_HELMET, Enchantments.PROTECTION, 2));
        add(0, 4, () -> new ItemStack(Items.ARROW, 8));
        add(0, 3, () -> new ItemStack(Items.BOW));
        add(0, 4, () -> new ItemStack(Items.COBWEB, 2));
        add(0, 3, () -> new ItemStack(Items.ENDER_PEARL));

        add(1, 12, () -> new ItemStack(Items.GOLDEN_APPLE, 2));
        add(1, 6, () -> gear(Items.DIAMOND_SWORD, Enchantments.SHARPNESS, 1));
        add(1, 5, () -> gear(Items.DIAMOND_SPEAR, Enchantments.LUNGE, 2));
        add(1, 5, () -> gear(Items.DIAMOND_LEGGINGS, Enchantments.PROTECTION, 1));
        add(1, 5, () -> gear(Items.DIAMOND_BOOTS, Enchantments.PROTECTION, 1));
        add(1, 4, () -> potion(Potions.HEALING, 1));
        add(1, 4, () -> new ItemStack(Items.ENDER_PEARL));
        add(1, 4, () -> new ItemStack(Items.COBWEB, 3));

        add(2, 12, () -> new ItemStack(Items.GOLDEN_APPLE, 2 + random.nextInt(2)));
        add(2, 8, () -> gear(Items.DIAMOND_SWORD, Enchantments.SHARPNESS, 2));
        add(2, 6, () -> gear(Items.DIAMOND_SPEAR, Enchantments.LUNGE, 3));
        add(2, 3, () -> gear(Items.NETHERITE_CHESTPLATE, Enchantments.PROTECTION, 2));
        add(2, 3, () -> gear(Items.NETHERITE_HELMET, Enchantments.PROTECTION, 2));
        add(2, 1, () -> mace(Enchantments.BREACH, 2));
        add(2, 6, () -> potion(Potions.HEALING, 1));
        add(2, 6, () -> new ItemStack(Items.ENDER_PEARL, 2));
        add(2, 4, () -> new ItemStack(Items.COBWEB, 4));
        add(2, 1, () -> new ItemStack(Items.TOTEM_OF_UNDYING));

    }

    private void fullPools() {
        // Tier 0, the outskirts: food, ordinary potions and utility, iron and diamond odds and ends.
        add(0, 12, () -> new ItemStack(Items.GOLDEN_APPLE, 2 + random.nextInt(3)));
        add(0, 8, () -> new ItemStack(Items.COOKED_BEEF, 8 + random.nextInt(9)));
        add(0, 7, () -> potion(Potions.HEALING, 1 + random.nextInt(2)));
        add(0, 4, () -> potion(Potions.SWIFTNESS, 1));
        add(0, 6, () -> new ItemStack(Items.ENDER_PEARL, 1 + random.nextInt(2)));
        add(0, 6, () -> new ItemStack(Items.COBWEB, 4 + random.nextInt(5)));
        add(0, 5, () -> new ItemStack(Items.EXPERIENCE_BOTTLE, 8 + random.nextInt(9)));
        add(0, 4, () -> new ItemStack(Items.WIND_CHARGE, 4));
        add(0, 4, () -> new ItemStack(Items.ARROW, 16));
        add(0, 3, () -> gear(Items.BOW, Enchantments.POWER, 2));
        add(0, 3, () -> new ItemStack(Items.WATER_BUCKET));
        add(0, 4, () -> new ItemStack(Items.OAK_PLANKS, 32));
        add(0, 4, () -> gear(Items.IRON_SPEAR, Enchantments.LUNGE, 2));
        add(0, 3, () -> gear(Items.DIAMOND_SWORD, Enchantments.SHARPNESS, 2));
        add(0, 3, () -> gear(Items.DIAMOND_HELMET, Enchantments.PROTECTION, 2));
        add(0, 3, () -> gear(Items.DIAMOND_BOOTS, Enchantments.PROTECTION, 2));
        add(0, 1, () -> new ItemStack(Items.TOTEM_OF_UNDYING));

        // Tier 1: better potions, diamond gear, the odd totem.
        add(1, 12, () -> new ItemStack(Items.GOLDEN_APPLE, 4 + random.nextInt(4)));
        add(1, 8, () -> potion(Potions.STRONG_HEALING, 1 + random.nextInt(2)));
        add(1, 5, () -> potion(Potions.STRENGTH, 1));
        add(1, 5, () -> potion(Potions.SWIFTNESS, 1));
        add(1, 7, () -> new ItemStack(Items.ENDER_PEARL, 2 + random.nextInt(2)));
        add(1, 6, () -> new ItemStack(Items.COBWEB, 8 + random.nextInt(5)));
        add(1, 5, () -> new ItemStack(Items.EXPERIENCE_BOTTLE, 16 + random.nextInt(17)));
        add(1, 4, () -> new ItemStack(Items.WIND_CHARGE, 8));
        add(1, 5, () -> gear(Items.DIAMOND_SPEAR, Enchantments.LUNGE, 2));
        add(1, 4, () -> gear(Items.DIAMOND_SWORD, Enchantments.SHARPNESS, 4));
        add(1, 3, () -> gear(Items.DIAMOND_CHESTPLATE, Enchantments.PROTECTION, 3));
        add(1, 3, () -> gear(Items.DIAMOND_LEGGINGS, Enchantments.PROTECTION, 3));
        add(1, 2, () -> mace(Enchantments.DENSITY, 2));
        add(1, 3, () -> new ItemStack(Items.TOTEM_OF_UNDYING));
        add(1, 1, () -> new ItemStack(Items.ENCHANTED_GOLDEN_APPLE));

        // Tier 2, near the middle and at the points of interest: netherite, maces, Lunge III, totems.
        add(2, 12, () -> new ItemStack(Items.GOLDEN_APPLE, 6 + random.nextInt(5)));
        add(2, 8, () -> potion(Potions.STRONG_HEALING, 2));
        add(2, 6, () -> potion(Potions.STRONG_STRENGTH, 1));
        add(2, 7, () -> new ItemStack(Items.ENDER_PEARL, 3 + random.nextInt(2)));
        add(2, 5, () -> new ItemStack(Items.WIND_CHARGE, 12));
        add(2, 5, () -> new ItemStack(Items.TOTEM_OF_UNDYING));
        add(2, 3, () -> new ItemStack(Items.ENCHANTED_GOLDEN_APPLE));
        add(2, 5, () -> gear(Items.NETHERITE_SPEAR, Enchantments.LUNGE, 3));
        add(2, 2, () -> mace(Enchantments.BREACH, 3));
        add(2, 4, () -> gear(Items.NETHERITE_SWORD, Enchantments.SHARPNESS, 4));
        add(2, 3, () -> gear(Items.NETHERITE_CHESTPLATE, Enchantments.PROTECTION, 3));
        add(2, 3, () -> gear(Items.NETHERITE_LEGGINGS, Enchantments.PROTECTION, 3));
        add(2, 3, () -> gear(Items.NETHERITE_HELMET, Enchantments.PROTECTION, 3));
        add(2, 3, () -> boots(3));

    }

    private void centrePool(Kit kit, boolean light) {
        List<ItemStack> seen = new ArrayList<>();
        for (int slot = 0; slot < kit.slots().size(); slot++) {
            ItemStack item = kit.slots().get(slot);
            if (item.isEmpty() || seen.stream().anyMatch(other -> ItemStack.isSameItemSameComponents(item, other))) continue;
            seen.add(item);
            boolean armor = slot >= Kit.FIRST_ARMOR_SLOT && slot < Kit.OFFHAND_SLOT;
            if (armor || item.is(ItemTags.SWORDS) || item.is(ItemTags.AXES) || item.is(ItemTags.SPEARS)
                    || item.is(Items.BOW) || item.is(Items.CROSSBOW) || item.is(Items.MACE) || item.is(Items.TRIDENT)) {
                ItemStack upgrade = upgrade(item, armor, light);
                // Every mace in the middle rolls its own Wind Burst, I to III.
                if (item.is(Items.MACE)) centreGear.add(() -> {
                    ItemStack mace = upgrade.copy();
                    mace.enchant(enchantment(Enchantments.WIND_BURST), 1 + random.nextInt(3));
                    return mace;
                });
                else centreGear.add(upgrade::copy);
            } else {
                int count = supplyCount(item);
                if (count > 0) add(3, item.is(Items.TOTEM_OF_UNDYING) ? 2 : 5,
                    () -> item.copyWithCount(Math.min(count, item.getMaxStackSize())));
            }
        }
        if (pools.get(3).isEmpty()) {
            if (centreGear.isEmpty()) add(3, 1, () -> new ItemStack(Items.COOKED_BEEF, 8));
            else centreGear.forEach(item -> add(3, 1, item));
        }
    }

    private static int supplyCount(ItemStack item) {
        if (item.has(DataComponents.POTION_CONTENTS) || item.is(Items.TOTEM_OF_UNDYING) || item.is(Items.SHIELD)
                || item.is(Items.WATER_BUCKET) || item.is(Items.LAVA_BUCKET)) return 1;
        if (item.is(Items.ENDER_PEARL) || item.is(Items.GOLDEN_APPLE)) return 6;
        if (item.is(Items.WIND_CHARGE) || item.is(Items.ARROW) || item.is(Items.TIPPED_ARROW)
                || item.is(Items.SPECTRAL_ARROW) || item.is(Items.FIREWORK_ROCKET) || item.is(Items.EXPERIENCE_BOTTLE)
                || item.is(Items.COBWEB) || item.is(Items.END_CRYSTAL) || item.is(Items.OBSIDIAN)
                || item.is(Items.RESPAWN_ANCHOR) || item.is(Items.GLOWSTONE) || item.has(DataComponents.FOOD)) {
            return 12;
        }
        return 0;
    }

    private ItemStack upgrade(ItemStack base, boolean armor, boolean light) {
        ItemStack upgraded = base.transmuteCopy(upgradeMaterial(base.getItem(), light), 1);
        if (upgraded.isDamageableItem()) upgraded.setDamageValue(0);
        reinforce(upgraded, Enchantments.UNBREAKING, 3);
        if (armor) {
            reinforce(upgraded, Enchantments.PROTECTION, 4);
        } else if (base.is(Items.BOW)) {
            reinforce(upgraded, Enchantments.POWER, light ? 3 : 5);
        } else if (base.is(Items.CROSSBOW)) {
            reinforce(upgraded, Enchantments.QUICK_CHARGE, 3);
        } else if (base.is(Items.MACE)) {
            reinforce(upgraded, Enchantments.DENSITY, 5);
            reinforce(upgraded, Enchantments.BREACH, 4);
        } else if (base.is(Items.TRIDENT)) {
            reinforce(upgraded, Enchantments.IMPALING, 5);
            reinforce(upgraded, Enchantments.LOYALTY, 3);
        } else {
            reinforce(upgraded, Enchantments.SHARPNESS, light ? 4 : 5);
            if (base.is(ItemTags.SPEARS)) reinforce(upgraded, Enchantments.LUNGE, 3);
        }
        return upgraded;
    }

    private static Item upgradeMaterial(Item item, boolean light) {
        Identifier id = BuiltInRegistries.ITEM.getKey(item);
        String path = id.getPath();
        int separator = path.indexOf('_');
        if (!id.getNamespace().equals("minecraft") || separator < 0) return item;
        String material = path.substring(0, separator);
        if (material.equals("netherite") || (light && material.equals("diamond"))) return item;
        if (!List.of("wooden", "stone", "copper", "iron", "golden", "leather", "chainmail", "diamond").contains(material)) return item;
        Identifier upgraded = Identifier.fromNamespaceAndPath("minecraft",
            (light ? "diamond" : "netherite") + path.substring(separator));
        return BuiltInRegistries.ITEM.containsKey(upgraded) ? BuiltInRegistries.ITEM.getValue(upgraded) : item;
    }

    private void reinforce(ItemStack item, ResourceKey<Enchantment> type, int level) {
        Holder<Enchantment> upgrade = enchantment(type);
        if (upgrade.value().isSupportedItem(item) && EnchantmentHelper.getEnchantmentsForCrafting(item).keySet().stream()
                .allMatch(present -> present.equals(upgrade) || Enchantment.areCompatible(present, upgrade))) {
            item.enchant(upgrade, level);
        }
    }

    /** The centre chests (true) or the outer ring (false), as before 1.1.8. */
    void fill(ChestBlockEntity chest, boolean best) {
        fill(chest, best ? 3 : 1);
    }

    void fill(ChestBlockEntity chest, int tier) {
        tier = Math.clamp(tier, 0, TIERS - 1);
        List<Entry> pool = pools.get(tier);
        int rolls = 3 + tier + random.nextInt(2);
        int total = pool.stream().mapToInt(Entry::weight).sum();
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < chest.getContainerSize(); i++) {
            slots.add(i);
        }
        if (tier == 3 && !centreGear.isEmpty() && !slots.isEmpty()) {
            chest.setItem(slots.remove(random.nextInt(slots.size())), centreGear.get(random.nextInt(centreGear.size())).get());
            rolls--;
        }
        for (int r = 0; r < rolls && !slots.isEmpty(); r++) {
            int pick = random.nextInt(total);
            for (Entry entry : pool) {
                pick -= entry.weight();
                if (pick < 0) {
                    chest.setItem(slots.remove(random.nextInt(slots.size())), entry.item().get());
                    break;
                }
            }
        }
    }

    /** Puts an item in a random empty slot (the revive beacon). */
    void plant(ChestBlockEntity chest, ItemStack stack) {
        List<Integer> empty = new ArrayList<>();
        for (int i = 0; i < chest.getContainerSize(); i++) if (chest.getItem(i).isEmpty()) empty.add(i);
        chest.setItem(empty.isEmpty() ? random.nextInt(chest.getContainerSize()) : empty.get(random.nextInt(empty.size())), stack);
    }

    private ItemStack mace(ResourceKey<Enchantment> main, int level) {
        ItemStack mace = gear(Items.MACE, main, level);
        mace.enchant(enchantment(Enchantments.FIRE_ASPECT), level >= 3 ? 2 : 1);
        return mace;
    }

    private ItemStack boots(int protection) {
        ItemStack boots = gear(Items.NETHERITE_BOOTS, Enchantments.PROTECTION, protection);
        boots.enchant(enchantment(Enchantments.FEATHER_FALLING), 4);
        return boots;
    }

    private ItemStack gear(Item item, ResourceKey<Enchantment> main, int level) {
        ItemStack stack = new ItemStack(item);
        stack.enchant(enchantment(main), level);
        stack.enchant(enchantment(Enchantments.UNBREAKING), 3);
        return stack;
    }

    private static ItemStack potion(Holder<Potion> potion, int count) {
        ItemStack stack = PotionContents.createItemStack(Items.SPLASH_POTION, potion);
        stack.setCount(Math.min(count, stack.getMaxStackSize()));
        return stack;
    }

    private Holder<Enchantment> enchantment(ResourceKey<Enchantment> key) {
        return enchantments.getOrThrow(key);
    }
}
