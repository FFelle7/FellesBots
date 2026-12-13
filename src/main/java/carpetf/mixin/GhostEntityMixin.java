package carpetf.mixin;

import carpetf.spectate.Ghosts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.world.entity.Entity;

/** Ghosts set off no pressure plates or tripwires and nothing bumps into them. */
@Mixin(Entity.class)
public abstract class GhostEntityMixin {
    @Inject(method = "isIgnoringBlockTriggers", at = @At("HEAD"), cancellable = true)
    private void carpetf$ghostsTriggerNothing(CallbackInfoReturnable<Boolean> cir) {
        if (Ghosts.is((Entity) (Object) this)) cir.setReturnValue(true);
    }

    @Inject(method = "canBeCollidedWith", at = @At("HEAD"), cancellable = true)
    private void carpetf$ghostsNotSolid(Entity other, CallbackInfoReturnable<Boolean> cir) {
        if (Ghosts.is((Entity) (Object) this)) cir.setReturnValue(false);
    }
}
