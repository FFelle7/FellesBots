package carpetf.bot;

/**
 * Added to every living entity by a mixin: how long ago it last swung its arm. That's all a player can see of an
 * opponent's attack timing, so it's all bots use to time their shield blocks (never the hidden attack cooldown).
 */
public interface SwingTracker {
    int carpetf$ticksSinceSwing();
}
