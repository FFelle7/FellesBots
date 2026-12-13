package carpetf.mixin;

import carpetf.bot.NormalWorld;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.commands.LookAt;
import net.minecraft.server.commands.TeleportCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Relative;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

/** /tp and /teleport into the normal world also set the respawn point there. */
@Mixin(TeleportCommand.class)
public abstract class TeleportCommandMixin {
    @Inject(method = "performTeleport", at = @At("TAIL"))
    private static void carpetf$spawnFollows(CommandSourceStack source, Entity victim, ServerLevel level, double x,
                                             double y, double z, Set<Relative> relatives, float yRot, float xRot,
                                             LookAt lookAt, CallbackInfo ci) {
        NormalWorld.teleported(victim);
    }
}
