package carpetf.mixin;

import java.util.List;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.ConditionalEffect;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.effects.EnchantmentValueEffect;
import org.apache.commons.lang3.mutable.MutableFloat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Each tick, and for each hit, the game describes the whole situation to every enchantment on every piece of armour
 * before looking whether that enchantment does anything then. Protection, for example, does nothing on a tick. This
 * looks first. An enchantment with an effect still gets everything as before.
 */
@Mixin(Enchantment.class)
public abstract class EnchantmentMixin {
    @Shadow
    public abstract <T> List<T> getEffects(DataComponentType<List<T>> type);

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void carpetf$nothingOnTick(ServerLevel level, int enchantmentLevel, EnchantedItemInUse item, Entity entity, CallbackInfo ci) {
        if (this.getEffects(EnchantmentEffectComponents.TICK).isEmpty()) ci.cancel();
    }

    @Inject(method = "modifyDamageProtection", at = @At("HEAD"), cancellable = true)
    private void carpetf$noProtection(ServerLevel level, int enchantmentLevel, ItemStack item, Entity victim, DamageSource source,
                                      MutableFloat protection, CallbackInfo ci) {
        if (this.getEffects(EnchantmentEffectComponents.DAMAGE_PROTECTION).isEmpty()) ci.cancel();
    }

    @Inject(method = "modifyItemFilteredCount", at = @At("HEAD"), cancellable = true)
    private void carpetf$noItemEffect(DataComponentType<List<ConditionalEffect<EnchantmentValueEffect>>> type, ServerLevel level,
                                      int enchantmentLevel, ItemInstance item, MutableFloat value, CallbackInfo ci) {
        if (this.getEffects(type).isEmpty()) ci.cancel();
    }

    @Inject(method = "modifyEntityFilteredValue", at = @At("HEAD"), cancellable = true)
    private void carpetf$noEntityEffect(DataComponentType<List<ConditionalEffect<EnchantmentValueEffect>>> type, ServerLevel level,
                                        int enchantmentLevel, ItemStack item, Entity entity, MutableFloat value, CallbackInfo ci) {
        if (this.getEffects(type).isEmpty()) ci.cancel();
    }

    @Inject(method = "modifyDamageFilteredValue", at = @At("HEAD"), cancellable = true)
    private void carpetf$noDamageEffect(DataComponentType<List<ConditionalEffect<EnchantmentValueEffect>>> type, ServerLevel level,
                                        int enchantmentLevel, ItemStack item, Entity victim, DamageSource source, MutableFloat value,
                                        CallbackInfo ci) {
        if (this.getEffects(type).isEmpty()) ci.cancel();
    }
}
