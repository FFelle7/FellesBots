package carpetf.bot;

import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.Set;
import java.util.function.Predicate;

/** What an item is good for, so bots find items by kind instead of by kit slot. */
final class ItemKinds {
    static final Predicate<ItemStack> MACE = is(Items.MACE);
    static final Predicate<ItemStack> TOTEM = is(Items.TOTEM_OF_UNDYING);
    static final Predicate<ItemStack> WATER_BUCKET = is(Items.WATER_BUCKET);
    static final Predicate<ItemStack> EMPTY_BUCKET = is(Items.BUCKET);
    static final Predicate<ItemStack> PEARL = is(Items.ENDER_PEARL);
    static final Predicate<ItemStack> WIND_CHARGE = is(Items.WIND_CHARGE);
    static final Predicate<ItemStack> COBWEB = is(Items.COBWEB);
    /** Any pressure plate (wooden, stone, weighted): a base the cobweb can sit on in water. */
    static final Predicate<ItemStack> PRESSURE_PLATE = s -> s.getItem() instanceof BlockItem b
        && b.getBlock() instanceof net.minecraft.world.level.block.BasePressurePlateBlock;
    static final Predicate<ItemStack> PLANKS = s -> s.is(ItemTags.PLANKS);
    static final Predicate<ItemStack> LOGS = s -> s.is(ItemTags.LOGS);
    static final Predicate<ItemStack> XP_BOTTLE = is(Items.EXPERIENCE_BOTTLE);

    static final Predicate<ItemStack> END_CRYSTAL = is(Items.END_CRYSTAL);
    static final Predicate<ItemStack> OBSIDIAN = is(Items.OBSIDIAN);
    static final Predicate<ItemStack> ANCHOR = is(Items.RESPAWN_ANCHOR);
    static final Predicate<ItemStack> GLOWSTONE = is(Items.GLOWSTONE);
    static final Predicate<ItemStack> BOW = is(Items.BOW);
    static final Predicate<ItemStack> CROSSBOW = is(Items.CROSSBOW);

    /** Things the bot fights with from the hotbar, not to be pushed off it by a refill. */
    static boolean isExplosiveOrBow(ItemStack s) {
        return s.is(Items.END_CRYSTAL) || s.is(Items.OBSIDIAN) || s.is(Items.RESPAWN_ANCHOR) || s.is(Items.GLOWSTONE)
            || s.is(Items.BOW) || s.is(Items.CROSSBOW);
    }

    /** Full blocks that have a better use than pillaring, or are not wanted as building blocks. */
    private static final Set<Block> NOT_FOR_BUILDING = Set.of(Blocks.OBSIDIAN, Blocks.CRYING_OBSIDIAN,
        Blocks.RESPAWN_ANCHOR, Blocks.GLOWSTONE, Blocks.TNT, Blocks.ENDER_CHEST);

    private ItemKinds() {
    }

    static boolean isSword(ItemStack s) {
        return s.is(ItemTags.SWORDS);
    }

    static boolean isAxe(ItemStack s) {
        return s.is(ItemTags.AXES);
    }

    static boolean isMelee(ItemStack s) {
        return isSword(s) || isAxe(s) || MACE.test(s);
    }

    static boolean isShield(ItemStack s) {
        return s.has(DataComponents.BLOCKS_ATTACKS);
    }

    static boolean isGoldenApple(ItemStack s) {
        return s.is(Items.GOLDEN_APPLE) || s.is(Items.ENCHANTED_GOLDEN_APPLE);
    }

    static boolean isBuildingBlock(ItemStack s) {
        if (!(s.getItem() instanceof BlockItem blockItem)) {
            return false;
        }
        Block block = blockItem.getBlock();
        return !NOT_FOR_BUILDING.contains(block) && block.defaultBlockState().isSolidRender()
            && !block.defaultBlockState().hasBlockEntity();
    }

    static Predicate<ItemStack> is(Item item) {
        return s -> s.is(item);
    }

    /** Splash potions that give this effect, including ones with custom effects such as 8 minute Strength II. */
    static Predicate<ItemStack> splashWith(Holder<MobEffect> effect) {
        return s -> s.is(Items.SPLASH_POTION) && hasEffect(s, effect);
    }

    static int enchantLevel(Level level, ItemStack s, ResourceKey<Enchantment> key) {
        return level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(key)
            .map(holder -> s.getEnchantments().getLevel(holder))
            .orElse(0);
    }

    static boolean hasEffect(ItemStack s, Holder<MobEffect> effect) {
        for (MobEffectInstance instance : s.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY).getAllEffects()) {
            if (instance.is(effect)) {
                return true;
            }
        }
        return false;
    }
}
