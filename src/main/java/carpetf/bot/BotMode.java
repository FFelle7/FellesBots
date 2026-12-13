package carpetf.bot;

public enum BotMode {
    /** Attacks real players. */
    FIGHT("Fights players"),
    /** Attacks players and other bots. */
    FFA("Fights everyone"),
    /** Stands still and takes hits: a punching bag. */
    IDLE("Punching bag");

    public final String displayName;

    BotMode(String displayName) {
        this.displayName = displayName;
    }
}
