package carpetf.mixin;

import carpetf.zone.Zones;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** An ender pearl that leaves its thrower's zone is gone: nobody pearls over an arena wall. */
@Mixin(ThrownEnderpearl.class)
public abstract class ZoneEnderpearlMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void carpetf$staysInZone(CallbackInfo ci) {
        ThrownEnderpearl pearl = (ThrownEnderpearl) (Object) this;
        if (!pearl.level().isClientSide() && !Zones.insideOwnersZone(pearl.getOwner(), pearl.level(), pearl.position(), 0)) {
            pearl.discard();
            ci.cancel();
        }
    }

    @Inject(method = "onHit", at = @At("HEAD"), cancellable = true)
    private void carpetf$landsInZone(HitResult hit, CallbackInfo ci) {
        ThrownEnderpearl pearl = (ThrownEnderpearl) (Object) this;
        if (!pearl.level().isClientSide() && !Zones.insideOwnersZone(pearl.getOwner(), pearl.level(), hit.getLocation(), 0.3)) {
            pearl.discard();
            ci.cancel();
        }
    }
}
