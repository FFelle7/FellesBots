package carpetf.mixin;

import carpetf.bot.MobCap;
import carpetf.bot.SpawnCrowd;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LocalMobCapCalculator;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The limit of mobs per player, counted in {@link MobCap} when there are many players. One calculator lives for one tick. */
@Mixin(LocalMobCapCalculator.class)
public abstract class LocalMobCapMixin {
    @Shadow @Final private ChunkMap chunkMap;
    @Unique private boolean carpetf$asked;
    @Unique private @Nullable MobCap carpetf$cap;

    @Unique
    private @Nullable MobCap carpetf$cap() {
        if (!this.carpetf$asked) {
            this.carpetf$asked = true;
            this.carpetf$cap = ((SpawnCrowd) this.chunkMap).carpetf$mobCap();
        }
        return this.carpetf$cap;
    }

    @Inject(method = "addMob", at = @At("HEAD"), cancellable = true)
    private void carpetf$count(ChunkPos pos, MobCategory category, CallbackInfo ci) {
        MobCap cap = this.carpetf$cap();
        if (cap == null) return;
        if (((SpawnCrowd) this.chunkMap).carpetf$mayHavePlayers(pos)) cap.add(pos.x(), pos.z(), category.ordinal());
        ci.cancel();
    }

    @Inject(method = "canSpawn", at = @At("HEAD"), cancellable = true)
    private void carpetf$hasRoom(MobCategory category, ChunkPos pos, CallbackInfoReturnable<Boolean> cir) {
        MobCap cap = this.carpetf$cap();
        if (cap == null) return;
        cir.setReturnValue(((SpawnCrowd) this.chunkMap).carpetf$mayHavePlayers(pos)
            && cap.canSpawn(pos.x(), pos.z(), category.ordinal(), category.getMaxInstancesPerChunk()));
    }
}
