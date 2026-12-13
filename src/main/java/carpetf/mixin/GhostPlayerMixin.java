package carpetf.mixin;

import carpetf.spectate.Ghosts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/** Ghosts hit nobody and can't be aimed at. */
@Mixin(Player.class)
public abstract class GhostPlayerMixin {
    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void carpetf$ghostsDontHit(Entity target, CallbackInfo ci) {
        if (Ghosts.is((Player) (Object) this)) ci.cancel();
    }

    @Inject(method = "isPickable", at = @At("HEAD"), cancellable = true)
    private void carpetf$ghostsNotPickable(CallbackInfoReturnable<Boolean> cir) {
        if (Ghosts.is((Player) (Object) this)) cir.setReturnValue(false);
    }
}
