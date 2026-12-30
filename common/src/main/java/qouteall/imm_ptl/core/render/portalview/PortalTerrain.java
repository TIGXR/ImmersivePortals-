package qouteall.imm_ptl.core.render.portalview;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.compat.sodium_compatibility.SodiumInterface;
import qouteall.imm_ptl.core.ducks.IELevelRendererPortal;

/**
 * Vanilla rotates the section grid around the camera in LevelRenderer.update and
 * asynchronously rebuilds its occlusion graph. Moving that grid to a portal and back
 * can evict the player's meshes or publish the destination graph for the main pass.
 * Use a separate grid for every distant view of the player's level. A remote
 * world already has its own renderer, but far-apart views there need separate grids too.
 */
public final class PortalTerrain extends TerrainPool.Grid<LevelRenderer> {
    private static final int IDLE_FRAMES = 120;
    private static final TerrainPool<LevelRenderer, PortalTerrain> pool =
        new TerrainPool<>(PortalViewRenderer.MAX_VIEWS);
    private final ClientLevel level;
    final LevelRenderer renderer;
    private final int width, height, distance;
    private boolean invalidated;

    private PortalTerrain(Minecraft mc, ClientLevel level, LevelRenderer owner, RenderTarget target) {
        super(owner);
        this.level = level;
        width = target.width;
        height = target.height;
        distance = mc.options.getEffectiveRenderDistance();
        renderer = new LevelRenderer(
            mc, mc.getEntityRenderDispatcher(), mc.getBlockEntityRenderDispatcher(),
            mc.renderBuffers(), mc.gameRenderer.getGameRenderState(), mc.gameRenderer.getFeatureRenderDispatcher()
        );
        try {
            ClientWorldLoader.withSwitchedLevelRenderer(renderer, () -> {
                renderer.setLevel(level);
                renderer.onResourceManagerReload(mc.getResourceManager());
            });
        }
        catch (Throwable t) {
            close();
            throw t;
        }
    }

    // The 26.1 graph retains a Camera for initializeQueueForFullUpdate() on a worker.
    // Its mutable block position would otherwise change when the portal camera pops.
    private static final class SectionCamera extends Camera {
        SectionCamera(Vec3 position) {
            setPosition(position);
        }
    }

    public static Camera snapshotForOcclusion(Camera camera) {
        return new SectionCamera(camera.position());
    }

    static @Nullable PortalTerrain acquire(
        Minecraft mc, ClientLevel level, LevelRenderer owner, RenderTarget target, Vec3 camera, long frame
    ) {
        if (mc.player == null || SodiumInterface.invoker.isSodiumPresent()) {
            return null;
        }
        return pool.acquire(
            owner, mc.player.level() != level, camera, mc.options.getEffectiveRenderDistance(), frame,
            () -> new PortalTerrain(mc, level, owner, target)
        );
    }

    // In 26.1 the renderer owns the ViewArea and the occlusion graph directly.
    // Forward the same notifications without forwarding the secondary renderer's
    // own events back to the player.
    public static void dirty(LevelRenderer source, int x, int y, int z, boolean fromPlayer) {
        for (int i = 0; i < pool.grids.size(); i++) {
            PortalTerrain terrain = pool.grids.get(i);
            if (terrain.owner == source) {
                ViewArea area = ((IELevelRendererPortal) terrain.renderer).ip_getViewArea();
                if (area != null) area.setDirty(x, y, z, fromPlayer);
            }
        }
    }

    public static void sectionBecameNonEmpty(LevelRenderer source, long section) {
        for (int i = 0; i < pool.grids.size(); i++) {
            PortalTerrain terrain = pool.grids.get(i);
            if (terrain.owner == source) terrain.renderer.onSectionBecomingNonEmpty(section);
        }
    }

    public static void chunkReady(LevelRenderer source, ChunkPos pos) {
        for (int i = 0; i < pool.grids.size(); i++) {
            PortalTerrain terrain = pool.grids.get(i);
            if (terrain.owner == source) terrain.renderer.onChunkReadyToRender(pos);
        }
    }

    public static void invalidate(LevelRenderer source) {
        for (int i = 0; i < pool.grids.size(); i++) {
            PortalTerrain terrain = pool.grids.get(i);
            if (terrain.owner == source) terrain.invalidated = true;
        }
    }

    static void beginFrame(Minecraft mc, long frame, boolean reload) {
        RenderTarget target = mc.getMainRenderTarget();
        pool.beginFrame(frame, IDLE_FRAMES, terrain ->
            reload || terrain.invalidated || target == null
                || ClientWorldLoader.WORLD_RENDERER_MAP.get(terrain.level.dimension()) != terrain.owner
                || terrain.width != target.width || terrain.height != target.height
                || terrain.distance != mc.options.getEffectiveRenderDistance()
        );
    }

    static void clear() {
        pool.clear();
    }

    @Override
    public void close() {
        // close() alone leaves the view area and its compile queue alive on 26.1.
        try {
            renderer.setLevel(null);
        }
        finally {
            renderer.close();
        }
    }
}
