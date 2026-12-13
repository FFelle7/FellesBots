package carpetf.mixin;

import carpetf.spectate.Ghosts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.world.entity.player.Player;

/** Ghosts pick up no items, orbs or arrows. */
public final class GhostPickupMixin {
    private GhostPickupMixin() {
    }

    @Mixin(net.minecraft.world.entity.item.ItemEntity.class)
    public abstract static class Items {
        @Inject(method = "playerTouch", at = @At("HEAD"), cancellable = true)
        private void carpetf$noPickup(Player player, CallbackInfo ci) {
            if (Ghosts.is(player)) ci.cancel();
        }
    }

    @Mixin(net.minecraft.world.entity.ExperienceOrb.class)
    public abstract static class Orbs {
        @Inject(method = "playerTouch", at = @At("HEAD"), cancellable = true)
        private void carpetf$noPickup(Player player, CallbackInfo ci) {
            if (Ghosts.is(player)) ci.cancel();
        }
    }

    @Mixin(net.minecraft.world.entity.projectile.arrow.AbstractArrow.class)
    public abstract static class Arrows {
        @Inject(method = "playerTouch", at = @At("HEAD"), cancellable = true)
        private void carpetf$noPickup(Player player, CallbackInfo ci) {
            if (Ghosts.is(player)) ci.cancel();
        }
    }
}
