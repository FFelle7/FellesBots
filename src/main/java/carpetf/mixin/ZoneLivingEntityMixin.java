package carpetf.mixin;

import carpetf.zone.Zones;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Chorus fruit (and anything else that teleports randomly) keeps a zoned player inside their zone's border. */
@Mixin(LivingEntity.class)
public abstract class ZoneLivingEntityMixin {
    @WrapOperation(
        method = "randomTeleport(DDDZLjava/util/function/Predicate;)Z",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getWorldBorder()Lnet/minecraft/world/level/border/WorldBorder;")
    )
    private WorldBorder carpetf$zoneBorder(Level level, Operation<WorldBorder> original) {
        return Zones.borderFor((Entity) (Object) this, level, original.call(level));
    }
}
