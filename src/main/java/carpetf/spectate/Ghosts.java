package carpetf.spectate;

import carpetf.bot.Duel;
import carpetf.bot.FakePlayer;
import carpetf.bot.SpawnPoint;
import carpetf.menu.Menu;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Spectating as a ghost (1.1.8): instead of vanilla Spectator mode (where items can't be used) a watcher flies
 * invisibly in Adventure mode, can't be hurt, can't touch blocks, items or fighters, isn't sent to the fighters'
 * clients at all, and has hotbar items: watch the best fight, watch an underdog, pick a fighter, next fighter, leave.
 * Modes hand over a {@link Watch} saying who the fighters are and how leaving works.
 */
public final class Ghosts {
    /** What a ghost is watching. */
    public interface Watch {
        /** Who is fighting right now (players and bots, alive). */
        List<ServerPlayer> fighters();

        /** The ghost clicked Leave. */
        void leave(ServerPlayer ghost);

        default String title() {
            return "the match";
        }
    }

    private static final class Ghost {
        Watch watch;
        int cursor;

        Ghost(Watch watch) {
            this.watch = watch;
        }
    }

    private static final String KEY = "carpetf_ghost";
    private static final Map<UUID, Ghost> GHOSTS = new HashMap<>();
    /** Recent kills (server tick of each) per fighter name, for "someone coming up". */
    private static final Map<String, Deque<Integer>> RECENT_KILLS = new HashMap<>();
    private static final int RECENT_TICKS = 2 * 60 * 20;
    private static @Nullable MinecraftServer server;

    private Ghosts() {
    }

    /** The hook stays for the whole session; in singleplayer every world opened starts another server. */
    private static boolean hooked;

    public static void init(MinecraftServer s) {
        server = s;
        if (!hooked) {
            hooked = true;
            ItemHooks.register(Ghosts::use);
        }
    }

    /** The server stopped: nothing of it may be kept (or show up in the next world). */
    public static void clear() {
        GHOSTS.clear();
        RECENT_KILLS.clear();
        server = null;
    }

    public static boolean is(@Nullable Entity e) {
        return e instanceof ServerPlayer p && !GHOSTS.isEmpty() && GHOSTS.containsKey(p.getUUID());
    }

    /** Turns a player into a ghost watching this. Their inventory is replaced by the ghost items. */
    public static void make(ServerPlayer p, Watch watch) {
        if (p instanceof FakePlayer) return;
        Ghost ghost = GHOSTS.get(p.getUUID());
        if (ghost != null) {
            ghost.watch = watch;
        } else {
            GHOSTS.put(p.getUUID(), new Ghost(watch));
        }
        p.closeContainer();
        p.stopUsingItem();
        p.removeAllEffects();
        p.clearFire();
        p.setHealth(p.getMaxHealth());
        if (p.isSpectator()) p.setCamera(p);
        if (p.gameMode.getGameModeForPlayer() != GameType.ADVENTURE) p.setGameMode(GameType.ADVENTURE);
        p.getInventory().clearContent();
        giveItems(p);
        haunt(p);
        // Gone from every fighter's screen right away (the tracker keeps it hidden from then on).
        for (ServerPlayer other : p.level().players()) {
            if (other != p && !(other instanceof FakePlayer) && !is(other)) {
                other.connection.send(new net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket(p.getId()));
            }
        }
        p.sendSystemMessage(Component.literal("You're a ghost watching " + watch.title()
            + ": nobody sees you. Use the items in your hotbar.").withStyle(ChatFormatting.GRAY));
    }

    /** Back to a normal player (the caller sets the game mode and inventory it wants). */
    public static void release(ServerPlayer p) {
        if (GHOSTS.remove(p.getUUID()) == null) return;
        p.removeEffect(MobEffects.INVISIBILITY);
        p.getInventory().clearContent();
        var abilities = p.getAbilities();
        abilities.invulnerable = p.isCreative() || p.isSpectator();
        abilities.mayfly = p.isCreative() || p.isSpectator();
        abilities.flying = p.isSpectator();
        p.onUpdateAbilities();
    }

    public static void onLeave(ServerPlayer p) {
        GHOSTS.remove(p.getUUID());
    }

    /** Twice a second: keep ghosts flying, fed, invisible and with their items. */
    public static void tick(MinecraftServer s) {
        if (GHOSTS.isEmpty() || s.getTickCount() % 10 != 0) return;
        for (UUID id : List.copyOf(GHOSTS.keySet())) {
            ServerPlayer p = s.getPlayerList().getPlayer(id);
            if (p == null) {
                GHOSTS.remove(id);
                continue;
            }
            haunt(p);
            if (p.getInventory().getItem(8).isEmpty() || !ItemHooks.tag(p.getInventory().getItem(8), KEY).equals("leave")) {
                p.getInventory().clearContent();
                giveItems(p);
            }
        }
    }

    private static void haunt(ServerPlayer p) {
        var abilities = p.getAbilities();
        if (!abilities.mayfly || !abilities.invulnerable) {
            boolean wasFlying = abilities.flying;
            abilities.mayfly = true;
            abilities.invulnerable = true;
            abilities.flying = wasFlying || !p.onGround();
            p.onUpdateAbilities();
        }
        if (!p.hasEffect(MobEffects.INVISIBILITY)) {
            p.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, -1, 0, false, false, false));
        }
        p.getFoodData().setFoodLevel(20);
        p.setRemainingFireTicks(0);
        p.fallDistance = 0;
    }

    private static void giveItems(ServerPlayer p) {
        var inv = p.getInventory();
        inv.setItem(0, item(Items.RECOVERY_COMPASS, "best", "Watch the best fight", ChatFormatting.GOLD,
            "The biggest fight going on now: most fighters, players, kills."));
        inv.setItem(1, item(Items.GOLDEN_CARROT, "underdog", "Watch an underdog", ChatFormatting.GREEN,
            "Someone outnumbered, or coming up the ranks with fresh kills."));
        ItemStack head = item(Items.PLAYER_HEAD, "pick", "Pick a fighter", ChatFormatting.AQUA, "Everyone still in.");
        inv.setItem(2, head);
        inv.setItem(4, item(Items.SPECTRAL_ARROW, "next", "Next fighter", ChatFormatting.YELLOW, "Jump to the next one."));
        inv.setItem(8, item(Items.BARRIER, "leave", "Leave", ChatFormatting.RED, "Stop watching."));
        inv.setSelectedSlot(0);
    }

    private static ItemStack item(Item item, String action, String name, ChatFormatting colour, String lore) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name).withStyle(s -> s.withColor(colour).withItalic(false)));
        stack.set(DataComponents.LORE, new ItemLore(List.of(Component.literal(lore).withStyle(s -> s.withColor(ChatFormatting.GRAY).withItalic(false)))));
        return ItemHooks.tagged(stack, KEY, action);
    }

    private static boolean use(ServerPlayer p, ItemStack stack) {
        Ghost ghost = GHOSTS.get(p.getUUID());
        if (ghost == null) return false;
        String action = ItemHooks.tag(stack, KEY);
        List<ServerPlayer> fighters = alive(ghost.watch);
        switch (action) {
            case "best" -> {
                ServerPlayer at = best(fighters);
                if (at == null) tell(p, "No fights going on right now.");
                else watch(p, at, "Best fight");
            }
            case "underdog" -> {
                ServerPlayer at = underdog(fighters);
                if (at == null) tell(p, "Nobody to watch.");
                else watch(p, at, "Underdog");
            }
            case "pick" -> new PickMenu(p, fighters).open();
            case "next" -> {
                if (fighters.isEmpty()) {
                    tell(p, "Nobody to watch.");
                } else {
                    List<ServerPlayer> sorted = new ArrayList<>(fighters);
                    sorted.sort(Comparator.comparing(Duel::name, String.CASE_INSENSITIVE_ORDER));
                    ghost.cursor = Math.floorMod(ghost.cursor + 1, sorted.size());
                    watch(p, sorted.get(ghost.cursor), "Fighter " + (ghost.cursor + 1) + "/" + sorted.size());
                }
            }
            case "leave" -> ghost.watch.leave(p);
            default -> {
                return false;
            }
        }
        return true;
    }

    private static List<ServerPlayer> alive(Watch watch) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer f : watch.fighters()) {
            if (f != null && f.isAlive() && !f.isRemoved() && !f.isSpectator() && !is(f)) out.add(f);
        }
        return out;
    }

    private static void tell(ServerPlayer p, String text) {
        p.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.GRAY), true);
    }

    /** Puts the ghost a little behind and above the fighter, looking at them. */
    public static void watch(ServerPlayer ghost, ServerPlayer target, String why) {
        Vec3 at = target.position();
        Vec3 look = target.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0, look.z);
        if (flat.lengthSqr() < 1e-4) flat = new Vec3(0, 0, 1);
        flat = flat.normalize();
        Vec3 eye = at.subtract(flat.scale(7)).add(0, 4, 0);
        double dx = at.x - eye.x, dz = at.z - eye.z, dy = at.y + 1 - eye.y;
        float yaw = (float) (Math.atan2(-dx, dz) * 180 / Math.PI);
        float pitch = (float) (-Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180 / Math.PI);
        Duel.move(ghost, new SpawnPoint(target.level(), eye, yaw, pitch));
        var abilities = ghost.getAbilities();
        abilities.flying = true;
        ghost.onUpdateAbilities();
        ghost.sendSystemMessage(Component.literal(why + ": " + Duel.name(target)).withStyle(ChatFormatting.GOLD), true);
    }

    // --- picking who to watch ---

    private static boolean inCombat(ServerPlayer f) {
        return f.getLastHurtByMob() instanceof ServerPlayer && f.tickCount - f.getLastHurtByMobTimestamp() < 100
            || f.getLastHurtMob() instanceof ServerPlayer && f.tickCount - f.getLastHurtMobTimestamp() < 100;
    }

    /** The fighter at the heart of the biggest fight: most fighters close together in combat, players and kills count. */
    static @Nullable ServerPlayer best(List<ServerPlayer> fighters) {
        List<ServerPlayer> fighting = fighters.stream().filter(Ghosts::inCombat).toList();
        ServerPlayer best = null;
        double bestScore = -1;
        for (ServerPlayer f : fighting) {
            double score = 0;
            for (ServerPlayer o : fighting) {
                if (o.level() == f.level() && o.distanceToSqr(f) < 20 * 20) {
                    score += 3 + (o instanceof FakePlayer ? 0 : 4) + Math.min(5, recentKills(Duel.name(o)));
                }
            }
            // A close fight is better to watch than a stomp.
            score += 2 * Math.min(f.getHealth(), 20) / 20;
            if (score > bestScore) {
                bestScore = score;
                best = f;
            }
        }
        if (best != null) return best;
        return fighters.stream().max(Comparator.comparingInt(f -> recentKills(Duel.name(f)))).orElse(null);
    }

    /** Someone outnumbered in a fight, else whoever is climbing fastest for their tier. */
    static @Nullable ServerPlayer underdog(List<ServerPlayer> fighters) {
        ServerPlayer best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (ServerPlayer f : fighters) {
            int attackers = 0;
            for (ServerPlayer o : fighters) {
                if (o != f && o.level() == f.level() && o.distanceToSqr(f) < 16 * 16 && inCombat(o)
                    && (o.getLastHurtMob() == f || (o instanceof FakePlayer bot && bot.currentTarget() == f))) {
                    attackers++;
                }
            }
            int strength = f instanceof FakePlayer bot ? bot.settings().tier().ordinal() : 3;
            double score = (attackers >= 2 ? 10 + attackers * 3 : 0) + recentKills(Duel.name(f)) * 3 - strength;
            if (score > bestScore) {
                bestScore = score;
                best = f;
            }
        }
        return best;
    }

    /** Every mode credits kills through the leaderboard; it tells us too. */
    public static void noteKill(ServerPlayer killer) {
        if (server == null) return;
        Deque<Integer> times = RECENT_KILLS.computeIfAbsent(Duel.name(killer), k -> new ArrayDeque<>());
        times.addLast(server.getTickCount());
        while (times.size() > 20) times.removeFirst();
    }

    static int recentKills(String name) {
        Deque<Integer> times = RECENT_KILLS.get(name);
        if (times == null || server == null) return 0;
        int now = server.getTickCount();
        while (!times.isEmpty() && now - times.peekFirst() > RECENT_TICKS) times.removeFirst();
        return times.size();
    }

    /** A chest screen of fighter heads; clicking one goes there. */
    private static final class PickMenu extends Menu {
        private final List<ServerPlayer> fighters;

        PickMenu(ServerPlayer player, List<ServerPlayer> fighters) {
            super(player, 6);
            List<ServerPlayer> sorted = new ArrayList<>(fighters);
            sorted.sort(Comparator.comparingInt((ServerPlayer f) -> -recentKills(Duel.name(f))).thenComparing(Duel::name));
            this.fighters = sorted.subList(0, Math.min(54, sorted.size()));
        }

        @Override
        protected Component title() {
            return Component.literal("Watch a fighter");
        }

        @Override
        protected void draw() {
            for (int i = 0; i < fighters.size(); i++) {
                ServerPlayer f = fighters.get(i);
                ItemStack head = new ItemStack(Items.PLAYER_HEAD);
                head.set(DataComponents.PROFILE, ResolvableProfile.createUnresolved(Duel.name(f)));
                String tier = f instanceof FakePlayer bot ? bot.settings().tier().displayName : "Player";
                head.set(DataComponents.CUSTOM_NAME, Component.literal(Duel.name(f))
                    .withStyle(s -> s.withColor(f instanceof FakePlayer ? ChatFormatting.WHITE : ChatFormatting.GOLD).withItalic(false)));
                head.set(DataComponents.LORE, new ItemLore(List.of(Component.literal(String.format(java.util.Locale.ROOT,
                    "%s · %.0f ❤ · %d recent kills", tier, f.getHealth() / 2, recentKills(Duel.name(f))))
                    .withStyle(s -> s.withColor(ChatFormatting.GRAY).withItalic(false)))));
                button(i, head, click -> {
                    player.closeContainer();
                    if (f.isAlive() && !f.isRemoved()) watch(player, f, "Watching");
                });
            }
        }
    }
}
