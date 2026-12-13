package carpetf.bot;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Water the bot placed (to escape a web, put out a fire or land a fall) and wants back in its bucket, the way
 * players scoop their water back up.
 */
final class Pickups {
    /** Give up on a placed bucket after this many ticks. */
    private static final int GIVE_UP_TICKS = 100;

    private record Placed(BlockPos pos, int dueTick) {
    }

    private final BotBrain brain;
    private final List<Placed> placed = new ArrayList<>();

    Pickups(BotBrain brain) {
        this.brain = brain;
    }

    void add(BlockPos pos, int afterTicks) {
        placed.add(new Placed(pos.immutable(), brain.bot.tickCount + afterTicks));
    }

    /** Starts scooping up one due bucket. @return true if it started */
    boolean tick() {
        FakePlayer bot = brain.bot;
        for (Iterator<Placed> it = placed.iterator(); it.hasNext(); ) {
            Placed p = it.next();
            if (bot.tickCount < p.dueTick()) {
                continue;
            }
            boolean source = bot.level().getFluidState(p.pos()).isSource();
            if (!source || bot.tickCount > p.dueTick() + GIVE_UP_TICKS) {
                it.remove();
                continue;
            }
            // Leave the water until it has washed away the web the bot is stuck in.
            boolean webbed = BotWorld.touchingWeb(bot) != null;
            if (webbed || !bot.isWithinBlockInteractionRange(p.pos(), 0) || !brain.hands.onHotbar(ItemKinds.EMPTY_BUCKET)) {
                continue;
            }
            it.remove();
            brain.start(UseItem.scoop(brain, p.pos()));
            return true;
        }
        return false;
    }
}
