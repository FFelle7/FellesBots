package carpetf.command;

import net.minecraft.commands.arguments.EntityArgument;
import carpetf.bot.BotManager;
import carpetf.bot.BotSettings;
import carpetf.bot.Kit;
import carpetf.bot.KitRegistry;
import carpetf.bot.SpawnPoint;
import carpetf.bot.Tier;
import carpetf.menu.MainMenu;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Stream;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/**
 * <pre>
 * /bot                                 operators: the bot menu (bots, settings); game modes are in /pvp
 * /bot &lt;name&gt;                          operators: a bot's whole inventory, tier in the title
 * /bot debug &lt;name&gt;                    operators: what the bot is doing and why, once a second (again to stop)
 * /bot spawn &lt;tier&gt; [kit] [name]       operators: a bot where the command runs (for command blocks and the console)
 * /bot remove &lt;name|all&gt;              operators
 * /bot leave                           everyone: leave the match you're in (any mode)
 * </pre>
 */
public final class BotCommand {
    private static final String ALL = "all";

    private BotCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(literal("tpalll")
            .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
            .executes(ctx -> teleportAll(ctx.getSource(), ctx.getSource().getPlayerOrException()))
            .then(argument("destination", EntityArgument.player()).executes(ctx ->
                teleportAll(ctx.getSource(), EntityArgument.getPlayer(ctx, "destination")))));
        // Shortcuts next to vanilla /kill: every player (bots too), or every drop, XP orb and stuck arrow.
        dispatcher.register(literal("kill")
            .then(literal("players").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(BotCommand::killPlayers))
            .then(literal("items").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(BotCommand::killItems)));
        dispatcher.register(literal("bot")
            .executes(ctx -> Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(ctx.getSource())
                ? openMenu(ctx) : 0)
            .then(literal("debug").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).then(argument("bot", StringArgumentType.word())
                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(BotManager.get().names(), builder))
                .executes(ctx -> {
                    String name = StringArgumentType.getString(ctx, "bot");
                    boolean on = carpetf.bot.DebugLog.toggle(name, ctx.getSource().getPlayerOrException());
                    ctx.getSource().sendSuccess(() -> Component.literal((on ? "Watching " : "Stopped watching ") + name
                        + (on ? ": a line a second on what it does and why, and what it thinks of its opponent." : ".")), false);
                    return 1;
                })))
            .then(literal("spawn").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(argument("tier", StringArgumentType.word())
                    .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(Arrays.stream(Tier.values()).map(Tier::id), builder))
                    .executes(ctx -> spawn(ctx, KitRegistry.defaultKit(), null))
                    .then(argument("kit", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(KitRegistry.spawnNames(), builder))
                        .executes(ctx -> spawn(ctx, kit(ctx), null))
                        .then(argument("name", StringArgumentType.word())
                            .executes(ctx -> spawn(ctx, kit(ctx), StringArgumentType.getString(ctx, "name")))))))
            .then(literal("leave").executes(ctx -> result(ctx, carpetf.bot.Modes.leave(ctx.getSource().getPlayerOrException())
                ? Optional.empty() : Optional.of("You're not in a match."))))
            .then(argument("name", StringArgumentType.word()).requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(BotManager.get().names(), builder))
                .executes(BotCommand::inventory)
                .then(literal("attack").then(literal("continuously").executes(ctx -> setContinuous(ctx, carpetf.bot.FakePlayer.ContinuousAction.ATTACK))))
                .then(literal("use").then(literal("continuously").executes(ctx -> setContinuous(ctx, carpetf.bot.FakePlayer.ContinuousAction.USE))))
                .then(literal("stop").executes(ctx -> setContinuous(ctx, carpetf.bot.FakePlayer.ContinuousAction.NONE))))
            .then(literal("remove").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(argument("bot", StringArgumentType.word())
                    .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                        Stream.concat(Stream.of(ALL), BotManager.get().names().stream()), builder))
                    .executes(BotCommand::remove))));
    }








    private static int setContinuous(CommandContext<CommandSourceStack> ctx, carpetf.bot.FakePlayer.ContinuousAction action) {
        String name = StringArgumentType.getString(ctx, "name");
        var bot = BotManager.get().player(name);
        if (bot == null) {
            ctx.getSource().sendFailure(Component.literal("No live bot named " + name + "."));
            return 0;
        }
        bot.setContinuousAction(action);
        String desc = switch (action) {
            case ATTACK -> name + " is now attacking continuously.";
            case USE -> name + " is now using its held item continuously.";
            case NONE -> name + " returned to normal AI.";
        };
        ctx.getSource().sendSuccess(() -> Component.literal(desc), false);
        return 1;
    }

    private static int teleportAll(CommandSourceStack source, ServerPlayer destination) {
        var level = destination.level();
        var spot = destination.position();
        int moved = 0;
        for (ServerPlayer player : List.copyOf(source.getServer().getPlayerList().getPlayers())) {
            if (player == destination) continue;
            if (player.teleportTo(level, spot.x, spot.y, spot.z, Set.of(), player.getYRot(), player.getXRot(), true)) {
                player.fallDistance = 0;
                carpetf.bot.NormalWorld.teleported(player);
                moved++;
            }
        }
        Component result = Component.literal("Teleported " + moved + " to " + destination.getGameProfile().name() + ".");
        source.sendSuccess(() -> result, true);
        return moved;
    }


    private static int result(CommandContext<CommandSourceStack> ctx, Optional<String> error) {
        error.ifPresent(message -> ctx.getSource().sendFailure(Component.literal(message)));
        return error.isEmpty() ? 1 : 0;
    }

    /** /bot &lt;name&gt;: the bot's whole inventory and tier. */
    private static int inventory(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        String name = StringArgumentType.getString(ctx, "name");
        var bot = BotManager.get().player(name);
        if (bot == null) {
            ctx.getSource().sendFailure(Component.literal("No live bot named " + name));
            return 0;
        }
        new carpetf.menu.BotInventoryMenu(ctx.getSource().getPlayerOrException(), bot.getGameProfile().name()).open();
        return 1;
    }

    private static int openMenu(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        new MainMenu(ctx.getSource().getPlayerOrException()).open();
        return 1;
    }

    private static int spawn(CommandContext<CommandSourceStack> ctx, Kit kit, @Nullable String name) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        String raw = StringArgumentType.getString(ctx, "tier");
        Tier tier = Tier.byId(raw).orElseThrow(() -> error("Unknown tier " + raw + " (t5, t4, t3, t2, t1, t0 or boss)"));
        BotManager manager = BotManager.get();
        String botName = name != null ? name : manager.nextFreeName();
        SpawnPoint at = new SpawnPoint(src.getLevel(), src.getPosition(), src.getRotation().y, src.getRotation().x);
        Optional<String> error = manager.spawn(botName, BotSettings.defaults().withKit(kit).withTier(tier), at);
        if (error.isPresent()) {
            src.sendFailure(Component.literal(error.get()));
            return 0;
        }
        src.sendSuccess(() -> Component.literal("Spawned " + botName + " (" + tier.displayName + ", " + kit.name() + ")"), true);
        return 1;
    }

    private static int remove(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "bot");
        if (name.equalsIgnoreCase(ALL)) {
            int count = BotManager.get().removeAll();
            src.sendSuccess(() -> Component.literal("Removed " + count + " bot(s)"), true);
            return count;
        }
        if (!BotManager.get().remove(name)) {
            src.sendFailure(Component.literal("No bot named " + name));
            return 0;
        }
        src.sendSuccess(() -> Component.literal("Removed " + name), true);
        return 1;
    }

    private static Kit kit(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        String raw = StringArgumentType.getString(ctx, "kit");
        return KitRegistry.findSpawnKit(raw).orElseThrow(() -> error("Unknown kit " + raw + " (" + String.join(", ", KitRegistry.spawnNames()) + ")"));
    }

    private static CommandSyntaxException error(String message) {
        return new SimpleCommandExceptionType(Component.literal(message)).create();
    }

    private static int killPlayers(CommandContext<CommandSourceStack> ctx) {
        var server = ctx.getSource().getServer();
        int killed = 0;
        for (var player : java.util.List.copyOf(server.getPlayerList().getPlayers())) {
            if (player.isAlive() && !player.isSpectator()) {
                player.kill(player.level());
                killed++;
            }
        }
        int count = killed;
        ctx.getSource().sendSuccess(() -> Component.literal("Killed " + count + " player(s)"), true);
        return count;
    }

    private static int killItems(CommandContext<CommandSourceStack> ctx) {
        int removed = 0;
        for (var level : ctx.getSource().getServer().getAllLevels()) {
            java.util.List<net.minecraft.world.entity.Entity> clutter = new java.util.ArrayList<>();
            for (var entity : level.getAllEntities()) {
                if (entity instanceof net.minecraft.world.entity.item.ItemEntity
                    || entity instanceof net.minecraft.world.entity.ExperienceOrb
                    || entity instanceof net.minecraft.world.entity.projectile.arrow.AbstractArrow) {
                    clutter.add(entity);
                }
            }
            clutter.forEach(net.minecraft.world.entity.Entity::discard);
            removed += clutter.size();
        }
        int count = removed;
        ctx.getSource().sendSuccess(() -> Component.literal("Removed " + count + " drops, XP orbs and arrows"), true);
        return count;
    }
}
