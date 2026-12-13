package carpetf.mixin;

import carpetf.bot.FakePlayer;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Entity tracking decides which entities to send to each player's client. Bots have no client, and with
 * hundreds of them tracking every entity in range was a seventh of the server tick, so bots track nothing.
 * Bots themselves are still tracked, so real players see them.
 */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class TrackedEntityMixin {
    @Shadow @Final private net.minecraft.world.entity.Entity entity;

    @Shadow
    public abstract void removePlayer(ServerPlayer player);

    @Inject(method = "updatePlayer", at = @At("HEAD"), cancellable = true)
    private void carpetf$botsTrackNothing(ServerPlayer player, CallbackInfo ci) {
        if (player instanceof FakePlayer) {
            ci.cancel();
        } else if (carpetf.spectate.Ghosts.is(entity) && !carpetf.spectate.Ghosts.is(player)) {
            // Ghost spectators (1.1.8) aren't sent to anyone but other ghosts.
            removePlayer(player);
            ci.cancel();
        }
    }
}
