package qouteall.imm_ptl.core.render.portalview;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.SectionUpdateRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlClientChunkMap;
import qouteall.imm_ptl.core.compat.sodium_compatibility.SodiumInterface;
import qouteall.imm_ptl.core.ducks.IELevelExtractorPortal;

import java.util.List;

/**
 * Vanilla rotates the section grid around the camera in LevelRenderer.render and
 * asynchronously rebuilds its occlusion graph. Moving that grid to a portal and back
 * can evict the player's meshes or publish the destination graph for the main pass.
 * Use a separate grid for every distant view of the player's level. A remote
 * world already has its own renderer, but far-apart views there need separate grids too.
 */
public final class PortalTerrain extends TerrainPool.Grid<LevelExtractor> {
    private static final int IDLE_FRAMES = 120;
    private static final int MAX_EXIT_UPDATES_PER_FRAME = 2;
    private static final int EXIT_RADIUS = 5;
    private static final TerrainPool<LevelExtractor, PortalTerrain> pool =
        new TerrainPool<>(PortalViewRenderer.MAX_VIEWS);
    private final ClientLevel level;
    final LevelExtractor extractor;
    final LevelRenderer renderer;
    final ImmPtlClientChunkMap.PortalUpdates updates;
    private final int width, height, distance;
    private boolean invalidated;

    private PortalTerrain(
        Minecraft mc, ClientLevel level, LevelRenderer source, LevelExtractor owner,
        ImmPtlClientChunkMap chunks, RenderTarget target
    ) {
        super(owner);
        this.level = level;
        width = target.width;
        height = target.height;
        distance = mc.options.getEffectiveRenderDistance();
        renderer = new LevelRenderer(
            source.entityRenderDispatcher(), source.blockEntityRenderDispatcher(),
            mc.getModelManager(), mc.getTextureManager(), mc.getAtlasManager(),
            mc.getShaderManager(), mc.gameRenderer, width, height
        );
        try {
            extractor = new LevelExtractor(mc, mc.gameRenderer.gameRenderState().levelRenderState, renderer);
            extractor.setLevel(level);
            extractor.onResourceManagerReload(mc.getResourceManager());
            updates = chunks.createPortalUpdates();
        }
        catch (Throwable t) {
            renderer.close();
            throw t;
        }
    }

    static @Nullable PortalTerrain acquire(
        Minecraft mc, ClientLevel level, LevelRenderer source, LevelExtractor owner,
        RenderTarget target, Vec3 camera, long frame
    ) {
        // mc.level can already be a portal world during recursion.
        if (mc.player == null || SodiumInterface.invoker.isSodiumPresent()
            || !(level.getChunkSource() instanceof ImmPtlClientChunkMap chunks)) {
            return null;
        }
        return pool.acquire(
            owner, mc.player.level() != level, camera, mc.options.getEffectiveRenderDistance(), frame,
            () -> new PortalTerrain(mc, level, source, owner, chunks, target)
        );
    }

    // The portal view has its own meshes. Vanilla compiles the main view's sections *after* drawing,
    // so an exit outside the player's frustum would be empty for its first frames. Queue the immediate
    // landing area through vanilla's normal update list while the player is still approaching.
    static void prepareExits(
        Minecraft mc, SectionUpdateTracker tracker, Vec3 eye, List<PortalViewRenderer.PortalView> views
    ) {
        if (pool.grids.isEmpty() || mc.level == null || mc.player == null || mc.levelRenderer.viewArea() == null) {
            return;
        }
        RenderRegionCache regions = null;
        int remaining = MAX_EXIT_UPDATES_PER_FRAME;
        for (var view : views) {
            var portal = view.portal;
            if (portal.getDestDim() != mc.level.dimension() || !portal.isTeleportable()
                || portal.getDistanceToNearestPointInPortal(eye) > 6.0) {
                continue;
            }
            Vec3 exit = portal.transformPoint(portal.getNearestPointInPortal(eye));
            for (BlockPos coords : exitSections(exit)) {
                var pos = SectionPos.of(coords.getX(), coords.getY(), coords.getZ());
                var section = mc.levelRenderer.viewArea().getRenderSectionAt(pos.center());
                if (section == null || section.getSectionNode() != pos.asLong()
                    || section.getSectionMesh() != CompiledSectionMesh.UNCOMPILED) {
                    continue;
                }
                long node = section.getSectionNode();
                var dirty = tracker.getDirtyState(node);
                if (dirty == null || !dirty.isDirty() || !tracker.hasAllNeighbors(mc.level, node)) continue;
                if (regions == null) regions = new RenderRegionCache();
                mc.gameRenderer.gameRenderState().levelRenderState.sectionUpdateRenderStates.add(
                    new SectionUpdateRenderState(node, dirty.isDirtyFromPlayer(), regions.createRegion(mc.level, node))
                );
                dirty.setNotDirty();
                if (--remaining == 0) return;
            }
        }
    }

    // At most two sections per axis, including when the opening straddles a section boundary.
    static Iterable<BlockPos> exitSections(Vec3 exit) {
        SectionPos min = SectionPos.of(exit.add(-EXIT_RADIUS, -EXIT_RADIUS, -EXIT_RADIUS));
        SectionPos max = SectionPos.of(exit.add(EXIT_RADIUS, EXIT_RADIUS, EXIT_RADIUS));
        return BlockPos.betweenClosed(min.x(), min.y(), min.z(), max.x(), max.y(), max.z());
    }

    public static void dirty(LevelExtractor source, int x, int y, int z, boolean fromPlayer) {
        for (int i = 0; i < pool.grids.size(); i++) {
            PortalTerrain terrain = pool.grids.get(i);
            if (terrain.owner == source) {
                ((IELevelExtractorPortal) terrain.extractor).ip_markPortalSectionDirty(x, y, z, fromPlayer);
            }
        }
    }

    public static void invalidate(LevelExtractor source) {
        for (int i = 0; i < pool.grids.size(); i++) {
            PortalTerrain terrain = pool.grids.get(i);
            if (terrain.owner == source) terrain.invalidated = true;
        }
    }

    static void beginFrame(Minecraft mc, long frame, boolean reload) {
        RenderTarget target = mc.gameRenderer.mainRenderTarget();
        pool.beginFrame(frame, IDLE_FRAMES, terrain ->
            reload || terrain.invalidated || target == null
                || ClientWorldLoader.WORLD_EXTRACTOR_MAP.get(terrain.level.dimension()) != terrain.owner
                || terrain.width != target.width || terrain.height != target.height
                || terrain.distance != mc.options.getEffectiveRenderDistance()
        );
    }

    static void clear() {
        pool.clear();
    }

    @Override
    public void close() {
        updates.close();
        renderer.close();
    }
}
