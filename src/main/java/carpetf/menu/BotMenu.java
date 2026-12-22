package carpetf.menu;

import carpetf.bot.BotManager;
import carpetf.bot.BotMode;
import carpetf.bot.BotSettings;
import carpetf.bot.FakePlayer;
import carpetf.bot.KitRegistry;
import carpetf.bot.Personality;
import carpetf.bot.Tier;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.item.Items;

import java.util.Set;
import java.util.function.UnaryOperator;

/** Operators: one bot's tier, kit, mode and toggles, plus teleporting and removing it. */
final class BotMenu extends Menu {
    private static final String CYCLE = "Left-click: next, right-click: back";
    private final String name;

    BotMenu(ServerPlayer player, String name) {
        super(player, 3);
        this.name = name;
    }

    @Override
    protected boolean allowed() {
        return isAdmin(player);
    }

    @Override
    protected Component title() {
        return Component.literal("Bot: " + name);
    }

    @Override
    protected void draw() {
        BotManager manager = BotManager.get();
        BotSettings settings = manager.settings(name).orElse(null);
        button(18, Icons.back(), click -> go(new BotsMenu(player, 0)));
        if (settings == null) {
            icon(4, Icons.of(Items.BARRIER, name + " is gone", ChatFormatting.RED));
            return;
        }
        boolean duel = manager.managed(name);
        icon(4, Icons.of(Items.PLAYER_HEAD, name, ChatFormatting.YELLOW, duel ? "In a match: the match decides its target."
            : manager.isAlive(name) ? settings.mode().displayName : "Respawning"));

        Tier tier = settings.tier();
        button(10, Icons.hint(Icons.of(Icons.tierItem(tier), "Tier: " + tier.displayName, Icons.tierColor(tier), tier.description()), CYCLE),
            click -> change(s -> s.withTier(Tier.values()[Math.floorMod(tier.ordinal() + step(click), Tier.values().length)])));
        button(11, Icons.hint(Icons.of(Icons.kitItem(settings.kit()), "Kit: " + settings.kit().name(), ChatFormatting.AQUA,
            Icons.kitDescription(settings.kit())), CYCLE), click -> change(s -> s.withKit(KitRegistry.cycle(s.kit(), step(click)))));
        if (!duel) {
            BotMode mode = settings.mode();
            button(12, Icons.hint(Icons.of(Icons.modeItem(mode), "Mode: " + mode.displayName, ChatFormatting.WHITE,
                "Fights players: attacks real players near it.", "Fights everyone: players and other bots.",
                "Punching bag: stands still."), CYCLE),
                click -> change(s -> s.withMode(BotMode.values()[Math.floorMod(mode.ordinal() + step(click), BotMode.values().length)])));
            button(13, Icons.toggle(Items.RESPAWN_ANCHOR, "Respawn", settings.respawn(), "Comes back 2 seconds after dying, where it was spawned."),
                click -> change(s -> s.withRespawn(!s.respawn())));
        }
        button(14, Icons.toggle(Items.TOTEM_OF_UNDYING, "Invincible", settings.invincible(), "Takes no damage. Good for combo practice."),
            click -> change(s -> s.withInvincible(!s.invincible())));
        Personality traits = settings.personality();
        button(20, Icons.hint(Icons.of(Items.IRON_SWORD, "Aggression " + traits.aggression() + "/5", ChatFormatting.RED,
            "Higher values close the gap faster."), CYCLE), click -> change(s -> s.withPersonality(
            new Personality(Math.floorMod(traits.aggression() + step(click), 6), traits.chill(), traits.defense()))));
        button(21, Icons.hint(Icons.of(Items.FEATHER, "Chill " + traits.chill() + "/5", ChatFormatting.AQUA,
            "Higher values approach more slowly until attacked."), CYCLE), click -> change(s -> s.withPersonality(
            new Personality(traits.aggression(), Math.floorMod(traits.chill() + step(click), 6), traits.defense()))));
        button(22, Icons.hint(Icons.of(Items.SHIELD, "Defense " + traits.defense() + "/5", ChatFormatting.YELLOW,
            "Higher values keep more distance when hurt and favor alliances."), CYCLE), click -> change(s -> s.withPersonality(
            new Personality(traits.aggression(), traits.chill(), Math.floorMod(traits.defense() + step(click), 6)))));
        FakePlayer bot = manager.player(name);
        if (bot != null) {
            button(15, Icons.of(Items.ENDER_PEARL, "Teleport to it", ChatFormatting.LIGHT_PURPLE), click -> closeThen(() -> {
                player.teleportTo(bot.level(), bot.getX(), bot.getY(), bot.getZ(), Set.<Relative>of(), player.getYRot(), player.getXRot(), true);
                carpetf.bot.NormalWorld.teleported(player);
            }));
            button(16, Icons.of(Items.LEAD, "Bring it here", ChatFormatting.LIGHT_PURPLE), click -> {
                bot.teleportTo(player.level(), player.getX(), player.getY(), player.getZ(), Set.<Relative>of(), player.getYRot(), 0, true);
                carpetf.bot.NormalWorld.teleported(bot);
            });
        }
        button(26, Icons.hint(Icons.of(Items.BARRIER, "Remove", ChatFormatting.RED), "Shift-click to remove"), click -> {
            if (click == Click.SHIFT) {
                manager.remove(name);
                go(new BotsMenu(player, 0));
            }
        });
    }

    private void change(UnaryOperator<BotSettings> change) {
        BotManager.get().update(name, change);
    }

    private static int step(Click click) {
        return click == Click.RIGHT ? -1 : 1;
    }
}
