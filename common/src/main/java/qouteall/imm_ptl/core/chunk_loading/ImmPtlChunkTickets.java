package qouteall.imm_ptl.core.chunk_loading;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongPredicate;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.Ticket;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.TicketStorage;
import net.minecraft.world.level.chunk.LevelChunk;
import org.apache.commons.lang3.Validate;
import org.slf4j.Logger;
import qouteall.dimlib.api.DimensionAPI;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.ducks.IEChunkMap;
import qouteall.imm_ptl.core.ducks.IEServerChunkCache;
import qouteall.imm_ptl.core.ducks.IEWorld;
import qouteall.imm_ptl.core.platform_specific.IPConfig;
import qouteall.q_misc_util.Helper;
import qouteall.q_misc_util.my_util.RateStat;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Each {@link ImmPtlChunkTickets} manages ImmPtl chunk ticket for one dimension.
 * <p>
 * It re-implements player chunk loading throttling which is much simpler than vanilla's.
 * In vanilla, each chunk that get loaded by player has a chunk ticket.
 * The chunk tickets are not added immediately, but added by a throttled mechanism.
 * The throttling will reduce the world generation and chunk loading workload when the player moves fast,
 * and prioritize the chunks near player.
 * <p>
 * In vanilla, it uses {@link ChunkTaskPriorityQueue} that has 4 slots of "acquired" chunk positions.
 * If the acquired chunk slots are full, it will stop processing task, until a slot releases.
 * The {@link ChunkTaskPriorityQueueSorter} uses a {@link ProcessorMailbox}
 * (the mailbox is similar to a one-thread thread pool but uses threads from the worker thread pool)
 * to do a lot of message-passing (it enqueues at least 5 messages just to add one ticket).
 * In {@link DistanceManager.PlayerTicketTracker} it sends message for acquiring and releasing.
 * The chunk positions to release are passed into {@link DistanceManager#ticketsToRelease}.
 * A callback for sending message for releasing will be added to these chunk's future.
 */
@SuppressWarnings("JavadocReference")
public class ImmPtlChunkTickets {
    private static final Logger LOGGER = LogUtils.getLogger();
    
    public static final TicketType TICKET_TYPE =
        new TicketType(TicketType.NO_TIMEOUT, TicketType.FLAG_LOADING);
    
    // for debugging
    @SuppressWarnings("FieldMayBeFinal")
    private static boolean enableDebugRateStat = false;
    private static final RateStat debugRateStat = new RateStat("imm_ptl_chunk_ticket");
    
    // the fields of ImmPtlChunkTickets should avoid referencing ServerLevel
    public static final WeakHashMap<ServerLevel, ImmPtlChunkTickets> BY_DIMENSION = new WeakHashMap<>();
    
    public static void init() {
        DimensionAPI.SERVER_PRE_REMOVE_DIMENSION_EVENT.register(
            ImmPtlChunkTickets::onDimensionRemove
        );
        
        IPGlobal.SERVER_CLEANUP_EVENT.register(ImmPtlChunkTickets::cleanup);
    }
    
    public static class ChunkTicketInfo {
        public int lastUpdateGeneration;
        public int distanceToSource;
        // Zero while queued. Use the original radius for removal even if the
        // server changes its loading settings before the chunk is unloaded.
        int installedRadius;
        int startTick;

        boolean canReleaseSlot(CompletableFuture<?> future, int now) {
            return future.isDone() || now - startTick >= MAX_WAITING_TICKS;
        }
        
        public ChunkTicketInfo(int lastUpdateGeneration, int distanceToSource) {
            this.lastUpdateGeneration = lastUpdateGeneration;
            this.distanceToSource = distanceToSource;
        }
    }
    
    private final Long2ObjectOpenHashMap<ChunkTicketInfo> chunkPosToTicketInfo = new Long2ObjectOpenHashMap<>();
    
    private final ArrayList<LongLinkedOpenHashSet> chunksToAddTicketByDistance = new ArrayList<>();
    
    private final LongOpenHashSet waitingForLoading = new LongOpenHashSet();
    private boolean hasQueuedTickets;
    private static final int MAX_WAITING_TICKS = 200;
    
    private boolean isValid = true;
    
    public final int throttlingLimit = 4;
    
    private ImmPtlChunkTickets() {
    
    }
    
    // it takes in world instead of dimension id, to ensure dimension really exists
    public static ImmPtlChunkTickets get(ServerLevel world) {
        return BY_DIMENSION.computeIfAbsent(world, k -> new ImmPtlChunkTickets());
    }
    
    public void markForLoading(long chunkPos, int distanceToSource, int generation) {
        Validate.isTrue(distanceToSource >= 0);
        
        ChunkTicketInfo info = chunkPosToTicketInfo.get(chunkPos);
        
        if (info == null) {
            info = new ChunkTicketInfo(generation, distanceToSource);
            chunkPosToTicketInfo.put(chunkPos, info);
            getQueueByDistance(distanceToSource).add(chunkPos);
            hasQueuedTickets = true;
        }
        else if (generation != info.lastUpdateGeneration || distanceToSource < info.distanceToSource) {
            info.lastUpdateGeneration = generation;
            // Keep an unchanged ticket's place in the queue across generation updates.
            int previous = info.distanceToSource;
            if (distanceToSource != previous) {
                info.distanceToSource = distanceToSource;
                if (info.installedRadius == 0 && getQueueByDistance(previous).remove(chunkPos)) {
                    getQueueByDistance(distanceToSource).add(chunkPos);
                }
            }
        }
    }

    private LongLinkedOpenHashSet getQueueByDistance(int distanceToSource) {
        return Helper.arrayListComputeIfAbsent(
            chunksToAddTicketByDistance,
            distanceToSource,
            LongLinkedOpenHashSet::new
        );
    }
    
    public void tick(ServerLevel world) {
        flushThrottling(world);
    }
    
    /**
     * This method is called during ticking and {@link DistanceManager#runAllUpdates(ChunkMap)} .
     * <p>
     * Only calling this method during ticking will make it throttled too slow.
     * <p>
     * This method uses the chunk holder's future, so it should be called after
     * {@link DistanceManager#runAllUpdates(ChunkMap)}
     * (as it calls {@link ChunkHolder#updateFutures(ChunkMap, Executor)}).
     * Before updating the future, the chunk's entity ticking future may be a future that immediately returns {@link ChunkHolder.ChunkLoadingFailure} result.
     * Each task to {@link net.minecraft.server.level.ServerChunkCache.MainThreadExecutor} will trigger
     * {@link DistanceManager#runAllUpdates(ChunkMap)}.
     */
    public void flushThrottling(ServerLevel world) {
        if (Thread.currentThread() != ((IEWorld) world).portal_getThread()) {
            LOGGER.error("Called in a non-server-main (or server-world) thread.", new Throwable());
            return;
        }
        
        if (enableDebugRateStat) {
            debugRateStat.update();
        }
        
        if (!isValid) {
            LOGGER.error("flushing when invalid {}", world);
            return;
        }
        
        // DistanceManager can call this many times per tick. If no one is
        // waiting for a slot, neither the futures nor the queues need a scan.
        if (!hasQueuedTickets || !IPConfig.getConfig().enableImmPtlChunkLoading) return;

        if (!world.getServer().isRunning()) {
            // important: don't add chunk ticket when server is saving
            // https://github.com/iPortalTeam/ImmersivePortalsMod/issues/1455
            return;
        }
        
        int tick = world.getServer().getTickCount();
        var iterator = waitingForLoading.iterator();
        while (iterator.hasNext()) {
            long chunkPos = iterator.nextLong();
            ChunkTicketInfo info = chunkPosToTicketInfo.get(chunkPos);
            ChunkHolder holder = getChunkHolder(world, chunkPos);
            if (info != null && holder != null) {
                var future = holder.getEntityTickingChunkFuture();
                if (!info.canReleaseSlot(future, tick)) continue;
                // Release only the throttle slot after a long wait. Keep the
                // actual ticket until the viewer leaves. A pre-ticket failure
                // is normal before the holder reaches entity-ticking level.
                if (future.isDone() && !future.isCancelled() && ChunkLevel.isEntityTicking(holder.getTicketLevel())) {
                    if (future.isCompletedExceptionally()) {
                        LOGGER.warn("Chunk loading failed {} {}", world, ChunkPos.unpack(chunkPos), future.exceptionNow());
                    }
                    else {
                        ChunkResult<LevelChunk> result = future.getNow(null);
                        if (result != null && !result.isSuccess()) {
                            LOGGER.warn("Chunk loading failure {} {} {}", world, ChunkPos.unpack(chunkPos), result.getError());
                        }
                    }
                }
            }
            iterator.remove();
        }

        // flush the pending-add-ticket queues
        for (LongLinkedOpenHashSet queue : chunksToAddTicketByDistance) {
            if (queue != null) {
                while (!queue.isEmpty()) {
                    if (waitingForLoading.size() >= throttlingLimit) {
                        return;
                    }
                    
                    long chunkPos = queue.removeFirstLong();
                    ChunkTicketInfo info = chunkPosToTicketInfo.get(chunkPos);
                    if (info != null) {
                        int radius = getLoadingRadius();
                        getTicketStorage(world).addTicketWithRadius(TICKET_TYPE, ChunkPos.unpack(chunkPos), radius);
                        info.installedRadius = radius;
                        info.startTick = tick;
                        waitingForLoading.add(chunkPos);
                        if (enableDebugRateStat) debugRateStat.hit();
                    }
                    else {
                        LOGGER.warn("Chunk {} is not in the queue", ChunkPos.unpack(chunkPos));
                    }
                }
            }
        }
        hasQueuedTickets = false;
    }

    public void purge(
        ServerLevel world,
        LongPredicate shouldKeepLoadingFunc
    ) {
        if (chunkPosToTicketInfo.isEmpty()) return;
        TicketStorage ticketStorage = getTicketStorage(world);
        chunkPosToTicketInfo.long2ObjectEntrySet().removeIf(e -> {
            long chunkPos = e.getLongKey();
            if (shouldKeepLoadingFunc.test(chunkPos)) return false;

            ChunkTicketInfo info = e.getValue();
            if (info.installedRadius == 0) {
                getQueueByDistance(info.distanceToSource).remove(chunkPos);
            }
            else {
                waitingForLoading.remove(chunkPos);
                ticketStorage.removeTicketWithRadius(TICKET_TYPE, ChunkPos.unpack(chunkPos), info.installedRadius);
            }
            return true;
        });
    }

    public int getLoadedChunkNum() {
        return chunkPosToTicketInfo.size();
    }
    
    public static void onDimensionRemove(ServerLevel world) {
        ImmPtlChunkTickets dimTicketManager = BY_DIMENSION.remove(world);
        
        if (dimTicketManager == null) {
            return;
        }
        
        removeAllTicketsInWorld(world, dimTicketManager);
    }
    
    private static void removeAllTicketsInWorld(ServerLevel world, ImmPtlChunkTickets dimTicketManager) {
        TicketStorage ticketStorage = getTicketStorage(world);
        
        dimTicketManager.chunkPosToTicketInfo.keySet().forEach((long pos) -> {
            List<Ticket> toRemove = ticketStorage.getTickets(pos).stream()
                .filter(t -> t.getType() == TICKET_TYPE).toList();
            
            for (Ticket ticket : toRemove) {
                ticketStorage.removeTicket(pos, ticket);
            }
        });
        
        dimTicketManager.isValid = false;
    }
    
    public static int getLoadingRadius() {
        if (IPGlobal.activeLoading) {
            return 2;
        }
        else {
            return 1;
        }
    }
    
    public static ChunkHolder getChunkHolder(ServerLevel world, long chunkPos) {
        return ((IEChunkMap) (world.getChunkSource()).chunkMap).ip_getChunkHolder(chunkPos);
    }
    
    public static DistanceManager getDistanceManager(ServerLevel world) {
        return ((IEServerChunkCache) world.getChunkSource()).ip_getDistanceManager();
    }
    
    public static TicketStorage getTicketStorage(ServerLevel world) {
        return world.getDataStorage().computeIfAbsent(TicketStorage.TYPE);
    }
    
    private static void cleanup(MinecraftServer server) {
        for (ImmPtlChunkTickets immPtlChunkTickets : BY_DIMENSION.values()) {
            immPtlChunkTickets.isValid = false;
        }
        BY_DIMENSION.clear();
    }
}
