package carpetf.bot;

import carpetf.CarpetF;
import carpetf.mixin.ConnectionAccessor;
import carpetf.spectate.Ghosts;
import com.mojang.authlib.GameProfile;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * TEST ONLY ({@code CARPETF_SAFETY=1}): bots and matches must never cost a player anything. Checks on the dev server that
 * bots don't write player data, that a player's own things come back after a crash or a death in the middle of a match,
 * that damaged files are kept, and that nothing changes for players while there are no bots. "Players" are server
 * players on a connection that records what they are sent. Prints {@code SAFETYTEST <name> PASS|FAIL <detail>} lines and
 * {@code SAFETYTEST DONE pass=n fail=m}, then stops the server.
 */
public final class SafetyTests {
    private static final Deque<Step> STEPS = new ArrayDeque<>();
    private static int wait;
    private static int pass, fail;
    private static final Map<String, Recorder> CONNECTIONS = new HashMap<>();

    private record Step(int delay, Action action) {
    }

    private interface Action {
        void run() throws Exception;
    }

    /** A player's connection with nobody behind it. */
    private static final class Recorder extends Connection {
        final List<Packet<?>> sent = new ArrayList<>();

        Recorder() {
            super(PacketFlow.SERVERBOUND);
            ((ConnectionAccessor) (Object) this).carpetf$setChannel(new EmbeddedChannel());
        }

        @Override public void send(Packet<?> packet) { sent.add(packet); }
        @Override public void send(Packet<?> packet, ChannelFutureListener listener) { sent.add(packet); }
        @Override public void send(Packet<?> packet, ChannelFutureListener listener, boolean flush) { sent.add(packet); }
        @Override public boolean isConnected() { return true; }
        @Override public void setReadOnly() { }
        @Override public void handleDisconnection() { }
        @Override public void setListenerForServerboundHandshake(net.minecraft.network.PacketListener listener) { }
        @Override public <T extends net.minecraft.network.PacketListener> void setupInboundProtocol(net.minecraft.network.ProtocolInfo<T> protocol, T listener) { }
        @Override public void setupOutboundProtocol(net.minecraft.network.ProtocolInfo<?> protocol) { }
    }

    private SafetyTests() {
    }

    public static void install() {
        if (System.getenv("CARPETF_SAFETY") == null) return;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            run(server, "forceload add 2980 2980 3020 3020");
            plan(server);
            wait = 100;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (STEPS.isEmpty() || --wait > 0) return;
            Step step = STEPS.poll();
            try {
                step.action().run();
            } catch (Exception | AssertionError e) {
                result("exception", false, e.toString());
                CarpetF.LOGGER.error("SAFETYTEST step failed", e);
            }
            wait = STEPS.isEmpty() ? 0 : STEPS.peek().delay();
        });
    }

    private static void run(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    private static void then(int delay, Action action) {
        STEPS.add(new Step(delay, action));
    }

    private static void result(String name, boolean ok, String detail) {
        if (ok) pass++;
        else fail++;
        CarpetF.LOGGER.info("SAFETYTEST {} {} {}", name, ok ? "PASS" : "FAIL", detail);
    }

    private static ServerPlayer join(MinecraftServer server, String name, Vec3 at) {
        GameProfile profile = UUIDUtil.createOfflineProfile(name);
        ServerPlayer player = new ServerPlayer(server, server.overworld(), profile, ClientInformation.createDefault());
        Recorder connection = new Recorder();
        CONNECTIONS.put(name, connection);
        server.getPlayerList().placeNewPlayer(connection, player, new CommonListenerCookie(profile, 0, player.clientInformation(), false));
        player.teleportTo(server.overworld(), at.x, at.y, at.z, Set.of(), 0, 0, true);
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static ServerPlayer online(MinecraftServer server, String name) {
        return server.getPlayerList().getPlayerByName(name);
    }

    private static List<Packet<?>> sentTo(ServerPlayer player) {
        return CONNECTIONS.get(Duel.name(player)).sent;
    }

    private static String carries(ServerPlayer player) {
        List<String> all = new ArrayList<>();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty()) all.add(i + ":" + stack.getCount() + "x" + stack.getItem());
        }
        return String.join(" ", all);
    }

    private static List<Path> filesOf(MinecraftServer server, String name) throws IOException {
        String id = UUIDUtil.createOfflineProfile(name).id().toString();
        try (Stream<Path> all = Files.walk(server.getWorldPath(LevelResource.ROOT))) {
            return all.filter(p -> p.getFileName().toString().startsWith(id)).toList();
        }
    }

    private static void plan(MinecraftServer server) {
        ServerLevel level = server.overworld();
        int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 3000, 3000);
        Vec3 spot = new Vec3(3000.5, ground, 3000.5);
        SpawnPoint at = new SpawnPoint(level, spot, 0, 0);
        BotSettings idle = BotSettings.defaults().withMode(BotMode.IDLE).withRespawn(false);

        // 1. XP orbs last five minutes as in vanilla, until there are bots (then 15 seconds).
        ExperienceOrb[] orb = new ExperienceOrb[1];
        then(1, () -> {
            run(server, "summon minecraft:experience_orb 3010 " + (ground + 1) + " 3010 {Age:400,Value:1}");
            orb[0] = level.getEntitiesOfClass(ExperienceOrb.class, new net.minecraft.world.phys.AABB(3005, ground - 2, 3005, 3015, ground + 8, 3015))
                .stream().findFirst().orElseThrow();
        });
        then(20, () -> result("orbs-without-bots", !orb[0].isRemoved(), "a 20-second-old orb is still there=" + !orb[0].isRemoved()));

        // 2. A bot with the name of a player who isn't online writes nothing over that player's files.
        String name = "SafeSteve";
        String id = UUIDUtil.createOfflineProfile(name).id().toString();
        Path data = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(id + ".dat");
        then(1, () -> {
            Files.createDirectories(data.getParent());
            Files.writeString(data, "the player's own data");
            BotManager.get().spawn(name, idle, at).ifPresent(e -> { throw new IllegalStateException(e); });
        });
        then(5, () -> {
            result("orbs-with-bots", orb[0].isRemoved(), "an old orb goes once there is a bot=" + orb[0].isRemoved());
            server.getPlayerList().saveAll();
        });
        then(1, () -> BotManager.get().remove(name));
        then(5, () -> {
            boolean same = java.util.Arrays.equals(Files.readAllBytes(data), "the player's own data".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            List<Path> files = filesOf(server, name);
            result("bot-keeps-off-player-data", same && files.size() == 1, "own data untouched=" + same + " files with that id: "
                + files.stream().map(p -> p.getParent().getFileName() + "/" + p.getFileName().toString().substring(id.length())).toList());
            result("bot-not-in-name-cache", server.services().nameToIdCache().get(java.util.UUID.fromString(id)).isEmpty(), "looked up by id");
            Files.delete(data);
        });

        // 3. The server dies in the middle of a match: the player's own things are back when they join again.
        Vec3 home = spot.add(4, 0, 0);
        then(1, () -> {
            ServerPlayer player = join(server, "Crashed", home);
            player.getInventory().setItem(3, new ItemStack(Items.DIAMOND, 7));
            player.getInventory().setSelectedSlot(3);
            player.getInventory().setItem(39, new ItemStack(Items.NETHERITE_HELMET));
            player.getInventory().setItem(40, new ItemStack(Items.SHIELD));
            result("store", PlayerRecovery.store(player) && PlayerRecovery.pending(player.getUUID()), carries(player));
            // What a match does to them, and the autosave that comes along.
            KitRegistry.defaultKit().apply(player);
            Duel.move(player, new SpawnPoint(level, spot.add(-8, 0, 0), 0, 0));
            player.setGameMode(GameType.ADVENTURE);
            result("store-twice", !PlayerRecovery.store(player), "a second match can't replace what is still owed");
            // Gone without the match giving anything back (Royale isn't running, so nothing restores them).
            server.getPlayerList().remove(player);
        });
        then(2, () -> {
            ServerPlayer player = join(server, "Crashed", spot.add(-8, 0, 0));
            KitRegistry.defaultKit().apply(player);
            player.setGameMode(GameType.ADVENTURE);
        });
        then(5, () -> {
            ServerPlayer player = online(server, "Crashed");
            boolean items = carries(player).equals("3:7xminecraft:diamond 39:1xminecraft:netherite_helmet 40:1xminecraft:shield");
            boolean place = player.position().distanceTo(home) < 1.5;
            result("crash-in-a-match", items && place && player.gameMode() == GameType.SURVIVAL && !PlayerRecovery.pending(player.getUUID()),
                "has " + carries(player) + ", " + player.gameMode() + ", at home=" + place + ", still owed=" + PlayerRecovery.pending(player.getUUID()));
            result("selected-slot-resynced", player.getInventory().getSelectedSlot() == 3
                && sentTo(player).stream().anyMatch(p -> p instanceof ClientboundSetHeldSlotPacket packet && packet.slot() == 3),
                "restored selection reaches the client");
            result("saved-before-the-copy-goes", !filesOf(server, "Crashed").isEmpty(), "player data written");
        });

        // 4. Dead at the moment it is given back: they get it after the respawn, not into the inventory that is dropped.
        then(1, () -> {
            ServerPlayer player = online(server, "Crashed");
            PlayerRecovery.store(player);
            KitRegistry.defaultKit().apply(player);
            // Not kill(): a player whose client hasn't reported in yet can't be hurt.
            player.setHealth(0);
            player.die(level.damageSources().genericKill());
        });
        then(3, () -> {
            ServerPlayer dead = online(server, "Crashed");
            boolean owed = !dead.isAlive() && PlayerRecovery.pending(dead.getUUID());
            // As the respawn button does it, new player object and all.
            dead.connection.player = server.getPlayerList().respawn(dead, false, Entity.RemovalReason.KILLED);
            result("dead-keeps-waiting", owed, "dead and still owed=" + owed);
        });
        then(5, () -> {
            ServerPlayer player = online(server, "Crashed");
            result("back-after-respawn", carries(player).equals("3:7xminecraft:diamond 39:1xminecraft:netherite_helmet 40:1xminecraft:shield")
                && !PlayerRecovery.pending(player.getUUID()), "has " + carries(player));
        });

        // 5. A damaged copy is kept for an operator and doesn't lock the player out of matches.
        then(1, () -> {
            ServerPlayer player = online(server, "Crashed");
            PlayerRecovery.store(player);
            Path folder = server.getWorldPath(LevelResource.ROOT).resolve("carpetf_recovery");
            Files.writeString(folder.resolve(player.getUUID() + ".json"), "{\"items\": {\"0\": {\"id\": \"minecraft:nothing_like_it\"}}}");
            String before = carries(player);
            boolean restored = PlayerRecovery.restore(player);
            List<String> left;
            try (Stream<Path> files = Files.list(folder)) {
                left = files.map(p -> p.getFileName().toString().substring(36)).toList();
            }
            result("damaged-copy", !restored && before.equals(carries(player)) && left.size() == 1 && left.get(0).contains(".damaged-")
                && PlayerRecovery.store(player), "inventory untouched=" + before.equals(carries(player)) + " kept as " + left);
            PlayerRecovery.discard(player.getUUID());
        });

        // 6. With 16 or more in the list, someone who just respawned still gets the sounds and effects around them.
        then(1, () -> {
            for (int i = 0; i < 18; i++) BotManager.get().spawn("Crowd" + i, idle, at);
            level.levelEvent(2001, net.minecraft.core.BlockPos.containing(home), 1);
        });
        then(2, () -> {
            ServerPlayer player = online(server, "Crashed");
            Duel.move(player, new SpawnPoint(level, spot.add(0, 0, 600), 0, 0));
            level.levelEvent(2001, net.minecraft.core.BlockPos.containing(spot), 1);
            ServerPlayer fresh = server.getPlayerList().respawn(player, true, Entity.RemovalReason.CHANGED_DIMENSION);
            fresh.connection.player = fresh;
            Duel.move(fresh, new SpawnPoint(level, home, 0, 0));
            sentTo(fresh).clear();
            level.levelEvent(2001, net.minecraft.core.BlockPos.containing(home), 1);
            long effects = sentTo(fresh).stream().filter(p -> p instanceof ClientboundLevelEventPacket).count();
            result("effects-after-respawn", effects == 1, "received " + effects + " of 1");
            BotManager.get().removeAll();
        });

        // 7. The way home of everyone in the normal world survives a damaged file.
        then(1, () -> {
            Path file = server.getWorldPath(LevelResource.ROOT).resolve("carpetf_normal.json");
            result("no-file-for-nothing", !Files.exists(file), "carpetf_normal.json doesn't exist in a world that never used it");
            Files.writeString(file, "{\"half a file");
            NormalWorld.load(server);
            NormalWorld.unload();
            NormalWorld.load(server);
            List<Path> kept;
            try (Stream<Path> files = Files.list(file.getParent())) {
                kept = files.filter(p -> p.getFileName().toString().startsWith("carpetf_normal.json.damaged-")).toList();
            }
            result("damaged-normal-world-file", kept.size() == 1 && Files.readString(kept.get(0)).equals("{\"half a file"), kept.size() + " kept");
        });

        // 8. Another world in the same session: hooks aren't added again and nothing of the old one stays.
        then(1, () -> {
            var handlers = carpetf.spectate.ItemHooks.class.getDeclaredField("HANDLERS");
            handlers.setAccessible(true);
            int before = ((List<?>) handlers.get(null)).size();
            Ghosts.init(server);
            Ghosts.init(server);
            int after = ((List<?>) handlers.get(null)).size();
            result("hooks-once", before == after, before + " handlers, then " + after);
            Ghosts.clear();
            Ghosts.init(server);
        });
        // 9. A practice arena keeps its bot through the respawn delay, then forgets it on removal.
        then(1, () -> {
            BotManager manager = BotManager.get();
            manager.spawn("ArenaBot", idle.withRespawn(true), at).ifPresent(e -> { throw new IllegalStateException(e); });
            FakePlayer bot = java.util.Objects.requireNonNull(manager.player("ArenaBot"));
            bot.setHealth(0);
            bot.die(level.damageSources().genericKill());
        });
        then(3, () -> {
            BotManager manager = BotManager.get();
            boolean waiting = !manager.isAlive("ArenaBot") && manager.containsExactName("ArenaBot")
                && manager.containsExactName("ArenaBot", at)
                && !manager.containsExactName("arenabot") && manager.count() == 1;
            manager.remove("ArenaBot");
            result("arena-roster", waiting && manager.count() == 0 && !manager.containsExactName("ArenaBot"),
                "counted while waiting=" + waiting + " remaining=" + manager.count());
            SpawnPoint sameLocation = new SpawnPoint(level, spot, 0, 0);
            manager.spawn("ArenaBot", idle, sameLocation).ifPresent(e -> { throw new IllegalStateException(e); });
            result("arena-replacement", !manager.containsExactName("ArenaBot", at)
                && manager.containsExactName("ArenaBot", sameLocation), "same name and location, different registration");
            manager.remove("ArenaBot");
        });
        then(1, () -> {
            ItemEntity before = new ItemEntity(level, spot.x, spot.y, spot.z, new ItemStack(Items.DIAMOND));
            ItemEntity during = new ItemEntity(level, spot.x, spot.y, spot.z, new ItemStack(Items.DIRT));
            level.addFreshEntity(before);
            BlockJournal journal = BlockJournal.start(level, spot, 5, true);
            level.addFreshEntity(during);
            journal.restore();
            result("match-drops", !before.isRemoved() && during.isRemoved(), "preserve pre-match drops on the same tick");
            before.discard();
        });
        // A non-mace Dia v2 defender should web ahead of a visible falling mace, before the diver lands.
        Vec3 start = spot.add(0, 0, -6);
        then(1, () -> {
            Kit combat = KitRegistry.findSpawnKit("dia-v2+mace").orElseThrow();
            result("mace-command", KitRegistry.hasMace(combat) && KitRegistry.findSpawnKit("axe+mace").isEmpty()
                && KitRegistry.spawnNames().contains("dia-v2+mace"), "only real variants");
            BotManager manager = BotManager.get();
            manager.spawn("Diver", idle.withKit(combat), new SpawnPoint(level, start.add(4, 9, 0), 90, 0));
            FakePlayer diver = manager.player("Diver");
            diver.getInventory().setSelectedSlot(4);
            diver.setDeltaMovement(new Vec3(-0.2, -0.22, 0));
            manager.spawn("Defender", BotSettings.defaults().withKit(KitRegistry.find("dia-v2").orElseThrow())
                .withTier(Tier.BOSS).withTarget("Diver").withRespawn(false), new SpawnPoint(level, start, -90, 0));
            result("occupied-crystal-base", !Explosives.crystalSpace(level, BlockPos.containing(start)),
                "player blocks crystal placement");
        });
        then(10, () -> {
            BotManager manager = BotManager.get();
            FakePlayer defender = manager.player("Defender");
            FakePlayer diver = manager.player("Diver");
            int charges = defender.brain().hands.count(ItemKinds.WIND_CHARGE);
            int web = 0;
            for (int i = 1; i <= 3; i++) {
                BlockPos pos = BlockPos.containing(start.add(i, 0, 0));
                if (BotWorld.isWeb(level, pos)) {
                    web = i;
                    level.removeBlock(pos, false);
                }
            }
            result("landing-web", web != 0 && !diver.onGround() && charges == 64 && BotWorld.touchingWeb(defender) == null,
                "web offset=" + web + " charges=" + charges + " diver height=" + (diver.getY() - start.y));
            manager.remove("Diver");
            manager.remove("Defender");
        });
        // Repeat without a reachable web. A single wind counter must also reserve the shared wind cooldown.
        then(2, () -> {
            BotManager manager = BotManager.get();
            manager.spawn("DiverTwo", idle.withKit(KitRegistry.findSpawnKit("dia-v2+mace").orElseThrow()),
                new SpawnPoint(level, start.add(4, 9, 0), 90, 0));
            FakePlayer diver = manager.player("DiverTwo");
            diver.getInventory().setSelectedSlot(4);
            diver.setDeltaMovement(new Vec3(-0.2, -0.22, 0));
            manager.spawn("NoWeb", BotSettings.defaults().withKit(KitRegistry.find("dia-v2").orElseThrow())
                .withTier(Tier.BOSS).withTarget("DiverTwo").withRespawn(false), new SpawnPoint(level, start, -90, 0));
            manager.player("NoWeb").getInventory().setItem(3, ItemStack.EMPTY);
            manager.player("NoWeb").getInventory().setItem(29, ItemStack.EMPTY);
        });
        then(12, () -> {
            BotManager manager = BotManager.get();
            BotBrain brain = manager.player("NoWeb").brain();
            int charges = brain.hands.count(ItemKinds.WIND_CHARGE);
            result("wind-fallback", charges == 63 && !brain.ready("wind") && !Ranged.windReady(brain),
                "charges=" + charges + " cooldown=" + !brain.ready("wind"));
            manager.remove("DiverTwo");
            manager.remove("NoWeb");
        });
        then(1, () -> {
            server.getPlayerList().remove(online(server, "Crashed"));
            CarpetF.LOGGER.info("SAFETYTEST DONE pass={} fail={}", pass, fail);
            server.halt(false);
        });
    }
}
