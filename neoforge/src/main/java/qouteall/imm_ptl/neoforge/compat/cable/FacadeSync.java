package qouteall.imm_ptl.neoforge.compat.cable;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlChunkTracking;
import qouteall.imm_ptl.core.network.PacketRedirection;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;

public final class FacadeSync {
    private FacadeSync() {}

    public static final String SEND = "Lnet/neoforged/neoforge/network/PacketDistributor;"
        + "sendToPlayersTrackingChunk(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/ChunkPos;"
        + "Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;"
        + "[Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V";

    public static void send(
        ServerLevel level, ServerPlayer player, CustomPacketPayload first, CustomPacketPayload[] extra
    ) {
        PacketRedirection.withForceRedirect(level, () -> {
            IPPlatform.get().sendToPlayer(player, first);
            for (CustomPacketPayload payload : extra) {
                IPPlatform.get().sendToPlayer(player, payload);
            }
        });
    }

    public static void sendChanges(
        ServerLevel level, ChunkPos pos, CustomPacketPayload first, CustomPacketPayload[] extra
    ) {
        // The normal broadcast already covers players in this level. Only add remote
        // watchers who have actually received this chunk, never pending tickets.
        if (!level.getServer().isSameThread()) return;
        for (ServerPlayer player : ImmPtlChunkTracking.getPlayersViewingChunk(
            level.dimension(), pos.x(), pos.z(), false
        )) {
            if (player.level() != level) send(level, player, first, extra);
        }
    }
}
