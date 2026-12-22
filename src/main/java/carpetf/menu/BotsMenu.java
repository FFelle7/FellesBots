package carpetf.menu;

import carpetf.bot.BotManager;
import carpetf.bot.BotMode;
import carpetf.bot.BotSettings;
import carpetf.bot.KitRegistry;
import carpetf.bot.Tier;
import carpetf.bot.SpawnPoint;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.Optional;

/** Operators: every bot on the server, 45 per page. Click one to change it. */
final class BotsMenu extends Menu {
    private static final int PER_PAGE = 45;
    private final int page;

    BotsMenu(ServerPlayer player, int page) {
        super(player, 6);
        this.page = page;
    }

    @Override
    protected boolean allowed() {
        return isAdmin(player);
    }

    @Override
    protected Component title() {
        return Component.literal("Bots");
    }

    @Override
    protected void draw() {
        BotManager manager = BotManager.get();
        List<String> names = List.copyOf(manager.names());
        int pages = Math.max(1, (names.size() + PER_PAGE - 1) / PER_PAGE);
        int shown = Math.min(page, pages - 1);
        for (int i = 0; i < PER_PAGE && shown * PER_PAGE + i < names.size(); i++) {
            String name = names.get(shown * PER_PAGE + i);
            BotSettings settings = manager.settings(name).orElse(null);
            if (settings == null) {
                continue;
            }
            String status = manager.managed(name) ? "In a match" : manager.isAlive(name) ? settings.mode().displayName : "Respawning";
            button(i, Icons.hint(Icons.of(Items.PLAYER_HEAD, name, ChatFormatting.YELLOW,
                settings.tier().displayName + " · " + settings.kit().name(), status), "Click to change"),
                click -> go(new BotMenu(player, name)));
        }
        button(45, Icons.back(), click -> go(new MainMenu(player)));
        if (shown > 0) {
            button(47, Icons.of(Items.ARROW, "Previous page", ChatFormatting.WHITE), click -> go(new BotsMenu(player, shown - 1)));
        }
        button(49, Icons.of(Items.VILLAGER_SPAWN_EGG, "Spawn a bot here", ChatFormatting.GREEN,
            KitRegistry.defaultKit().name() + ", " + Tier.T3.displayName + ". It fights players near it "
                + "and respawns where it was spawned."), click -> spawnHere(manager));
        if (shown < pages - 1) {
            button(51, Icons.of(Items.ARROW, "Next page", ChatFormatting.WHITE), click -> go(new BotsMenu(player, shown + 1)));
        }
        if (!names.isEmpty()) {
            button(53, Icons.hint(Icons.of(Items.BARRIER, "Remove all bots", ChatFormatting.RED,
                "Modes end when their bots are removed."), "Shift-click to remove all"), click -> {
                    if (click == Click.SHIFT) {
                        int removed = manager.removeAll();
                        player.sendSystemMessage(Component.literal("Removed " + removed + " bot(s)").withStyle(ChatFormatting.GRAY));
                    }
                });
        }
    }

    private void spawnHere(BotManager manager) {
        SpawnPoint at = new SpawnPoint(player.level(), player.position(), player.getYRot(), 0);
        BotSettings settings = BotSettings.defaults().withKit(KitRegistry.defaultKit()).withTier(Tier.T3).withMode(BotMode.FIGHT);
        String name = manager.nextFreeName();
        Optional<String> error = manager.spawn(name, settings, at);
        player.sendSystemMessage(error.isPresent() ? Component.literal(error.get()).withStyle(ChatFormatting.RED)
            : Component.literal("Spawned " + name).withStyle(ChatFormatting.GRAY));
    }
}
