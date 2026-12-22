package carpetf.bot;

import carpetf.mixin.ItemEntityAccessor;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import com.mojang.authlib.GameProfile;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * A server-side player with no client. Other players (vanilla, Lunar, anything) see a normal player.
 * The server simulates its movement, and {@link BotBrain} drives its inputs every tick.
 */
public final class FakePlayer extends ServerPlayer {
    private boolean droppingDeathLoot;
    private final BotBrain brain = new BotBrain(this);
    private BotSettings settings;
    /** Hidden: tiers above or below its tier this bot really plays, see {@link Form}. */
    private final float form;
    private @Nullable Skill skill;
    /** Trainer: the level it plays at instead of its tier and form (T5 = 0 ... T0 = 5), see the PvP mod's Trainer. */
    private @Nullable Float levelOverride;
    /** T0 and the Final Boss: berserk or fortress, rolled per spawn. See {@link Stance}. */
    private @Nullable Stance stance;
    private @Nullable Tier stanceTier;
    /**
     * Only some bots have this: when a third player jumps into its 1v1 in an FFA, it and its opponent (if the opponent
     * has it too) team up on the intruder for a while. Rolled per spawn.
     */
    private final boolean teamsUpOnIntruders = ThreadLocalRandom.current().nextFloat() < INTRUDER_TEAM_CHANCE;
    private static final float INTRUDER_TEAM_CHANCE = 0.5f;

    private FakePlayer(MinecraftServer server, ServerLevel level, GameProfile profile, BotSettings settings) {
        super(server, level, profile, ClientInformation.createDefault());
        this.settings = settings;
        this.form = BotManager.get().formOf(profile.name());
    }

    static FakePlayer spawn(MinecraftServer server, String name, BotSettings settings, SpawnPoint at) {
        GameProfile profile = UUIDUtil.createOfflineProfile(name);
        FakePlayer bot = new FakePlayer(server, at.level(), profile, settings);
        BotNotices.quietly(() -> server.getPlayerList().placeNewPlayer(new FakeConnection(), bot,
            new CommonListenerCookie(profile, 0, bot.clientInformation(), false)));

        // Bots have no saved data (see PlayerListMixin): placeNewPlayer puts them at the world spawn.
        bot.teleportTo(at.level(), at.pos().x, at.pos().y, at.pos().z, Set.of(), at.yaw(), at.pitch(), true);
        bot.setYHeadRot(at.yaw());
        bot.unsetRemoved();
        bot.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        bot.removeAllEffects();
        bot.setHealth(bot.getMaxHealth());
        bot.getFoodData().setFoodLevel(20);
        bot.setDeltaMovement(Vec3.ZERO);
        bot.fallDistance = 0;
        return bot;
    }

    /** The FFA team this bot fights with, if any. */
    private @Nullable BotTeam team;

    boolean hasAlliance() {
        if (team != null && (level().getServer().getTickCount() >= team.until || team.size() < 2
            || settings.mode() != BotMode.FFA || (team.threat != null && !threatValid(team.threat)))) {
            leaveTeam();
        }
        return team != null;
    }

    private boolean threatValid(ServerPlayer threat) {
        return available(threat) && !threat.isSpectator() && !threat.isCreative() && !carpetf.spectate.Ghosts.is(threat);
    }

    private boolean available(ServerPlayer p) {
        return p.level() == level() && p.isAlive() && !p.isRemoved();
    }

    /** Who it's fighting right now, if anyone. */
    /** For the tests: what it is busy with. */
    String busyWith() {
        return brain.busyWith();
    }

    BotBrain brain() {
        return brain;
    }

    public @Nullable ServerPlayer currentTarget() {
        return brain.target();
    }

    @Nullable BotTeam team() {
        return team;
    }

    void joinTeam(BotTeam next) {
        leaveTeam();
        team = next;
        next.members.add(this);
    }

    void leaveTeam() {
        if (team != null) {
            team.members.remove(this);
            team = null;
        }
    }

    boolean alliedWith(ServerPlayer p) {
        return p != this && p instanceof FakePlayer other && hasAlliance() && team.members.contains(other);
    }

    @Nullable ServerPlayer allianceThreat() {
        return hasAlliance() ? team.threat : null;
    }

    void teamWith(FakePlayer partner, ServerPlayer threat, int ticks) {
        if (hasAlliance() || partner.hasAlliance()) return;
        BotTeam pair = new BotTeam(threat, level().getServer().getTickCount() + ticks);
        pair.add(this);
        pair.add(partner);
    }

    void interruptedBy(ServerPlayer attacker) {
        if (teamsUpOnIntruders && settings.mode() == BotMode.FFA && settings.target() == null && !hasAlliance()
            && brain.target() instanceof FakePlayer opponent && opponent != attacker && opponent.isAlive()
            && opponent.brain.target() == this && opponent.settings().mode() == BotMode.FFA
            && opponent.settings().target() == null && !opponent.hasAlliance() && opponent.teamsUpOnIntruders) {
            teamWith(opponent, attacker, 120);
        }
    }

    public BotSettings settings() {
        return settings;
    }

    void setSettings(BotSettings settings) {
        this.settings = settings;
        this.skill = null;
    }

    /** How well this bot really plays: its tier shifted by its hidden form, and bent by its stance. */
    Skill skill() {
        if (skill == null) {
            Skill base = levelOverride != null ? Skill.of(Tier.T5, levelOverride) : Skill.of(settings.tier(), form);
            if (Experiments.on(this, "t0nums")) base = Skill.numbers(Tier.T0, Tier.BOSS.ordinal());
            if (Experiments.on(this, "notperfect")) base = Skill.numbers(Tier.BOSS, Tier.T0.ordinal());
            // TEST ONLY: T3's numbers at this bot's own technique level (separates numbers from techniques).
            if (Experiments.on(this, "t3nums")) base = Skill.numbers(Tier.T3, settings.tier().ordinal());
            // TEST ONLY: this tier's numbers with only T3's techniques.
            if (Experiments.on(this, "t3tech")) base = Skill.numbers(settings.tier(), Tier.T3.ordinal());
            // TEST ONLY: nums_tX = tier X's numbers at its own knowledge; tech_tX = its own numbers with tier X's knowledge.
            for (Tier t : Tier.values()) {
                if (Experiments.on(this, "nums_" + t.id())) base = Skill.numbers(t, settings.tier().ordinal());
                if (Experiments.on(this, "tech_" + t.id())) base = Skill.numbers(settings.tier(), t.ordinal());
            }
            if (Experiments.on(this, "nostance")) { stance = Stance.BALANCED; stanceTier = settings.tier(); }
            if (Experiments.on(this, "berserk")) { stance = Stance.BERSERK; stanceTier = settings.tier(); }
            if (Experiments.on(this, "fortress")) { stance = Stance.FORTRESS; stanceTier = settings.tier(); }
            base.legacy = legacy();
            base.experimental = System.getenv("CARPETF_TEST") != null && getGameProfile().name().startsWith("X");
            skill = base.in(stance());
            Experiments.tweak(this, skill);
        }
        return skill;
    }

    /** Plays at this level from now on (null: its own tier again). Blends tiers the same way a hidden form does. */
    public void overrideLevel(@Nullable Float level) {
        if (!java.util.Objects.equals(level, levelOverride)) {
            levelOverride = level;
            skill = null;
        }
    }

    /** Bot-vs-bot tests only: bots named L... play without the combat-rework techniques. */
    private boolean legacy() {
        return System.getenv("CARPETF_TEST") != null && getGameProfile().name().startsWith("L");
    }

    /** Berserk or fortress for T0 and the Final Boss (kept while the tier stays the same), balanced for the rest. */
    Stance stance() {
        if (stance == null || stanceTier != settings.tier()) {
            stance = Stance.roll(settings.tier());
            stanceTier = settings.tier();
            skill = null;
            if (System.getenv("CARPETF_TEST") != null) {
                boolean relentless = stance == Stance.BERSERK || (stance == Stance.BALANCED && settings.personality().aggression() >= 4);
                Experiments.count(this, "spawn stance " + stance + (relentless ? " relentless" : ""));
            }
            if (stance != Stance.BALANCED) {
                carpetf.CarpetF.LOGGER.info("Bot {} ({}) is {}", getGameProfile().name(), settings.tier().displayName, stance);
            }
        }
        return stance;
    }

    /** The line announcing this bot's stance (berserk, fortress) for a match, or null if it plays balanced. */
    public @Nullable String announceStance(String who) {
        return stance().announce(who);
    }

    /** A kit was just put in its inventory: remember the hotbar layout, to refill used-up slots the same way. */
    void onKitApplied() {
        brain.hands.rememberLayout();
    }

    private static final boolean SPAWN_ELIGIBILITY = Boolean.getBoolean("carpetf.spawnEligibility");
    public static long spawnEligibilityHits;

    private int spawnsMobsRev;
    private boolean spawnsMobsCached;

    /** Bots fighting in a /botffa arena don't make mobs spawn around them, so hundreds of them stay cheap. */
    public boolean spawnsMobs() {
        // ChunkMap asks once per (player, chunk) pair. In this exact domain the
        // only source of arenas, Mode.arena, has no owner. Vanilla still applies
        // its spectator and distance checks for every pair and in the same order.
        BotManager manager = BotManager.current();
        if (manager == null) return true;
        if (SPAWN_ELIGIBILITY && getClass() == FakePlayer.class
                && level().getServer().isSameThread() && Modes.unmanaged()) {
            spawnEligibilityHits++;
            return true;
        }
        int rev = Modes.revision();
        if (spawnsMobsRev != rev) {
            spawnsMobsCached = manager.arenaFor(this) == null;
            spawnsMobsRev = rev;
        }
        return spawnsMobsCached;
    }

    /** Per-tick spatial grid tracking fields (maintained by {@link PlayerGrid}). */
    int gridGen;
    int gridOrder;
    int gridCx;
    int gridCz;

    /** A client confirms that it arrived in another dimension; a bot has to do that itself. */
    @Override
    public @Nullable ServerPlayer teleport(TeleportTransition transition) {
        ServerPlayer result = super.teleport(transition);
        if (isChangingDimension()) {
            hasChangedDimension();
        }
        PlayerGrid.syncBotPosition(this);
        return result;
    }

    /** Removes the bot from the server as if it disconnected. */
    void despawn(Component reason) {
        BotNotices.quietly(() -> connection.onDisconnect(new DisconnectionDetails(reason)));
    }

    public enum ContinuousAction { NONE, ATTACK, USE }
    private ContinuousAction continuousAction = ContinuousAction.NONE;

    public void setContinuousAction(ContinuousAction action) {
        if (this.continuousAction == ContinuousAction.USE && action != ContinuousAction.USE) {
            releaseUsingItem();
        }
        this.continuousAction = action;
    }

    public ContinuousAction continuousAction() { return continuousAction; }

    @Override
    public void tick() {
        MinecraftServer server = level().getServer();
        // Real players resync chunk tracking from their movement packets; bots have none. Spread over the ticks, or
        // hundreds of bots would all do it on the same one.
        if ((server.getTickCount() + getId()) % 10 == 0) {
            connection.resetPosition();
            level().getChunkSource().move(this);
        }
        if (isAlive()) {
            if (continuousAction != ContinuousAction.NONE) {
                tickContinuousAction();
                brain.finishInputs();
            } else {
                brain.tick();
                brain.avoidDanger();
                brain.finishInputs();
                if (!DebugLog.TRACED.isEmpty() && DebugLog.TRACED.contains(getGameProfile().name())) DebugLog.traceTick(this, brain);
            }
            applyClientMovementRules();
        }
        super.tick();
        // Normally driven by the client connection's tick, which bots don't have.
        doTick();
        PlayerGrid.syncBotPosition(this);
    }

    private void tickContinuousAction() {
        this.xxa = 0f;
        this.zza = 0f;
        this.setSprinting(false);
        if (continuousAction == ContinuousAction.ATTACK) {
            if (getAttackStrengthScale(0f) >= 0.9f) {
                net.minecraft.world.phys.Vec3 eye = getEyePosition();
                net.minecraft.world.phys.Vec3 end = eye.add(getLookAngle().scale(3.0));
                var box = getBoundingBox().expandTowards(getLookAngle().scale(3.0)).inflate(0.5);
                var hit = net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(
                        this, eye, end, box, e -> !e.isSpectator() && e.isPickable() && e != this, 9.0);
                if (hit != null) {
                    attack(hit.getEntity());
                }
                swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
                resetAttackStrengthTicker();
            }
        } else if (continuousAction == ContinuousAction.USE) {
            if (!isUsingItem()) {
                gameMode.useItem(this, level(), getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND);
            }
        }
    }

    /**
     * Rules a real client applies to its own inputs, which the server never checks: using an item (eating,
     * drinking, blocking, drawing a bow) slows you to a fifth and stops sprinting, and you can only sprint
     * forwards, with more than 3 hunger bars, and when not blind.
     */
    private void applyClientMovementRules() {
        if (isUsingItem() && !isPassenger()) {
            xxa *= 0.2f;
            zza *= 0.2f;
        }
        boolean starving = getFoodData().getFoodLevel() <= 6 && !getAbilities().mayfly;
        // A real client can't sprint through water at the surface: only fully submerged (swimming) or on land.
        boolean wading = (isInWater() && !isUnderWater()) || isInLava();
        if (isSprinting() && (zza <= 0 || isUsingItem() || starving || wading || hasEffect(MobEffects.BLINDNESS))) {
            setSprinting(false);
        }
    }

    /** Lets the server simulate this player's movement instead of trusting a client for it. */
    @Override
    public boolean isClientAuthoritative() {
        return false;
    }

    @Override
    public void die(DamageSource cause) {
        brain.deathReport();
        if (BotOptions.dropLoot()) {
            droppingDeathLoot = true;
            try {
                getInventory().dropAll();
            } finally {
                droppingDeathLoot = false;
            }
        } else {
            getInventory().clearContent();
        }
        super.die(cause);
        BotManager manager = BotManager.current();
        if (manager != null) manager.onBotDied(this);
    }

    @Override
    public @Nullable ItemEntity createItemStackToDrop(ItemStack stack, boolean scatter, boolean trackThrower) {
        ItemEntity item = super.createItemStackToDrop(stack, scatter, trackThrower);
        if (droppingDeathLoot && item != null) {
            // Vanilla despawns at five minutes. Leave 30 seconds on the item timer.
            ((ItemEntityAccessor) item).carpetf$setAge((5 * 60 - 30) * 20);
        }
        return item;
    }

    @Override
    public void disconnect() {
        super.disconnect();
        BotManager manager = BotManager.current();
        if (manager != null) manager.onBotLeft(this);
    }
}
