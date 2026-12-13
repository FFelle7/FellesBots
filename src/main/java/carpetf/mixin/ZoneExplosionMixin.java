package carpetf.mixin;

import carpetf.zone.Zone;
import carpetf.zone.Zones;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/** Crystals, anchors and TNT can't blow up an arena's walls or floor base. */
@Mixin(ServerExplosion.class)
public abstract class ZoneExplosionMixin {
    @Inject(method = "calculateExplodedPositions", at = @At("RETURN"), cancellable = true)
    private void carpetf$keepWalls(CallbackInfoReturnable<List<BlockPos>> cir) {
        List<BlockPos> positions = cir.getReturnValue();
        if (positions == null || positions.isEmpty()) return;
        ServerExplosion explosion = (ServerExplosion) (Object) this;
        Zone zone = Zones.zoneAt(explosion.level(), explosion.center());
        if (zone == null) return;
        List<BlockPos> kept = new ArrayList<>(positions);
        kept.removeIf(pos -> !zone.mayExplode(pos));
        if (kept.size() != positions.size()) cir.setReturnValue(kept);
    }
}
