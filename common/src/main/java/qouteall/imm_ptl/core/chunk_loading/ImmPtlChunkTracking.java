package qouteall.imm_ptl.core.chunk_loading;

import net.minecraft.util.profiling.Profiler;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.ducks.IEChunkMap;
import qouteall.imm_ptl.core.mixin.common.chunk_sync.IEServerCommonPacketListenerImpl;
import qouteall.imm_ptl.core.network.PacketRedirection;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.q_misc_util.my_util.IntBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

public class ImmPtlChunkTracking {
    
    private static final Logger LOGGER = LogUtils.getLogger();
    
    public static final int updateInterval = 13;
    public static final int defaultDelayUnloadGenerations = 4;
    
    public static void init() {
        IPPlatform.get().registerEndServerTick(ImmPtlChunkTracking::tick);
        IPGlobal.SERVER_CLEANUP_EVENT.register(ImmPtlChunkTracking::cleanup);
    }
    
    public static void onChunkProvidedDeferred(LevelChunk chunk) {
        // do nothing for now
    }
    
    // if the player object is recreated, pass in the old player object
    public static void removePlayerFromChunkTrackersAndEntityTrackers(ServerPlayer oldPlayer) {
        for (ServerLevel world : oldPlayer.level().getServer().getAllLevels()) {
            ServerChunkCache chunkManager = world.getChunkSource();
            IEChunkMap storage =
                (IEChunkMap) chunkManager.chunkMap;
            storage.ip_onPlayerUnload(oldPlayer);
        }
        
        forceRemovePlayer(oldPlayer);
    }
    
    public static void onDimensionRemove(ServerLevel world) {
        ServerChunkCache chunkManager = (ServerChunkCache) world.getChunkSource();
        IEChunkMap storage =
            (IEChunkMap) chunkManager.chunkMap;
        try {
            storage.ip_onDimensionRemove();
        }
        finally {
            forceRemoveDimension(world);
        }
    }
    
    public static class PlayerWatchRecord {
        public final ServerPlayer player;
        public final ResourceKey<Level> dimension;
        public final long chunkPos;
        public int lastWatchGeneration;
        public int distanceToSource;
        // Index in this player's pending bucket at distanceToSource, or -1 once sent.
        int pendingIndex = -1;
        public boolean isLoadedToPlayer;
        public boolean isValid = true;
        public boolean isBoundary = false;
        // the light data is only sent on visibility boundary
        // as the client can calculate light from block data
        
        public PlayerWatchRecord(
            ServerPlayer player, ResourceKey<Level> dimension,
            long chunkPos, int lastWatchGeneration,
            int distanceToSource, boolean isLoadedToPlayer,
            boolean isBoundary
        ) {
            this.player = player;
            this.dimension = dimension;
            this.chunkPos = chunkPos;
            this.lastWatchGeneration = lastWatchGeneration;
            this.distanceToSource = distanceToSource;
            this.isLoadedToPlayer = isLoadedToPlayer;
            this.isBoundary = isBoundary;
        }
        
        @Override
        public String toString() {
            return String.format(
                "%s (%d,%d) distance:%d valid:%s loaded:%s",
                dimension.identifier(),
                ChunkPos.getX(chunkPos),
                ChunkPos.getZ(chunkPos),
                distanceToSource,
                isValid,
                isLoadedToPlayer
            );
        }
    }
    
    // Every chunk has a list of watching records
    private static final Map<
        ResourceKey<Level>,
        Long2ObjectOpenHashMap<
            Object2ObjectOpenHashMap<ServerPlayer, PlayerWatchRecord>>> chunkWatchRecords =
        new Object2ObjectOpenHashMap<>();
    
    private static final ArrayList<ChunkLoader> additionalChunkLoaders = new ArrayList<>();
    
    private static final Object2ObjectOpenHashMap<ServerPlayer, PlayerChunkLoading> playerInfoMap =
        new Object2ObjectOpenHashMap<>();
    
    private static int generationCounter = 0;
    
    private static Long2ObjectOpenHashMap<Object2ObjectOpenHashMap<ServerPlayer, PlayerWatchRecord>>
    getDimChunkWatchRecords(ResourceKey<Level> dimension) {
        return chunkWatchRecords.computeIfAbsent(dimension, k -> new Long2ObjectOpenHashMap<>());
    }
    
    public static PlayerChunkLoading getPlayerInfo(ServerPlayer player) {
        return playerInfoMap.computeIfAbsent(
            player,
            (ServerPlayer p) -> new PlayerChunkLoading(
                ((IEServerCommonPacketListenerImpl) p.connection)
                    .ip_getConnection().isMemoryConnection()
            )
        );
    }
    
    public static void immediatelyUpdateForPlayer(ServerPlayer player) {
        ImmPtlChunkTracking.updateForPlayer(player);
        
        getPlayerInfo(player).doChunkSending(player);
        
        // must call after chunk tracking update and chunk packet sending
        // (not sending chunk packet disallows entity tracking)
        // we need to send add entity packet early,
        // otherwise player will fall when standing on cross-portal-collision when logging in
        EntitySync.update(player.level().getServer());
    }
    
    // Concentric loaders have identical distances. The larger one already covers
    // every inner chunk, where interior status takes precedence over boundary.
    static void includeLoader(Map<DimensionalChunkPos, ChunkLoader> loaders, ChunkLoader candidate) {
        loaders.merge(candidate.getCenter(), candidate, (a, b) -> a.radius() >= b.radius() ? a : b);
    }

    public static void updateForPlayer(ServerPlayer player) {
        PlayerChunkLoading playerInfo = getPlayerInfo(player);
        playerInfo.visibleDimensions.clear();
        playerInfo.loadedChunks = 0;
        
        var chunkLoaders = new Object2ObjectOpenHashMap<DimensionalChunkPos, ChunkLoader>();
        playerInfo.particlePortals.clear();
        ChunkVisibility.foreachBaseChunkLoaders(
            player, loader -> includeLoader(chunkLoaders, loader), playerInfo.particlePortals
        );
        for (ChunkLoader loader : playerInfo.additionalChunkLoaders) {
            includeLoader(chunkLoaders, loader);
        }

        // the loading tickets above do not simulate; make the area around nearby portal destinations entity ticking
        PortalSimulationTickets.updateForPlayer(player);

        MinecraftServer server = player.level().getServer();
        
        for (ChunkLoader chunkLoader : chunkLoaders.values()) {
            ResourceKey<Level> dimension = chunkLoader.dimension();
            
            ServerLevel world = server.getLevel(dimension);
            if (world == null) {
                LOGGER.warn("Dimension not loaded {} in chunk loader {}", dimension, chunkLoader);
                continue;
            }
            
            var chunkRecordMap = getDimChunkWatchRecords(dimension);
            playerInfo.visibleDimensions.add(dimension);
            
            ImmPtlChunkTickets ticketInfo = ImmPtlChunkTickets.get(world);
            
            chunkLoader.foreachChunkPos((dim, x, z, distanceToSource) -> {
                long chunkPos = ChunkPos.pack(x, z);
                var records =
                    chunkRecordMap.computeIfAbsent(chunkPos, k -> new Object2ObjectOpenHashMap<>());
                
                ticketInfo.markForLoading(chunkPos, distanceToSource, generationCounter);
                
                boolean isBoundary = distanceToSource == chunkLoader.radius();
                PlayerWatchRecord record = records.get(player);
                if (record == null) {
                    record = new PlayerWatchRecord(
                        player, dimension, chunkPos, generationCounter, distanceToSource, false, isBoundary
                    );
                    records.put(player, record);
                    playerInfo.markPendingLoading(record);
                    playerInfo.loadedChunks++;
                }
                else if (record.lastWatchGeneration == generationCounter) {
                    // Overlapping portals use the closest source, and an interior view wins.
                    if (distanceToSource < record.distanceToSource) {
                        playerInfo.updateDistance(record, distanceToSource);
                    }
                    record.isBoundary &= isBoundary;
                }
                else {
                    playerInfo.loadedChunks++;
                    playerInfo.updateDistance(record, distanceToSource);
                    record.lastWatchGeneration = generationCounter;
                    record.isBoundary = isBoundary;
                }
            });
        }
    }
    
    private static void purge(
        MinecraftServer server,
        Object2ObjectOpenHashMap<ResourceKey<Level>, LongOpenHashSet> additionalLoadedChunks
    ) {
        // purge chunk watch records
        chunkWatchRecords.forEach((dimension, chunkRecords) -> {
            // A late loader callback must never send an unload for an ID that
            // was already removed from the dimension table.
            boolean live = server.getLevel(dimension) != null;
            chunkRecords.long2ObjectEntrySet().removeIf(entry -> {
                long chunkPosLong = entry.getLongKey();
                
                var dimChunkWatchRecords = entry.getValue();
                
                dimChunkWatchRecords.entrySet().removeIf(e -> {
                    ServerPlayer player = e.getKey();
                    
                    if (player.isRemoved()) {
                        e.getValue().isValid = false;
                        return true;
                    }
                    
                    PlayerWatchRecord record = e.getValue();
                    boolean shouldRemove = !live ||
                        generationCounter - record.lastWatchGeneration > getDelayUnloadGenerationForPlayer(player);

                    if (shouldRemove) {
                        if (live && record.isLoadedToPlayer) {
                            player.connection.send(
                                PacketRedirection.createRedirectedMessage(
                                    player.level().getServer(),
                                    record.dimension,
                                    new ClientboundForgetLevelChunkPacket(
                                        ChunkPos.unpack(record.chunkPos)
                                    )
                                )
                            );
                        }
                        record.isValid = false;
                        if (record.pendingIndex >= 0) {
                            PlayerChunkLoading info = playerInfoMap.get(player);
                            if (info != null) {
                                info.removePending(record);
                            }
                        }
                    }

                    return shouldRemove;
                });
                
                return dimChunkWatchRecords.isEmpty();
            });
        });
        
        // purge player info map
        playerInfoMap.entrySet().removeIf(e -> e.getKey().isRemoved());
        
        for (ServerLevel world : server.getAllLevels()) {
            ResourceKey<Level> dimension = world.dimension();
            
            @Nullable LongOpenHashSet additional = additionalLoadedChunks.get(dimension);
            @Nullable var watchRecs =
                chunkWatchRecords.get(dimension);
            
            ImmPtlChunkTickets dimTicketManager = ImmPtlChunkTickets.get(world);
            
            dimTicketManager.purge(
                world,
                chunkPos -> {
                    if (watchRecs != null && watchRecs.containsKey(chunkPos)) {
                        return true;
                    }
                    if (additional != null && additional.contains(chunkPos)) {
                        return true;
                    }
                    return false;
                }
            );
        }
    }
    
    // unload chunks earlier if the player loads many chunks
    private static int getDelayUnloadGenerationForPlayer(ServerPlayer player) {
        PlayerChunkLoading playerInfo = getPlayerInfo(player);
        if (playerInfo == null) {
            return defaultDelayUnloadGenerations;
        }
        
        int loadedChunks = playerInfo.loadedChunks;
        
        if (loadedChunks > 2000) {
            return 1;
        }
        
        if (loadedChunks > 1200) {
            return 2;
        }
        
        return defaultDelayUnloadGenerations;
    }
    
    private static Object2ObjectOpenHashMap<ResourceKey<Level>, LongOpenHashSet> refreshAdditionalChunkLoaders(MinecraftServer server) {
        Object2ObjectOpenHashMap<ResourceKey<Level>, LongOpenHashSet> additionalLoadedChunks =
            new Object2ObjectOpenHashMap<>();
        
        additionalChunkLoaders.removeIf(chunkLoader -> {
            ResourceKey<Level> dimension = chunkLoader.dimension();
            ServerLevel world = server.getLevel(dimension);
            
            if (world == null) {
                LOGGER.error("Missing dimension in chunk loader {}", dimension.identifier());
                return true;
            }
            
            ImmPtlChunkTickets dimTicketManager = ImmPtlChunkTickets.get(world);
            
            LongOpenHashSet set = additionalLoadedChunks.computeIfAbsent(dimension, k -> new LongOpenHashSet());
            
            chunkLoader.foreachChunkPos(new ChunkLoader.ChunkPosConsumer() {
                @Override
                public void consume(ResourceKey<Level> dimension, int x, int z, int distanceToSource) {
                    long chunkPos = ChunkPos.pack(x, z);
                    dimTicketManager.markForLoading(chunkPos, distanceToSource, generationCounter);
                    set.add(chunkPos);
                }
            });
            
            return false;
        });
        
        return additionalLoadedChunks;
    }
    
    private static void tick(MinecraftServer server) {
        Profiler.get().push("portal_chunk_tracking");
        
        boolean updates = false;
        long gameTime = server.overworld().getGameTime();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PlayerChunkLoading playerInfo = getPlayerInfo(player);
            
            // spread the player updates to different ticks
            if (playerInfo.shouldUpdateImmediately ||
                ((player.getId() % updateInterval) == (gameTime % updateInterval))
            ) {
                playerInfo.shouldUpdateImmediately = false;
                updateForPlayer(player);
                updates = true;
            }
        }
        if (gameTime % updateInterval == 0) {
            var additionalLoadedChunks = refreshAdditionalChunkLoaders(server);
            purge(server, additionalLoadedChunks);
            generationCounter++;
            updates = true;
        }
        
        for (ServerLevel world : server.getAllLevels()) {
            ImmPtlChunkTickets dimTicketManager = ImmPtlChunkTickets.get(world);
            
            dimTicketManager.tick(world);
        }
        
        Profiler.get().pop();
        
        if (updates) {
            EntitySync.update(server);
        }
        
        EntitySync.tick(server);
    }
    
    /** Supplement a vanilla world broadcast only for viewers of a delivered exit chunk. */
    public static int sendParticlesToPortalViewers(ServerLevel level, ClientboundLevelParticlesPacket packet) {
        if (!level.getServer().isSameThread()) return 0;
        double x = packet.getX();
        double y = packet.getY();
        double z = packet.getZ();
        var records = getWatchRecordForChunk(level.dimension(), (int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
        if (records == null || records.isEmpty()) return 0;

        double radius = packet.isOverrideLimiter() ? 512.0 : 32.0;
        Vec3 position = null;
        int extra = 0;
        for (PlayerWatchRecord record : records.values()) {
            if (!record.isValid || !record.isLoadedToPlayer) continue;
            ServerPlayer player = record.player;
            PlayerChunkLoading info = playerInfoMap.get(player);
            if (info == null || info.particlePortals.isEmpty() || player.isRemoved()) continue;
            if (position == null) position = new Vec3(x, y, z);
            // The normal world loop already reached this player.
            if (player.level() == level && player.blockPosition().closerToCenterThan(position, radius)) continue;
            for (int i = 0; i < info.particlePortals.size(); i++) {
                Portal portal = info.particlePortals.get(i);
                if (portal.isRemoved() || portal.level() != player.level() || portal.getDestDim() != level.dimension()
                    || !portal.isVisible() || !portal.broadcastToPlayer(player)) continue;
                if (portal.transformPoint(player.getEyePosition()).distanceToSqr(position) < radius * radius) {
                    PacketRedirection.sendRedirectedPacket(player.connection, packet, level.dimension());
                    extra++;
                    break;
                }
            }
        }
        return extra;
    }

    public static boolean isPlayerWatchingChunk(
        ServerPlayer player,
        ResourceKey<Level> dimension,
        int x, int z,
        Predicate<PlayerWatchRecord> predicate
    ) {
        var recordMap = getWatchRecordForChunk(dimension, x, z);
        if (recordMap == null) {
            return false;
        }
        
        PlayerWatchRecord record = recordMap.get(player);
        
        if (record == null) {
            return false;
        }
        
        return record.isValid && record.isLoadedToPlayer && predicate.test(record);
    }
    
    public static boolean isPlayerWatchingChunk(
        ServerPlayer player,
        ResourceKey<Level> dimension,
        int x, int z
    ) {
        return isPlayerWatchingChunk(player, dimension, x, z, r -> true);
    }
    
    public static boolean isPlayerWatchingChunkWithinRadius(
        ServerPlayer player,
        ResourceKey<Level> dimension,
        int x, int z,
        int radiusBlocks
    ) {
        return isPlayerWatchingChunk(
            player, dimension, x, z,
            r -> r.distanceToSource * 16 <= radiusBlocks
        );
    }
    
    private static void cleanup(MinecraftServer server) {
        chunkWatchRecords.clear();
        additionalChunkLoaders.clear();
        playerInfoMap.clear();
    }
    
    /**
     * Note when update should also check {@link qouteall.imm_ptl.core.mixin.common.other_sync.MixinPlayerList}
     */
    public static Stream<ServerPlayer> getPlayersViewingChunk(
        ResourceKey<Level> dimension,
        int x, int z
    ) {
        var records = getWatchRecordForChunk(dimension, x, z);
        if (records == null) {
            return Stream.empty();
        }
        return records.values().stream().filter(e -> e.isValid && e.isLoadedToPlayer).map(e -> e.player);
    }
    
    public static List<ServerPlayer> getPlayersViewingChunk(
        ResourceKey<Level> dimension,
        int x, int z,
        boolean boundaryOnly
    ) {
        var recs =
            ImmPtlChunkTracking.getWatchRecordForChunk(dimension, x, z);
        
        if (recs == null) {
            return Collections.emptyList();
        }
        
        // the boundaryOnly parameter is only true when sending light update packets
        // the client can calculate the light by the block data, but not accurate on loading boundary
        
        ArrayList<ServerPlayer> result = new ArrayList<>();
        for (ImmPtlChunkTracking.PlayerWatchRecord rec : recs.values()) {
            if (rec.isValid && rec.isLoadedToPlayer && (!boundaryOnly || rec.isBoundary)) {
                result.add(rec.player);
            }
        }
        
        return result;
    }
    
    // Note all PlayerWatchRecord taken from it are valid
    @Nullable
    public static Object2ObjectOpenHashMap<ServerPlayer, PlayerWatchRecord> getWatchRecordForChunk(
        ResourceKey<Level> dimension, int x, int z
    ) {
        // Queries must not resurrect a removed dimension's watch map.
        var dimensionRecords = chunkWatchRecords.get(dimension);
        return dimensionRecords == null ? null : dimensionRecords.get(ChunkPos.pack(x, z));
    }
    
    public static void forceRemovePlayer(ServerPlayer oldPlayer) {
        playerInfoMap.remove(oldPlayer);
        
        chunkWatchRecords.forEach((dim, dimMap) -> {
            dimMap.long2ObjectEntrySet().removeIf(e -> {
                long chunkPos = e.getLongKey();
                Object2ObjectOpenHashMap<ServerPlayer, PlayerWatchRecord> records = e.getValue();
                PlayerWatchRecord rec = records.remove(oldPlayer);
                if (rec != null) {
                    rec.isValid = false;
                    if (rec.isLoadedToPlayer) {
                        PacketRedirection.sendRedirectedMessage(
                            oldPlayer, dim, new ClientboundForgetLevelChunkPacket(ChunkPos.unpack(chunkPos))
                        );
                    }
                }
                
                return records.isEmpty();
            });
        });
    }
    
    public static void forceRemoveDimension(ServerLevel world) {
        ResourceKey<Level> dim = world.dimension();
        MinecraftServer server = world.getServer();
        
        // A loader can exist before the first watch record. Always remove the loaders too.
        var map = chunkWatchRecords.remove(dim);
        if (map != null) {
            map.forEach((chunkPos, records) -> {
                net.minecraft.network.protocol.Packet<?> unloadPacket = null;
                for (PlayerWatchRecord record : records.values()) {
                    if (record.isValid && record.isLoadedToPlayer) {
                        if (unloadPacket == null) {
                            unloadPacket = PacketRedirection.createRedirectedMessage(
                                server, dim, new ClientboundForgetLevelChunkPacket(ChunkPos.unpack(chunkPos))
                            );
                        }
                        record.player.connection.send(unloadPacket);
                    }
                    record.isValid = false;
                    if (record.pendingIndex >= 0) {
                        PlayerChunkLoading info = playerInfoMap.get(record.player);
                        if (info != null) {
                            info.removePending(record);
                        }
                    }
                }
            });
        }
        additionalChunkLoaders.removeIf(loader -> loader.dimension() == dim);
        for (PlayerChunkLoading info : playerInfoMap.values()) {
            info.additionalChunkLoaders.removeIf(loader -> loader.dimension() == dim);
            info.visibleDimensions.remove(dim);
            info.particlePortals.removeIf(portal -> portal.level() == world || portal.getDestDim() == dim);
        }
    }

    public static boolean shouldLoadDimension(ResourceKey<Level> dimension) {
        return getLoadedChunkNum(dimension) != 0;
    }

    public static void addGlobalAdditionalChunkLoader(
        MinecraftServer server,
        ChunkLoader chunkLoader
    ) {
        additionalChunkLoaders.add(chunkLoader);
        
        ResourceKey<Level> dimension = chunkLoader.dimension();
        ServerLevel world = server.getLevel(dimension);
        
        if (world == null) {
            LOGGER.error("Missing dimension in chunk loader {}", dimension.identifier());
            return;
        }
        
        ImmPtlChunkTickets dimTicketManager = ImmPtlChunkTickets.get(world);
        
        chunkLoader.foreachChunkPos((dim, x, z, distanceToSource) -> {
            dimTicketManager.markForLoading(ChunkPos.pack(x, z), distanceToSource, generationCounter);
        });
    }
    
    /**
     * NOTE it removes chunk loader by object reference, not by value equality
     */
    public static void removeGlobalAdditionalChunkLoader(
        MinecraftServer server, ChunkLoader chunkLoader
    ) {
        additionalChunkLoaders.removeIf(c -> c == chunkLoader);
    }
    
    public static int getLoadedChunkNum(ResourceKey<Level> dimension) {
        var records = chunkWatchRecords.get(dimension);
        return records == null ? 0 : records.size();
    }
    
    public static void addPerPlayerAdditionalChunkLoader(
        ServerPlayer player, ChunkLoader chunkLoader
    ) {
        PlayerChunkLoading playerInfo = getPlayerInfo(player);
        playerInfo.additionalChunkLoaders.add(chunkLoader);
        playerInfo.shouldUpdateImmediately = true;
    }
    
    /**
     * NOTE it removes chunk loader by object reference, not by value equality
     */
    public static void removePerPlayerAdditionalChunkLoader(
        ServerPlayer player, ChunkLoader chunkLoader
    ) {
        ArrayList<ChunkLoader> chunkLoaderList = getPlayerInfo(player).additionalChunkLoaders;
        chunkLoaderList.removeIf(c -> c == chunkLoader);
    }
    
    public static Set<ResourceKey<Level>> getVisibleDimensions(ServerPlayer player) {
        return getPlayerInfo(player).visibleDimensions;
    }
    
    public static void syncBlockUpdateToClientImmediately(ServerLevel world, IntBox box) {
        ChunkPos lowPos = ChunkPos.containing(box.l);
        ChunkPos highPos = ChunkPos.containing(box.h);
        
        // flush pending-sending chunks
        Set<ServerPlayer> playersViewingRegion = new HashSet<>();
        ResourceKey<Level> dimension = world.dimension();
        for (int x = lowPos.x(); x <= highPos.x(); x++) {
            for (int z = lowPos.z(); z <= highPos.z(); z++) {
                Object2ObjectOpenHashMap<ServerPlayer, PlayerWatchRecord> rec =
                    getWatchRecordForChunk(dimension, x, z);
                if (rec != null) {
                    for (PlayerWatchRecord r : rec.values()) {
                        if (r.isValid && !r.isLoadedToPlayer) {
                            playersViewingRegion.add(r.player);
                        }
                    }
                }
            }
        }
        for (ServerPlayer player : playersViewingRegion) {
            getPlayerInfo(player).doChunkSending(player);
        }
        
        IEChunkMap chunkMap = (IEChunkMap) world.getChunkSource().chunkMap;
        
        for (int x = lowPos.x(); x <= highPos.x(); x++) {
            for (int z = lowPos.z(); z <= highPos.z(); z++) {
                long chunkPosLong = ChunkPos.pack(x, z);
                
                ChunkHolder chunkHolder = chunkMap.ip_getChunkHolder(chunkPosLong);
                if (chunkHolder != null) {
                    LevelChunk tickingChunk = chunkHolder.getTickingChunk();
                    if (tickingChunk != null) {
                        chunkHolder.broadcastChanges(tickingChunk);
                    }
                }
            }
        }
    }
    
    public static class RemoteCallables {
        public static void acceptClientPerformanceInfo(
            ServerPlayer player,
            PerformanceLevel performanceLevel
        ) {
            PlayerChunkLoading playerInfo = getPlayerInfo(player);
            playerInfo.performanceLevel = performanceLevel;
        }
    }
}
