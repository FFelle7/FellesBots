package carpetf.command;

import carpetf.bot.Royale;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;
import java.util.function.Function;

import static net.minecraft.commands.Commands.literal;

/**
 * Only registered when a Riftlands world mod is installed.
 * <pre>
 * /royale join    join the open Rift Royale lobby
 * /royale leave   leave it (your own items come back)
 * /royale stop    operators: end it now
 * </pre>
 * Operators start one from the /bot menu.
 */
public final class RoyaleCommand {
    private RoyaleCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(literal("royale")
            .then(literal("join").executes(ctx -> run(ctx, Royale::joinCurrent, "You joined the Rift Royale.")))
            .then(literal("leave").executes(ctx -> run(ctx, Royale::leaveCurrent, "You left the Rift Royale.")))
            .then(literal("stop").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(ctx -> {
                Royale.stop();
                ctx.getSource().sendSuccess(() -> Component.literal("Rift Royale stopped."), true);
                return 1;
            })));
    }

    private static int run(CommandContext<CommandSourceStack> ctx, Function<ServerPlayer, Optional<String>> action,
                           String success) throws CommandSyntaxException {
        Optional<String> error = action.apply(ctx.getSource().getPlayerOrException());
        if (error.isPresent()) {
            ctx.getSource().sendFailure(Component.literal(error.get()));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(success), false);
        return 1;
    }
}
