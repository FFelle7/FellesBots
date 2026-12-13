package carpetf.mixin;

import carpetf.bot.FakePlayer;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * After a hit, vanilla sends the knockback to the victim's client and then restores the
 * victim's old server-side velocity, because real clients own their movement. Bots have no
 * client, so restoring the velocity would cancel their knockback entirely.
 */
@Mixin(Player.class)
public abstract class PlayerKnockbackMixin {
    @WrapWithCondition(
        method = "causeExtraKnockback",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;setDeltaMovement(Lnet/minecraft/world/phys/Vec3;)V")
    )
    private boolean carpetf$keepBotKnockback(Entity target, Vec3 oldVelocity) {
        return !(target instanceof FakePlayer);
    }
}
