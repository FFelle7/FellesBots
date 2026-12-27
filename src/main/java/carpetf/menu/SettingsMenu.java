package carpetf.menu;

import carpetf.bot.BotOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

/** Operators: server-wide bot options, saved across restarts. */
final class SettingsMenu extends Menu {
    SettingsMenu(ServerPlayer player) {
        super(player, 3);
    }

    @Override
    protected boolean allowed() {
        return isAdmin(player);
    }

    @Override
    protected Component title() {
        return Component.literal("Settings");
    }

    @Override
    protected void draw() {
        button(11, Icons.toggle(Items.NAME_TAG, "Random names", BotOptions.randomNames(),
            "New bots get player-like names (xX_Wolf_Xx, silent_potato42) instead of Bot1, Bot2, ..."),
            click -> BotOptions.setRandomNames(!BotOptions.randomNames()));
        button(13, Icons.toggle(Items.CHEST, "Drop bot loot", BotOptions.dropLoot(),
            "Dropped bot inventory and equipment despawn after 30 seconds on the ground."),
            click -> BotOptions.setDropLoot(!BotOptions.dropLoot()));
        button(15, Icons.toggle(Items.BRUSH, "Cleanup", BotOptions.cleanup(),
            "With nobody to fight, bots clear up placed blocks, cobwebs and water nearby (their own, or a player's from the last 5 minutes)."),
            click -> BotOptions.setCleanup(!BotOptions.cleanup()));
        button(16, Icons.toggle(Items.END_CRYSTAL, "Crystal & anchor blasts", BotOptions.explosions(),
            "Allow bots with crystals or respawn anchors to blow them up outside recorded arenas too."),
            click -> BotOptions.setExplosions(!BotOptions.explosions()));
        button(22, Icons.toggle(Items.ENDER_PEARL, "Fight RTP", BotOptions.fightRtp(),
            "Start each new duel or FFA in a random location after loading the area around it (bigger for FFAs and more fighters)."),
            click -> BotOptions.setFightRtp(!BotOptions.fightRtp()));
        button(4, Icons.toggle(Items.CLOCK, "Classic combat engine", BotOptions.classicEngine(),
            "On: every bot fights with the 1.1.4 engine (no tactical layer, no lapses, the old first hit, webs and S-taps).",
            "Off: the tactical engine (1.1.5+). Applies to bots already fighting."),
            click -> BotOptions.setClassicEngine(!BotOptions.classicEngine()));
        button(18, Icons.back(), click -> go(new MainMenu(player)));
    }
}
