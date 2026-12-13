package carpetf.bot;

import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * An FFA-style arena as the bot AI sees it: bots in one search the whole arena for targets, are brought back inside if
 * they leave, keep their movement inside it and may go for maces dropped in it. Handed to the AI by
 * {@link Mode#arena}.
 */
public interface BotArena {
    /** Whether a position is inside the arena (horizontally). */
    boolean contains(Vec3 pos);

    /** Puts a bot that wandered out back inside, on safe ground. */
    void bringInside(FakePlayer bot);

    /** The arena's centre. */
    Vec3 center();

    /** Half the width bots may move in. */
    double movementHalfWidth();

    /** A dropped mace this bot should go and pick up, or null. */
    default @Nullable ItemEntity maceGoal(FakePlayer bot) {
        return null;
    }
}
