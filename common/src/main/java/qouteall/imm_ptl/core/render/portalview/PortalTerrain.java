package qouteall.imm_ptl.core.render.portalview;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlClientChunkMap;
import qouteall.imm_ptl.core.compat.sodium_compatibility.SodiumInterface;
import qouteall.imm_ptl.core.ducks.IELevelExtractorPortal;

import java.util.ArrayList;
import java.util.List;

/**
 * Vanilla rotates the section grid around the camera in LevelRenderer.render and
 * asynchronously rebuilds its occlusion graph. Moving that grid to a portal and back
 * can evict the player's meshes or publish the destination graph for the main pass.
 * Keep a bounded set of separate grids for views back into the player's level.
 */
public final class PortalTerrain implements AutoCloseable {
    private static final int MAX_RENDERERS = 2;
    private static final int IDLE_FRAMES = 120;
    private static final List<PortalTerrain> pool = new ArrayList<>();
    private final ClientLevel level;
    private final LevelExtractor owner;
    final LevelExtractor extractor;
    final LevelRenderer renderer;
    final ImmPtlClientChunkMap.PortalUpdates updates;
    private final int width, height, distance;
    private Vec3 center;
    private long lastUsed;
    private boolean invalidated;

    private PortalTerrain(
        Minecraft mc, ClientLevel level, LevelRenderer source, LevelExtractor owner,
        ImmPtlClientChunkMap chunks, RenderTarget target
    ) {
        this.level = level;
        this.owner = owner;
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
        if (mc.player == null || mc.player.level() != level || SodiumInterface.invoker.isSodiumPresent()
            || !(level.getChunkSource() instanceof ImmPtlClientChunkMap chunks)) {
            return null;
        }
        PortalTerrain nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (PortalTerrain terrain : pool) {
            double d = terrain.center.distanceToSqr(camera);
            if (d < best) {
                best = d;
                nearest = terrain;
            }
        }
        // Nearby windows can share terrain. Never rotate the player's grid, even
        // when more distant destinations are visible than we have portal grids.
        double radius = mc.options.getEffectiveRenderDistance() * 8.0;
        if (nearest == null || (best > radius * radius && pool.size() < MAX_RENDERERS)) {
            nearest = new PortalTerrain(mc, level, source, owner, chunks, target);
            pool.add(nearest);
        }
        nearest.center = camera;
        nearest.lastUsed = frame;
        return nearest;
    }

    public static void dirty(LevelExtractor source, int x, int y, int z, boolean fromPlayer) {
        for (PortalTerrain terrain : pool) {
            if (terrain.owner == source) {
                ((IELevelExtractorPortal) terrain.extractor).ip_markPortalSectionDirty(x, y, z, fromPlayer);
            }
        }
    }

    public static void invalidate(LevelExtractor source) {
        for (PortalTerrain terrain : pool) {
            if (terrain.owner == source) terrain.invalidated = true;
        }
    }

    static void beginFrame(Minecraft mc, long frame, boolean reload) {
        if (pool.isEmpty()) return;
        RenderTarget target = mc.gameRenderer.mainRenderTarget();
        pool.removeIf(terrain -> {
            if (reload || terrain.invalidated || terrain.level != mc.level || terrain.owner != mc.levelExtractor
                || frame - terrain.lastUsed > IDLE_FRAMES || target == null
                || terrain.width != target.width || terrain.height != target.height
                || terrain.distance != mc.options.getEffectiveRenderDistance()) {
                terrain.close();
                return true;
            }
            return false;
        });
    }

    static void clear() {
        pool.forEach(PortalTerrain::close);
        pool.clear();
    }

    @Override
    public void close() {
        updates.close();
        renderer.close();
    }
}
