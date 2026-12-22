package carpetf.mixin;

import carpetf.bot.PlayerGrid;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerEntityGetter;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Every mob asks for its nearest player every tick, and natural spawning asks for every place it tries. The game loops
 * over all players each time, which with 500 bots was a third of the server tick. {@link PlayerGrid} finds the same
 * player by looking nearby first. With few players, or no bots at all, the game's own code runs.
 */
@Mixin(ServerLevel.class)
public abstract class NearestPlayerMixin implements ServerEntityGetter {
    @Override
    public @Nullable Player getNearestPlayer(double x, double y, double z, double range, @Nullable Predicate<Entity> predicate) {
        ServerLevel level = (ServerLevel) (Object) this;
        return PlayerGrid.covers(level) ? PlayerGrid.nearest(level, x, y, z, range, predicate)
            : ServerEntityGetter.super.getNearestPlayer(x, y, z, range, predicate);
    }

    @Override
    public @Nullable Player getNearestPlayer(TargetingConditions conditions, LivingEntity source) {
        return this.getNearestPlayer(conditions, source, source.getX(), source.getY(), source.getZ());
    }

    @Override
    public @Nullable Player getNearestPlayer(TargetingConditions conditions, LivingEntity source, double x, double y, double z) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (!PlayerGrid.covers(level)) return ServerEntityGetter.super.getNearestPlayer(conditions, source, x, y, z);
        double range = ((TargetingConditionsAccessor) conditions).carpetf$range();
        return PlayerGrid.nearest(level, conditions, source, x, y, z, range > 0 ? Math.max(range, 2.0) : -1);
    }
}
