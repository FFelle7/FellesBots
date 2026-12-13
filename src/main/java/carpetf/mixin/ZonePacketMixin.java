package carpetf.mixin;

import carpetf.zone.Zones;
import net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Spectators held in a zone (watching a match) can't use the spectator menu to teleport to another arena. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ZonePacketMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleTeleportToEntityPacket", at = @At("HEAD"), cancellable = true)
    private void carpetf$stayInZone(ServerboundTeleportToEntityPacket packet, CallbackInfo ci) {
        if (Zones.held(player)) ci.cancel();
    }
}
