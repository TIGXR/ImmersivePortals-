package qouteall.imm_ptl.core.chunk_loading;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;
import qouteall.q_misc_util.my_util.LimitedLogger;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;

public class ChunkVisibility {
    private static final LimitedLogger limitedLogger = new LimitedLogger(10);
    
    private static final int portalLoadingRange = 48;
    public static final int secondaryPortalLoadingRange = 16;
    
    public static ChunkLoader playerDirectLoader(ServerPlayer player) {
        return new ChunkLoader(
            new DimensionalChunkPos(
                player.level().dimension(),
                player.chunkPosition()
            ),
            McHelper.getPlayerLoadDistance(player)
        );
    }
    
    private static int getDirectLoadingDistance(int renderDistance, double distanceToPortal) {
        if (distanceToPortal < 5) {
            return renderDistance;
        }
        if (distanceToPortal < 15) {
            return (renderDistance * 2) / 3;
        }
        return renderDistance / 3;
    }
    
    // Enlarging the view can require more terrain, never less than a normal portal.
    // In particular a small 3x portal must not round down to the arrival chunk alone.
    static int getUpscaledLoadingDistance(int renderDistance, double destinationSize) {
        return Math.max(renderDistance, (int) (destinationSize * 1.4 / 16));
    }

    private static int getCappedLoadingDistance(
        Portal portal, ServerPlayer player, int targetLoadingDistance
    ) {
        return cappedRadius(
            targetLoadingDistance, IPGlobal.indirectLoadingRadiusCap, portal.getScale() > 2,
            ImmPtlChunkTracking.getPlayerInfo(player).performanceLevel, ServerPerformanceMonitor.getLevel()
        );
    }

    static int cappedRadius(
        int requested, int configured, boolean enlarged, PerformanceLevel client, PerformanceLevel server
    ) {
        int cap = Math.min(configured, PerformanceLevel.getIndirectLoadingRadiusCap(client));
        cap = Math.min(cap, PerformanceLevel.getIndirectLoadingRadiusCap(server));
        return Math.min(requested, enlarged ? cap * 2 : cap);
    }

    public static List<Portal> getNearbyPortals(
        ServerLevel world, Vec3 pos, Predicate<Portal> predicate,
        int radiusChunks, int radiusChunksForGlobalPortals
    ) {
        List<Portal> result = McHelper.findEntitiesRough(
            Portal.class,
            world,
            pos,
            radiusChunks,
            predicate
        );
        
        for (Portal globalPortal : GlobalPortalStorage.getGlobalPortals(world)) {
            if (!predicate.test(globalPortal)) {
                continue;
            }
            double distance = globalPortal.getDistanceToNearestPointInPortal(pos);
            if (distance < radiusChunksForGlobalPortals * 16) {
                result.add(globalPortal);
            }
        }
        
        if (result.size() > 100) {
            limitedLogger.err("too many portal nearby " + world + pos);
            
            Optional<Portal> nearest =
                result.stream().min(Comparator.comparingDouble(p -> p.getDistanceToNearestPointInPortal(pos)));
            
            return List.of(nearest.get());
        }
        
        return result;
    }
    
    private static ChunkLoader getGeneralDirectPortalLoader(
        ServerPlayer player, Portal portal, Vec3 transformedPlayerPos
    ) {
        if (portal.getIsGlobal()) {
            int renderDistance = Math.min(
                IPGlobal.indirectLoadingRadiusCap * 2,
                //load a little more to make dimension stack more complete
                Math.max(
                    2,
                    McHelper.getPlayerLoadDistance(player) -
                        Math.floorDiv((int) portal.getDistanceToNearestPointInPortal(player.position()), 16)
                )
            );
            
            return new ChunkLoader(
                new DimensionalChunkPos(
                    portal.getDestDim(),
                    ChunkPos.containing(BlockPos.containing(
                        transformedPlayerPos
                    ))
                ),
                renderDistance
            );
        }
        else {
            int loadDistance = McHelper.getPlayerLoadDistance(player);
            double distance = portal.getDistanceToNearestPointInPortal(player.position());
            
            // load more for up scaling portal
            if (portal.getScaling() > 2 && distance < 5) {
                loadDistance = getUpscaledLoadingDistance(loadDistance, portal.getDestAreaRadiusEstimation());
            }
            
            return new ChunkLoader(
                new DimensionalChunkPos(
                    portal.getDestDim(),
                    ChunkPos.containing(BlockPos.containing(portal.getDestPos()))
                ),
                getCappedLoadingDistance(
                    portal, player,
                    getDirectLoadingDistance(loadDistance, distance)
                )
            );
        }
    }
    
    public static Vec3 getIndirectPortalSearchPos(
        boolean isGlobalPortal,
        Vec3 transformedPlayerPos,
        Vec3 portalDestPos
    ) {
        return isGlobalPortal ? transformedPlayerPos : portalDestPos;
    }

    public static int getIndirectPortalTargetRadius(int playerLoadDistance) {
        return Math.max(2, playerLoadDistance / 3);
    }

    public static boolean shouldSkipIndirectLoading(PerformanceLevel serverPerfLevel) {
        return serverPerfLevel == PerformanceLevel.bad;
    }

    private static ChunkLoader getGeneralPortalIndirectLoader(
        ServerPlayer player,
        Vec3 transformedPos,
        Portal portal
    ) {
        int loadDistance = McHelper.getPlayerLoadDistance(player);
        
        if (portal.getIsGlobal()) {
            int renderDistance = Math.min(
                IPGlobal.indirectLoadingRadiusCap,
                Math.max(2, loadDistance / 3)
            );
            return new ChunkLoader(
                new DimensionalChunkPos(
                    portal.getDestDim(),
                    ChunkPos.containing(BlockPos.containing(transformedPos))
                ),
                renderDistance
            );
        }
        else {
            return new ChunkLoader(
                new DimensionalChunkPos(
                    portal.getDestDim(),
                    ChunkPos.containing(BlockPos.containing(portal.getDestPos()))
                ),
                getCappedLoadingDistance(
                    portal, player, getIndirectPortalTargetRadius(loadDistance)
                )
            );
        }
    }
    
    //includes:
    //1.player direct loader
    //2.loaders from the portals that are directly visible
    //3.loaders from the portals that are indirectly visible through portals
    public static void foreachBaseChunkLoaders(
        ServerPlayer player, Consumer<ChunkLoader> func
    ) {
        foreachBaseChunkLoaders(player, func, null);
    }

    static void foreachBaseChunkLoaders(
        ServerPlayer player, Consumer<ChunkLoader> func, List<Portal> particlePortals
    ) {
        PerformanceLevel perfLevel = ImmPtlChunkTracking.getPlayerInfo(player).performanceLevel;
        int visiblePortalRangeChunks = PerformanceLevel.getVisiblePortalRangeChunks(perfLevel);
        int indirectVisiblePortalRangeChunks = PerformanceLevel.getIndirectVisiblePortalRangeChunks(perfLevel);
        
        ChunkLoader playerDirectLoader = playerDirectLoader(player);
    
        func.accept(playerDirectLoader);
    
        List<Portal> nearbyPortals = getNearbyPortals(
            ((ServerLevel) player.level()),
            player.position(),
            portal -> portal.broadcastToPlayer(player) && portal.hasDestinationDimension(),
            visiblePortalRangeChunks, 256
        );
        
        boolean loadNested = !isShrinkLoading();
        for (Portal portal : nearbyPortals) {
            Level destinationWorld = portal.getDestinationWorld();
    
            if (destinationWorld == null) {
                continue;
            }
    
            if (particlePortals != null && portal.isVisible()) particlePortals.add(portal);
            Vec3 transformedPlayerPos = portal.transformPoint(player.position());
            
            func.accept(getGeneralDirectPortalLoader(player, portal, transformedPlayerPos));
    
            if (loadNested) {
                Vec3 indirectSearchPos = getIndirectPortalSearchPos(
                    portal.getIsGlobal(), transformedPlayerPos, portal.getDestPos()
                );
                List<Portal> indirectNearbyPortals = getNearbyPortals(
                    ((ServerLevel) destinationWorld),
                    indirectSearchPos,
                    p -> p.broadcastToPlayer(player) && p.hasDestinationDimension(),
                    indirectVisiblePortalRangeChunks, 32
                );
    
                for (Portal innerPortal : indirectNearbyPortals) {
                    Vec3 innerTransformedPos = innerPortal.getIsGlobal()
                        ? innerPortal.transformPoint(transformedPlayerPos)
                        : transformedPlayerPos;
                    func.accept(getGeneralPortalIndirectLoader(
                        player, innerTransformedPos, innerPortal
                    ));
                }
            }
        }
    }
    
    public static boolean isShrinkLoading() {
        return shouldSkipIndirectLoading(ServerPerformanceMonitor.getLevel());
    }
    
}
