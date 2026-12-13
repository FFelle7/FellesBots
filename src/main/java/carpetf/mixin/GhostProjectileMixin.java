package carpetf.mixin;

import carpetf.spectate.Ghosts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;

/** Arrows, pearls and wind charges fly through ghosts. */
@Mixin(Projectile.class)
public abstract class GhostProjectileMixin {
    @Inject(method = "canHitEntity", at = @At("HEAD"), cancellable = true)
    private void carpetf$throughGhosts(Entity target, CallbackInfoReturnable<Boolean> cir) {
        if (Ghosts.is(target)) cir.setReturnValue(false);
    }
}
