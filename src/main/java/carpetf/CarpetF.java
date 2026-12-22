package carpetf;

import net.minecraft.server.level.ServerPlayer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import carpetf.bot.BotManager;
import carpetf.command.BotCommand;
import carpetf.menu.Menu;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class CarpetF implements ModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("F-Bots");

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
            BotCommand.register(dispatcher));
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            if (carpetf.bot.Royale.available()) {
                carpetf.command.RoyaleCommand.register(dispatcher);
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(BotManager::start);
        ServerLifecycleEvents.SERVER_STARTED.register(carpetf.spectate.Ghosts::init);
        carpetf.spectate.ItemHooks.register(carpetf.bot.Royale::useBeacon);
        carpetf.bot.Royale.registerTicket();
        carpetf.bot.BotChunks.registerTicket();
        carpetf.bot.NormalWorld.addDimension();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents.CHUNK_LOAD.register((level, chunk, fresh) ->
            carpetf.bot.Royale.chunkLoaded(level, chunk));
        TestHarness.install();
        ZoneTests.install();
        carpetf.bot.RoyaleTests.install();
        carpetf.bot.RoamTests.install();
        carpetf.bot.BorderTests.install();
        carpetf.bot.SkillTests.install();
        carpetf.bot.LoadTests.install();
        carpetf.bot.ParityTests.install();
        carpetf.bot.SafetyTests.install();
        // Every mode puts players and blocks back, and bots are removed, before the world saves.
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            carpetf.bot.Royale.stop();
            BotManager.stop();
            carpetf.bot.BotChunks.clear();
            carpetf.bot.BlockJournal.clearAll();
            carpetf.zone.Zones.clear();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> BotManager.stopped());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            BotManager.tickIfRunning();
            carpetf.bot.Royale.tickIfRunning();
            carpetf.zone.Zones.tick(server);
            Menu.runPending();
            carpetf.bot.Leaderboard.tick();
            carpetf.spectate.Ghosts.tick(server);
            carpetf.bot.BotChunks.tick(server);
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            carpetf.bot.NormalWorld.afterRespawn(newPlayer);
            carpetf.bot.PlayerRecovery.check(newPlayer);
        });
        ServerPlayerEvents.JOIN.register(carpetf.bot.PlayerRecovery::check);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, damage) ->
            !(entity instanceof ServerPlayer p) || (!carpetf.spectate.Ghosts.is(p) && BotManager.allowDamage(p, source)));
        // This fires before vanilla checks for a totem: a player holding one isn't out, the totem pops as normal.
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, damage) ->
            !(entity instanceof ServerPlayer p) || (holdsTotem(p) && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY))
                || (carpetf.bot.Royale.allowDeath(p) && BotManager.allowDeath(p)));
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, damage, blocked) -> {
            if (!blocked && damage > 0 && entity instanceof ServerPlayer victim
                && source.getEntity() instanceof ServerPlayer attacker) {
                BotManager.hit(attacker, victim);
                BotManager.damaged(attacker, victim, damage);
                carpetf.bot.Royale.hit(attacker, victim, damage);
            }
        });
    }

    /** A totem in either hand saves a player from a lethal hit (unless the damage bypasses it, like the void). */
    private static boolean holdsTotem(ServerPlayer player) {
        return player.getMainHandItem().is(net.minecraft.world.item.Items.TOTEM_OF_UNDYING)
            || player.getOffhandItem().is(net.minecraft.world.item.Items.TOTEM_OF_UNDYING);
    }
}
