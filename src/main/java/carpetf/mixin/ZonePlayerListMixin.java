package carpetf.mixin;

import carpetf.zone.Zones;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Joining, respawning or changing dimension sends the player their zone's border instead of the dimension's. */
@Mixin(PlayerList.class)
public abstract class ZonePlayerListMixin {
    @WrapOperation(
        method = "sendLevelInfo",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getWorldBorder()Lnet/minecraft/world/level/border/WorldBorder;")
    )
    private WorldBorder carpetf$zoneBorder(ServerLevel level, Operation<WorldBorder> original,
                                           @Local(argsOnly = true) ServerPlayer player) {
        WorldBorder zone = Zones.borderToSend(player, level);
        return zone == level.getWorldBorder() ? original.call(level) : zone;
    }
}
