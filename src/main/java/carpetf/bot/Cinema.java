package carpetf.bot;

import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * The show around the fighting: shockwaves under big smashes, and the Final Boss's entrance, phases and finale.
 * All of it is particles, sounds, titles and harmless (visual-only) lightning, so it never changes a fight.
 */
public final class Cinema {
    /** Smashes from this high get a shockwave; the vanilla particles cover smaller ones. */
    private static final double SHOCKWAVE_FALL = 6;
    /** The boss's smashes from this high call down lightning. */
    private static final double THUNDER_FALL = 12;

    private Cinema() {
    }

    /** A ring of wind and dust under the target, bigger the further the smash fell. */
    static void smash(FakePlayer bot, LivingEntity target, double fall) {
        boolean boss = bot.skill().perfect();
        if (fall < SHOCKWAVE_FALL && !boss) {
            return;
        }
        ServerLevel level = bot.level();
        Vec3 at = target.position();
        int ring = (int) Math.min(64, 16 + fall * 2);
        double speed = Math.min(1.2, 0.25 + fall * 0.04);
        for (int i = 0; i < ring; i++) {
            double angle = Math.PI * 2 * i / ring;
            level.sendParticles(ParticleTypes.CLOUD, at.x + Math.cos(angle), at.y + 0.15, at.z + Math.sin(angle),
                0, Math.cos(angle), 0.02, Math.sin(angle), speed);
        }
        level.sendParticles(ParticleTypes.GUST_EMITTER_LARGE, at.x, at.y + 0.5, at.z, 1, 0, 0, 0, 0);
        if (fall >= 10) {
            level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y + 0.5, at.z, 1, 0, 0, 0, 0);
            level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 0.7f, 0.55f);
        }
        if (boss) {
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, at.x, at.y + 0.2, at.z, 40, 1.2, 0.1, 1.2, 0.06);
            if (fall >= THUNDER_FALL) {
                lightning(level, at);
            }
        }
    }

    /** Lightning that only looks and sounds like lightning: no fire, no damage. */
    public static void lightning(ServerLevel level, Vec3 at) {
        LightningBolt bolt = EntityTypes.LIGHTNING_BOLT.create(level, EntitySpawnReason.TRIGGERED);
        if (bolt != null) {
            bolt.setVisualOnly(true);
            bolt.snapTo(at);
            level.addFreshEntity(bolt);
        }
    }

    // --- the Final Boss ---

    /** The boss lands from the sky at the start of the fight. */
    public static void bossLands(FakePlayer boss, ServerPlayer player) {
        ServerLevel level = boss.level();
        Vec3 at = boss.position();
        lightning(level, at);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y + 0.5, at.z, 2, 0.5, 0.2, 0.5, 0);
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, at.x, at.y + 1, at.z, 120, 1.5, 1.5, 1.5, 0.2);
        for (int i = 0; i < 48; i++) {
            double angle = Math.PI * 2 * i / 48;
            level.sendParticles(ParticleTypes.CLOUD, at.x + Math.cos(angle), at.y + 0.1, at.z + Math.sin(angle),
                0, Math.cos(angle), 0.02, Math.sin(angle), 0.9);
        }
        level.playSound(null, at.x, at.y, at.z, SoundEvents.MACE_SMASH_GROUND_HEAVY, SoundSource.HOSTILE, 1.5f, 0.6f);
        sound(player, Holder.direct(SoundEvents.WITHER_SPAWN), 0.7f, 0.8f);
        title(player, Component.literal("THE FINAL BOSS").withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD),
            Component.literal("has entered the arena").withStyle(ChatFormatting.GRAY), 50);
    }

    /** Health thresholds change the bar, the sky and the music cue. */
    public static void bossPhase(FakePlayer boss, ServerPlayer player, ServerBossEvent bar, int phase) {
        ServerLevel level = boss.level();
        Vec3 at = boss.position();
        lightning(level, at);
        level.sendParticles(ParticleTypes.SONIC_BOOM, at.x, at.y + 1, at.z, 1, 0, 0, 0, 0);
        sound(player, Holder.direct(SoundEvents.ENDER_DRAGON_GROWL), 0.8f, phase == 2 ? 0.8f : 0.6f);
        // Only the bar changes: nothing on screen gets in the way of the fight.
        if (phase == 2) {
            bar.setColor(BossEvent.BossBarColor.RED);
            bar.setName(Component.literal("Final Boss · Phase II").withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
        } else {
            bar.setColor(BossEvent.BossBarColor.WHITE);
            bar.setName(Component.literal("Final Boss · Last Stand").withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD));
        }
    }

    /** Resets the bar to phase one for a new round. */
    public static void bossPhaseOne(ServerBossEvent bar) {
        bar.setColor(BossEvent.BossBarColor.PURPLE);
        bar.setName(Component.literal("Final Boss").withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD));
    }

    /** The player won the whole match. */
    public static void bossDefeated(FakePlayer boss, ServerPlayer player) {
        ServerLevel level = player.level();
        Vec3 at = player.position();
        for (int i = 0; i < 6; i++) {
            double angle = Math.PI * 2 * i / 6;
            level.sendParticles(ParticleTypes.FIREWORK, at.x + Math.cos(angle) * 2, at.y + 2.5, at.z + Math.sin(angle) * 2,
                40, 0.3, 0.3, 0.3, 0.15);
        }
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, at.x, at.y + 1, at.z, 150, 0.6, 1, 0.6, 0.6);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.PLAYERS, 1f, 1f);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.FIREWORK_ROCKET_TWINKLE, SoundSource.PLAYERS, 1f, 1f);
        sound(player, Holder.direct(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE), 1f, 1f);
        Vec3 bossAt = boss.position();
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, bossAt.x, bossAt.y + 1, bossAt.z, 80, 0.4, 0.8, 0.4, 0.05);
        title(player, Component.literal("FINAL BOSS DEFEATED").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
            Component.literal("You did the impossible").withStyle(ChatFormatting.YELLOW), 80);
    }

    /** The boss won the whole match. */
    public static void bossVictory(FakePlayer boss, ServerPlayer player) {
        ServerLevel level = boss.level();
        Vec3 at = boss.position();
        lightning(level, at);
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, at.x, at.y + 0.2, at.z, 120, 2.5, 0.1, 2.5, 0.02);
        sound(player, Holder.direct(SoundEvents.WITHER_DEATH), 0.6f, 0.7f);
        title(player, Component.literal("DEFEATED").withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD),
            Component.literal("The Final Boss remains undefeated").withStyle(ChatFormatting.GRAY), 60);
    }

    private static void title(ServerPlayer player, Component title, Component subtitle, int stay) {
        player.connection.send(new ClientboundSetTitlesAnimationPacket(5, stay, 15));
        player.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
        player.connection.send(new ClientboundSetTitleTextPacket(title));
    }

    private static void sound(ServerPlayer player, Holder<SoundEvent> sound, float volume, float pitch) {
        Duel.sound(player, sound, volume, pitch);
    }
}
