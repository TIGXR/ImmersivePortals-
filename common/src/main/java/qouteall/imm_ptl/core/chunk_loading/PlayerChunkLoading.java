package qouteall.imm_ptl.core.chunk_loading;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.ClientboundChunkBatchStartPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.apache.commons.lang3.Validate;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.ducks.IEChunkMap;
import qouteall.imm_ptl.core.miscellaneous.IPVanillaCopy;
import qouteall.imm_ptl.core.network.PacketRedirection;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.q_misc_util.Helper;

import java.util.ArrayList;
import java.util.Set;

/**
 * Per-player chunk-loading related info.
 * Also do chunk packet sending throttling {@link PlayerChunkSender}
 */
@SuppressWarnings({"JavadocReference", "DanglingJavadoc", "UnstableApiUsage"})
public class PlayerChunkLoading {
    
    private static final Logger LOGGER = LogUtils.getLogger();
    
    /**
     * Gets cleared in {@link ImmPtlChunkTracking#updateForPlayer(ServerPlayer)} and re-calculated
     */
    public final Set<ResourceKey<Level>> visibleDimensions = new ObjectOpenHashSet<>();

    // Only direct entrances. Additional chunk tickets are not particle subscriptions.
    final ArrayList<Portal> particlePortals = new ArrayList<>();
    
    /**
     * Per-player chunk loaders. Added and removed via the API.
     */
    public final ArrayList<ChunkLoader> additionalChunkLoaders = new ArrayList<>();
    
    public final ArrayList<ObjectArrayList<ImmPtlChunkTracking.PlayerWatchRecord>> distanceToPendingChunks =
        new ArrayList<>();
    
    public int loadedChunks = 0;
    
    // normally chunk loading will update following to an interval
    // but if this is true, it will immediately update next tick
    public boolean shouldUpdateImmediately = false;
    
    // until the client reports its level (right after joining); "bad" would load only 2 chunks around portals
    public PerformanceLevel performanceLevel = PerformanceLevel.medium;
    
    /**
     * Do similar functionality as {@link PlayerChunkSender},
     * but for multi-dim and non-near-loading-only
     */
    public final boolean isMemoryConnection;
    private float desiredChunksPerTick = 9.0F;
    private float batchQuota;
    private int unacknowledgedBatches;
    private int maxUnacknowledgedBatches = 1;
    
    public PlayerChunkLoading(boolean isMemoryConnection) {
        this.isMemoryConnection = isMemoryConnection;
    }
    
    /** Each unsent chunk has exactly one slot, even when several portals can see it. */
    public void markPendingLoading(ImmPtlChunkTracking.PlayerWatchRecord record) {
        if (record.pendingIndex >= 0 || record.isLoadedToPlayer || !record.isValid) {
            return;
        }
        var bucket = Helper.arrayListComputeIfAbsent(
            distanceToPendingChunks, record.distanceToSource, ObjectArrayList::new
        );
        record.pendingIndex = bucket.size();
        bucket.add(record);
    }

    void updateDistance(ImmPtlChunkTracking.PlayerWatchRecord record, int distance) {
        if (distance == record.distanceToSource) {
            return;
        }
        removePending(record);
        record.distanceToSource = distance;
        markPendingLoading(record);
    }

    /** Swap only within a distance bucket. All entries there have the same send priority. */
    void removePending(ImmPtlChunkTracking.PlayerWatchRecord record) {
        int index = record.pendingIndex;
        if (index < 0) {
            return;
        }
        var bucket = distanceToPendingChunks.get(record.distanceToSource);
        var last = bucket.remove(bucket.size() - 1);
        if (last != record) {
            bucket.set(index, last);
            last.pendingIndex = index;
        }
        record.pendingIndex = -1;
    }

    /**
     * {@link PlayerChunkSender#sendNextChunks(ServerPlayer)}
     */
    @IPVanillaCopy
    public void doChunkSending(ServerPlayer serverPlayer) {
        if (this.unacknowledgedBatches >= this.maxUnacknowledgedBatches) {
            return;
        }
        
        if (isMemoryConnection) {
            this.batchQuota = 256;
        }
        else {
            this.batchQuota = Math.min(
                this.batchQuota + this.desiredChunksPerTick,
                Math.max(1.0F, this.desiredChunksPerTick)
            );
            
            if (this.batchQuota < 1.0F) {
                return;
            }
        }
        
        ServerGamePacketListenerImpl connection = serverPlayer.connection;
        MinecraftServer server = serverPlayer.level().getServer();
        
        int maxSendNum = (int) Math.floor(batchQuota);
        Validate.isTrue(maxSendNum != 0);
        
        int sent = 0;
        for (var bucket : distanceToPendingChunks) {
            if (sent >= maxSendNum) {
                break;
            }
            if (bucket == null) {
                continue;
            }
            // Removal fills the current slot from the end. Advance only past chunks still loading.
            for (int i = 0; i < bucket.size() && sent < maxSendNum;) {
                var record = bucket.get(i);
                if (!record.isValid || record.isLoadedToPlayer) {
                    removePending(record);
                    continue;
                }

                ServerLevel world = server.getLevel(record.dimension);
                if (world == null) {
                    LOGGER.error("Missing dimension when flushing pending loading {}", record.dimension.identifier());
                    removePending(record);
                    continue;
                }
                ChunkMap chunkMap = world.getChunkSource().chunkMap;
                ChunkHolder holder = ((IEChunkMap) chunkMap).ip_getChunkHolder(record.chunkPos);
                LevelChunk chunk = holder == null ? null : holder.getTickingChunk();
                if (chunk == null) {
                    i++;
                    continue;
                }

                removePending(record);
                record.isLoadedToPlayer = true;
                if (sent == 0) {
                    ++this.unacknowledgedBatches;
                    connection.send(ClientboundChunkBatchStartPacket.INSTANCE);
                }
                sent++;
                sendChunkPacket(connection, world, chunk);
            }
        }

        if (sent != 0) {
            connection.send(new ClientboundChunkBatchFinishedPacket(sent));
        }
        this.batchQuota -= sent;
    }

    /**
     * {@link PlayerChunkSender#sendChunk(ServerGamePacketListenerImpl, ServerLevel, LevelChunk)}
     */
    @IPVanillaCopy
    private static void sendChunkPacket(
        ServerGamePacketListenerImpl serverGamePacketListenerImpl,
        ServerLevel serverLevel,
        LevelChunk levelChunk
    ) {
        PacketRedirection.withForceRedirect(
            serverLevel,
            () -> {
                IPPlatform.get().sendChunkPacket(
                    serverGamePacketListenerImpl, serverLevel, levelChunk
                );
            }
        );
    }
    
    /**
     * {@link PlayerChunkSender#onChunkBatchReceivedByClient(float)}
     */
    @IPVanillaCopy
    public void onChunkBatchReceivedByClient(float clientDesiredChunkPerTick) {
        // A late acknowledgement for a previous player instance must not create extra credit.
        if (this.unacknowledgedBatches == 0) {
            return;
        }
        --this.unacknowledgedBatches;
        this.desiredChunksPerTick = Double.isNaN((double) clientDesiredChunkPerTick) ?
            0.01F : Math.clamp(clientDesiredChunkPerTick, 0.01F, 64.0F);
        if (this.unacknowledgedBatches == 0) {
            this.batchQuota = 1.0F;
        }
        
        this.maxUnacknowledgedBatches = 10;
    }
}
