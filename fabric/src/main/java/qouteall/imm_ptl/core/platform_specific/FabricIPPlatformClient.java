package qouteall.imm_ptl.core.platform_specific;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerCommonPacketListener;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.chunk.LevelChunk;
import qouteall.imm_ptl.core.commands.ClientDebugCommand;

import java.util.function.Consumer;

@Environment(EnvType.CLIENT)
final class FabricIPPlatformClient {
    private FabricIPPlatformClient() {}

    static void postClientChunkLoadEvent(LevelChunk chunk) {
        ClientChunkEvents.CHUNK_LOAD.invoker().onChunkLoad((ClientLevel) chunk.getLevel(), chunk);
    }

    static void postClientChunkUnloadEvent(LevelChunk chunk) {
        ClientChunkEvents.CHUNK_UNLOAD.invoker().onChunkUnload((ClientLevel) chunk.getLevel(), chunk);
    }

    static Packet<ServerCommonPacketListener> createC2SPacket(CustomPacketPayload payload) {
        return ClientPlayNetworking.createServerboundPacket(payload);
    }

    static void registerEndClientTick(Consumer<Minecraft> listener) {
        ClientTickEvents.END_CLIENT_TICK.register(listener::accept);
    }

    static void registerClientDebugCommand() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
            ClientDebugCommand.register(dispatcher, (src, msg) -> src.sendFeedback(msg))
        );
    }
}
