package carpetf.vanilla;

import net.minecraft.core.RegistryAccess;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.ClientboundPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.configuration.ClientConfigurationPacketListener;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.network.protocol.configuration.ServerboundFinishConfigurationPacket;
import net.minecraft.network.protocol.configuration.ServerboundSelectKnownPacks;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundChunkBatchReceivedPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.network.protocol.login.ClientLoginPacketListener;
import net.minecraft.network.protocol.login.ClientboundLoginCompressionPacket;
import net.minecraft.network.protocol.login.LoginProtocols;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.network.protocol.login.ServerboundLoginAcknowledgedPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.network.EventLoopGroupHolder;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A player that joins over the network like Minecraft does: login, settings, chunks, teleports, walking. It reads every
 * packet the server sends, but draws nothing. Only for servers without online mode.
 */
final class RealPlayer {
    final Map<String, Integer> received = new ConcurrentHashMap<>();
    volatile String lost;
    volatile Vec3 at;
    private final Connection connection = new Connection(PacketFlow.CLIENTBOUND);
    private final RegistryAccess registries;

    RealPlayer(String name, int port, RegistryAccess registries) {
        this.registries = registries;
        Connection.connect(new InetSocketAddress("127.0.0.1", port), EventLoopGroupHolder.remote(false), connection).syncUninterruptibly();
        connection.initiateServerboundPlayConnection("127.0.0.1", port, LoginProtocols.SERVERBOUND, LoginProtocols.CLIENTBOUND,
            listener(ClientLoginPacketListener.class), false);
        connection.send(new ServerboundHelloPacket(name, UUIDUtil.createOfflinePlayerUUID(name)));
    }

    /** One client tick with one step, as far as an ordinary player walks. */
    void tick(double x, double z) {
        connection.tick();
        Vec3 from = at;
        if (from == null || lost != null) return;
        at = from.add(x, 0, z);
        connection.send(new ServerboundMovePlayerPacket.Pos(at, true, false));
        // The server throws out anyone who sends two positions without this between them.
        connection.send(ServerboundClientTickEndPacket.INSTANCE);
    }

    void leave() {
        connection.disconnect(net.minecraft.network.chat.Component.literal("done"));
    }

    @SuppressWarnings("unchecked")
    private <T extends ClientboundPacketListener> T listener(Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "isAcceptingMessages" -> { return connection.isConnected(); }
                case "onDisconnect" -> lost = ((DisconnectionDetails) args[0]).reason().getString();
                case "onPacketError" -> {
                    lost = "can't read " + args[0].getClass().getSimpleName() + ": " + args[1];
                    leave();
                }
                case "handleDisconnect" -> lost = String.valueOf(args[0]);
                case "hashCode" -> { return System.identityHashCode(proxy); }
                case "equals" -> { return proxy == args[0]; }
                case "toString" -> { return type.getSimpleName(); }
                default -> {
                    if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
                    received.merge(method.getName(), 1, Integer::sum);
                    answer(method.getName(), args[0]);
                }
            }
            return null;
        });
    }

    private void answer(String what, Object packet) {
        switch (what) {
            case "handleCompression" -> connection.setupCompression(((ClientboundLoginCompressionPacket) packet).getCompressionThreshold(), false);
            case "handleLoginFinished" -> {
                connection.setupInboundProtocol(ConfigurationProtocols.CLIENTBOUND, listener(ClientConfigurationPacketListener.class));
                connection.send(ServerboundLoginAcknowledgedPacket.INSTANCE);
                connection.setupOutboundProtocol(ConfigurationProtocols.SERVERBOUND);
                ClientInformation d = ClientInformation.createDefault();
                connection.send(new ServerboundClientInformationPacket(new ClientInformation(d.language(), 10, d.chatVisibility(), d.chatColors(),
                    d.modelCustomisation(), HumanoidArm.RIGHT, d.textFilteringEnabled(), d.allowsListing(), d.particleStatus())));
            }
            case "handleSelectKnownPacks" -> connection.send(new ServerboundSelectKnownPacks(List.of()));
            case "handleConfigurationFinished" -> {
                connection.setupInboundProtocol(GameProtocols.CLIENTBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(registries)),
                    listener(ClientGamePacketListener.class));
                connection.send(ServerboundFinishConfigurationPacket.INSTANCE);
                connection.setupOutboundProtocol(GameProtocols.SERVERBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(registries),
                    new GameProtocols.Context() {
                        @Override public boolean hasInfiniteMaterials() { return false; }
                        @Override public boolean canUseCommandBlocks() { return false; }
                    }));
            }
            case "handleKeepAlive" -> connection.send(new ServerboundKeepAlivePacket(((ClientboundKeepAlivePacket) packet).getId()));
            case "handlePing" -> connection.send(new ServerboundPongPacket(((ClientboundPingPacket) packet).getId()));
            case "handleChunkBatchFinished" -> connection.send(new ServerboundChunkBatchReceivedPacket(20));
            case "handleBundlePacket" -> ((ClientboundBundlePacket) packet).subPackets().forEach(p -> received.merge(p.getClass().getSimpleName(), 1, Integer::sum));
            case "handleMovePlayer" -> {
                ClientboundPlayerPositionPacket move = (ClientboundPlayerPositionPacket) packet;
                Vec3 now = at == null ? Vec3.ZERO : at;
                PositionMoveRotation to = PositionMoveRotation.calculateAbsolute(new PositionMoveRotation(now, Vec3.ZERO, 0, 0), move.change(), move.relatives());
                Vec3 there = to.position();
                connection.send(new ServerboundAcceptTeleportationPacket(move.id(), there.x, there.y, there.z, to.yRot(), to.xRot()));
                if (at == null) connection.send(new ServerboundPlayerLoadedPacket());
                at = there;
            }
            case "handlePlayerCombatKill" -> {
                at = null;
                connection.send(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            }
            default -> { }
        }
    }
}
