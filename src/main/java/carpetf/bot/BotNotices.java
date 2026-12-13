package carpetf.bot;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.Predicate;

/**
 * Bots joining and leaving make no "X joined the game" / "X left the game" lines in chat (1.1.8). By default nobody
 * sees them; a server mod can pick who still does with {@link #setViewers} (the PvP mod: players who turned it on).
 */
public final class BotNotices {
    private static Predicate<ServerPlayer> viewers = p -> false;
    /** How deep we are inside a bot joining or leaving (on the server thread). */
    private static int quiet;

    private BotNotices() {
    }

    public static void setViewers(Predicate<ServerPlayer> who) {
        viewers = who == null ? p -> false : who;
    }

    static void quietly(Runnable action) {
        quiet++;
        try {
            action.run();
        } finally {
            quiet--;
        }
    }

    /** Called by the PlayerList mixin. @return true if the message was handled here and must not be broadcast */
    public static boolean intercept(MinecraftServer server, Component message) {
        if (quiet <= 0 || !(message.getContents() instanceof TranslatableContents t) || !t.getKey().startsWith("multiplayer.player.")) {
            return false;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!(p instanceof FakePlayer) && viewers.test(p)) p.sendSystemMessage(message);
        }
        return true;
    }
}
