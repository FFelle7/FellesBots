package carpetf.mixin;

import carpetf.spectate.Ghosts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

/** Ghosts can't throw their menu items away. */
@Mixin(ServerPlayer.class)
public abstract class GhostServerPlayerMixin {
    @Inject(method = "drop(Z)V", at = @At("HEAD"), cancellable = true)
    private void carpetf$ghostKeepsItems(boolean all, CallbackInfo ci) {
        if (Ghosts.is((ServerPlayer) (Object) this)) ci.cancel();
    }

    @Inject(method = "drop(Lnet/minecraft/world/item/ItemStack;ZLnet/minecraft/util/Prediction;)Lnet/minecraft/world/entity/item/ItemEntity;", at = @At("HEAD"), cancellable = true)
    private void carpetf$ghostDropsNothing(ItemStack stack, boolean scatter, Prediction prediction, CallbackInfoReturnable<ItemEntity> cir) {
        if (Ghosts.is((ServerPlayer) (Object) this)) cir.setReturnValue(null);
    }
}
