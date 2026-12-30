package qouteall.imm_ptl.core.render.portalview;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.util.profiling.Profiler;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qouteall.imm_ptl.core.IPMcHelper;
import qouteall.imm_ptl.core.compat.voxy_compatibility.VoxyCompat;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.ducks.IEPortalCamera;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.nether_portal.NetherPortalEntity;
import qouteall.imm_ptl.core.render.OverlayRendering;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;
import qouteall.imm_ptl.core.render.renderer.PortalRenderer;
import qouteall.imm_ptl.core.render.context_management.RenderStates;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * The portal renderer of the 26.x port.
 * <p>
 * Every frame, before the main level is extracted, the destination of each visible portal is rendered
 * (extract + render with the destination dimension's own LevelExtractor and LevelRenderer) from the
 * virtual camera into an offscreen {@link RenderTarget}. Then, after the main terrain and entities are
 * drawn, the portal's view area mesh is drawn into the main target, sampling that offscreen target by
 * screen position (see portal_view.fsh). The depth of the view area mesh makes entities and blocks in front
 * of the portal occlude it properly.
 * <p>
 * There is no stencil buffer in the new graphics API, and there is no clip plane in vanilla shaders, so
 * the destination view is clipped by an oblique near plane ({@link ObliqueProjection}).
 */
public class PortalViewRenderer {
    private static final Logger LOGGER = LoggerFactory.getLogger(PortalViewRenderer.class);

    private static Minecraft client() {
        return Minecraft.getInstance();
    }

    public static final int MAX_VIEWS = VrCameraPolicy.DEFAULT_MAX_VIEWS;
    
    private static final boolean DUMP_VIEWS = System.getProperty("ip.dumpviews") != null;
    private static int dumpCounter = 0;
    private static String lastFogColor = "?";
    
    // one Lightmap per dimension (Lightmap.render can only be called once per frame per object)
    private static final java.util.Map<net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>, net.minecraft.client.renderer.Lightmap>
        lightmaps = new java.util.HashMap<>();
    private static final java.util.Map<net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>, net.minecraft.client.renderer.state.LightmapRenderState>
        lightmapStates = new java.util.HashMap<>();
    private static final java.util.Map<net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>, Long> lightmapFrame = new java.util.HashMap<>();
    private static long frameCounter = 0;
    
    // cloud renderers for portal views: CloudRenderer's buffer ring cannot be used twice in one frame
    private static final java.util.List<net.minecraft.client.renderer.CloudRenderer> cloudRendererPool = new java.util.ArrayList<>();
    private static int cloudRenderersUsed = 0;
    private static java.util.Optional<net.minecraft.client.renderer.CloudRenderer.TextureData> cloudTextureData = null;
    private static volatile boolean cloudTextureReloadPending = false;
    private static boolean listenersRegistered = false;

    private static void ensureListenersRegistered() {
        if (listenersRegistered) {
            return;
        }
        listenersRegistered = true;
        ClientWorldLoader.CLIENT_DIMENSION_DYNAMIC_REMOVE_EVENT.register(PortalViewRenderer::onDimensionRemoved);
        if (client().getResourceManager() instanceof net.minecraft.server.packs.resources.ReloadableResourceManager reloadable) {
            reloadable.registerReloadListener(
                (net.minecraft.server.packs.resources.ResourceManagerReloadListener) rm -> onResourceManagerReload()
            );
        }
    }

    public static void onDimensionRemoved(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dim) {
        net.minecraft.client.renderer.Lightmap removed = lightmaps.remove(dim);
        if (removed != null) {
            removed.close();
        }
        lightmapStates.remove(dim);
        lightmapFrame.remove(dim);
        try {
            qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface.invoker.releaseDimensionPortalViews(dim);
        }
        catch (Throwable e) {
            LOGGER.error("Failed to release Iris portal views for removed dimension {}", dim.identifier(), e);
        }
    }

    public static void onResourceManagerReload() {
        cloudTextureReloadPending = true;
    }
    
    private static net.minecraft.client.renderer.CloudRenderer acquireCloudRenderer() {
        if (cloudRenderersUsed >= cloudRendererPool.size()) {
            net.minecraft.client.renderer.CloudRenderer renderer = new net.minecraft.client.renderer.CloudRenderer();
            qouteall.imm_ptl.core.mixin.client.render.IECloudRenderer access =
                (qouteall.imm_ptl.core.mixin.client.render.IECloudRenderer) renderer;
            if (cloudTextureData == null) {
                cloudTextureData = access.ip_prepare(client().getResourceManager(), Profiler.get());
            }
            access.ip_apply(cloudTextureData, client().getResourceManager(), Profiler.get());
            cloudRendererPool.add(renderer);
        }
        return cloudRendererPool.get(cloudRenderersUsed++);
    }

    // fog UBOs for portal views: FogRenderer.updateBuffer maps the CURRENT slot of a ring buffer that only rotates once
    // per frame (unsynchronized persistent mapping), so the main view's later write would replace the fog of every
    // portal view rendered this frame
    private static final java.util.List<FogRenderer> fogRendererPool = new java.util.ArrayList<>();
    private static int fogRenderersUsed = 0;

    private static FogRenderer acquireFogRenderer() {
        if (fogRenderersUsed >= fogRendererPool.size()) {
            fogRendererPool.add(new FogRenderer());
        }
        return fogRendererPool.get(fogRenderersUsed++);
    }

    // secondary level renderers that rendered a view last frame: Minecraft only calls endFrame() on its levelRenderer
    // (Sodium's per-renderer terrain uniform storage never rotates/shrinks otherwise)
    private static final java.util.Set<LevelRenderer> renderersUsed =
        java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    private static void endFrameOfViewResources() {
        if (cloudTextureReloadPending) {
            cloudTextureReloadPending = false;
            cloudTextureData = null;
            cloudRendererPool.forEach(net.minecraft.client.renderer.CloudRenderer::close);
            cloudRendererPool.clear();
            cloudRenderersUsed = 0;
        }
        else {
            // rotating at the start of the next frame puts the fence after all commands of the previous frame
            for (int i = 0; i < cloudRenderersUsed; i++) {
                cloudRendererPool.get(i).endFrame();
            }
            cloudRenderersUsed = 0;
        }
        for (int i = 0; i < fogRenderersUsed; i++) {
            fogRendererPool.get(i).endFrame();
        }
        fogRenderersUsed = 0;
        for (LevelRenderer renderer : renderersUsed) {
            if (renderer != client().levelRenderer) {
                renderer.endFrame();
            }
        }
        renderersUsed.clear();
    }
    private static GpuTextureView activeLightmap = null;
    
    public static GpuTextureView getActiveLightmapOverride() {
        return activeLightmap;
    }

    public static final RenderPipeline PORTAL_VIEW_PIPELINE = RenderPipeline.builder(
            net.minecraft.client.renderer.pipeline.RenderPipelines.GLOBALS_SNIPPET
        )
        .withBindGroupLayout(BindGroupLayouts.PROJECTION)
        .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
        .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
        .withLocation(Identifier.fromNamespaceAndPath("immersive_portals", "pipeline/portal_view"))
        .withVertexShader(Identifier.fromNamespaceAndPath("immersive_portals", "core/portal_view"))
        .withFragmentShader(Identifier.fromNamespaceAndPath("immersive_portals", "core/portal_view"))
        .withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_COLOR))
        .withCull(false)
        .withVertexBinding(0, DefaultVertexFormat.POSITION)
        .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
        .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
        .build();

    public static class PortalView {
        public final Portal portal;
        public final TextureTarget target;
        // the destination has its terrain built, so the view can be revealed
        public boolean ready = false;
        // rendered with a flipped x axis (mirror), see renderPortalView
        public boolean flipped = false;
        // the target belongs to the portal (Iris camera pipeline views), it is not returned to the pool
        public boolean persistentTarget = false;
        // first-time Iris pipeline compilation deferred for warmup frames so the placeholder appears first
        public boolean placeholderOnly = false;
        // whether this view's persistent Iris target is currently pinned in-flight in DimensionPipelinePool
        public boolean pinned = false;

        PortalView(Portal portal, TextureTarget target) {
            this.portal = portal;
            this.target = target;
        }
    }

    // ---- loading placeholder: opaque portal texture that fades out once the destination is ready ----
    private static final Identifier PLACEHOLDER_TEXTURE =
        Identifier.fromNamespaceAndPath("minecraft", "textures/block/nether_portal.png");
    private static final float PLACEHOLDER_FADE_SECONDS = 0.6f;
    private static final float PLACEHOLDER_MAX_WAIT_SECONDS = 8.0f;
    private static final float PLACEHOLDER_MIN_SECONDS = 0.35f;
    private static final int PLACEHOLDER_READY_FRAMES = 3;
    private static final long PLACEHOLDER_STATE_EXPIRY_NANOS = PortalViewIrisPolicy.IDLE_EXPIRY_NANOS;

    private static class PlaceholderState {
        float waitedSeconds = 0;
        int readyFrames = 0;
        int placeholderShownFrames = 0;
        float fade = 0; // 0: placeholder fully opaque, 1: view fully revealed
        long lastSeenFrame;
        long lastSeenNanos;
    }

    private static final java.util.Map<java.util.UUID, PlaceholderState> placeholderStates = new java.util.HashMap<>();
    private static long placeholderLastNanos = 0;
    private static GpuSampler placeholderSampler;

    public static final RenderPipeline PORTAL_PLACEHOLDER_PIPELINE = netherTexturePipeline("portal_placeholder", false);
    // Unlike a fading loading overlay, a distant pane must occlude other portals behind it.
    private static final RenderPipeline DISTANT_PORTAL_PIPELINE = netherTexturePipeline("distant_portal", true);

    private static RenderPipeline netherTexturePipeline(String name, boolean writeDepth) {
        return RenderPipeline.builder(net.minecraft.client.renderer.pipeline.RenderPipelines.GLOBALS_SNIPPET)
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withLocation(Identifier.fromNamespaceAndPath("immersive_portals", "pipeline/" + name))
            .withVertexShader(Identifier.fromNamespaceAndPath("immersive_portals", "core/portal_placeholder"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("immersive_portals", "core/portal_placeholder"))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withCull(false)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, writeDepth))
            .build();
    }

    // only the automatically generated two-way nether portals: manual portals, one-way portals (end, ...) and
    // API portals show their view directly
    private static boolean usesLoadingPlaceholder(Portal portal) {
        return portal instanceof qouteall.imm_ptl.core.portal.nether_portal.NetherPortalEntity netherPortal
            && netherPortal.reversePortalId != null
            && !netherPortal.isOneWay();
    }

    private static boolean hasLoadingPlaceholder(Portal portal) {
        return usesLoadingPlaceholder(portal)
            || portal instanceof qouteall.imm_ptl.core.portal.EndPortalEntity;
    }

    /**
     * Pure helper deciding whether to show the loading placeholder for a warmup frame instead of
     * synchronously compiling a brand-new Iris camera pipeline on the very first frame a portal appears
     * (or stacking multiple first-time compilations in one frame).
     */
    static boolean shouldDeferFirstIrisCompile(
        boolean usesPlaceholder,
        boolean hasCachedPipeline,
        boolean alreadyCompiledNewThisFrame,
        int placeholderShownFrames
    ) {
        return PortalViewIrisPolicy.shouldDeferFirstIrisCompile(
            usesPlaceholder, hasCachedPipeline, alreadyCompiledNewThisFrame, placeholderShownFrames
        );
    }

    // end portals: the vanilla end portal star effect (copy of rendertype_end_portal with an opacity) as the placeholder
    public static final RenderPipeline PORTAL_END_PLACEHOLDER_PIPELINE = RenderPipeline.builder(
            net.minecraft.client.renderer.pipeline.RenderPipelines.GLOBALS_SNIPPET
        )
        .withBindGroupLayout(BindGroupLayouts.PROJECTION)
        .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
        .withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER1)
        .withLocation(Identifier.fromNamespaceAndPath("immersive_portals", "pipeline/portal_end_placeholder"))
        .withVertexShader(Identifier.fromNamespaceAndPath("immersive_portals", "core/portal_end_placeholder"))
        .withFragmentShader(Identifier.fromNamespaceAndPath("immersive_portals", "core/portal_end_placeholder"))
        .withShaderDefine("PORTAL_LAYERS", 15)
        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
        .withCull(false)
        .withVertexBinding(0, DefaultVertexFormat.POSITION)
        .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
        .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
        .build();

    private static boolean endPlaceholderBroken = false;
    private static String shaderFallbackLoggedReason = null;
    private static boolean compiledNewIrisPipelineThisFrame = false;
    private static int liveShaderViewsThisFrame = 0;
    private static int lastFrameTargetWidth = 0;
    private static int lastFrameTargetHeight = 0;

    // ---- active Iris shader pack (see IrisInterface, compat.iris_portal_view, PORTING.md section B) ----
    // With a pack, each view renders through a dimension-pooled Iris camera pipeline paired 1:1 with its
    // offscreen TextureTarget (bounded: at most 2 views per frame, no nested views), keeps the plain projection
    // (shader packs reconstruct distances from depth) and is clipped by the pack's G-buffer programs instead of
    // the oblique near plane. Iris' final pass overwrites the main target at the end of LevelRenderer.render,
    // so the main panes are drawn after it (onAfterMainLevelRender).
    public static final int MAX_VIEWS_WITH_SHADERS = 2;
    // a shader pack is active this frame
    private static boolean shaderPackFrame = false;
    private static boolean lastShaderPackFrame = false;
    private static boolean irisResourcesAllocated = false;
    // at least one portal view this frame rendered into client.levelRenderer (same-dim or nested return)
    private static boolean touchedMainRendererThisFrame = false;
    // portal views are rendered through Iris camera pipelines this frame
    private static boolean irisViewsThisFrame = false;
    // MixinGameRenderer_Portal's hook before the main LevelRenderer.render ran (require = 0)
    private static boolean mainLevelHooksSeen = false;
    private static GpuBufferSlice mainLevelProjection = null;
    private static com.mojang.blaze3d.ProjectionType mainLevelProjectionType = null;
    private static boolean afterLevelDrawFailedLogged = false;
    // a failure disables the Iris views until Iris recreates its pipelines (shader reload, pack/dimension change)
    private static boolean irisFailed = false;
    private static int irisFailedGeneration = 0;

    /**
     * Whether Iris portal views failed for the active shader pipeline generation and fell back to placeholders.
     */
    public static boolean isIrisFailed() {
        return irisFailed;
    }
    private static int lastIrisPipelineGeneration = -1;
    private static boolean irisReleasePending = false;

    /** Releases all pooled Iris camera pipelines and their paired offscreen targets. */
    private static void releaseAllIrisViewResources() {
        irisResourcesAllocated = false;
        try {
            qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface.invoker.releaseAllPortalViews();
        }
        catch (Throwable e) {
            LOGGER.error("Failed to release the Iris camera pipelines", e);
        }
    }

    private static void destroyPooledTargets() {
        for (TextureTarget target : targetPool.drainAll()) {
            target.destroyBuffers();
        }
        lastFrameTargetWidth = 0;
        lastFrameTargetHeight = 0;
    }

    private static void logShaderFallback(String reason) {
        if (!reason.equals(shaderFallbackLoggedReason)) {
            shaderFallbackLoggedReason = reason;
            LOGGER.warn("A shader pack is active and portal views cannot use it ({}): portals show a placeholder texture", reason);
        }
    }

    private static void onIrisViewFailure(Portal portal, Throwable e) {
        if (!irisFailed) {
            LOGGER.error(
                "Rendering portal view {} through an Iris camera pipeline failed; portals show a placeholder until the shader pack is reloaded",
                portal, e
            );
        }
        irisFailed = true;
        irisFailedGeneration = qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface.invoker.getPipelineGeneration();
        // views already rendered this frame still sample their targets: release at the start of the next frame
        irisReleasePending = true;
    }

    /** Called before the main LevelRenderer.render (GameRenderer.renderLevel), see MixinGameRenderer_Portal. */
    public static void onBeforeMainLevelRender() {
        mainLevelHooksSeen = true;
        mainLevelProjection = RenderSystem.getProjectionMatrixBuffer();
        mainLevelProjectionType = RenderSystem.getProjectionType();
    }

    /**
     * Called after the main LevelRenderer.render (GameRenderer.renderLevel). With a shader pack, Iris' final pass
     * has overwritten the main target at the end of LevelRenderer.render, so the panes (views or placeholders) are
     * drawn now, depth tested against the level depth that Iris leaves in the main depth texture.
     */
    public static void onAfterMainLevelRender(GameRenderer gameRenderer) {
        GpuBufferSlice levelProjection = mainLevelProjection;
        com.mojang.blaze3d.ProjectionType levelProjectionType = mainLevelProjectionType;
        mainLevelProjection = null;
        if (!shaderPackFrame || mainBatch.isEmpty() || isRenderingViews) {
            return;
        }
        GpuBufferSlice currentProjection = RenderSystem.getProjectionMatrixBuffer();
        com.mojang.blaze3d.ProjectionType currentProjectionType = RenderSystem.getProjectionType();
        try {
            if (levelProjection != null) {
                RenderSystem.setProjectionMatrix(levelProjection, levelProjectionType);
            }
            CameraRenderState cameraState = gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
            drawViews(gameRenderer.mainRenderTarget(), new Matrix4f(cameraState.viewRotationMatrix), cameraState.pos);
        }
        catch (Throwable e) {
            if (!afterLevelDrawFailedLogged) {
                afterLevelDrawFailedLogged = true;
                LOGGER.error("Failed to draw the portal panes after the level", e);
            }
        }
        finally {
            unpinPersistentViews(views);
            if (currentProjection != null) {
                RenderSystem.setProjectionMatrix(currentProjection, currentProjectionType);
            }
        }
    }

    private static void unpinPersistentViews(List<PortalView> list) {
        if (list.isEmpty()) {
            return;
        }
        qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface.Invoker iris =
            qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface.invoker;
        for (PortalView view : list) {
            if (view.persistentTarget && view.pinned) {
                view.pinned = false;
                if (view.target != null) {
                    iris.unpinPortalViewTarget(view.target);
                }
            }
        }
    }

    // portals of a world with an active shader pack: only the opaque placeholder (nether texture / end stars)
    private static void drawShaderFallback(PortalView view, RenderTarget mainTarget, Matrix4f viewRotation, Vec3 cameraPos) {
        try {
            if (view.portal instanceof qouteall.imm_ptl.core.portal.EndPortalEntity
                || (view.portal.getDestDim() == net.minecraft.world.level.Level.END
                    && !(view.portal instanceof qouteall.imm_ptl.core.portal.Mirror))) {
                if (!endPlaceholderBroken) {
                    drawEndPlaceholder(view, mainTarget, viewRotation, cameraPos, 1.0f);
                }
            }
            else if (usesLoadingPlaceholder(view.portal)
                || view.portal instanceof qouteall.imm_ptl.core.portal.nether_portal.NetherPortalEntity) {
                drawPlaceholder(view, mainTarget, viewRotation, cameraPos, 1.0f);
            }
        }
        catch (Throwable e) {
            LOGGER.error("Shader fallback placeholder failed", e);
        }
    }

    private static void drawEndPlaceholder(
        PortalView view, RenderTarget mainTarget, Matrix4f viewRotation, Vec3 cameraPos, float alpha
    ) {
        Portal portal = view.portal;
        net.minecraft.client.renderer.texture.TextureHandle sky = client().getTextureManager().getTexture(
            net.minecraft.client.renderer.blockentity.AbstractEndPortalRenderer.END_SKY_LOCATION
        );
        net.minecraft.client.renderer.texture.TextureHandle stars = client().getTextureManager().getTexture(
            net.minecraft.client.renderer.blockentity.AbstractEndPortalRenderer.END_PORTAL_LOCATION
        );

        ByteBufferBuilder byteBuffer = acquireMeshBuffer();
        try {
            BufferBuilder builder = new BufferBuilder(byteBuffer, PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION);
            portal.renderViewAreaMesh(
                portal.getOriginPos().subtract(cameraPos),
                (p0x, p0y, p0z, p1x, p1y, p1z, p2x, p2y, p2z) -> {
                    builder.addVertex((float) p0x, (float) p0y, (float) p0z);
                    builder.addVertex((float) p1x, (float) p1y, (float) p1z);
                    builder.addVertex((float) p2x, (float) p2y, (float) p2z);
                }
            );
            MeshData meshData = builder.build();
            if (meshData == null) {
                return;
            }
            try (meshData) {
                int vertexCount = meshData.drawState().vertexCount();
                GpuBuffer vertexBuffer = RenderSystem.getDevice().createBuffer(
                    () -> "Portal end placeholder mesh", GpuBuffer.USAGE_VERTEX, meshData.vertexBuffer()
                );
                buffersToClose.add(vertexBuffer);
                RenderSystem.AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.TRIANGLES);
                GpuBuffer indexBuffer = indices.getBuffer(vertexCount);
                GpuBufferSlice dynamicTransform = RenderSystem.getDynamicUniforms().writeTransform(
                    viewRotation, new Vector4f(1, 1, 1, alpha), new Vector3f(), new Matrix4f()
                );
                try (RenderPass renderPass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    () -> "Portal end placeholder", RenderPassLayouts.COLOR_DEPTH,
                    mainTarget.getColorTextureView(), Optional.empty(),
                    mainTarget.getDepthTextureView(), OptionalDouble.empty()
                )) {
                    renderPass.setPipeline(RenderSystem.getCompiledPipeline(PORTAL_END_PLACEHOLDER_PIPELINE, renderPass.activeSubpass()));
                    RenderSystem.bindDefaultUniforms(renderPass);
                    renderPass.setUniform("DynamicTransforms", dynamicTransform);
                    renderPass.setUniform("Sampler0", sky.textureView(), sky.sampler());
                    renderPass.setUniform("Sampler1", stars.textureView(), stars.sampler());
                    renderPass.setVertexBuffer(0, vertexBuffer.slice());
                    renderPass.setIndexBuffer(indexBuffer, indices.type());
                    renderPass.drawIndexed(vertexCount, 1, 0, 0, 0);
                }
            }
        }
        finally {
            byteBuffer.clear();
        }
    }

    private static final Identifier OVERLAY_TEXTURE =
        Identifier.fromNamespaceAndPath("immersive_portals", "textures/gui/portal_overlay.png");
    private static final int OVERLAY_FRAMES = 32;

    public static final RenderPipeline PORTAL_OVERLAY_PIPELINE = RenderPipeline.builder(
            net.minecraft.client.renderer.pipeline.RenderPipelines.GLOBALS_SNIPPET
        )
        .withBindGroupLayout(BindGroupLayouts.PROJECTION)
        .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
        .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
        .withLocation(Identifier.fromNamespaceAndPath("immersive_portals", "pipeline/portal_overlay"))
        .withVertexShader(Identifier.fromNamespaceAndPath("immersive_portals", "core/portal_placeholder"))
        .withFragmentShader(Identifier.fromNamespaceAndPath("immersive_portals", "core/portal_overlay"))
        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
        .withCull(false)
        .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX)
        .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
        .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
        .build();

    /**
     * The translucent animated overlay (nether portal swirl) over the pane, see {@link OverlayRendering}.
     * One quad per block, so the 16x16 frames of the vanilla portal texture strip repeat per block.
     */
    private static void drawOverlay(PortalView view, RenderTarget mainTarget, Matrix4f viewRotation, Vec3 cameraPos) {
        Portal portal = view.portal;
        if (!(portal instanceof qouteall.imm_ptl.core.portal.nether_portal.BreakablePortalEntity breakable)) {
            return;
        }
        qouteall.imm_ptl.core.portal.nether_portal.BreakablePortalEntity.OverlayInfo overlay = breakable.getActualOverlay();
        if (overlay == null || !OverlayRendering.shouldRenderOverlay(portal)) {
            return;
        }
        double width = portal.getWidth();
        double height = portal.getHeight();
        int cellsW = (int) java.lang.Math.max(1, java.lang.Math.round(width));
        int cellsH = (int) java.lang.Math.max(1, java.lang.Math.round(height));
        if (cellsW * cellsH > 1600) {
            return;
        }
        Vec3 originRel = portal.getOriginPos().subtract(cameraPos);
        Vec3 axisW = portal.getAxisW();
        Vec3 axisH = portal.getAxisH();
        double cw = width / cellsW;
        double ch = height / cellsH;
        int frame = (int) ((System.nanoTime() / 100_000_000L) % OVERLAY_FRAMES);
        float v0 = frame / (float) OVERLAY_FRAMES;
        float v1 = (frame + 1) / (float) OVERLAY_FRAMES;

        net.minecraft.client.renderer.texture.TextureHandle texture = client().getTextureManager().getTexture(OVERLAY_TEXTURE);
        if (placeholderSampler == null) {
            placeholderSampler = RenderSystem.getDevice().createSampler(
                AddressMode.REPEAT, AddressMode.REPEAT,
                FilterMode.NEAREST, FilterMode.NEAREST, 1, OptionalDouble.empty()
            );
        }

        ByteBufferBuilder byteBuffer = acquireMeshBuffer();
        try {
            BufferBuilder builder = new BufferBuilder(byteBuffer, PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
            for (int i = 0; i < cellsW; i++) {
                for (int j = 0; j < cellsH; j++) {
                    double x0 = -width / 2 + i * cw;
                    double x1 = x0 + cw;
                    double y0 = -height / 2 + j * ch;
                    double y1 = y0 + ch;
                    Vec3 a = originRel.add(axisW.scale(x0)).add(axisH.scale(y0));
                    Vec3 b = originRel.add(axisW.scale(x1)).add(axisH.scale(y0));
                    Vec3 c = originRel.add(axisW.scale(x1)).add(axisH.scale(y1));
                    Vec3 d = originRel.add(axisW.scale(x0)).add(axisH.scale(y1));
                    builder.addVertex((float) a.x, (float) a.y, (float) a.z).setUv(0, v1);
                    builder.addVertex((float) b.x, (float) b.y, (float) b.z).setUv(1, v1);
                    builder.addVertex((float) c.x, (float) c.y, (float) c.z).setUv(1, v0);
                    builder.addVertex((float) a.x, (float) a.y, (float) a.z).setUv(0, v1);
                    builder.addVertex((float) c.x, (float) c.y, (float) c.z).setUv(1, v0);
                    builder.addVertex((float) d.x, (float) d.y, (float) d.z).setUv(0, v0);
                }
            }
            MeshData meshData = builder.build();
            if (meshData == null) {
                return;
            }
            try (meshData) {
                int vertexCount = meshData.drawState().vertexCount();
                GpuBuffer vertexBuffer = RenderSystem.getDevice().createBuffer(
                    () -> "Portal overlay mesh", GpuBuffer.USAGE_VERTEX, meshData.vertexBuffer()
                );
                buffersToClose.add(vertexBuffer);
                RenderSystem.AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.TRIANGLES);
                GpuBuffer indexBuffer = indices.getBuffer(vertexCount);
                GpuBufferSlice dynamicTransform = RenderSystem.getDynamicUniforms().writeTransform(
                    viewRotation, new Vector4f(1, 1, 1, (float) overlay.opacity()), new Vector3f(), new Matrix4f()
                );
                try (RenderPass renderPass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    () -> "Portal overlay", RenderPassLayouts.COLOR_DEPTH,
                    mainTarget.getColorTextureView(), Optional.empty(),
                    mainTarget.getDepthTextureView(), OptionalDouble.empty()
                )) {
                    renderPass.setPipeline(RenderSystem.getCompiledPipeline(PORTAL_OVERLAY_PIPELINE, renderPass.activeSubpass()));
                    RenderSystem.bindDefaultUniforms(renderPass);
                    renderPass.setUniform("DynamicTransforms", dynamicTransform);
                    renderPass.setUniform("Sampler0", texture.textureView(), placeholderSampler);
                    renderPass.setVertexBuffer(0, vertexBuffer.slice());
                    renderPass.setIndexBuffer(indexBuffer, indices.type());
                    renderPass.drawIndexed(vertexCount, 1, 0, 0, 0);
                }
            }
        }
        finally {
            byteBuffer.clear();
        }
    }

    /**
     * Whether the destination of a portal can be revealed. "All sections rendered" alone is true while nothing was
     * queued yet (before the destination chunks even arrived), which revealed an empty view and made the terrain
     * pop in behind it. So the chunks around the arrival point must be loaded and sections must have been rendered.
     */
    private static boolean isDestinationReady(
        Portal portal, ClientLevel destWorld, LevelExtractor destExtractor, LevelRenderer destRenderer
    ) {
        if (!destRenderer.hasRenderedAllSections()) {
            return false;
        }
        if (destExtractor.countRenderedSections() <= 0) {
            return false;
        }
        net.minecraft.core.BlockPos arrival = net.minecraft.core.BlockPos.containing(portal.getDestPos());
        int chunkX = arrival.getX() >> 4;
        int chunkZ = arrival.getZ() >> 4;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (destWorld.getChunkSource().getChunk(
                    chunkX + dx, chunkZ + dz, net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false
                ) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    /** @return 0 when the placeholder is fully opaque, 1 when the portal view is fully visible */
    private static float updatePlaceholder(PortalView view, float deltaSeconds, boolean warmupOnly) {
        PlaceholderState state = placeholderStates.computeIfAbsent(view.portal.getUUID(), k -> new PlaceholderState());
        state.lastSeenFrame = frameCounter;
        state.lastSeenNanos = placeholderLastNanos == 0 ? System.nanoTime() : placeholderLastNanos;
        if (warmupOnly) {
            state.placeholderShownFrames++;
            state.waitedSeconds += deltaSeconds;
            state.readyFrames = 0;
            return 0.0f;
        }
        if (state.fade < 1) {
            state.placeholderShownFrames++;
            state.waitedSeconds += deltaSeconds;
            if (view.ready) {
                state.readyFrames++;
            }
            else {
                state.readyFrames = 0;
            }
            // At a one-block radius a walking player can cross before the usual minimum
            // display time. Reveal a ready destination promptly, retaining the loading guard.
            boolean proximity = IPGlobal.livePortalDistance > 0 && view.portal instanceof NetherPortalEntity;
            // Shader terrain can start another rebuild after the first complete frame.
            // Finish a started reveal instead of freezing with the purple texture halfway on.
            boolean reveal = (proximity && (view.ready || state.fade > 0))
                || (state.readyFrames >= PLACEHOLDER_READY_FRAMES
                    && state.waitedSeconds >= PLACEHOLDER_MIN_SECONDS)
                || state.waitedSeconds > PLACEHOLDER_MAX_WAIT_SECONDS;
            if (reveal) {
                state.fade = proximity
                    ? PortalViewSelection.advanceReveal(state.fade, deltaSeconds)
                    : java.lang.Math.min(1.0f, state.fade + deltaSeconds / PLACEHOLDER_FADE_SECONDS);
            }
        }
        return state.fade;
    }

    // Keep textured openings out of the live-view budgets, terrain preparation and target pools.
    private static final class ViewBatch {
        final List<PortalView> views = new ArrayList<>();
        final List<Portal> textured = new ArrayList<>();

        boolean isEmpty() {
            return views.isEmpty() && textured.isEmpty();
        }
    }

    private static final ViewBatch mainBatch = new ViewBatch();
    private static final List<PortalView> views = mainBatch.views;
    private static final List<Portal> previousLive = new ArrayList<>();
    private static final PortalViewIrisPolicy.TargetPool<TextureTarget> targetPool = new PortalViewIrisPolicy.TargetPool<>();
    private static final List<GpuBuffer> buffersToClose = new ArrayList<>();
    private static GpuSampler sampler;
    private static GpuSampler linearSampler;
    private static ByteBufferBuilder reusableMeshBuffer;

    private static ByteBufferBuilder acquireMeshBuffer() {
        if (reusableMeshBuffer == null) {
            reusableMeshBuffer = new ByteBufferBuilder(4096);
        }
        return reusableMeshBuffer;
    }

    private static RenderTarget activeTarget = null;
    private static boolean isRenderingViews = false;

    // ---- nested views: a portal seen through a portal ----
    // All views of a frame are rendered before the main level is extracted. The nested views of a destination are
    // rendered (recursively) before that destination itself, then the destination's frame graph draws their panes.

    /**
     * Pure, OpenGL/Minecraft-bootstrap-free helpers for VR camera state preservation, direct
     * {@link CameraRenderState} projection extraction, asymmetric culling frustum scaling,
     * compositing viewport normalization, and {@code reducedPortalRendering} caps.
     * Kept in a static nested class so JUnit 5 tests can exercise them without triggering
     * {@link PortalViewRenderer}'s static {@link RenderPipeline} initializers.
     */
    public static final class VrCameraPolicy {
        public static final int DEFAULT_MAX_VIEWS = 8;
        public static final int DEFAULT_MAX_VIEWS_WITH_SHADERS = PortalViewIrisPolicy.DEFAULT_MAX_VIEWS_WITH_SHADERS;
        public static final int NESTED_MAX_VIEWS_WITH_SHADERS = PortalViewIrisPolicy.NESTED_MAX_VIEWS_WITH_SHADERS;
        public static final int DEFAULT_MAX_VIEW_DEPTH = 10;
        public static final int BASE_MAX_VIEWS_PER_FRAME = 10;
        public static final int MAX_VIEWS_PER_FRAME_SCALE_PER_LAYER = 4;
        public static final int DEFAULT_MAX_VIEWS_PER_FRAME =
            DEFAULT_MAX_VIEW_DEPTH * MAX_VIEWS_PER_FRAME_SCALE_PER_LAYER;

        public static final int REDUCED_MAX_VIEWS = 2;
        public static final int REDUCED_MAX_VIEWS_WITH_SHADERS = 1;
        public static final int REDUCED_MAX_VIEW_DEPTH = 1;
        public static final int REDUCED_MAX_VIEWS_PER_FRAME = 2;

        private VrCameraPolicy() {
        }

        public static int getEffectiveMaxViews(boolean shaderPackActive, boolean reduced) {
            return getEffectiveMaxViews(shaderPackActive, reduced, false);
        }

        public static int getEffectiveMaxViews(
            boolean shaderPackActive, boolean reduced, boolean enableNestedShaderPortals
        ) {
            if (shaderPackActive) {
                return PortalViewIrisPolicy.getEffectiveMaxViewsWithShaders(reduced, enableNestedShaderPortals);
            }
            return reduced ? REDUCED_MAX_VIEWS : DEFAULT_MAX_VIEWS;
        }

        public static int getEffectiveMaxViewDepth(boolean reduced, int maxPortalLayer) {
            if (maxPortalLayer <= 0) {
                return 0;
            }
            int baseCap = reduced ? REDUCED_MAX_VIEW_DEPTH : DEFAULT_MAX_VIEW_DEPTH;
            return java.lang.Math.min(baseCap, maxPortalLayer);
        }

        public static int getEffectiveMaxViewsPerFrame(boolean reduced) {
            return reduced ? REDUCED_MAX_VIEWS_PER_FRAME : DEFAULT_MAX_VIEWS_PER_FRAME;
        }

        public static int getEffectiveMaxViewsPerFrame(boolean reduced, int maxPortalLayer) {
            if (reduced) {
                return REDUCED_MAX_VIEWS_PER_FRAME;
            }
            if (maxPortalLayer <= 0) {
                return 0;
            }
            int layer = java.lang.Math.clamp(maxPortalLayer, 0, DEFAULT_MAX_VIEW_DEPTH);
            return java.lang.Math.max(BASE_MAX_VIEWS_PER_FRAME, layer * MAX_VIEWS_PER_FRAME_SCALE_PER_LAYER);
        }

        /**
         * Deep-copies all fields of a {@link CameraRenderState} so the main eye's freshly extracted state
         * (including VR asymmetric projection, view rotation, fog, and entity bobbing fields) can be read
         * cleanly by every portal view and restored before main {@code LevelExtractor.extract(...)}.
         */
        public static void copyCameraRenderState(CameraRenderState src, CameraRenderState dst) {
            dst.blockPos = src.blockPos == null ? net.minecraft.core.BlockPos.ZERO : src.blockPos.immutable();
            dst.pos = src.pos;
            dst.xRot = src.xRot;
            dst.yRot = src.yRot;
            dst.initialized = src.initialized;
            dst.isPanoramicMode = src.isPanoramicMode;
            dst.isFrustumCaptured = src.isFrustumCaptured;
            dst.isFirstPerson = src.isFirstPerson;
            dst.smartCull = src.smartCull;
            dst.orientation.set(src.orientation);
            dst.cameraEntityPartialTicks = src.cameraEntityPartialTicks;
            if (src.cullFrustum != null) {
                dst.cullFrustum.set(src.cullFrustum);
            }
            dst.fogType = src.fogType;
            if (src.fogData != null) {
                net.minecraft.client.renderer.fog.FogData fogCopy = new net.minecraft.client.renderer.fog.FogData();
                fogCopy.environmentalStart = src.fogData.environmentalStart;
                fogCopy.renderDistanceStart = src.fogData.renderDistanceStart;
                fogCopy.environmentalEnd = src.fogData.environmentalEnd;
                fogCopy.renderDistanceEnd = src.fogData.renderDistanceEnd;
                fogCopy.skyEnd = src.fogData.skyEnd;
                fogCopy.cloudEnd = src.fogData.cloudEnd;
                if (src.fogData.color != null) {
                    fogCopy.color.set(src.fogData.color);
                }
                dst.fogData = fogCopy;
            }
            else {
                dst.fogData = null;
            }
            dst.hudFov = src.hudFov;
            dst.depthFar = src.depthFar;
            dst.projectionMatrix.set(src.projectionMatrix);
            dst.viewRotationMatrix.set(src.viewRotationMatrix);
            if (src.entityRenderState != null && dst.entityRenderState != null) {
                dst.entityRenderState.hurtTime = src.entityRenderState.hurtTime;
                dst.entityRenderState.hurtDuration = src.entityRenderState.hurtDuration;
                dst.entityRenderState.deathTime = src.entityRenderState.deathTime;
                dst.entityRenderState.isSleeping = src.entityRenderState.isSleeping;
                dst.entityRenderState.isLiving = src.entityRenderState.isLiving;
                dst.entityRenderState.isPlayer = src.entityRenderState.isPlayer;
                dst.entityRenderState.isDeadOrDying = src.entityRenderState.isDeadOrDying;
                dst.entityRenderState.doesMobEffectBlockSky = src.entityRenderState.doesMobEffectBlockSky;
                dst.entityRenderState.hurtDir = src.entityRenderState.hurtDir;
                dst.entityRenderState.backwardsInterpolatedWalkDistance =
                    src.entityRenderState.backwardsInterpolatedWalkDistance;
                dst.entityRenderState.bob = src.entityRenderState.bob;
            }
        }

        /**
         * Reads the freshly extracted main camera projection directly from {@link CameraRenderState}
         * instead of reversing {@code (P * V) * V^-1} from {@code Camera.getViewRotationProjectionMatrix()},
         * which can be stale across VR eye passes when a VR mod overrides projection per pass.
         */
        public static Matrix4f extractMainCameraProjection(CameraRenderState mainCameraState) {
            return new Matrix4f(mainCameraState.projectionMatrix);
        }

        /**
         * Builds the non-reversed culling projection for a portal view from the active camera's own
         * culling projection (preserving asymmetric VR eye frustums when active).
         * <p>
         * Scaling {@code m32} of a perspective matrix by {@code viewScale} scales both near and far planes
         * identically for symmetric and asymmetric frustums in both OpenGL ([-1, 1]) and Vulkan ([0, 1]).
         * Falls back to a safe symmetric perspective matrix only if the camera projection is missing,
         * non-finite, or singular.
         */
        public static Matrix4f buildPortalCullingProjection(
            @org.jetbrains.annotations.Nullable Matrix4fc cameraCullProjection,
            float viewScale,
            float cameraFov,
            float optionsFov,
            int viewportWidth,
            int viewportHeight,
            boolean zZeroToOne
        ) {
            if (cameraCullProjection != null && PortalFrustumGuard.isInvertibleFiniteMatrix(cameraCullProjection)) {
                Matrix4f scaled = new Matrix4f(cameraCullProjection);
                if (viewScale != 1.0f && isPerspectiveProjection(scaled)) {
                    scaled.m32(scaled.m32() * viewScale);
                }
                if (PortalFrustumGuard.isInvertibleFiniteMatrix(scaled)) {
                    return scaled;
                }
            }
            float cullFov = PortalFrustumGuard.computeSafeCullFov(cameraFov, optionsFov);
            float aspect = viewportHeight > 0 ? (float) viewportWidth / viewportHeight : 1.0f;
            return new Matrix4f().perspective(
                (float) java.lang.Math.toRadians(cullFov),
                aspect,
                0.05f * viewScale,
                1024.0f * viewScale,
                zZeroToOne
            );
        }

        private static boolean isPerspectiveProjection(Matrix4fc proj) {
            return java.lang.Math.abs(proj.m23()) > 1e-6f && java.lang.Math.abs(proj.m33()) < 1e-6f;
        }

        /**
         * Returns whether {@code Globals.ScreenSize} must be temporarily updated to match the compositing
         * target (e.g. a VR eye framebuffer whose dimensions differ from {@code windowRenderState}).
         */
        public static boolean shouldOverrideGlobalsScreenSize(
            int targetWidth, int targetHeight, int windowWidth, int windowHeight
        ) {
            return PortalFrustumGuard.isValidViewport(targetWidth, targetHeight)
                && (targetWidth != windowWidth || targetHeight != windowHeight);
        }
    }
    private static int viewDepth = 0;
    private static int viewsRenderedThisFrame = 0;
    // views of destinations (not in the main view list): their targets are recycled at the end of the frame
    private static final List<PortalView> nestedViewsOwned = new ArrayList<>();
    // the pane list the next level pass has to draw (empty for the main view: it uses the main list)
    private static final Deque<ViewBatch> drawListStack = new ArrayDeque<>();
    // true while destRenderer.render(...) is executing an Iris camera pipeline view (nested panes must draw
    // AFTER Iris' finalizeLevelRendering() final pass rather than inside ip_addPortalViewPass)
    private static boolean currentViewIsIris = false;
    private static float frameDeltaSeconds = 0;

    /** whether the frame graph of the level renderer has to draw portal panes (main view or a nested destination) */
    public static boolean shouldAddViewPass() {
        return PortalViewIrisPolicy.shouldAddLevelRendererViewPass(
            isRenderingViews,
            shaderPackFrame,
            mainLevelHooksSeen,
            !drawListStack.isEmpty(),
            currentViewIsIris
        );
    }

    // The oblique projection clips everything on the camera side of the portal plane, which would also cut the sky
    // dome above/around the camera. So the sky is drawn with the normal projection, then an extra frame pass
    // (MixinLevelRenderer_Portal) switches to the oblique one for terrain, entities, clouds, ...
    private static GpuBufferSlice pendingObliqueSlice = null;
    private static Matrix4f pendingNormalProjection = null;
    private static @org.jetbrains.annotations.Nullable Matrix4f savedModelViewBeforeViews = null;

    /**
     * Unwinds any leaked pushes on {@link RenderSystem#getModelViewStack()} after a failed portal view
     * and restores the matrix captured before portal rendering began.
     */
    public static void restoreModelViewStack(
        org.joml.Matrix4fStack stack,
        @org.jetbrains.annotations.Nullable org.joml.Matrix4fc saved
    ) {
        if (stack == null) {
            return;
        }
        stack.clear();
        if (saved != null) {
            stack.set(saved);
        }
    }

    public static GpuBufferSlice getPendingObliqueSlice() {
        return pendingObliqueSlice;
    }

    /**
     * When not null, {@code GameRenderer.mainRenderTarget()} returns this instead of the real main target.
     */
    public static RenderTarget getActiveTargetOverride() {
        return activeTarget;
    }

    public static boolean isRenderingViews() {
        return isRenderingViews;
    }

    public static void preparePortalExits(LevelRenderer renderer, SectionUpdateTracker tracker, Vec3 eye) {
        if (!views.isEmpty() && renderer == client().levelRenderer) {
            PortalTerrain.prepareExits(client(), tracker, eye, views);
        }
    }

    public static void cleanUp() {
        previousLive.clear();
        endFrame();
        cloudRendererPool.forEach(net.minecraft.client.renderer.CloudRenderer::close);
        cloudRendererPool.clear();
        cloudRenderersUsed = 0;
        fogRendererPool.forEach(FogRenderer::close);
        fogRendererPool.clear();
        fogRenderersUsed = 0;
        renderersUsed.clear();
        PortalTerrain.clear();
        cloudTextureData = null;
        lightmaps.values().forEach(net.minecraft.client.renderer.Lightmap::close);
        lightmaps.clear();
        lightmapStates.clear();
        lightmapFrame.clear();
        destroyPooledTargets();
        if (placeholderSampler != null) {
            placeholderSampler.close();
            placeholderSampler = null;
        }
        placeholderStates.clear();
        if (sampler != null) {
            sampler.close();
            sampler = null;
        }
        if (linearSampler != null) {
            linearSampler.close();
            linearSampler = null;
        }
        if (reusableMeshBuffer != null) {
            reusableMeshBuffer.close();
            reusableMeshBuffer = null;
        }
        // world change / disconnect: Iris camera pipelines and their paired targets
        releaseAllIrisViewResources();
        irisReleasePending = false;
        irisFailed = false;
        shaderPackFrame = false;
        lastShaderPackFrame = false;
        currentViewIsIris = false;
        touchedMainRendererThisFrame = false;
        shaderFallbackLoggedReason = null;
        mainLevelProjection = null;
        mainLevelProjectionType = null;
        pendingObliqueSlice = null;
        pendingNormalProjection = null;
        savedModelViewBeforeViews = null;
        lastIrisPipelineGeneration = -1;
        compiledNewIrisPipelineThisFrame = false;
        liveShaderViewsThisFrame = 0;
    }

    private static void endFrame() {
        unpinPersistentViews(views);
        for (PortalView view : views) {
            if (view.target != null && !view.persistentTarget) {
                recycleTarget(view.target);
            }
        }
        views.clear();
        mainBatch.textured.clear();
        unpinPersistentViews(nestedViewsOwned);
        for (PortalView view : nestedViewsOwned) {
            if (view.target != null && !view.persistentTarget) {
                recycleTarget(view.target);
            }
        }
        nestedViewsOwned.clear();
        for (TextureTarget disposable : targetPool.trimAndCollectDisposals(lastFrameTargetWidth, lastFrameTargetHeight)) {
            disposable.destroyBuffers();
        }
        lastFrameTargetWidth = 0;
        lastFrameTargetHeight = 0;
        for (GpuBuffer buffer : buffersToClose) {
            buffer.close();
        }
        buffersToClose.clear();
    }

    private static TextureTarget acquireTarget(int width, int height) {
        lastFrameTargetWidth = width;
        lastFrameTargetHeight = height;
        TextureTarget pooled = targetPool.acquire(width, height);
        if (pooled != null) {
            return pooled;
        }
        return new TextureTarget("Portal view", width, height, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
    }

    private static void recycleTarget(@org.jetbrains.annotations.Nullable TextureTarget target) {
        if (target != null) {
            targetPool.recycle(target, target.width, target.height);
        }
    }

    /**
     * Called at the beginning of {@code GameRenderer.extract}, when the level is going to be rendered.
     * It must run before the main level extraction because every extraction overwrites the shared
     * level render state.
     */
    public static void onBeforeExtract(GameRenderer gameRenderer, DeltaTracker deltaTracker) {
        // Re-entrant extraction during a capture must not recycle the outer view's targets.
        if (isRenderingViews) {
            return;
        }
        ensureListenersRegistered();
        previousLive.clear();
        if (IPGlobal.livePortalDistance > 0) {
            for (PortalView view : views) {
                if (view.target != null && view.portal instanceof NetherPortalEntity) {
                    previousLive.add(view.portal);
                }
            }
        }
        endFrame();
        frameCounter++;
        viewsRenderedThisFrame = 0;
        viewDepth = 0;
        compiledNewIrisPipelineThisFrame = false;
        liveShaderViewsThisFrame = 0;
        drawListStack.clear();
        long nowNanos = System.nanoTime();
        frameDeltaSeconds = placeholderLastNanos == 0
            ? 0 : java.lang.Math.min(0.1f, (nowNanos - placeholderLastNanos) / 1.0e9f);
        placeholderLastNanos = nowNanos;
        boolean reload = cloudTextureReloadPending;
        endFrameOfViewResources();
        PortalTerrain.beginFrame(client(), frameCounter, reload);
        // per-frame portal counters (RenderStates.getRenderedPortalNum() gates particle extraction in views)
        RenderStates.onFrameStart();

        qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface.Invoker iris =
            qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface.invoker;
        irisViewsThisFrame = false;
        touchedMainRendererThisFrame = false;
        {
            boolean prevShaderPackFrame = lastShaderPackFrame;
            shaderPackFrame = iris.isShaders();
            if (shaderPackFrame && client().level != null && client().player != null) {
                // On a genuine seamless dimension switch, let Euphoria Patcher swap Iris' ShaderPack and
                // release old pipelines BEFORE portal views build reverse-portal camera pipelines against the
                // outgoing dimension's pack (avoiding an immediate destroy + double shader compile in the same frame).
                qouteall.imm_ptl.core.compat.euphoria_compatibility.EuphoriaPatcherCompat
                    .syncDimensionBeforePortalViews(client().level);
                shaderPackFrame = iris.isShaders();
            }
            boolean shaderStateChanged = shaderPackFrame != prevShaderPackFrame;
            lastShaderPackFrame = shaderPackFrame;
            int currentIrisGen = iris.getPipelineGeneration();
            boolean generationChanged = PortalViewIrisPolicy.shouldReleaseTargetsForGenerationChange(
                lastIrisPipelineGeneration, currentIrisGen
            );
            lastIrisPipelineGeneration = currentIrisGen;
            try {
                if (PortalViewIrisPolicy.shouldResetViewResourcesForShaderTransition(
                    prevShaderPackFrame,
                    shaderPackFrame,
                    generationChanged,
                    irisReleasePending,
                    irisResourcesAllocated
                )) {
                    // after a failure, Iris pipeline destruction (pack switch / End swap), or shader ON <-> OFF toggle:
                    // release all Iris resources and flush pooled non-Iris targets so stale framebuffers never leak across modes
                    releaseAllIrisViewResources();
                    if (shaderStateChanged || generationChanged) {
                        destroyPooledTargets();
                        pendingObliqueSlice = null;
                        pendingNormalProjection = null;
                        mainLevelProjection = null;
                        mainLevelProjectionType = null;
                        irisFailed = false;
                        shaderFallbackLoggedReason = null;
                        qouteall.imm_ptl.core.compat.voxy_compatibility.VoxyCompat
                            .onShaderStateChanged(shaderPackFrame);
                    }
                    irisReleasePending = false;
                }
                iris.onFrameStart(frameCounter);
            }
            catch (Throwable e) {
                LOGGER.error("Failed to release Iris portal view resources", e);
            }
            if (irisFailed && iris.getPipelineGeneration() != irisFailedGeneration) {
                // Iris recreated its pipelines (shader reload, pack or dimension change): try again
                irisFailed = false;
                shaderFallbackLoggedReason = null;
            }
        }

        if (client().level == null || client().player == null) {
            return;
        }
        if (!ClientWorldLoader.getIsInitialized()) {
            try {
                ClientWorldLoader.initializeIfNeeded();
            }
            catch (Exception e) {
                return;
            }
        }
        if (IPGlobal.maxPortalLayer == 0) {
            return;
        }

        Camera camera = gameRenderer.mainCamera();
        if (!camera.isInitialized()) {
            return;
        }
        RenderTarget mainTarget = gameRenderer.mainRenderTarget();
        CameraRenderState mainCameraState = gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        if (mainTarget == null
            || mainCameraState == null
            || !PortalFrustumGuard.isValidViewport(mainTarget.width, mainTarget.height)
            || !PortalFrustumGuard.isValidCameraFov(camera.getFov())
            || !PortalFrustumGuard.isFiniteVec3(mainCameraState.pos)
            || !PortalFrustumGuard.isInvertibleFiniteMatrix(mainCameraState.viewRotationMatrix)
            || !PortalFrustumGuard.isInvertibleFiniteMatrix(mainCameraState.projectionMatrix)) {
            return;
        }

        Vec3 cameraPos = mainCameraState.pos;

        Frustum eyeFrustum = null;
        if (mainCameraState.isPanoramicMode || camera.entity() != client().player ||
            EyeFrustum.needsEyeFrustum(mainCameraState.projectionMatrix, mainCameraState.viewRotationMatrix)) {
            // The vanilla culling cache may describe the centre eye or an earlier export pass.
            Matrix4f eyeCull = VrCameraPolicy.buildPortalCullingProjection(
                ((IEPortalCamera) camera).ip_createProjectionMatrixForCulling(), 1.0f,
                camera.getFov(), client().options.fov().get().floatValue(), mainTarget.width, mainTarget.height,
                RenderSystem.getDevice().getDeviceInfo().isZZeroToOne()
            );
            EyeFrustum.includeLensShift(eyeCull, mainCameraState.projectionMatrix);
            eyeFrustum = new Frustum(mainCameraState.viewRotationMatrix, eyeCull);
            eyeFrustum.prepare(cameraPos.x, cameraPos.y, cameraPos.z);
        }
        List<Portal> portals = collectPortalsToRender(camera, cameraPos, client().level, null, eyeFrustum, mainBatch);
        if (portals.isEmpty()) {
            return;
        }

        int maxShaderViews = Integer.MAX_VALUE;
        if (shaderPackFrame) {
            // Iris keeps one pipeline per dimension whose per-frame state cannot be shared with the main view, so
            // views need their own Iris camera pipelines (compat.iris_portal_view). Without them (optional mixins
            // missing, unsupported Iris version, earlier failure) the panes show the placeholder texture.
            String reason;
            try {
                reason = irisFailed ? "an earlier Iris portal view failed" : iris.getPortalViewUnsupportedReason();
            }
            catch (Throwable e) {
                reason = "support check failed: " + e;
            }
            if (reason != null) {
                logShaderFallback(reason);
                for (Portal portal : portals) {
                    views.add(new PortalView(portal, null));
                }
                return;
            }
            irisViewsThisFrame = true;
            maxShaderViews = VrCameraPolicy.getEffectiveMaxViews(
                true, IPGlobal.reducedPortalRendering, IPGlobal.enableNestedShaderPortals
            );
            // Keep portals beyond maxShaderViews in `portals` so they are added as opaque placeholder/fallback
            // views (target == null) instead of being dropped and rendering hollow/invisible.
        }

        // Snapshot the freshly extracted main eye CameraRenderState (pos, viewRotationMatrix, projectionMatrix,
        // cullFrustum, fog, entity bobbing) before portal views overwrite the shared LevelRenderState, so each
        // portal view reads pristine eye matrices and main LevelExtractor.extract(...) receives the exact eye state.
        CameraRenderState savedMainCameraState = new CameraRenderState();
        VrCameraPolicy.copyCameraRenderState(mainCameraState, savedMainCameraState);

        Matrix4f savedMainModelView = new Matrix4f(RenderSystem.getModelViewStack());
        savedModelViewBeforeViews = savedMainModelView;
        boolean anyViewFailed = false;
        boolean viewsLoopCompleted = false;
        Runnable restoreVoxyViewport = shaderPackFrame ? VoxyCompat.preserveMainViewport() : null;
        isRenderingViews = true;
        try {
            Profiler.get().push("imm_ptl_portal_views");
            int totalLiveShaderBudget = irisViewsThisFrame
                ? PortalViewIrisPolicy.getEffectiveMaxTotalLiveShaderViews(
                    IPGlobal.reducedPortalRendering, IPGlobal.enableNestedShaderPortals
                )
                : Integer.MAX_VALUE;
            for (int portalIndex = 0; portalIndex < portals.size(); portalIndex++) {
                Portal portal = portals.get(portalIndex);
                if (irisViewsThisFrame
                    && (irisFailed
                        || PortalViewIrisPolicy.shouldUseShaderFallbackForSlot(portalIndex, maxShaderViews)
                        || liveShaderViewsThisFrame >= totalLiveShaderBudget)) {
                    // An earlier view failed OR this portal is beyond the simultaneous Iris shader view budget:
                    // keep it in `views` as an opaque placeholder/fallback pane (target == null) so it never looks hollow.
                    views.add(new PortalView(portal, null));
                    continue;
                }
                boolean hasCachedIrisPipeline = false;
                if (irisViewsThisFrame) {
                    ClientLevel destWorld = ClientWorldLoader.getOptionalWorld(portal.getDestDim());
                    hasCachedIrisPipeline = iris.hasReusablePortalViewPipeline(
                        portal.getUUID(), destWorld, frameCounter
                    );
                    PlaceholderState existingPlaceholder = placeholderStates.get(portal.getUUID());
                    int shownFrames = existingPlaceholder == null ? 0 : existingPlaceholder.placeholderShownFrames;
                    if (shouldDeferFirstIrisCompile(
                        hasLoadingPlaceholder(portal),
                        hasCachedIrisPipeline,
                        compiledNewIrisPipelineThisFrame,
                        shownFrames
                    )) {
                        PortalView deferred = new PortalView(portal, null);
                        deferred.placeholderOnly = true;
                        views.add(deferred);
                        continue;
                    }
                }
                int liveTopLevelCount = irisViewsThisFrame
                    ? java.lang.Math.min(portals.size(), maxShaderViews)
                    : 0;
                int remainingTopLevelCount = java.lang.Math.max(1, liveTopLevelCount - portalIndex);
                int subtreeLiveShaderCap = irisViewsThisFrame
                    ? PortalViewIrisPolicy.computeFairSubtreeLiveShaderCap(
                        totalLiveShaderBudget, liveShaderViewsThisFrame, remainingTopLevelCount
                    )
                    : Integer.MAX_VALUE;
                // Iris' singleton scratch state (fog, captured matrices, shadow statics) is overwritten by the
                // destination's extraction and render
                Runnable restoreIrisState = null;
                try {
                    if (irisViewsThisFrame) {
                        restoreIrisState = iris.preserveCameraState();
                    }
                    int prevViewsSize = views.size();
                    renderPortalView(
                        gameRenderer, deltaTracker, camera, savedMainCameraState, portal,
                        null, null, false, views, subtreeLiveShaderCap
                    );
                    if (irisViewsThisFrame
                        && (iris.consumeDidCompileNewPipeline()
                            || (!hasCachedIrisPipeline && views.size() > prevViewsSize))) {
                        compiledNewIrisPipelineThisFrame = true;
                    }
                }
                catch (Throwable e) {
                    anyViewFailed = true;
                    recoverFromFailedView(gameRenderer);
                    if (irisViewsThisFrame) {
                        onIrisViewFailure(portal, e);
                        views.add(new PortalView(portal, null));
                    }
                    else {
                        LOGGER.error("Failed to render portal view {}", portal, e);
                    }
                }
                finally {
                    if (restoreIrisState != null) {
                        try {
                            restoreIrisState.run();
                        }
                        catch (Throwable e) {
                            LOGGER.error("Failed to restore the Iris state after a portal view", e);
                        }
                    }
                }
            }
            Profiler.get().pop();
            viewsLoopCompleted = true;
        }
        finally {
            if (anyViewFailed || !viewsLoopCompleted) {
                restoreModelViewStack(RenderSystem.getModelViewStack(), savedMainModelView);
            }
            savedModelViewBeforeViews = null;
            isRenderingViews = false;
            if (restoreVoxyViewport != null) {
                restoreVoxyViewport.run();
            }
            currentViewIsIris = false;
            activeTarget = null;
            activeLightmap = null;
            // the main view must draw the main list, whatever happened while rendering the destinations
            drawListStack.clear();
            viewDepth = 0;
            // Restore the freshly extracted main eye CameraRenderState (and main FogRenderer state for Sodium)
            // before GameRenderer.extract continues into main LevelExtractor.extract(...).
            VrCameraPolicy.copyCameraRenderState(
                savedMainCameraState,
                gameRenderer.gameRenderState().levelRenderState.cameraRenderState
            );
            Minecraft mc = client();
            // 1. Restore main-world fog FIRST so Sodium's FogStorage.sodium$getFogParameters() holds
            //    the main dimension's cull distance before main LevelExtractor.extract(...) runs.
            if (PortalViewIrisPolicy.shouldRestoreMainFogAfterViews(
                viewsRenderedThisFrame, touchedMainRendererThisFrame, mc.level != null
            )) {
                try {
                    float worldPartialTicks = deltaTracker.getGameTimeDeltaPartialTick(false);
                    boolean shouldCreateBossFog = mc.gui.hud.getBossOverlay().shouldCreateWorldFog();
                    ((qouteall.imm_ptl.core.ducks.IEGameRendererPortal) gameRenderer).ip_getFogRenderer().setupFog(
                        camera,
                        mc.options.getEffectiveRenderDistance(),
                        deltaTracker,
                        gameRenderer.bossOverlayWorldDarkening(worldPartialTicks),
                        mc.level,
                        shouldCreateBossFog
                    );
                }
                catch (Throwable e) {
                    LOGGER.error("Failed to restore main fog state after portal views", e);
                }
            }
            // 2. Invalidate main LevelExtractor frustum cache and Sodium's async-cull graph AFTER fog
            //    and CameraRenderState are restored, so Sodium never reuses a nearby nested portal's SectionTree.
            if (PortalViewIrisPolicy.shouldRestoreMainRendererAfterViews(
                touchedMainRendererThisFrame, mc.levelExtractor != null
            )) {
                ((qouteall.imm_ptl.core.ducks.IELevelExtractorPortal) mc.levelExtractor)
                    .ip_invalidateFrustumCache();
                qouteall.imm_ptl.core.compat.sodium_compatibility.SodiumCompat
                    .invalidateTerrainGraph(mc.levelRenderer);
            }
            touchedMainRendererThisFrame = false;
        }
    }

    private static void recoverFromFailedView(GameRenderer gameRenderer) {
        activeTarget = null;
        activeLightmap = null;
        pendingObliqueSlice = null;
        restoreModelViewStack(RenderSystem.getModelViewStack(), savedModelViewBeforeViews);
        qouteall.imm_ptl.core.compat.voxy_compatibility.VoxyCompat.clearCapturedIrisViewportIfActive();
        // the failed LevelRenderer.render left vanilla's shared feature frame open, which would crash the
        // next render ("PreparedFrame already in use"): release it
        try {
            ((qouteall.imm_ptl.core.mixin.client.render.IEFeatureRenderDispatcher)
                gameRenderer.featureRenderDispatcher()).ip_getPreparedFrame().close();
        }
        catch (Throwable ignored) {
        }
    }

    /**
     * @param world  the world the portals are in (the main world, or a destination for nested views)
     * @param parent the portal whose view is being rendered (null for the main view)
     */
    private static List<Portal> collectPortalsToRender(
        Camera camera, Vec3 cameraPos, net.minecraft.world.level.Level world,
        @org.jetbrains.annotations.Nullable Portal parent, @org.jetbrains.annotations.Nullable Frustum eyeFrustum,
        ViewBatch batch
    ) {
        int maxViews = VrCameraPolicy.getEffectiveMaxViews(false, IPGlobal.reducedPortalRendering);
        PortalViewSelection<Portal> selection = new PortalViewSelection<>(
            maxViews, PortalRenderer.getRenderRange(), IPGlobal.livePortalDistance,
            portal -> portal instanceof NetherPortalEntity,
            parent == null ? previousLive : List.of(), batch.textured
        );
        double range = selection.searchRange(client().options.getEffectiveRenderDistance() * 16.0);
        qouteall.q_misc_util.my_util.Plane parentInnerClip = parent != null ? parent.getInnerClipping() : null;
        // A replay, spectator or VR camera can be far from the physical player.
        // Use the same origin for the broad search, distance checks and clipping.
        IPMcHelper.foreachNearbyPortals(world, cameraPos, (int) java.lang.Math.ceil(range), portal -> {
            if (!portal.isPortalValid()) {
                return;
            }
            if (parent != null) {
                if (portal.getOriginPos().distanceToSqr(parent.getDestPos()) < 0.25
                    && java.lang.Math.abs(portal.getNormal().dot(parent.getContentDirection())) > 0.95) {
                    // the portal on the clip plane of the parent view (its reverse): it only shows where we come from
                    return;
                }
                if (PortalRendering.isInvalidRecursionRendering(portal)) {
                    return;
                }
                if (parentInnerClip != null) {
                    net.minecraft.world.phys.AABB thinBox = portal.getThinBoundingBox();
                    if (!PortalFrustumGuard.isAabbOnContentSideOfPlane(
                        thinBox.minX, thinBox.minY, thinBox.minZ,
                        thinBox.maxX, thinBox.maxY, thinBox.maxZ,
                        parentInnerClip.pos(), parentInnerClip.normal(), 1e-3
                    )) {
                        // Wholly on the camera side of or coplanar with the parent's destination clip plane
                        // (e.g. offset/wide reverse portals or portals between virtual camera and exit plane)
                        return;
                    }
                }
            }
            if (!portal.isVisible()) {
                return;
            }
            if (!portal.isRoughlyVisibleTo(cameraPos)) {
                return;
            }
            double distance = portal.getDistanceToNearestPointInPortal(cameraPos);
            if (!Double.isFinite(distance) || distance > range) {
                return;
            }
            if (distance > 0.1) {
                Frustum frustum = camera.getCullFrustum();
                var thinBox = portal.getThinBoundingBox();
                if (frustum != null && !frustum.isVisible(thinBox) &&
                    (eyeFrustum == null || !eyeFrustum.isVisible(thinBox))) {
                    return;
                }
            }
            if (!PortalRenderer.PORTAL_RENDERING_PREDICATE.invoker().test(portal)) {
                return;
            }
            selection.offer(portal, distance);
        });
        return selection.live();
    }

    private static void renderPortalView(
        GameRenderer gameRenderer, DeltaTracker deltaTracker, Camera camera, CameraRenderState mainCameraState,
        Portal portal,
        @org.jetbrains.annotations.Nullable Matrix4f parentViewMatrix,
        @org.jetbrains.annotations.Nullable Matrix4f parentProjection, boolean parentFlipped, List<PortalView> out,
        int subtreeLiveShaderCap
    ) {
        viewDepth++;
        viewsRenderedThisFrame++;
        try {
            int before = out.size();
            renderPortalViewInner(
                gameRenderer, deltaTracker, camera, mainCameraState, portal,
                parentViewMatrix, parentProjection, parentFlipped, out, subtreeLiveShaderCap
            );
            // On approach the destination world or its renderer may not be available yet.
            if (out.size() == before && IPGlobal.livePortalDistance > 0 && portal instanceof NetherPortalEntity) {
                out.add(new PortalView(portal, null));
            }
        }
        finally {
            viewDepth--;
        }
    }

    private static void renderPortalViewInner(
        GameRenderer gameRenderer, DeltaTracker deltaTracker, Camera camera, CameraRenderState mainCameraState,
        Portal portal,
        @org.jetbrains.annotations.Nullable Matrix4f parentViewMatrix,
        @org.jetbrains.annotations.Nullable Matrix4f parentProjection, boolean parentFlipped, List<PortalView> out,
        int subtreeLiveShaderCap
    ) {
        ClientLevel destWorld = ClientWorldLoader.getOptionalWorld(portal.getDestDim());
        if (destWorld == null) {
            return;
        }
        LevelExtractor worldExtractor = ClientWorldLoader.WORLD_EXTRACTOR_MAP.get(portal.getDestDim());
        LevelRenderer worldRenderer = ClientWorldLoader.getWorldRenderer(portal.getDestDim());
        if (worldExtractor == null) {
            return;
        }

        RenderTarget mainTarget = gameRenderer.mainRenderTarget();
        if (mainTarget == null || !PortalFrustumGuard.isValidViewport(mainTarget.width, mainTarget.height)) {
            return;
        }
        // Compute target dimensions before recursing into nested children; defer Iris target acquisition
        // until after nested children finish so nested views never clobber pendingSlot / pendingNewTarget.
        final boolean irisView = irisViewsThisFrame;
        final int targetWidth = irisView
            ? PortalViewIrisPolicy.scaledDimension(mainTarget.width, IPGlobal.shaderPortalResolutionScale)
            : mainTarget.width;
        final int targetHeight = irisView
            ? PortalViewIrisPolicy.scaledDimension(mainTarget.height, IPGlobal.shaderPortalResolutionScale)
            : mainTarget.height;

        TextureTarget target = null;
        boolean targetCommitted = false;
        try {
            Vec3 cameraPos = parentViewMatrix != null ? camera.position() : mainCameraState.pos;

            // view matrix of the virtual camera: V_B = V_A * M
            // Top-level views read the freshly extracted main eye viewRotationMatrix directly from CameraRenderState;
            // nested views continue from the parent's full view matrix (preserving mirror reflection and scaling
            // which Camera.rotation cannot represent).
            Matrix4f viewA = parentViewMatrix != null
                ? new Matrix4f(parentViewMatrix)
                : new Matrix4f(mainCameraState.viewRotationMatrix);
            if (!PortalFrustumGuard.isInvertibleFiniteMatrix(viewA)) {
                return;
            }
            Matrix4f transformation = PortalRenderer.getPortalTransformation(portal);
            Matrix4f viewB = transformation == null ? new Matrix4f(viewA) : viewA.mul(transformation, new Matrix4f());
            if (!PortalFrustumGuard.isInvertibleFiniteMatrix(viewB)) {
                return;
            }

            Vec3 newCameraPos = portal.transformPoint(cameraPos);
            if (!PortalFrustumGuard.isFiniteVec3(newCameraPos)) {
                return;
            }

            // the projection of the main camera (read directly from the freshly extracted CameraRenderState,
            // which holds the undistorted projection before GameRenderer.renderLevel applies screen effects)
            Matrix4f projection;
            Matrix4f screenEffects = null;
            if (parentProjection != null) {
                // nested view: the pane is drawn into the parent's target with the parent's projection
                projection = new Matrix4f(parentProjection);
            }
            else {
                projection = VrCameraPolicy.extractMainCameraProjection(mainCameraState);
                if (!PortalFrustumGuard.isFiniteMatrix(projection)) {
                    return;
                }

                // The main view multiplies hurt tilt, view bobbing and the portal/nausea spin into its projection. The pane is
                // drawn in the main view, so the destination needs the same, or its content swims against the frame while walking.
                // (In VR, Vivecraft cancels bobHurt/bobView on GameRenderer automatically.)
                if (!irisView) {
                    projection.set(((qouteall.imm_ptl.core.ducks.IEGameRendererPortal) gameRenderer).ip_applyScreenEffects(
                        projection, mainCameraState, deltaTracker.getGameTimeDeltaPartialTick(false)
                    ));
                }
            }
            if (irisView) {
                // With shaders on, Iris moves bobbing/spin from the projection into the model-view
                // (MixinModelViewBobbing: modelView.mulLocal(bobStack)) so the pack sees a plain projection. Do the
                // same for both top-level and nested Iris views: P * (S * V_B) == (P * S) * V_B, while keeping
                // baseProjection and unrolledViewMatrix un-skewed for deeper nested children.
                screenEffects = ((qouteall.imm_ptl.core.ducks.IEGameRendererPortal) gameRenderer).ip_applyScreenEffects(
                    new Matrix4f(), mainCameraState, deltaTracker.getGameTimeDeltaPartialTick(false)
                );
            }
            if (!PortalFrustumGuard.isFiniteMatrix(projection)
                || (screenEffects != null && !PortalFrustumGuard.isInvertibleFiniteMatrix(screenEffects))) {
                return;
            }
            // the model-view the destination is rendered with
            Matrix4f renderView = screenEffects == null ? viewB : screenEffects.mul(viewB, new Matrix4f());
            // without the mirror flip: nested views continue from this
            Matrix4f baseProjection = new Matrix4f(projection);

            // A mirror (or any flipping transformation) reverses the triangle winding of the destination render, so
            // everything would be culled inside-out. Flip x in clip space to restore the winding, and flip back when the
            // view is composited (portal_view.fsh, signalled by a negative ColorModulator.r).
            boolean mirrored = viewB.determinant() < 0;
            if (mirrored) {
                projection.set(new Matrix4f().scaling(-1.0f, 1.0f, 1.0f).mul(projection));
            }

            boolean zZeroToOne = RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
            var clip = portal.getInnerClipping();
            if (portal.getPortalShape() == qouteall.imm_ptl.core.portal.shape.BoxPortalShape.FACING_OUTWARDS) {
                clip = BoxViewClip.forExterior(portal.getOtherSideState(), newCameraPos);
            }
            else if (clip != null && java.lang.Math.abs(portal.getDistanceToPlane(cameraPos)) < 0.3) {
                clip = null;
            }
            Matrix4f obliqueProjection;
            Vector4f shaderClip = null;
            if (clip == null) {
                // An oblique frustum also degenerates when the camera is on the pane.
                obliqueProjection = new Matrix4f(projection);
            }
            else {
                Vec3 normal = clip.normal();
                Vec3 point = clip.pos().subtract(newCameraPos);
                Vector3f nEye = viewB.transformDirection(
                    new Vector3f((float) normal.x, (float) normal.y, (float) normal.z)
                );
                Vector3f pEye = viewB.transformPosition(
                    new Vector3f((float) point.x, (float) point.y, (float) point.z)
                );
                float d = -nEye.dot(pEye);
                if (irisView) {
                    // Shader packs reconstruct depth from an ordinary projection. Supply the
                    // clip plane separately, transformed as a covector by the screen effects.
                    obliqueProjection = new Matrix4f(projection);
                    Vector4f renderViewPlane = new Vector4f(nEye.x, nEye.y, nEye.z, d);
                    if (screenEffects != null) {
                        new Matrix4f(screenEffects).invert().transpose().transform(renderViewPlane);
                    }
                    shaderClip = ShaderClipCoefficients.compute(projection, renderViewPlane);
                }
                else {
                    obliqueProjection = ObliqueProjection.apply(
                        projection, nEye.x, nEye.y, nEye.z, d, zZeroToOne
                    );
                }
            }
            Matrix4f normalProjection = new Matrix4f(projection);
            Vector4f viewShaderClip = shaderClip;

            // culling frustum (non-reversed projection; use the active camera's culling projection so asymmetric
            // VR frustums are respected, and scale near/far with viewB so scaling portals keep full range)
            float viewScale = java.lang.Math.clamp(
                (float) java.lang.Math.cbrt(java.lang.Math.abs(viewB.determinant())), 1e-3f, 1e3f
            );
            Matrix4f cullProjection;
            if (qouteall.imm_ptl.core.render.TransformationManager.isIsometricView) {
                cullProjection = qouteall.imm_ptl.core.render.TransformationManager.getIsometricCullingProjection();
            }
            else {
                Matrix4f cameraCullProjection = ((IEPortalCamera) camera).ip_createProjectionMatrixForCulling();
                cullProjection = VrCameraPolicy.buildPortalCullingProjection(
                    cameraCullProjection,
                    viewScale,
                    camera.getFov(),
                    client().options.fov().get().floatValue(),
                    mainTarget.width,
                    mainTarget.height,
                    zZeroToOne
                );
                EyeFrustum.includeLensShift(cullProjection, mainCameraState.projectionMatrix);
            }
            if (!PortalFrustumGuard.isValidPortalRenderMatrices(
                viewB, renderView, obliqueProjection, normalProjection, cullProjection, newCameraPos
            )) {
                return;
            }
            Frustum frustum = new Frustum(viewB, cullProjection);
            frustum.prepare(newCameraPos.x, newCameraPos.y, newCameraPos.z);

            Quaternionf rotationB = ObliqueProjection.extractCameraRotation(viewB);

            PortalTerrain terrain = irisView ? null : PortalTerrain.acquire(
                client(), destWorld, worldRenderer, worldExtractor, mainTarget, newCameraPos, frameCounter
            );
            LevelExtractor destExtractor = terrain == null ? worldExtractor : terrain.extractor;
            LevelRenderer destRenderer = terrain == null ? worldRenderer : terrain.renderer;

            // Reserve 1 live shader view slot for this parent BEFORE recursing into nested children.
            if (irisView) {
                liveShaderViewsThisFrame++;
            }

            final TextureTarget[] renderedTarget = new TextureTarget[1];
            final boolean[] deferredOut = new boolean[1];
            PortalRendering.pushPortalLayer(portal);
            try {
                PortalRendering.onBeginPortalWorldRendering();
                RenderStates.particleViews.add(destWorld.dimension(), newCameraPos);

                ClientWorldLoader.withSwitchedWorld(destWorld, () -> {
                    IEPortalCamera portalCamera = (IEPortalCamera) camera;
                    portalCamera.ip_beginPortalOverride(destWorld, newCameraPos, rotationB, frustum, viewB);
                    try {
                        renderedTarget[0] = renderLevelInto(
                            gameRenderer, deltaTracker, camera, mainCameraState, destWorld, terrain, destExtractor, destRenderer,
                            targetWidth, targetHeight, viewB, renderView, obliqueProjection, frustum, newCameraPos,
                            portal, baseProjection, mirrored, normalProjection, irisView, viewShaderClip,
                            subtreeLiveShaderCap, deferredOut
                        );
                    }
                    finally {
                        portalCamera.ip_endPortalOverride();
                        activeTarget = null;
                        activeLightmap = null;
                    }
                });

                PortalRendering.onEndPortalWorldRendering();
            }
            finally {
                PortalRendering.popPortalLayer();
            }
            target = renderedTarget[0];
            if (target == null) {
                if (irisView) {
                    liveShaderViewsThisFrame = java.lang.Math.max(0, liveShaderViewsThisFrame - 1);
                    PortalView fallback = new PortalView(portal, null);
                    if (deferredOut[0] && hasLoadingPlaceholder(portal)) {
                        fallback.placeholderOnly = true;
                    }
                    out.add(fallback);
                }
                return;
            }

            PortalView portalView = new PortalView(portal, target);
            portalView.persistentTarget = irisView;
            portalView.ready = isDestinationReady(portal, destWorld, destExtractor, destRenderer);
            // the pane samples the target by screen position: x is flipped back when this target was rendered with a
            // different flip than the target the pane is drawn into
            portalView.flipped = mirrored != parentFlipped;
            out.add(portalView);
            if (irisView) {
                // Pin every live Iris target (both top-level and nested) so DimensionPipelinePool protects it
                // until its parent view (or onAfterMainLevelRender for top-level views) finishes compositing.
                qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface.invoker.pinPortalViewTarget(target);
                portalView.pinned = true;
            }
            targetCommitted = true;

            if (DUMP_VIEWS) {
                dumpCounter++;
                if (dumpCounter % 40 == 5) {
                    LOGGER.info(
                        "Portal view debug: dest {} loadedChunks={} camPos={} sections={}",
                        portal.getDestDim().identifier(), destWorld.getChunkSource().getLoadedChunksCount(),
                        newCameraPos, destRenderer.sectionRenderDispatcher() == null ? "null dispatcher" : "ok"
                    );
                    LOGGER.info(
                        "Portal view debug 2: viewArea={} visibleSections={} compiledAllSections={} skyRenderer={} fogColor={}",
                        destRenderer.viewArea() != null, destRenderer.visibleSections().size(),
                        destRenderer.hasRenderedAllSections(), destRenderer.skyRenderer() != null,
                        lastFogColor
                    );
                }
                if (dumpCounter % 120 == 5) {
                    net.minecraft.client.Screenshot.grab(
                        client().gameDirectory, "portalview_" + dumpCounter + ".png", target, 1,
                        message -> LOGGER.info("Dumped portal view: {}", message.getString())
                    );
                }
            }
        }
        finally {
            if (!targetCommitted && !irisView && target != null) {
                recycleTarget(target);
            }
        }
    }

    private static @org.jetbrains.annotations.Nullable TextureTarget renderLevelInto(
        GameRenderer gameRenderer, DeltaTracker deltaTracker, Camera camera, CameraRenderState mainCameraState,
        ClientLevel destWorld, @org.jetbrains.annotations.Nullable PortalTerrain terrain,
        LevelExtractor destExtractor, LevelRenderer destRenderer, int targetWidth, int targetHeight,
        Matrix4f unrolledViewMatrix, Matrix4f viewMatrix, Matrix4f projectionMatrix, Frustum frustum, Vec3 cameraPos,
        Portal parentPortal, Matrix4f baseProjection, boolean flipped, Matrix4f normalProjection,
        boolean irisView, @org.jetbrains.annotations.Nullable Vector4f shaderClip, int subtreeLiveShaderCap,
        boolean[] deferredOut
    ) {
        // Nested views first: every extraction/render overwrites the shared level render state, so everything seen
        // through this destination's own portals is rendered before this destination is extracted.
        ViewBatch nestedBatch = new ViewBatch();
        List<PortalView> nested = nestedBatch.views;
        TextureTarget target = null;
        boolean targetReturned = false;
        qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface.Invoker iris =
            qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface.invoker;
        try {
            int maxViewDepth = VrCameraPolicy.getEffectiveMaxViewDepth(IPGlobal.reducedPortalRendering, IPGlobal.maxPortalLayer);
            int maxViewsPerFrame = VrCameraPolicy.getEffectiveMaxViewsPerFrame(IPGlobal.reducedPortalRendering, IPGlobal.maxPortalLayer);
            boolean atDepthCutoff = PortalViewIrisPolicy.shouldCollectCutoffPlaceholderViews(
                IPGlobal.maxPortalLayer, viewDepth, maxViewDepth
            );
            if (irisView && !IPGlobal.enableNestedShaderPortals) {
                if (PortalViewIrisPolicy.shouldCollectNestedIrisFallbackViews(irisView, viewDepth, maxViewDepth)
                    || atDepthCutoff) {
                    List<Portal> nestedPortals = collectPortalsToRender(camera, cameraPos, destWorld, parentPortal, null, nestedBatch);
                    if (!nestedPortals.isEmpty()) {
                        for (Portal nestedPortal : nestedPortals) {
                            nested.add(new PortalView(nestedPortal, null));
                        }
                    }
                }
            }
            else if (irisView) {
                int maxShaderDepth = PortalViewIrisPolicy.getEffectiveMaxShaderViewDepth(
                    IPGlobal.reducedPortalRendering, IPGlobal.maxPortalLayer, IPGlobal.enableNestedShaderPortals
                );
                if (viewDepth < maxViewDepth || atDepthCutoff) {
                    List<Portal> nestedPortals = collectPortalsToRender(camera, cameraPos, destWorld, parentPortal, null, nestedBatch);
                    if (!nestedPortals.isEmpty()) {
                        for (Portal nestedPortal : nestedPortals) {
                            if (atDepthCutoff
                                || irisFailed
                                || !PortalViewIrisPolicy.canRenderLiveNestedIrisView(
                                    true, true, viewDepth, maxShaderDepth,
                                    liveShaderViewsThisFrame, subtreeLiveShaderCap
                                )) {
                                nested.add(new PortalView(nestedPortal, null));
                                continue;
                            }
                            ClientLevel nestedDestWorld = ClientWorldLoader.getOptionalWorld(nestedPortal.getDestDim());
                            boolean hasCachedIrisPipeline = iris.hasReusablePortalViewPipeline(
                                nestedPortal.getUUID(), nestedDestWorld, frameCounter
                            );
                            PlaceholderState existingPlaceholder = placeholderStates.get(nestedPortal.getUUID());
                            int shownFrames = existingPlaceholder == null ? 0 : existingPlaceholder.placeholderShownFrames;
                            if (shouldDeferFirstIrisCompile(
                                hasLoadingPlaceholder(nestedPortal),
                                hasCachedIrisPipeline,
                                compiledNewIrisPipelineThisFrame,
                                shownFrames
                            )) {
                                PortalView deferred = new PortalView(nestedPortal, null);
                                deferred.placeholderOnly = true;
                                nested.add(deferred);
                                continue;
                            }
                            Runnable restoreIrisState = null;
                            try {
                                restoreIrisState = iris.preserveCameraState();
                                renderPortalView(
                                    gameRenderer, deltaTracker, camera, mainCameraState, nestedPortal,
                                    unrolledViewMatrix, baseProjection, flipped, nested, subtreeLiveShaderCap
                                );
                                if (iris.consumeDidCompileNewPipeline()) {
                                    compiledNewIrisPipelineThisFrame = true;
                                }
                            }
                            catch (Throwable e) {
                                recoverFromFailedView(gameRenderer);
                                onIrisViewFailure(nestedPortal, e);
                                nested.add(new PortalView(nestedPortal, null));
                            }
                            finally {
                                if (restoreIrisState != null) {
                                    try {
                                        restoreIrisState.run();
                                    }
                                    catch (Throwable e) {
                                        LOGGER.error("Failed to restore the Iris state after a nested portal view", e);
                                    }
                                }
                            }
                        }
                    }
                }
            }
            else if (viewDepth < maxViewDepth || atDepthCutoff) {
                List<Portal> nestedPortals = collectPortalsToRender(camera, cameraPos, destWorld, parentPortal, null, nestedBatch);
                if (!nestedPortals.isEmpty()) {
                    for (Portal nestedPortal : nestedPortals) {
                        if (atDepthCutoff || viewsRenderedThisFrame >= maxViewsPerFrame) {
                            nested.add(new PortalView(nestedPortal, null));
                            continue;
                        }
                        try {
                            renderPortalView(
                                gameRenderer, deltaTracker, camera, mainCameraState, nestedPortal,
                                unrolledViewMatrix, baseProjection, flipped, nested, 0
                            );
                        }
                        catch (Throwable e) {
                            LOGGER.error("Failed to render nested portal view {}", nestedPortal, e);
                            recoverFromFailedView(gameRenderer);
                        }
                    }
                }
            }
            // the nested renders overwrote these
            pendingNormalProjection = normalProjection;

            float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);

            // The occlusion graph takes its own snapshot only when scheduling an asynchronous
            // update. Extract this view once, using the same camera for the frame graph and features.
            net.minecraft.core.BlockPos immutableBlockPos = net.minecraft.core.BlockPos.containing(cameraPos);
            boolean cameraInSolidBlock = destWorld.getBlockState(immutableBlockPos).isSolidRender();
            boolean smartCull = PortalFrustumGuard.shouldEnablePortalSmartCull(
                viewDepth, PortalRendering.shouldEnableSodiumCaveCulling(), cameraInSolidBlock
            );
            net.minecraft.world.level.material.FogType fluidInCamera = camera.getFogType();
            FogRenderer fogRenderer = ((qouteall.imm_ptl.core.ducks.IEGameRendererPortal) gameRenderer).ip_getFogRenderer();
            net.minecraft.client.renderer.fog.FogData fogData = fogRenderer.setupFog(
                camera, client().options.getEffectiveRenderDistance(), deltaTracker, 0.0f, destWorld, false
            );

            CameraRenderState cameraState = gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
            camera.extractRenderState(cameraState, deltaTracker);
            // cave/occlusion culling assumes the camera is in open space. The virtual camera of a portal can be
            // inside terrain relative to the destination, which culls the terrain wrongly (sky visible through ground)
            cameraState.smartCull = smartCull;
            cameraState.pos = cameraPos;
            cameraState.blockPos = immutableBlockPos;
            cameraState.viewRotationMatrix.set(viewMatrix);
            cameraState.projectionMatrix.set(projectionMatrix);
            cameraState.cullFrustum.set(frustum);
            cameraState.fogType = fluidInCamera;
            cameraState.fogData = fogData;

            if (DUMP_VIEWS) {
                lastFogColor = cameraState.fogData.color.toString();
            }
            // the lightmap of the destination dimension: one Lightmap object per dimension, rendered once per frame
            // (the camera already has the destination's environment attributes now)
            net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> destDim = destWorld.dimension();
            net.minecraft.client.renderer.Lightmap destLightmap =
                lightmaps.computeIfAbsent(destDim, k -> new net.minecraft.client.renderer.Lightmap());
            if (lightmapFrame.getOrDefault(destDim, -1L) != frameCounter) {
                lightmapFrame.put(destDim, frameCounter);
                ((qouteall.imm_ptl.core.ducks.IEGameRendererPortal) gameRenderer).ip_renderLightmap(
                    destLightmap,
                    lightmapStates.computeIfAbsent(destDim, k -> new net.minecraft.client.renderer.state.LightmapRenderState())
                );
            }
            activeLightmap = destLightmap.getTextureView();
            iris.syncExtractorBeforeExtract(destExtractor);
            qouteall.imm_ptl.core.ducks.IELevelExtractorPortal extractorAccess =
                (qouteall.imm_ptl.core.ducks.IELevelExtractorPortal) destExtractor;
            boolean isMainRenderer = destRenderer == client().levelRenderer;
            if (isMainRenderer) {
                touchedMainRendererThisFrame = true;
            }
            extractorAccess.ip_invalidateFrustumCache();
            if (PortalViewIrisPolicy.shouldInvalidateSodiumTerrainGraph(
                isMainRenderer, renderersUsed.contains(destRenderer)
            )) {
                qouteall.imm_ptl.core.compat.sodium_compatibility.SodiumCompat
                    .invalidateTerrainGraph(destRenderer);
            }
            if (terrain == null) {
                destExtractor.extract(deltaTracker, camera, partialTick);
            }
            else {
                terrain.updates.extract(() -> destExtractor.extract(deltaTracker, camera, partialTick));
            }

            // Portal views must not consume/fire the player's spawn-chunk loading callback
            gameRenderer.gameRenderState().levelRenderState.playerCompiledSectionCallback = null;

            // the extraction may have updated the camera state
            cameraState = gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
            cameraState.viewRotationMatrix.set(viewMatrix);
            cameraState.projectionMatrix.set(projectionMatrix);
            cameraState.pos = cameraPos;
            cameraState.blockPos = immutableBlockPos;
            cameraState.cullFrustum.set(frustum);
            cameraState.fogType = fluidInCamera;
            cameraState.fogData = fogData;
            cameraState.smartCull = smartCull;
            CameraRenderState viewCameraState = cameraState;

            // vanilla decides the sky occluder elevation by the PLAYER's eye height in the destination level
            // (SkyRenderer.isBelowMinY); use the virtual camera instead
            net.minecraft.client.renderer.state.level.SkyRenderState skyState =
                gameRenderer.gameRenderState().levelRenderState.skyRenderState;
            if (skyState.hasSkyOccluder) {
                if (cameraPos.y < destWorld.getMinY()) {
                    skyState.occluderStartAngle = 15.0F;
                    skyState.occluderEndAngle = 10.0F;
                }
                else if (fluidInCamera == net.minecraft.world.level.material.FogType.WATER) {
                    skyState.occluderStartAngle = 40.0F;
                    skyState.occluderEndAngle = 20.0F;
                }
                else {
                    skyState.occluderStartAngle = -1.0F;
                    skyState.occluderEndAngle = -8.0F;
                }
            }

            // Acquire this view's target AFTER nested children have finished so nested Iris views never
            // clobber pendingSlot / pendingNewTarget or steal the parent's slot.
            if (irisView) {
                if (irisFailed) {
                    return null;
                }
                boolean parentHasCached = iris.hasReusablePortalViewPipeline(
                    parentPortal.getUUID(), destWorld, frameCounter
                );
                PlaceholderState parentPlaceholder = placeholderStates.get(parentPortal.getUUID());
                int parentShownFrames = parentPlaceholder == null ? 0 : parentPlaceholder.placeholderShownFrames;
                if (shouldDeferFirstIrisCompile(
                    hasLoadingPlaceholder(parentPortal),
                    parentHasCached,
                    compiledNewIrisPipelineThisFrame,
                    parentShownFrames
                )) {
                    deferredOut[0] = true;
                    return null;
                }
                target = iris.acquirePortalViewTarget(
                    parentPortal.getUUID(), destWorld, targetWidth, targetHeight, frameCounter
                );
                if (target == null) {
                    return null;
                }
                irisResourcesAllocated = true;
            }
            else {
                target = acquireTarget(targetWidth, targetHeight);
            }

            // render
            activeTarget = target;

            if (destRenderer == client().levelRenderer) {
                touchedMainRendererThisFrame = true;
            }
            // slot 0: normal projection (sky), slot 1: oblique projection (set by an extra frame pass after the sky)
            qouteall.imm_ptl.core.ducks.IEGameRendererPortal portalAccess =
                (qouteall.imm_ptl.core.ducks.IEGameRendererPortal) gameRenderer;
            GpuBufferSlice normalSlice = portalAccess.ip_getPortalProjectionBuffer(new Matrix4f(pendingNormalProjection), 0);
            pendingObliqueSlice = portalAccess.ip_getPortalProjectionBuffer(new Matrix4f(cameraState.projectionMatrix), 1);
            com.mojang.blaze3d.ProjectionType projectionType =
                qouteall.imm_ptl.core.render.TransformationManager.isIsometricView
                    ? com.mojang.blaze3d.ProjectionType.ORTHOGRAPHIC
                    : com.mojang.blaze3d.ProjectionType.PERSPECTIVE;
            GpuBufferSlice savedProjectionSlice = RenderSystem.getProjectionMatrixBuffer();
            com.mojang.blaze3d.ProjectionType savedProjectionType = RenderSystem.getProjectionType();
            RenderSystem.setProjectionMatrix(normalSlice, projectionType);
            // vanilla terrain.vsh positions sections relative to Globals.CameraBlockPos/CameraOffset, which still hold the
            // previous frame's MAIN camera here (written in GameRenderer.render). Not needed with Sodium, harmless with it.
            ((qouteall.imm_ptl.core.ducks.IEGameRendererPortal) gameRenderer).ip_updateGlobalSettingsForView(
                deltaTracker, cameraPos, target.width, target.height
            );

            // own fog UBO per view (see fogRendererPool). fogRenderer.setupFog above must stay on the main FogRenderer:
            // Sodium reads its fog parameters from there in LevelExtractor.extract
            FogRenderer viewFogRenderer = acquireFogRenderer();
            viewFogRenderer.updateBuffer(cameraState.fogData);
            GpuBufferSlice terrainFog = viewFogRenderer.getBuffer(FogRenderer.FogMode.WORLD);

            // Sodium draws terrain with its own captured projection (set in GameRenderer.renderLevel, i.e. the previous
            // frame's main projection at this point): make it use the oblique projection of this view too
            Matrix4f sodiumProjection = SodiumProjectionCompat.getCapturedProjection(gameRenderer);
            Matrix4f savedSodiumProjection = sodiumProjection == null ? null : new Matrix4f(sodiumProjection);
            if (sodiumProjection != null) {
                sodiumProjection.set(cameraState.projectionMatrix);
            }

            renderersUsed.add(destRenderer);

            boolean pushedNested = !irisView && !nestedBatch.isEmpty();
            if (pushedNested) {
                drawListStack.push(nestedBatch);
            }

            qouteall.imm_ptl.core.ducks.IELevelRendererPortal rendererAccess =
                (qouteall.imm_ptl.core.ducks.IELevelRendererPortal) destRenderer;
            net.minecraft.client.renderer.CloudRenderer originalClouds = rendererAccess.ip_getCloudRenderer();
            rendererAccess.ip_setCloudRenderer(acquireCloudRenderer());
            Runnable endIrisView = null;
            boolean prevCurrentViewIsIris = currentViewIsIris;
            currentViewIsIris = irisView;
            boolean irisEnded = false;
            boolean renderedSuccessfully = false;
            Matrix4f savedRenderModelView = new Matrix4f(RenderSystem.getModelViewStack());
            try {
                if (irisView) {
                    // Iris' LevelRenderer hook now gets this view's pooled camera pipeline (reused or created on first use)
                    endIrisView = iris.beginPortalView(parentPortal.getUUID(), target, frameCounter);
                    if (iris.consumeDidCompileNewPipeline()) {
                        compiledNewIrisPipelineThisFrame = true;
                    }
                    iris.setShaderClipping(shaderClip);
                }
                // Keep Minecraft's HUD, spectator and adventure checks in the destination level.
                boolean showPortalOutline = PortalRendering.shouldRenderHitResult()
                    && portalAccess.ip_shouldRenderBlockOutline();
                destRenderer.render(
                    ((qouteall.imm_ptl.core.ducks.IEGameRendererPortal) gameRenderer).ip_getResourcePool(),
                    showPortalOutline, viewCameraState,
                    terrainFog, false
                );
                renderedSuccessfully = true;
                if (irisView) {
                    // End Iris' portal pipeline BEFORE drawing nested panes so our RenderPass draws cleanly
                    // onto `target` after Iris' finalizeLevelRendering() composite/final pass (which wrote the
                    // final shaded color and preserved destination depth in `target`).
                    irisEnded = true;
                    try {
                        iris.setShaderClipping(null);
                    }
                    finally {
                        if (endIrisView != null) {
                            Runnable toRun = endIrisView;
                            endIrisView = null;
                            toRun.run();
                        }
                    }
                }
                if (PortalViewIrisPolicy.shouldDrawPostRenderIrisNestedViews(irisView, renderedSuccessfully, !nestedBatch.isEmpty())) {
                    RenderSystem.setProjectionMatrix(normalSlice, projectionType);
                    drawListStack.push(nestedBatch);
                    try {
                        drawViews(target, new Matrix4f(viewCameraState.viewRotationMatrix), viewCameraState.pos);
                    }
                    catch (Throwable e) {
                        LOGGER.error("Failed to draw nested shader panes for {}", parentPortal, e);
                    }
                    finally {
                        drawListStack.pop();
                    }
                }
            }
            finally {
                if (!renderedSuccessfully) {
                    restoreModelViewStack(RenderSystem.getModelViewStack(), savedRenderModelView);
                }
                currentViewIsIris = prevCurrentViewIsIris;
                extractorAccess.ip_invalidateFrustumCache();
                if (irisView && !irisEnded) {
                    try {
                        iris.setShaderClipping(null);
                    }
                    finally {
                        if (endIrisView != null) {
                            endIrisView.run();
                        }
                    }
                }
                if (pushedNested) {
                    drawListStack.pop();
                }
                pendingObliqueSlice = null;
                if (savedProjectionSlice != null && savedProjectionType != null) {
                    RenderSystem.setProjectionMatrix(savedProjectionSlice, savedProjectionType);
                }
                rendererAccess.ip_setCloudRenderer(originalClouds);
                if (sodiumProjection != null) {
                    sodiumProjection.set(savedSodiumProjection);
                }
            }
            targetReturned = true;
            return target;
        }
        finally {
            if (!targetReturned && !irisView && target != null) {
                recycleTarget(target);
            }
            for (PortalView v : nested) {
                if (v.target != null) {
                    if (v.persistentTarget) {
                        if (v.pinned) {
                            v.pinned = false;
                            iris.unpinPortalViewTarget(v.target);
                        }
                    }
                    else {
                        recycleTarget(v.target);
                    }
                }
                nestedViewsOwned.remove(v);
            }
            nested.clear();
        }
    }

    /**
     * Called by the frame graph of the main LevelRenderer after the main pass.
     */
    public static void drawViews(RenderTarget mainTarget, Matrix4f viewRotation, Vec3 cameraPos) {
        // nested destination: the panes of its own portals; main view: all views of the frame
        boolean mainTargetPass = drawListStack.isEmpty();
        ViewBatch batch = mainTargetPass ? mainBatch : drawListStack.peek();
        if (!batch.textured.isEmpty()) {
            try {
                drawNetherTextures(batch.textured, mainTarget, viewRotation, cameraPos, 1.0f, DISTANT_PORTAL_PIPELINE);
            }
            catch (Throwable e) {
                LOGGER.error("Failed to draw distant Nether portals", e);
            }
        }
        List<PortalView> list = batch.views;
        if (list.isEmpty()) {
            return;
        }

        if (sampler == null) {
            sampler = RenderSystem.getDevice().createSampler(
                AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                FilterMode.NEAREST, FilterMode.NEAREST, 1, OptionalDouble.empty()
            );
        }

        // portal_view.fsh computes uv = gl_FragCoord.xy / max(ScreenSize, vec2(1.0)).
        // If Globals.ScreenSize still holds desktop windowRenderState dimensions while compositing into a
        // differently sized target (such as a VR eye framebuffer), update ScreenSize to mainTarget's exact
        // dimensions for the duration of compositing and restore it cleanly in finally.
        int savedWindowWidth = 0;
        int savedWindowHeight = 0;
        boolean overrideScreenSize = false;
        Minecraft mc = client();
        if (mainTarget != null && mc.gameRenderer != null) {
            net.minecraft.client.renderer.state.WindowRenderState windowState =
                mc.gameRenderer.gameRenderState().windowRenderState;
            if (windowState != null && VrCameraPolicy.shouldOverrideGlobalsScreenSize(
                mainTarget.width, mainTarget.height, windowState.width, windowState.height
            )) {
                savedWindowWidth = windowState.width;
                savedWindowHeight = windowState.height;
                overrideScreenSize = true;
                ((qouteall.imm_ptl.core.ducks.IEGameRendererPortal) mc.gameRenderer)
                    .ip_updateGlobalSettingsScreenSize(mainTarget.width, mainTarget.height, cameraPos);
            }
        }

        float deltaSeconds = frameDeltaSeconds;
        long nowNanos = placeholderLastNanos == 0 ? System.nanoTime() : placeholderLastNanos;

        try {
            for (PortalView view : list) {
                if (view.target == null) {
                    if (view.placeholderOnly) {
                        updatePlaceholder(view, deltaSeconds, true);
                    }
                    drawShaderFallback(view, mainTarget, viewRotation, cameraPos);
                    continue;
                }
                drawView(view, mainTarget, viewRotation, cameraPos);
                drawOverlay(view, mainTarget, viewRotation, cameraPos);
                boolean netherPlaceholder = usesLoadingPlaceholder(view.portal);
                boolean endPlaceholder = view.portal instanceof qouteall.imm_ptl.core.portal.EndPortalEntity;
                boolean proximity = IPGlobal.livePortalDistance > 0 && view.portal instanceof NetherPortalEntity;
                if (!netherPlaceholder && !endPlaceholder && !proximity) {
                    continue;
                }
                float fade = netherPlaceholder || endPlaceholder ? updatePlaceholder(view, deltaSeconds, false) : 1.0f;
                if (proximity) {
                    fade = PortalViewSelection.liveOpacity(
                        IPGlobal.livePortalDistance, view.portal.getDistanceToNearestPointInPortal(cameraPos), fade
                    );
                }
                if (fade < 1) {
                    if (endPlaceholder) {
                        if (!endPlaceholderBroken) {
                            try {
                                drawEndPlaceholder(view, mainTarget, viewRotation, cameraPos, 1 - fade);
                            }
                            catch (Throwable e) {
                                // a purely cosmetic effect must never crash the game
                                endPlaceholderBroken = true;
                                LOGGER.error("End portal placeholder failed, disabled", e);
                            }
                        }
                    }
                    else {
                        drawPlaceholder(view, mainTarget, viewRotation, cameraPos, 1 - fade);
                    }
                }
            }
            placeholderStates.values().removeIf(state -> nowNanos - state.lastSeenNanos > PLACEHOLDER_STATE_EXPIRY_NANOS);
        }
        finally {
            if (overrideScreenSize && PortalFrustumGuard.isValidViewport(savedWindowWidth, savedWindowHeight)) {
                ((qouteall.imm_ptl.core.ducks.IEGameRendererPortal) mc.gameRenderer)
                    .ip_updateGlobalSettingsScreenSize(savedWindowWidth, savedWindowHeight, cameraPos);
            }
        }
    }

    private static void drawPlaceholder(
        PortalView view, RenderTarget mainTarget, Matrix4f viewRotation, Vec3 cameraPos, float alpha
    ) {
        drawNetherTextures(List.of(view.portal), mainTarget, viewRotation, cameraPos, alpha, PORTAL_PLACEHOLDER_PIPELINE);
    }

    private static void addNetherVertex(BufferBuilder builder, Vec3 origin, Vec3 axisW, Vec3 axisH,
                                        double width, double height, double x, double y, double z) {
        double rx = x - origin.x;
        double ry = y - origin.y;
        double rz = z - origin.z;
        float u = (float) (rx * axisW.x + ry * axisW.y + rz * axisW.z + width / 2);
        float v = (float) (rx * axisH.x + ry * axisH.y + rz * axisH.z + height / 2);
        builder.addVertex((float) x, (float) y, (float) z).setUv(u, 1 - v);
    }

    // All distant panes share one mesh, one upload and one draw per camera.
    private static void drawNetherTextures(
        List<Portal> portals, RenderTarget mainTarget, Matrix4f viewRotation, Vec3 cameraPos, float alpha,
        RenderPipeline pipeline
    ) {
        net.minecraft.client.renderer.texture.TextureHandle texture = client().getTextureManager().getTexture(PLACEHOLDER_TEXTURE);
        if (placeholderSampler == null) {
            placeholderSampler = RenderSystem.getDevice().createSampler(
                AddressMode.REPEAT, AddressMode.REPEAT,
                FilterMode.NEAREST, FilterMode.NEAREST, 1, OptionalDouble.empty()
            );
        }

        ByteBufferBuilder byteBuffer = acquireMeshBuffer();
        try {
            BufferBuilder builder = new BufferBuilder(byteBuffer, PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
            for (Portal portal : portals) {
                Vec3 origin = portal.getOriginPos().subtract(cameraPos);
                Vec3 w = portal.getAxisW();
                Vec3 h = portal.getAxisH();
                double width = portal.getWidth();
                double height = portal.getHeight();
                portal.renderViewAreaMesh(origin, (x0, y0, z0, x1, y1, z1, x2, y2, z2) -> {
                    addNetherVertex(builder, origin, w, h, width, height, x0, y0, z0);
                    addNetherVertex(builder, origin, w, h, width, height, x1, y1, z1);
                    addNetherVertex(builder, origin, w, h, width, height, x2, y2, z2);
                });
            }
            MeshData meshData = builder.build();
            if (meshData == null) {
                return;
            }

            try (meshData) {
                int vertexCount = meshData.drawState().vertexCount();
                GpuBuffer vertexBuffer = RenderSystem.getDevice().createBuffer(
                    () -> "Portal placeholder mesh", GpuBuffer.USAGE_VERTEX, meshData.vertexBuffer()
                );
                buffersToClose.add(vertexBuffer);

                RenderSystem.AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.TRIANGLES);
                GpuBuffer indexBuffer = indices.getBuffer(vertexCount);

                GpuBufferSlice dynamicTransform = RenderSystem.getDynamicUniforms().writeTransform(
                    viewRotation, new Vector4f(1, 1, 1, alpha), new Vector3f(), new Matrix4f()
                );

                try (RenderPass renderPass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    () -> "Portal placeholder", RenderPassLayouts.COLOR_DEPTH,
                    mainTarget.getColorTextureView(), Optional.empty(),
                    mainTarget.getDepthTextureView(), OptionalDouble.empty()
                )) {
                    renderPass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, renderPass.activeSubpass()));
                    RenderSystem.bindDefaultUniforms(renderPass);
                    renderPass.setUniform("DynamicTransforms", dynamicTransform);
                    renderPass.setUniform("Sampler0", texture.textureView(), placeholderSampler);
                    renderPass.setVertexBuffer(0, vertexBuffer.slice());
                    renderPass.setIndexBuffer(indexBuffer, indices.type());
                    renderPass.drawIndexed(vertexCount, 1, 0, 0, 0);
                }
            }
        }
        finally {
            byteBuffer.clear();
        }
    }

    /**
     * Adds the part of a view-space quad at z = -0.07 (just beyond the 0.05 near plane) that lies on the far side of
     * the portal plane, in camera-relative world coordinates. Empty when the camera faces away from the pane.
     */
    private static void addNearPlaneCover(BufferBuilder builder, Portal portal, Matrix4f viewRotation, Vec3 cameraPos) {
        double signedPlaneDistance = portal.getDistanceToPlane(cameraPos);
        double planeDistance = java.lang.Math.abs(signedPlaneDistance);
        // only when the camera is over the pane (its rays through the hole cross the plane inside the shape)
        if (planeDistance >= 0.3
            || portal.getDistanceToNearestPointInPortal(cameraPos) >= planeDistance + 0.02
        ) {
            return;
        }
        Matrix4f inverseView = viewRotation.invert(new Matrix4f());
        float z = -0.07f;
        float e = 1.0f;
        Vector3f[] quad = {
            inverseView.transformPosition(new Vector3f(-e, -e, z)),
            inverseView.transformPosition(new Vector3f(e, -e, z)),
            inverseView.transformPosition(new Vector3f(e, e, z)),
            inverseView.transformPosition(new Vector3f(-e, e, z))
        };
        // signed distance to the portal plane, positive on the camera's side (camera-relative coordinates)
        Vec3 normal = portal.getNormal();
        double side = signedPlaneDistance >= 0 ? 1 : -1;
        Vec3 originRel = portal.getOriginPos().subtract(cameraPos);
        double[] dist = new double[4];
        for (int i = 0; i < 4; i++) {
            dist[i] = side * ((quad[i].x - originRel.x) * normal.x
                + (quad[i].y - originRel.y) * normal.y
                + (quad[i].z - originRel.z) * normal.z);
        }
        // Sutherland-Hodgman: keep the far side (dist <= 0)
        List<Vector3f> kept = new ArrayList<>(6);
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            Vector3f a = quad[i];
            Vector3f b = quad[j];
            double da = dist[i];
            double db = dist[j];
            if (da <= 0) {
                kept.add(a);
            }
            if ((da <= 0) != (db <= 0)) {
                float t = (float) (da / (da - db));
                kept.add(new Vector3f(a).lerp(b, t));
            }
        }
        for (int i = 1; i + 1 < kept.size(); i++) {
            Vector3f p0 = kept.get(0);
            Vector3f p1 = kept.get(i);
            Vector3f p2 = kept.get(i + 1);
            builder.addVertex(p0.x, p0.y, p0.z);
            builder.addVertex(p1.x, p1.y, p1.z);
            builder.addVertex(p2.x, p2.y, p2.z);
        }
    }

    private static void drawView(PortalView view, RenderTarget mainTarget, Matrix4f viewRotation, Vec3 cameraPos) {
        Portal portal = view.portal;

        MeshData meshData;
        ByteBufferBuilder byteBuffer = acquireMeshBuffer();
        try {
            BufferBuilder builder = new BufferBuilder(byteBuffer, PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION);
            portal.renderViewAreaMesh(
                portal.getOriginPos().subtract(cameraPos),
                (p0x, p0y, p0z, p1x, p1y, p1z, p2x, p2y, p2z) -> {
                    builder.addVertex((float) p0x, (float) p0y, (float) p0z);
                    builder.addVertex((float) p1x, (float) p1y, (float) p1z);
                    builder.addVertex((float) p2x, (float) p2y, (float) p2z);
                }
            );
            // Right before the teleport the camera is closer to the pane than the near plane, which cuts a hole into
            // the pane (the real world behind it shows). Fill it with a quad just beyond the near plane, CLIPPED TO THE
            // FAR SIDE OF THE PORTAL PLANE: a pixel belongs to the hole exactly when its ray has already crossed the
            // plane (through the pane) before reaching the quad. An unclipped screen-wide quad also painted the view
            // when the pane is BEHIND the camera: right after a teleport the reverse portal is ~0 blocks behind the
            // player, is collected without frustum test (distance < 0.1), and its full-screen quad showed the old
            // dimension behind the portal for every frame within 0.25 of the plane ("pane skipped, no switch yet").
            if (portal.getPortalShape().isPlanar()) {
                addNearPlaneCover(builder, portal, viewRotation, cameraPos);
            }
            meshData = builder.build();
            if (meshData == null) {
                return;
            }

            GpuSampler viewSampler;
            if (view.target.width != mainTarget.width || view.target.height != mainTarget.height) {
                if (linearSampler == null) {
                    linearSampler = RenderSystem.getDevice().createSampler(
                        AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                        FilterMode.LINEAR, FilterMode.LINEAR, 1, OptionalDouble.empty()
                    );
                }
                viewSampler = linearSampler;
            }
            else {
                viewSampler = sampler;
            }

            try (meshData) {
                int vertexCount = meshData.drawState().vertexCount();
                GpuBuffer vertexBuffer = RenderSystem.getDevice().createBuffer(
                    () -> "Portal view mesh", GpuBuffer.USAGE_VERTEX, meshData.vertexBuffer()
                );
                buffersToClose.add(vertexBuffer);

                RenderSystem.AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.TRIANGLES);
                GpuBuffer indexBuffer = indices.getBuffer(vertexCount);

                GpuBufferSlice dynamicTransform = RenderSystem.getDynamicUniforms().writeTransform(
                    viewRotation, new Vector4f(view.flipped ? -1 : 1, 1, 1, 1), new Vector3f(), new Matrix4f()
                );

                try (RenderPass renderPass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    () -> "Portal view", RenderPassLayouts.COLOR_DEPTH,
                    mainTarget.getColorTextureView(), Optional.empty(),
                    mainTarget.getDepthTextureView(), OptionalDouble.empty()
                )) {
                    renderPass.setPipeline(RenderSystem.getCompiledPipeline(PORTAL_VIEW_PIPELINE, renderPass.activeSubpass()));
                    RenderSystem.bindDefaultUniforms(renderPass);
                    renderPass.setUniform("DynamicTransforms", dynamicTransform);
                    renderPass.setUniform("Sampler0", view.target.getColorTextureView(), viewSampler);
                    renderPass.setVertexBuffer(0, vertexBuffer.slice());
                    renderPass.setIndexBuffer(indexBuffer, indices.type());
                    renderPass.drawIndexed(vertexCount, 1, 0, 0, 0);
                }
            }
        }
        finally {
            byteBuffer.clear();
        }
    }
}
