package carpetf.bot;

/**
 * Something that takes the bot several ticks, such as eating, drawing a bow or mining a block.
 * While an action runs, {@link BotBrain} gives it the whole tick.
 */
interface BotAction {
    /** Runs one tick. @return false once the action is finished */
    boolean tick();

    /** Called instead of further ticks when something more urgent interrupts the action. */
    default void cancel() {
    }
}
