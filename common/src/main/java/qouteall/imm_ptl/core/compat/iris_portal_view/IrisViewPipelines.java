/*
 * Adapted from the Immersive Portals port for Minecraft 26.3 (other-ports/ImmersivePortalsMod,
 * compat/iris_portal_view/IrisViewPipelines.java), Copyright 2020 qouteall and contributors,
 * licensed under the Apache License, Version 2.0 (http://www.apache.org/licenses/LICENSE-2.0).
 * Changes for Iris 1.11.x / Minecraft 26.2: dimension-pooled camera pipelines with 1:1 paired
 * TextureTargets (reusing idle warm pipelines across portal faces/UUIDs to eliminate ~1s shader
 * recompiles), session-warm retention of 1 pipeline per seen dimension, temporal state reset on
 * portal reassignment (full clear + center-depth + camera tracker snap), generation counter,
 * null-safe scratch state preservation, no exceptions from clear().
 */
package qouteall.imm_ptl.core.compat.iris_portal_view;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.renderpearl.api.GpuFormat;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.pipeline.PipelineManager;
import net.irisshaders.iris.pipeline.WorldRenderingPipeline;
import net.irisshaders.iris.shaderpack.DimensionId;
import net.irisshaders.iris.shaderpack.ShaderPack;
import net.irisshaders.iris.shaderpack.materialmap.NamespacedId;
import net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings;
import net.irisshaders.iris.shadows.ShadowRenderer;
import net.irisshaders.iris.uniforms.CapturedRenderingState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface;
import qouteall.imm_ptl.core.render.portalview.PortalViewIrisPolicy;
import qouteall.imm_ptl.core.render.portalview.PortalViewIrisPolicy.DimensionPipelinePool;
import qouteall.imm_ptl.core.render.portalview.PortalViewIrisPolicy.DimensionPipelinePool.Slot;

import java.lang.reflect.Field;
import java.util.List;
import java.util.UUID;

/**
 * Dimension-pooled Iris camera pipelines for portal views (render thread only).
 * <p>
 * Iris keeps one {@link IrisRenderingPipeline} per dimension whose per-frame state belongs to a
 * single camera. Each pooled {@link Slot} owns one {@link IrisRenderingPipeline} paired 1:1 with
 * its {@link TextureTarget} (so {@code RenderTargets.resizeIfNeeded()} is never triggered by
 * target swapping).
 * <p>
 * When a portal renders:
 * <ul>
 *   <li>An exact-UUID match reuses its slot directly, preserving temporal TAA/camera history.</li>
 *   <li>Otherwise any idle slot already compiled for the same destination {@link NamespacedId}
 *       (not used earlier on the current frame) is reassigned with 0 ms shader compilation and a
 *       clean temporal state reset (full colortex ping-pong clear, center-depth reset, and camera
 *       position tracker snap so previous-portal history never ghosts).</li>
 *   <li>Only when multiple portals to the <em>same</em> dimension render simultaneously on the
 *       same frame is an additional pipeline compiled.</li>
 *   <li>At least 1 warm pipeline per seen dimension stays cached for the entire world session;
 *       only extra simultaneous-view slots expire after {@link #IDLE_EXPIRY_NANOS}. Everything is
 *       released cleanly on disconnect, shader reload / {@code destroyPipeline}, or dynamic
 *       dimension removal.</li>
 * </ul>
 */
public final class IrisViewPipelines {
    private static final Logger LOGGER = LoggerFactory.getLogger(IrisViewPipelines.class);

    public static final int MAX_PIPELINES = PortalViewIrisPolicy.MAX_CACHED_PIPELINES;
    public static final long IDLE_EXPIRY_NANOS = PortalViewIrisPolicy.IDLE_EXPIRY_NANOS;

    private static final DimensionPipelinePool<IrisRenderingPipeline, TextureTarget> POOL =
        new DimensionPipelinePool<>(MAX_PIPELINES);
    private static final IrisInterface.WorldSettingsTracker SETTINGS_TRACKER =
        new IrisInterface.WorldSettingsTracker();

    private static @Nullable IrisRenderingPipeline active;
    private static @Nullable Slot<IrisRenderingPipeline, TextureTarget> activeSlot;
    private static @Nullable Slot<IrisRenderingPipeline, TextureTarget> pendingSlot;
    private static @Nullable TextureTarget pendingNewTarget;
    private static @Nullable NamespacedId lastMainPreparedDimension;
    private static int generation = 0;
    private static boolean didCompileNewPipeline = false;

    // Cached reflective accessors for resetting per-camera temporal buffers on slot reassignment
    // (resolved once on first reassignment; fail-soft if Iris internals change).
    private static boolean temporalFieldsResolved = false;
    private static @Nullable Field pipelineRenderTargetsField;
    private static @Nullable Field renderTargetsFullClearField;
    private static @Nullable Field pipelineCenterDepthSamplerField;
    private static @Nullable Field centerDepthHasFirstSampleField;

    private IrisViewPipelines() {}

    public static IrisInterface.WorldSettingsSnapshot captureWorldSettings() {
        WorldRenderingSettings s = WorldRenderingSettings.INSTANCE;
        return new IrisInterface.WorldSettingsSnapshot(
            s.getBlockStateIds(),
            s.getBlockTypeIds(),
            s.getVertexFormat(),
            s.getAmbientOcclusionLevel(),
            s.shouldDisableDirectionalShading(),
            s.shouldUseSeparateAo(),
            s.shouldVoxelizeLightBlocks()
        );
    }

    public static void onLevelExtractorSynced(@Nullable LevelExtractor extractor) {
        SETTINGS_TRACKER.recordSynced(extractor, captureWorldSettings());
    }

    /**
     * Called after {@code IrisRenderingPipeline.beginLevelRendering()} runs {@code allChanged()}.
     * Records the synced settings for {@code extractor} and, on the main world render, clears
     * Iris' global {@code reloadRequired} flag.
     */
    public static void onBeginLevelRenderingAllChanged(@Nullable LevelExtractor extractor) {
        onLevelExtractorSynced(extractor);
        if (active == null) {
            WorldRenderingSettings.INSTANCE.clearReloadRequired();
        }
    }

    public static void onLevelExtractorCleared(@Nullable LevelExtractor extractor) {
        SETTINGS_TRACKER.clearExtractor(extractor);
    }

    public static boolean shouldSkipBeginLevelRenderingAllChanged(@Nullable LevelExtractor extractor) {
        boolean skip = SETTINGS_TRACKER.shouldSkipAllChanged(extractor, captureWorldSettings());
        if (skip && active == null) {
            WorldRenderingSettings.INSTANCE.clearReloadRequired();
        }
        return skip;
    }

    public static boolean shouldSkipPreparePipelineAllChanged(@Nullable LevelExtractor extractor) {
        return SETTINGS_TRACKER.shouldSkipAllChanged(extractor, captureWorldSettings());
    }

    public static void onMainPipelinePrepared(@Nullable NamespacedId dimension) {
        if (active == null && dimension != null) {
            lastMainPreparedDimension = dimension;
        }
    }

    public static boolean isMainPipelineReadyForCurrentDimension() {
        if (getUnsupportedReason() != null) {
            return true;
        }
        NamespacedId current = Iris.getCurrentDimension();
        return current != null
            && current.equals(lastMainPreparedDimension)
            && Iris.getPipelineManager().getPipelineNullable() != null;
    }

    /**
     * Resolves the Iris program-set {@link NamespacedId} for {@code destWorld} using the exact
     * same dimension-map and skybox fallback logic as {@link Iris#getCurrentDimension()}.
     */
    static @Nullable NamespacedId resolveProgramSetDimension(@Nullable ClientLevel destWorld) {
        if (destWorld == null) {
            return null;
        }
        Identifier dimId = destWorld.dimension().identifier();
        NamespacedId id = new NamespacedId(dimId.getNamespace(), dimId.getPath());
        ShaderPack pack = Iris.getCurrentPack().orElse(null);
        if (pack != null && pack.getDimensionMap().containsKey(id)) {
            return id;
        }
        DimensionType.Skybox skybox = destWorld.dimensionType().skybox();
        if (skybox == DimensionType.Skybox.END) {
            return DimensionId.END;
        }
        if (skybox == DimensionType.Skybox.OVERWORLD) {
            return DimensionId.OVERWORLD;
        }
        return id;
    }

    public static boolean hasReusablePipeline(
        @Nullable UUID portalId,
        @Nullable ClientLevel destWorld,
        long currentFrame
    ) {
        NamespacedId dim = resolveProgramSetDimension(destWorld);
        if (dim == null) {
            return false;
        }
        return POOL.findReusable(portalId, dim, currentFrame) != null;
    }

    public static boolean isIdleExpired(long lastUsedNanos, long nowNanos, long timeoutNanos) {
        return PortalViewIrisPolicy.isIdleExpired(lastUsedNanos, nowNanos, timeoutNanos);
    }

    public static void syncExtractorBeforeExtract(@Nullable LevelExtractor extractor) {
        if (extractor == null) {
            return;
        }
        boolean shadersActive = Iris.getCurrentPack().isPresent();
        IrisInterface.WorldSettingsSnapshot current = captureWorldSettings();
        if (SETTINGS_TRACKER.needsPreExtractResync(shadersActive, extractor, current)) {
            extractor.allChanged();
            SETTINGS_TRACKER.recordSynced(extractor, captureWorldSettings());
        }
    }

    /** The camera pipeline of the portal view being rendered, null otherwise. */
    public static @Nullable WorldRenderingPipeline current() {
        return active;
    }

    public static int size() {
        return POOL.size();
    }

    public static int getGeneration() {
        return generation;
    }

    public static @Nullable String getUnsupportedReason() {
        if (!(Iris.getPipelineManager() instanceof IEIrisPipelineManager)) {
            return "the Iris PipelineManager mixin did not apply (unsupported Iris version?)";
        }
        return null;
    }

    /**
     * Expires idle <em>extra</em> simultaneous-view pipelines (count &gt; 1 for their dimension)
     * while always retaining at least 1 warm pipeline per seen dimension for the session.
     */
    public static void onFrameStart(long currentFrame) {
        pendingSlot = null;
        didCompileNewPipeline = false;
        if (active != null) {
            return;
        }
        POOL.clearAllInFlight();
        if (POOL.isEmpty()) {
            return;
        }
        List<Slot<IrisRenderingPipeline, TextureTarget>> expired =
            POOL.removeExpiredExtras(System.nanoTime(), IDLE_EXPIRY_NANOS);
        for (Slot<IrisRenderingPipeline, TextureTarget> slot : expired) {
            destroySlotQuietly(slot);
        }
    }

    public static void pinTarget(@Nullable TextureTarget target) {
        if (target == null) {
            return;
        }
        Slot<IrisRenderingPipeline, TextureTarget> slot = POOL.findSlotByTarget(target);
        if (slot != null) {
            POOL.markInFlight(slot);
        }
    }

    public static void unpinTarget(@Nullable TextureTarget target) {
        if (target == null) {
            return;
        }
        Slot<IrisRenderingPipeline, TextureTarget> slot = POOL.findSlotByTarget(target);
        if (slot != null) {
            POOL.releaseInFlight(slot);
        }
    }

    public static boolean consumeDidCompileNewPipeline() {
        boolean result = didCompileNewPipeline;
        didCompileNewPipeline = false;
        return result;
    }

    /**
     * Acquires the {@link TextureTarget} paired with the reusable same-dimension slot (if any),
     * or prepares a target for a brand-new pipeline compile. Must be followed by
     * {@link #begin(UUID, TextureTarget, long)} within the same portal view render.
     */
    public static TextureTarget acquireTarget(
        UUID portalId,
        @Nullable ClientLevel destWorld,
        int width,
        int height,
        long currentFrame
    ) {
        NamespacedId dim = resolveProgramSetDimension(destWorld);
        Slot<IrisRenderingPipeline, TextureTarget> reusable =
            dim != null ? POOL.findReusable(portalId, dim, currentFrame) : null;
        if (reusable != null) {
            pendingSlot = reusable;
            reusable.target = ensureSizedTarget(reusable.target, width, height);
            return reusable.target;
        }
        pendingSlot = null;
        pendingNewTarget = ensureSizedTarget(pendingNewTarget, width, height);
        return pendingNewTarget;
    }

    private static TextureTarget ensureSizedTarget(@Nullable TextureTarget existing, int width, int height) {
        if (existing != null) {
            if (existing.width != width || existing.height != height) {
                // Resize in-place so Iris' MixinRenderTarget increments depthBufferVersion on this
                // TextureTarget and RenderTargets.resizeIfNeeded(...) updates currentDepthTexture.
                // Destroying and constructing a fresh TextureTarget resets depthBufferVersion to 0,
                // which leaves Iris sampling the old smaller depth texture after window resize.
                existing.resize(width, height);
            }
            return existing;
        }
        return new TextureTarget("Portal view (Iris)", width, height, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
    }

    /**
     * Makes the camera pipeline of the given portal view Iris' current pipeline. Must be called with
     * {@code Minecraft.level} switched to the destination, the virtual portal camera override active,
     * and {@code GameRenderer.mainRenderTarget()} returning {@code target} (a new pipeline sizes its
     * targets after it).
     *
     * @return the restoration, to run in finally
     */
    public static Runnable begin(UUID id, TextureTarget target, long currentFrame) {
        didCompileNewPipeline = false;
        ShaderPack pack = Iris.getCurrentPack().orElse(null);
        if (pack == null) {
            pendingSlot = null;
            return () -> {};
        }
        if (active != null) {
            throw new IllegalStateException("Nested Iris portal view");
        }
        PipelineManager manager = Iris.getPipelineManager();
        if (!(manager instanceof IEIrisPipelineManager access)) {
            throw new IllegalStateException("Iris PipelineManager mixin not applied");
        }
        WorldRenderingPipeline previous = manager.getPipelineNullable();
        Slot<IrisRenderingPipeline, TextureTarget> chosen = null;
        try {
            NamespacedId dimension = Iris.getCurrentDimension();
            Slot<IrisRenderingPipeline, TextureTarget> candidate = pendingSlot;
            pendingSlot = null;

            if (candidate != null
                && !candidate.active
                && !candidate.isInFlight()
                && candidate.lastUsedFrame != currentFrame
                && candidate.dimension.equals(dimension)
                && candidate.target == target) {
                chosen = candidate;
            }
            else {
                Slot<IrisRenderingPipeline, TextureTarget> fallback = POOL.findReusable(id, dimension, currentFrame);
                if (fallback != null && fallback.target == target) {
                    chosen = fallback;
                }
            }

            long nowNanos = System.nanoTime();
            if (chosen != null) {
                boolean reassigned = POOL.markUsed(chosen, id, currentFrame, nowNanos);
                if (reassigned) {
                    resetTemporalStateOnReassign(chosen.pipeline);
                }
            }
            else {
                Slot<IrisRenderingPipeline, TextureTarget> evicted = POOL.evictIfNeeded(dimension, currentFrame);
                if (evicted != null) {
                    destroySlotQuietly(evicted);
                }
                LOGGER.info("Creating Iris camera pipeline for portal view {} (program set {})", id, dimension);
                IrisRenderingPipeline pipeline;
                qouteall.imm_ptl.core.compat.voxy_compatibility.VoxyCompat.setCreatingIrisViewPipeline(true);
                try {
                    pipeline = new IrisRenderingPipeline(pack.getProgramSet(dimension));
                    didCompileNewPipeline = true;
                }
                finally {
                    qouteall.imm_ptl.core.compat.voxy_compatibility.VoxyCompat.setCreatingIrisViewPipeline(false);
                }
                if (pendingNewTarget == target) {
                    pendingNewTarget = null;
                }
                chosen = new Slot<>(dimension, pipeline, target, id, currentFrame, nowNanos);
                POOL.add(chosen);
            }

            chosen.active = true;
            activeSlot = chosen;
            active = chosen.pipeline;
            access.ip_setCurrentPipeline(active);
        }
        catch (RuntimeException | Error failure) {
            if (chosen != null) {
                chosen.active = false;
            }
            active = null;
            activeSlot = null;
            access.ip_setCurrentPipeline(previous);
            throw failure;
        }
        final Slot<IrisRenderingPipeline, TextureTarget> boundSlot = chosen;
        return () -> {
            boundSlot.active = false;
            active = null;
            activeSlot = null;
            access.ip_setCurrentPipeline(previous);
        };
    }

    /**
     * Resets per-camera temporal state when an already-compiled {@link IrisRenderingPipeline} is
     * reassigned to a different portal face/UUID:
     * <ul>
     *   <li>Forces a one-frame {@code clearPassesFull} via {@code RenderTargets.fullClearRequired}
     *       to wipe all {@code colortex} main + alt ping-pong history (TAA, volumetric clouds, SSR)
     *       without reallocating framebuffers or recompiling shaders.</li>
     *   <li>Resets {@code CenterDepthSampler.hasFirstSample} so DOF/auto-exposure does not blend
     *       from the previous portal's depth.</li>
     *   <li>Ticks {@code FrameUpdateNotifier.onNewFrame()} once with the new portal's virtual
     *       camera override already active so {@code beginLevelRendering()}'s subsequent
     *       {@code onNewFrame()} sees {@code previousCameraPosition == currentCameraPosition}
     *       (zero camera velocity jump / motion blur streak).</li>
     * </ul>
     */
    private static void resetTemporalStateOnReassign(IrisRenderingPipeline pipeline) {
        resolveTemporalFields();
        try {
            if (pipelineRenderTargetsField != null && renderTargetsFullClearField != null) {
                Object renderTargets = pipelineRenderTargetsField.get(pipeline);
                if (renderTargets != null) {
                    renderTargetsFullClearField.setBoolean(renderTargets, true);
                }
            }
        }
        catch (Throwable t) {
            LOGGER.debug("Failed to mark RenderTargets.fullClearRequired on portal reassignment", t);
        }
        try {
            if (pipelineCenterDepthSamplerField != null && centerDepthHasFirstSampleField != null) {
                Object centerDepth = pipelineCenterDepthSamplerField.get(pipeline);
                if (centerDepth != null) {
                    centerDepthHasFirstSampleField.setBoolean(centerDepth, false);
                }
            }
        }
        catch (Throwable t) {
            LOGGER.debug("Failed to reset CenterDepthSampler.hasFirstSample on portal reassignment", t);
        }
        try {
            pipeline.getFrameUpdateNotifier().onNewFrame();
        }
        catch (Throwable t) {
            LOGGER.debug("Failed to snap FrameUpdateNotifier on portal reassignment", t);
        }
    }

    private static void resolveTemporalFields() {
        if (temporalFieldsResolved) {
            return;
        }
        temporalFieldsResolved = true;
        try {
            Field rtField = IrisRenderingPipeline.class.getDeclaredField("renderTargets");
            rtField.setAccessible(true);
            Field fullClearField = rtField.getType().getDeclaredField("fullClearRequired");
            fullClearField.setAccessible(true);
            pipelineRenderTargetsField = rtField;
            renderTargetsFullClearField = fullClearField;
        }
        catch (Throwable t) {
            LOGGER.debug("Iris RenderTargets.fullClearRequired unavailable: {}", t.toString());
        }
        try {
            Field cdField = IrisRenderingPipeline.class.getDeclaredField("centerDepthSampler");
            cdField.setAccessible(true);
            Field firstSampleField = cdField.getType().getDeclaredField("hasFirstSample");
            firstSampleField.setAccessible(true);
            pipelineCenterDepthSamplerField = cdField;
            centerDepthHasFirstSampleField = firstSampleField;
        }
        catch (Throwable t) {
            LOGGER.debug("Iris CenterDepthSampler.hasFirstSample unavailable: {}", t.toString());
        }
    }

    /** Releases all pooled slots for a dynamically removed dimension. */
    public static void releaseDimension(@Nullable ResourceKey<Level> dimension) {
        if (dimension == null || active != null) {
            return;
        }
        Identifier id = dimension.identifier();
        NamespacedId key = new NamespacedId(id.getNamespace(), id.getPath());
        for (Slot<IrisRenderingPipeline, TextureTarget> slot : POOL.removeDimension(key)) {
            destroySlotQuietly(slot);
        }
    }

    private static void destroySlotQuietly(Slot<IrisRenderingPipeline, TextureTarget> slot) {
        if (pendingSlot == slot) {
            pendingSlot = null;
        }
        try {
            slot.pipeline.destroy();
        }
        catch (Throwable e) {
            LOGGER.error("Failed to release Iris camera pipeline for {} ({})", slot.dimension, slot.assignedPortalId, e);
        }
        try {
            if (slot.target != null) {
                slot.target.destroyBuffers();
                slot.target = null;
            }
        }
        catch (Throwable e) {
            LOGGER.error("Failed to release Iris portal target for {} ({})", slot.dimension, slot.assignedPortalId, e);
        }
    }

    /** Releases all camera pipelines and paired targets. Never throws. */
    public static void clear() {
        pendingSlot = null;
        didCompileNewPipeline = false;
        if (active != null) {
            LOGGER.error("Iris pipelines destroyed while a portal view renders; camera pipelines kept until the next cleanup");
            return;
        }
        POOL.clearAllInFlight();
        for (Slot<IrisRenderingPipeline, TextureTarget> slot : POOL.removeAllInactive()) {
            destroySlotQuietly(slot);
        }
        if (pendingNewTarget != null) {
            try {
                pendingNewTarget.destroyBuffers();
            }
            catch (Throwable e) {
                LOGGER.error("Failed to release pending Iris portal target", e);
            }
            pendingNewTarget = null;
        }
    }

    /** Called (via mixin) at the start of Iris' PipelineManager.destroyPipeline. */
    public static void onIrisPipelinesDestroyed() {
        generation++;
        lastMainPreparedDimension = null;
        clear();
        qouteall.imm_ptl.core.compat.voxy_compatibility.VoxyCompat.onIrisPipelinesDestroyed();
    }

    /**
     * Saves Iris' singleton scratch values (unlike the temporal resources owned by each pipeline): extraction
     * hooks (fog, lightmap) and the LevelRenderer hook overwrite them for every camera.
     */
    public static Runnable preserveGlobals() {
        CapturedRenderingState s = CapturedRenderingState.INSTANCE;
        Matrix4fc modelViewRef = s.getGbufferModelView();
        Matrix4fc projectionRef = s.getGbufferProjection();
        Matrix4f model = modelViewRef == null ? null : new Matrix4f(modelViewRef);
        Matrix4f projection = projectionRef == null ? null : new Matrix4f(projectionRef);
        Vector3d fog = new Vector3d(s.getFogColor());
        float density = s.getFogDensity(), tick = s.getTickDelta(), realTick = s.getRealTickDelta();
        float darkness = s.getDarknessLightFactor(), alpha = s.getCurrentAlphaTest(), cloud = s.getCloudTime();
        int block = s.getCurrentRenderedBlockEntity(), entity = s.getCurrentRenderedEntity(), item = s.getCurrentRenderedItem();
        Matrix4f shadowModel = ShadowRenderer.MODELVIEW;
        Matrix4f shadowProjection = ShadowRenderer.PROJECTION;
        var shadowFrustum = ShadowRenderer.FRUSTUM;
        var shadowEntities = ShadowRenderer.visibleBlockEntities;
        int resolution = ShadowRenderer.RESOLUTION, distance = ShadowRenderer.renderDistance;
        boolean shadowActive = ShadowRenderer.ACTIVE;
        return () -> {
            if (model != null) {
                s.setGbufferModelView(model);
            }
            if (projection != null) {
                s.setGbufferProjection(projection);
            }
            s.setFogColor((float) fog.x, (float) fog.y, (float) fog.z);
            s.setFogDensity(density);
            s.setTickDelta(tick);
            s.setRealTickDelta(realTick);
            s.setDarknessLightFactor(darkness);
            s.setCurrentAlphaTest(alpha);
            s.setCloudTime(cloud);
            s.setCurrentBlockEntity(block);
            s.setCurrentEntity(entity);
            s.setCurrentRenderedItem(item);
            ShadowRenderer.MODELVIEW = shadowModel;
            ShadowRenderer.PROJECTION = shadowProjection;
            ShadowRenderer.FRUSTUM = shadowFrustum;
            ShadowRenderer.visibleBlockEntities = shadowEntities;
            ShadowRenderer.RESOLUTION = resolution;
            ShadowRenderer.renderDistance = distance;
            ShadowRenderer.ACTIVE = shadowActive;
        };
    }
}
