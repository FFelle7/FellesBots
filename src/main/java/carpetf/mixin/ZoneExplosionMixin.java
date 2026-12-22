package carpetf.mixin;

import carpetf.zone.Zone;
import carpetf.zone.Zones;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/** Crystals, anchors and TNT can't blow up an arena's walls or floor base, whichever side of the wall they are on. */
@Mixin(ServerExplosion.class)
public abstract class ZoneExplosionMixin {
    @Inject(method = "calculateExplodedPositions", at = @At("RETURN"), cancellable = true)
    private void carpetf$keepWalls(CallbackInfoReturnable<List<BlockPos>> cir) {
        List<BlockPos> positions = cir.getReturnValue();
        if (positions == null || positions.isEmpty() || Zones.unrestricted()) return;
        ServerExplosion explosion = (ServerExplosion) (Object) this;
        List<BlockPos> spared = carpetf$spareArenas(explosion.level(), positions);
        if (spared.size() != positions.size()) cir.setReturnValue(spared);
        Zone zone = Zones.zoneAt(explosion.level(), explosion.center());
        if (zone == null) return;
        List<BlockPos> kept = new ArrayList<>(spared);
        kept.removeIf(pos -> !zone.mayExplode(pos));
        if (kept.size() != positions.size()) cir.setReturnValue(kept);
    }

    /** Each block follows the rules of the arena it is in, so a blast just outside one can't open its wall. */
    @Unique
    private static List<BlockPos> carpetf$spareArenas(ServerLevel level, List<BlockPos> positions) {
        List<BlockPos> spared = new ArrayList<>(positions.size());
        for (BlockPos pos : positions) {
            Zone arena = Zones.zoneAt(level, Vec3.atCenterOf(pos));
            if (arena == null || arena.mayExplode(pos)) spared.add(pos);
        }
        return spared;
    }
}
