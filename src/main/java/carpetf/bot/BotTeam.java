package carpetf.bot;

import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Bots fighting together in an FFA. A coalition forms against whoever is running away with the game (bot or player)
 * and breaks up once that threat is dead; a squad is just a few bots who stick together for a while, hunting the same
 * target, until they turn on each other again. Teammates never hit each other.
 */
final class BotTeam {
    final Set<FakePlayer> members = new LinkedHashSet<>();
    /** Who the coalition is against, or null for a squad. */
    final @Nullable ServerPlayer threat;
    /** Server tick at which the team breaks up. */
    int until;
    /** The target the squad is focusing, so they all hit the same one. */
    @Nullable ServerPlayer focus;

    BotTeam(@Nullable ServerPlayer threat, int until) {
        this.threat = threat;
        this.until = until;
    }

    void add(FakePlayer bot) {
        bot.joinTeam(this);
    }

    /** Living members still fighting in it. */
    int size() {
        members.removeIf(m -> !m.isAlive() || m.isRemoved() || m.team() != this);
        return members.size();
    }
}
