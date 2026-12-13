package carpetf.bot;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * FFA politics between bots (moved out of the old bot FFA so any FFA mode can use it): bots gang up on whoever runs
 * away with the kills, small squads form and break up, and once every bot left is on one team someone betrays it.
 * Call {@link #tick} every server tick of the FFA and {@link #dissolve} when it ends.
 */
public final class Alliances {
    private static final int THREAT_KILLS = 3;
    private static final int CHECK_TICKS = 40;
    private static final double RALLY_RANGE_SQ = 48.0 * 48.0;
    private static final double SQUAD_RANGE_SQ = 10.0 * 10.0;
    private static final float SQUAD_CHANCE = 0.03F;
    private static final int RALLY_QUIET_TICKS = 1200;

    private final MinecraftServer server;
    private final Consumer<Component> broadcast;
    private final RandomSource random = RandomSource.create();
    private final List<BotTeam> coalitions = new ArrayList<>();
    private final Map<String, Integer> lastRally = new HashMap<>();
    private int nextCheck;

    /** @param broadcast how messages about alliances reach the FFA's players */
    public Alliances(MinecraftServer server, Consumer<Component> broadcast) {
        this.server = server;
        this.broadcast = broadcast;
    }

    /** Someone just reached a kill streak worth rallying against: look again on the next tick. */
    public void checkSoon() {
        nextCheck = 0;
    }

    /**
     * @param bots          the FFA's live bots (only those with BotMode.FFA ever team up)
     * @param kills         kills per fighter name (bots and players), for picking the threat
     * @param participating whether a player (bot or human) is fighting in this FFA
     * @param humansFighting whether any human is still fighting (betrayals wait until none is)
     */
    public void tick(List<FakePlayer> bots, Map<String, Integer> kills, Predicate<ServerPlayer> participating,
                     boolean humansFighting) {
        int now = server.getTickCount();
        if (now < nextCheck) return;
        nextCheck = now + CHECK_TICKS;
        coalitions.removeIf(team -> {
            if (team.threat != null && team.threat.isAlive() && participating.test(team.threat) && team.size() >= 2) {
                return false;
            }
            if (team.threat != null && !team.threat.isAlive()) {
                lastRally.put(Duel.name(team.threat), now);
            }
            new ArrayList<>(team.members).forEach(FakePlayer::leaveTeam);
            return true;
        });
        List<Entry<String, Integer>> ranked = kills.entrySet().stream()
            .sorted(Entry.<String, Integer>comparingByValue().reversed()).toList();
        if (!ranked.isEmpty()) {
            int top = ranked.get(0).getValue();
            int second = ranked.size() > 1 ? ranked.get(1).getValue() : 0;
            ServerPlayer leader = server.getPlayerList().getPlayerByName(ranked.get(0).getKey());
            if (top >= THREAT_KILLS && top >= second + 2 && leader != null && leader.isAlive() && participating.test(leader)) {
                rallyAgainst(leader, top, bots, now);
            }
        }
        betrayals(bots, humansFighting);
        for (FakePlayer bot : bots) {
            if (!bot.hasAlliance() && random.nextFloat() < SQUAD_CHANCE) {
                List<FakePlayer> near = bots.stream()
                    .filter(other -> other != bot && !other.hasAlliance() && other.distanceToSqr(bot) < SQUAD_RANGE_SQ)
                    .limit(1 + random.nextInt(2))
                    .toList();
                if (!near.isEmpty()) {
                    BotTeam squad = new BotTeam(null, now + 600 + random.nextInt(900));
                    squad.add(bot);
                    near.forEach(squad::add);
                }
            }
        }
    }

    /**
     * Once every bot left is on the same team (and no player is still in), the alliance falls apart fast: every two
     * seconds there's an even chance one member turns on the rest, until it's every bot for itself.
     */
    private void betrayals(List<FakePlayer> bots, boolean humansFighting) {
        if (bots.size() < 2 || humansFighting || bots.stream().anyMatch(b -> !b.hasAlliance())) {
            return;
        }
        BotTeam last = bots.get(0).team();
        if (last == null || !bots.stream().allMatch(b -> b.team() == last) || random.nextFloat() >= 0.5F) {
            return;
        }
        List<FakePlayer> members = new ArrayList<>(last.members);
        FakePlayer traitor = members.get(random.nextInt(members.size()));
        traitor.leaveTeam();
        // No chat line: the user found "X betrayed the team!" noise (1.1.8).
        if (last.size() < 2) {
            new ArrayList<>(last.members).forEach(FakePlayer::leaveTeam);
            coalitions.remove(last);
        }
    }

    private void rallyAgainst(ServerPlayer leader, int leaderKills, List<FakePlayer> bots, int now) {
        BotTeam coalition = coalitions.stream().filter(team -> team.threat == leader).findFirst().orElse(null);
        boolean fresh = coalition == null;
        if (fresh) {
            coalition = new BotTeam(leader, 0);
        }
        coalition.until = now + 1800;
        int wanted = Math.min(8, 1 + leaderKills / 2);
        BotTeam joining = coalition;
        int before = coalition.size();
        bots.stream()
            .filter(bot -> bot != leader && bot.team() != joining && bot.distanceToSqr(leader) < RALLY_RANGE_SQ
                && (bot.team() == null || bot.team().threat == null))
            .sorted(Comparator.comparingDouble(bot -> bot.distanceToSqr(leader)))
            .filter(bot -> random.nextFloat() < 0.55F + 0.08F * bot.settings().personality().defense())
            .limit(Math.max(0, wanted - before))
            .forEach(joining::add);
        if (coalition.size() < 2) {
            new ArrayList<>(coalition.members).forEach(FakePlayer::leaveTeam);
        } else if (fresh) {
            coalitions.add(coalition);
            // No chat line for coalitions either (1.1.8): bots just do it.
            lastRally.put(Duel.name(leader), now);
        }
    }

    /** The FFA is over: every team breaks up. */
    public void dissolve() {
        for (BotTeam team : coalitions) new ArrayList<>(team.members).forEach(FakePlayer::leaveTeam);
        coalitions.clear();
    }
}
