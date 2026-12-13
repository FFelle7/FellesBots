package carpetf.mixin;

import carpetf.bot.FakePlayer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.waypoints.ServerWaypointManager;
import net.minecraft.world.waypoints.WaypointTransmitter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every player is both a locator bar waypoint and a receiver of everyone else's, so each move costs one
 * update per player: with hundreds of bots that was a quarter of the server tick. Bots have no client
 * to show a locator bar, so they only transmit (real players still see them) and never receive.
 */
@Mixin(ServerWaypointManager.class)
public abstract class WaypointManagerMixin {
    @Shadow
    public abstract void trackWaypoint(WaypointTransmitter waypoint);

    @Inject(method = "addPlayer", at = @At("HEAD"), cancellable = true)
    private void carpetf$botsOnlyTransmit(ServerPlayer player, CallbackInfo ci) {
        if (player instanceof FakePlayer) {
            if (player.isTransmittingWaypoint()) {
                trackWaypoint(player);
            }
            ci.cancel();
        }
    }

    @Inject(method = "updatePlayer", at = @At("HEAD"), cancellable = true)
    private void carpetf$botsNeverReceive(ServerPlayer player, CallbackInfo ci) {
        if (player instanceof FakePlayer) {
            ci.cancel();
        }
    }
}
