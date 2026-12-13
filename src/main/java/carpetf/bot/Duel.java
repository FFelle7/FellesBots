package carpetf.bot;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

/**
 * Helpers shared by every mode and by Rift Royale: names, teleports, clickable links, titles, sounds and safe standing
 * spots. (The duel itself moved to the Riftlands PvP mod in 1.1.0; the name stayed so Royale didn't have to change.)
 */
public final class Duel {
    private Duel() {
    }

    public static String name(ServerPlayer p) {
        return p.getGameProfile().name();
    }

    public static SpawnPoint location(ServerPlayer p) {
        return new SpawnPoint(p.level(), p.position(), p.getYRot(), p.getXRot());
    }

    /** Teleports a player (or bot) to a spot, stopped, with no fall damage pending. */
    public static void move(ServerPlayer p, SpawnPoint at) {
        p.teleportTo(at.level(), at.pos().x, at.pos().y, at.pos().z, Set.of(), at.yaw(), at.pitch(), true);
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0;
    }

    /** Green underlined chat text that runs a command when clicked. */
    public static Component link(String label, String command) {
        return Component.literal(label).withStyle(s -> s.withColor(ChatFormatting.GREEN).withUnderlined(true)
            .withClickEvent(new ClickEvent.RunCommand(command)));
    }

    private static final double SPAWN_DISTANCE = 6;

    /** A few blocks in front of the player, on the ground, facing them. */
    public static SpawnPoint inFrontOf(ServerPlayer player) {
        ServerLevel level = player.level();
        float yaw = player.getYRot() * Mth.DEG_TO_RAD;
        Vec3 ahead = player.position().add(-Mth.sin(yaw) * SPAWN_DISTANCE, 0, Mth.cos(yaw) * SPAWN_DISTANCE);
        Vec3 pos = player.position();
        BlockPos column = BlockPos.containing(ahead);
        for (int dy = 4; dy >= -8; dy--) {
            BlockPos feet = column.above(dy);
            if (BotWorld.solidTop(level, feet.below()) && !BotWorld.blocksMovement(level, feet)
                && !BotWorld.blocksMovement(level, feet.above()) && !BotWorld.isDangerous(level, feet)) {
                pos = new Vec3(ahead.x, feet.getY(), ahead.z);
                break;
            }
        }
        float facing = (float) (Mth.atan2(player.getZ() - pos.z, player.getX() - pos.x) * Mth.RAD_TO_DEG) - 90f;
        return new SpawnPoint(level, pos, facing, 0);
    }

    /** A spot to stand near {@code at}: on solid ground, with room for a player, out of lava and fire. */
    public static Vec3 ground(ServerLevel level, Vec3 at) {
        BlockPos column = BlockPos.containing(at);
        for (int dy = 6; dy >= -12; dy--) {
            BlockPos feet = column.above(dy);
            if (BotWorld.solidTop(level, feet.below()) && !BotWorld.blocksMovement(level, feet)
                && !BotWorld.blocksMovement(level, feet.above()) && !BotWorld.isDangerous(level, feet)) {
                return new Vec3(Mth.floor(at.x) + 0.5, feet.getY(), Mth.floor(at.z) + 0.5);
            }
        }
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(at.x), Mth.floor(at.z));
        return new Vec3(Mth.floor(at.x) + 0.5, top, Mth.floor(at.z) + 0.5);
    }

    /** Standing at {@code from}, looking at {@code to}. */
    public static SpawnPoint facing(ServerLevel level, Vec3 from, Vec3 to) {
        float yaw = (float) (Mth.atan2(to.z - from.z, to.x - from.x) * Mth.RAD_TO_DEG) - 90f;
        return new SpawnPoint(level, from, yaw, 0);
    }

    /** A big title and subtitle on the player's screen (nothing for bots). */
    public static void title(ServerPlayer player, Component title, Component subtitle, int stay) {
        if (player instanceof FakePlayer) return;
        player.connection.send(new ClientboundSetTitlesAnimationPacket(0, stay, 8));
        player.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
        player.connection.send(new ClientboundSetTitleTextPacket(title));
    }

    public static void sound(ServerPlayer player, Holder<SoundEvent> sound, float volume, float pitch) {
        if (player instanceof FakePlayer) return;
        player.connection.send(new ClientboundSoundPacket(sound, SoundSource.MASTER, player.getX(), player.getY(), player.getZ(),
            volume, pitch, player.getRandom().nextLong()));
    }
}
