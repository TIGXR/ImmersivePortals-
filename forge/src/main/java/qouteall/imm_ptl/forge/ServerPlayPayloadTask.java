package qouteall.imm_ptl.forge;

import net.minecraft.network.PacketProcessor;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketType;
import net.minecraft.network.protocol.common.CommonPacketTypes;
import net.minecraft.network.protocol.common.ServerCommonPacketListener;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;

import java.util.concurrent.RejectedExecutionException;

/**
 * Forge receives play payloads on the connection thread. The server task queue can
 * overtake earlier movement packets, or run after later ones. Keep portal crossings
 * and redirected interactions in the same FIFO as vanilla movement. This task never
 * goes on the wire.
 */
record ServerPlayPayloadTask(Runnable action) implements Packet<ServerCommonPacketListener> {
    static void enqueue(PacketProcessor processor, ServerCommonPacketListener listener, Runnable action) {
        if (processor.isSameThread()) {
            if (listener.isAcceptingMessages()) action.run();
            return;
        }
        try {
            processor.scheduleIfPossible(listener, new ServerPlayPayloadTask(action));
        }
        catch (RejectedExecutionException ignored) {
            // The server has already closed its packet processor.
        }
    }

    @Override
    public PacketType<ServerboundCustomPayloadPacket> type() {
        return CommonPacketTypes.SERVERBOUND_CUSTOM_PAYLOAD;
    }

    @Override
    public void handle(ServerCommonPacketListener listener) {
        action.run();
    }
}
