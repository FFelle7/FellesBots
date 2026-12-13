package carpetf.mixin;

import carpetf.bot.FakePlayer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Natural mob spawning runs in every chunk near a player. Hundreds of arena bots spread over a big area
 * made that a quarter of the server tick (and slimes joined the fight), so arena bots don't count.
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin {
    @Inject(method = "playerIsCloseEnoughForSpawning", at = @At("HEAD"), cancellable = true)
    private void carpetf$arenaBotsSpawnNoMobs(ServerPlayer player, ChunkPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (player instanceof FakePlayer bot && !bot.spawnsMobs()) {
            cir.setReturnValue(false);
        }
    }
}
