package carpetf.mixin;

import carpetf.zone.Zones;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Zoned entities collide with their zone's border, not the dimension's: the server then stops players and bots at it
 * exactly where their client (which was sent that border) does. Zoned players can't use portals.
 */
@Mixin(Entity.class)
public abstract class ZoneEntityMixin {
    @WrapOperation(
        method = "collectCollidersIgnoringWorldBorder(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/Level;Ljava/util/List;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getWorldBorder()Lnet/minecraft/world/level/border/WorldBorder;")
    )
    private static WorldBorder carpetf$zoneBorder(Level level, Operation<WorldBorder> original, @Local(argsOnly = true) Entity entity) {
        return Zones.borderFor(entity, level, original.call(level));
    }

    @Inject(method = "canUsePortal", at = @At("RETURN"), cancellable = true)
    private void carpetf$noPortalsInZones(boolean allowPassengers, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && Zones.held((Entity) (Object) this)) cir.setReturnValue(false);
    }
}
