package carpetf.bot;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Where a bot (re)spawns. */
public record SpawnPoint(ServerLevel level, Vec3 pos, float yaw, float pitch) {
}
