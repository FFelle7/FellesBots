package carpetf.menu;

import carpetf.bot.BotManager;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

/**
 * /bot (operators): the bot tools. Duels, FFAs, Rift Royale and every other mode are run from the Riftlands PvP mod
 * (/pvp); since 1.1.2 that includes setting up a Rift Royale.
 */
public final class MainMenu extends Menu {
    public MainMenu(ServerPlayer player) {
        super(player, 3);
    }

    @Override
    protected boolean allowed() {
        return isAdmin(player);
    }

    @Override
    protected Component title() {
        return Component.literal("F-Bots");
    }

    @Override
    protected void draw() {
        BotManager manager = BotManager.get();
        int count = manager.names().size();
        button(11, Icons.hint(Icons.of(Items.PLAYER_HEAD, "Bots (" + count + ")", ChatFormatting.YELLOW,
            "See every bot, change its tier, kit or mode, spawn or remove bots."), "Click to open"),
            click -> go(new BotsMenu(player, 0)));
        button(15, Icons.of(Items.COMPARATOR, "Settings", ChatFormatting.GRAY, "Bot names and cleanup."),
            click -> go(new SettingsMenu(player)));
        // Rift Royale, the bot FFA and every other mode are set up from /pvp (Riftlands PvP) since 1.1.2.
    }
}
