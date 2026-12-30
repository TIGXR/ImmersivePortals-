package qouteall.imm_ptl.core.compat.voxy_compatibility;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.IPCGlobal;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;
import qouteall.imm_ptl.core.render.portalview.PortalViewRenderer;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Runtime helpers for Voxy compatibility (loaded only when Voxy compat mixins run).
 * Uses zero compile-time Voxy types so Immersive Portals builds and runs cleanly without Voxy.
 * <p>
 * Keeps up to {@link #MAX_WARM_RENDERERS} recently <em>visited</em> dimensions' {@code VoxyRenderSystem}
 * instances warm in an access-order LRU cache so walking back and forth through portals (e.g. Overworld
 * &#x2194; Nether) reuses the already-built Voxy renderers with 0 ms teardown/rebuild overhead, while still:
 * <ul>
 *   <li>Blocking unvisited portal-only dimensions from allocating a {@code VoxyRenderSystem} during portal
 *       view rendering or temporary world switches.</li>
 *   <li>Deferring first-time {@code VoxyRenderSystem} creation for a newly entered dimension until the
 *       first frame has rendered and Iris' active main pipeline matches that dimension (preventing the
 *       cross-dimension race where Voxy bound to the outgoing dimension's {@code IrisVoxyRenderPipelineData}
 *       or rebuilt twice in one crossing).</li>
 *   <li>Shutting down all warm renderers whenever Iris destroys its pipelines (shader toggle, pack switch,
 *       or Euphoria dimension swap), because each {@code IrisVoxyRenderPipeline} holds a 1:1 reference to
 *       an Iris pipeline's {@code IrisVoxyRenderPipelineData}.</li>
 * </ul>
 */
public final class VoxyCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger("ImmPtlVoxyCompat");

    public static final int MAX_WARM_RENDERERS = 3;

    private static volatile boolean creatingIrisViewPipeline = false;
    private static boolean forceAllowShutdown = false;
    private static final AtomicBoolean hooksRegistered = new AtomicBoolean(false);

    private static final WarmRendererCache<LevelRenderer> WARM_CACHE =
        new WarmRendererCache<>(MAX_WARM_RENDERERS);
    private static @Nullable LevelRenderer lastRenderedMainRenderer = null;
    private static @Nullable LevelRenderer lastSyncedActiveRenderer = null;
    private static int lastSyncedGeneration = -1;
    private static @Nullable LevelRenderer attemptedCreateForRenderer = null;
    private static int attemptedCreateGeneration = -1;
    private static @Nullable Boolean lastKnownShadersActive = null;

    private static boolean voxyRendererMethodsResolved = false;
    private static @Nullable MethodHandle voxyGetRenderSystemHandle = null;
    private static @Nullable MethodHandle voxyShutdownRendererHandle = null;
    private static @Nullable MethodHandle voxyCreateRendererHandle = null;

    private static boolean voxyInstanceMethodResolved = false;
    private static @Nullable MethodHandle voxyGetInstanceHandle = null;

    private static boolean voxyIrisFieldsResolved = false;
    private static @Nullable Field irisCapturedViewportField = null;
    private static @Nullable Field irisUsedViewportField = null;

    private VoxyCompat() {}

    public static void setCreatingIrisViewPipeline(boolean creating) {
        creatingIrisViewPipeline = creating;
    }

    public static boolean shouldSuppressVoxyRender() {
        ensureHooksRegistered();
        return PortalViewRenderer.isRenderingViews() || PortalRendering.isRendering()
            || ClientWorldLoader.getIsWorldSwitched();
    }

    public static boolean shouldSuppressVoxyPipelineBuild() {
        return creatingIrisViewPipeline || PortalViewRenderer.isRenderingViews()
            || PortalRendering.isRendering() || ClientWorldLoader.getIsWorldSwitched();
    }

    /**
     * Prevents unvisited secondary {@link ClientWorldLoader} {@link LevelRenderer} instances from allocating
     * a {@code VoxyRenderSystem} while rendering portal views or switching worlds temporarily. Only the
     * player's current physical dimension's {@link LevelRenderer} is allowed to create a new
     * {@code VoxyRenderSystem}; up to {@link #MAX_WARM_RENDERERS} recently visited dimensions stay warm in
     * {@link #WARM_CACHE} and older ones are evicted before creation.
     */
    public static boolean allowCreateRenderer(LevelRenderer candidate) {
        ensureHooksRegistered();

        boolean shadersActive = IrisInterface.invoker.isShaders();
        if (!shouldAllowCreateForState(
            PortalViewRenderer.isRenderingViews(),
            PortalRendering.isRendering(),
            ClientWorldLoader.getIsWorldSwitched(),
            shadersActive,
            IrisInterface.invoker.isMainPipelineReadyForCurrentDimension()
        )) {
            return false;
        }
        if (didShaderStateTransition(lastKnownShadersActive, shadersActive)) {
            shutdownAllKnownRenderers();
            clearCapturedIrisViewport();
        }
        lastKnownShadersActive = shadersActive;

        Minecraft mc = Minecraft.getInstance();
        if (ClientWorldLoader.getIsInitialized() && mc.player != null && mc.player.level() != null) {
            LevelRenderer playerRenderer =
                ClientWorldLoader.WORLD_RENDERER_MAP.get(mc.player.level().dimension());
            if (playerRenderer != null && candidate != playerRenderer) {
                return false;
            }
        }

        int currentGeneration = IrisInterface.invoker.getPipelineGeneration();
        evictOverflowOrStaleRenderers(candidate, currentGeneration);
        WARM_CACHE.touch(candidate, currentGeneration);
        return true;
    }

    /**
     * Pure guard deciding whether {@code voxy$createRenderer()} may proceed right now.
     * In addition to blocking portal views and temporary world switches, when Iris shaders are active
     * creation MUST wait until Iris' main pipeline has been prepared for the player's current physical
     * dimension: otherwise a pre-render {@code LevelExtractor.allChanged()} (e.g. stride resync on a
     * blind crossing after enabling shaders, or {@code PipelineManager.preparePipeline}'s mid-call
     * reload) binds Voxy to the previous dimension's already-bound {@code IrisVoxyRenderPipelineData},
     * throwing {@code IllegalStateException: Pipeline data already bound} (which causes Voxy to disable
     * Iris shaders, leak a {@code VoxyRenderSystem}, and deadlock on disconnect) or builds Voxy twice.
     */
    static boolean shouldAllowCreateForState(
        boolean renderingViews,
        boolean portalRendering,
        boolean worldSwitched,
        boolean shadersActive,
        boolean mainPipelineReadyForCurrentDimension
    ) {
        if (renderingViews || portalRendering || worldSwitched) {
            return false;
        }
        return !shadersActive || mainPipelineReadyForCurrentDimension;
    }

    /**
     * Called at TAIL of {@code voxy$createRenderer}: if Voxy declined to create a renderer (e.g. Voxy
     * disabled in config), drop any tentative cache entry so it does not consume a warm slot.
     */
    public static void onAfterCreateRenderer(LevelRenderer renderer) {
        ensureHooksRegistered();
        resolveVoxyRendererMethods();
        if (!hasVoxyRenderSystem(renderer)) {
            WARM_CACHE.remove(renderer);
        }
    }

    /**
     * Prevents portal view rendering or temporary world switches (e.g. a {@code LevelExtractor.allChanged()}
     * triggered during a same-dimension portal view) from tearing down the player's active
     * {@code VoxyRenderSystem}, which could not be recreated while {@link #allowCreateRenderer} blocks
     * creation during portal rendering or world switches.
     */
    public static boolean allowShutdownRenderer() {
        ensureHooksRegistered();
        return allowShutdownRenderer(
            PortalViewRenderer.isRenderingViews(),
            PortalRendering.isRendering(),
            ClientWorldLoader.getIsWorldSwitched(),
            forceAllowShutdown
        );
    }

    static boolean allowShutdownRenderer(
        boolean renderingViews,
        boolean portalRendering,
        boolean worldSwitched
    ) {
        return allowShutdownRenderer(renderingViews, portalRendering, worldSwitched, false);
    }

    static boolean allowShutdownRenderer(
        boolean renderingViews,
        boolean portalRendering,
        boolean worldSwitched,
        boolean forceAllow
    ) {
        return forceAllow || (!renderingViews && !portalRendering && !worldSwitched);
    }

    public static void onShutdownRenderer(LevelRenderer renderer) {
        ensureHooksRegistered();
        WARM_CACHE.remove(renderer);
        if (renderer == lastSyncedActiveRenderer) {
            lastSyncedActiveRenderer = null;
            lastSyncedGeneration = -1;
        }
        if (renderer == attemptedCreateForRenderer) {
            attemptedCreateForRenderer = null;
            attemptedCreateGeneration = -1;
        }
    }

    /**
     * Called at HEAD of Iris' {@code PipelineManager.destroyPipeline()} (before Iris frees its per-dimension
     * {@code IrisRenderingPipeline} render targets). Shuts down all warm {@code VoxyRenderSystem}s so none
     * retain stale {@code IrisVoxyRenderPipelineData} references and the active dimension cleanly rebuilds
     * Voxy once the new Iris pipeline is prepared.
     */
    public static void onIrisPipelinesDestroyed() {
        if (!hooksRegistered.get()) {
            return;
        }
        if (PortalViewRenderer.isRenderingViews()
            || PortalRendering.isRendering()
            || ClientWorldLoader.getIsWorldSwitched()) {
            return;
        }
        shutdownAllKnownRenderers();
        clearCapturedIrisViewport();
    }

    /**
     * Belt-and-suspenders guard invoked when {@link PortalViewRenderer} detects a mid-session
     * shader ON &harr; OFF transition. Shuts down all warm {@code VoxyRenderSystem}s immediately even
     * if Iris' {@code PipelineManager.destroyPipeline()} mixin did not fire, preventing Voxy from
     * binding destroyed Iris {@code RenderTargets} on the first vanilla frame after disabling shaders.
     */
    public static void onShaderStateChanged(boolean shadersActive) {
        if (!hooksRegistered.get()) {
            lastKnownShadersActive = shadersActive;
            return;
        }
        if (didShaderStateTransition(lastKnownShadersActive, shadersActive)
            && !PortalViewRenderer.isRenderingViews()
            && !PortalRendering.isRendering()
            && !ClientWorldLoader.getIsWorldSwitched()) {
            shutdownAllKnownRenderers();
            clearCapturedIrisViewport();
        }
        lastKnownShadersActive = shadersActive;
    }

    static boolean didShaderStateTransition(@Nullable Boolean lastKnown, boolean current) {
        return lastKnown != null && lastKnown != current;
    }

    /**
     * Called at HEAD of Voxy's {@code ClientSessionEvents.sessionEnd()} (before {@code VoxyCommon.shutdownInstance()}).
     * Guarantees every warm secondary {@code VoxyRenderSystem} releases its {@code WorldEngine} refcount before
     * {@code VoxyInstance.shutdown()} waits for all worlds to become unused.
     */
    public static void onClientSessionEnd() {
        if (!hooksRegistered.get() && !ClientWorldLoader.getIsInitialized()) {
            return;
        }
        shutdownAllKnownRenderers();
        lastKnownShadersActive = null;
    }

    private static void shutdownAllKnownRenderers() {
        resolveVoxyRendererMethods();
        if (voxyGetRenderSystemHandle != null && voxyShutdownRendererHandle != null) {
            boolean prevForce = forceAllowShutdown;
            forceAllowShutdown = true;
            try {
                for (LevelRenderer renderer : collectKnownRenderers()) {
                    if (hasVoxyRenderSystem(renderer)) {
                        invokeRendererVoid(voxyShutdownRendererHandle, renderer, "voxy$shutdownRenderer");
                    }
                }
            }
            finally {
                forceAllowShutdown = prevForce;
            }
        }
        WARM_CACHE.clear();
        lastRenderedMainRenderer = null;
        lastSyncedActiveRenderer = null;
        lastSyncedGeneration = -1;
        attemptedCreateForRenderer = null;
        attemptedCreateGeneration = -1;
    }

    /**
     * Called at {@code LevelRenderer.render} return:
     * <ul>
     *   <li>During portal views: clear Voxy's static Iris viewport state so nothing leaks to the main render.</li>
     *   <li>On main-world renders: record {@link #lastRenderedMainRenderer} and refresh LRU recency.</li>
     * </ul>
     */
    public static void onLevelRenderReturn(LevelRenderer renderer) {
        ensureHooksRegistered();
        if (PortalViewRenderer.isRenderingViews() || PortalRendering.isRendering()) {
            clearCapturedIrisViewport();
            return;
        }
        if (ClientWorldLoader.getIsWorldSwitched()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && renderer == mc.levelRenderer) {
            boolean shadersActive = IrisInterface.invoker.isShaders();
            if (didShaderStateTransition(lastKnownShadersActive, shadersActive)) {
                shutdownAllKnownRenderers();
                clearCapturedIrisViewport();
                lastKnownShadersActive = shadersActive;
                return;
            }
            lastKnownShadersActive = shadersActive;
            lastRenderedMainRenderer = renderer;
            WARM_CACHE.touchIfPresent(renderer);
        }
    }

    /**
     * Safe cleanup for failed portal view renders where {@code LevelRenderer.render} threw before
     * reaching its normal return hook. No-op if Voxy has not been active.
     */
    public static void clearCapturedIrisViewportIfActive() {
        if (!voxyIrisFieldsResolved) {
            return;
        }
        clearCapturedIrisViewport();
    }

    private static void ensureHooksRegistered() {
        if (hooksRegistered.compareAndSet(false, true)) {
            IPGlobal.POST_CLIENT_TICK_EVENT.register(VoxyCompat::syncActiveDimensionRenderer);
            IPCGlobal.CLIENT_CLEANUP_EVENT.register(VoxyCompat::onClientCleanup);
            IPCGlobal.CLIENT_EXIT_EVENT.register(VoxyCompat::onClientCleanup);
        }
    }

    private static void onClientCleanup() {
        shutdownAllKnownRenderers();
        lastKnownShadersActive = null;
    }

    /**
     * Keeps Voxy attached to the player's physical dimension across seamless portal teleports without
     * tearing down recently visited dimensions:
     * <ul>
     *   <li>If the active dimension already has a warm {@code VoxyRenderSystem} for the current Iris
     *       pipeline generation, this is a 0 ms cache hit.</li>
     *   <li>Otherwise, waits until at least one main frame has rendered in the new dimension and Iris'
     *       active pipeline matches that dimension, then evicts only overflow/stale entries and creates
     *       Voxy once.</li>
     * </ul>
     */
    private static void syncActiveDimensionRenderer() {
        Minecraft mc = Minecraft.getInstance();
        if (!ClientWorldLoader.getIsInitialized() || mc.player == null || mc.level == null) {
            return;
        }
        if (PortalViewRenderer.isRenderingViews()
            || PortalRendering.isRendering()
            || ClientWorldLoader.getIsWorldSwitched()) {
            return;
        }

        LevelRenderer activeRenderer =
            ClientWorldLoader.WORLD_RENDERER_MAP.get(mc.player.level().dimension());
        if (activeRenderer == null || activeRenderer != mc.levelRenderer) {
            return;
        }

        resolveVoxyRendererMethods();
        if (voxyGetRenderSystemHandle == null
            || voxyShutdownRendererHandle == null
            || voxyCreateRendererHandle == null) {
            return;
        }

        boolean shadersActive = IrisInterface.invoker.isShaders();
        if (didShaderStateTransition(lastKnownShadersActive, shadersActive)) {
            shutdownAllKnownRenderers();
            clearCapturedIrisViewport();
        }
        lastKnownShadersActive = shadersActive;

        int currentGeneration = IrisInterface.invoker.getPipelineGeneration();
        boolean hasSystem = hasVoxyRenderSystem(activeRenderer);

        if (hasSystem) {
            Integer recordedGen = WARM_CACHE.getGeneration(activeRenderer);
            if (recordedGen != null && recordedGen != currentGeneration) {
                // Stale renderer from a previous Iris pipeline generation: shut it down now and wait for
                // the new dimension's Iris pipeline before recreating.
                invokeRendererVoid(voxyShutdownRendererHandle, activeRenderer, "voxy$shutdownRenderer");
                WARM_CACHE.remove(activeRenderer);
                lastSyncedActiveRenderer = null;
                lastSyncedGeneration = -1;
                hasSystem = false;
            }
            else {
                // Steady-state warm hit: avoid per-tick map/list allocations and reflection scans when the
                // active renderer and Iris pipeline generation have not changed since the last sync.
                if (activeRenderer != lastSyncedActiveRenderer || currentGeneration != lastSyncedGeneration) {
                    WARM_CACHE.touch(activeRenderer, currentGeneration);
                    evictOverflowOrStaleRenderers(activeRenderer, currentGeneration);
                    lastSyncedActiveRenderer = activeRenderer;
                    lastSyncedGeneration = currentGeneration;
                }
                if (attemptedCreateForRenderer != activeRenderer) {
                    attemptedCreateForRenderer = null;
                    attemptedCreateGeneration = -1;
                }
                return;
            }
        }

        if (!isVoxySessionActive()) {
            return;
        }

        boolean mainFrameRendered = lastRenderedMainRenderer == activeRenderer;
        boolean irisReady = IrisInterface.invoker.isMainPipelineReadyForCurrentDimension();
        boolean alreadyAttempted =
            attemptedCreateForRenderer == activeRenderer && attemptedCreateGeneration == currentGeneration;

        if (!shouldCreateForActiveRenderer(hasSystem, mainFrameRendered, irisReady, alreadyAttempted)) {
            return;
        }

        attemptedCreateForRenderer = activeRenderer;
        attemptedCreateGeneration = currentGeneration;
        evictOverflowOrStaleRenderers(activeRenderer, currentGeneration);
        invokeRendererVoid(voxyCreateRendererHandle, activeRenderer, "voxy$createRenderer");
    }

    static boolean shouldCreateForActiveRenderer(
        boolean hasSystem,
        boolean mainFrameRendered,
        boolean irisPipelineReady,
        boolean alreadyAttemptedForGeneration
    ) {
        return !hasSystem && mainFrameRendered && irisPipelineReady && !alreadyAttemptedForGeneration;
    }

    private static void evictOverflowOrStaleRenderers(LevelRenderer activeRenderer, int currentGeneration) {
        resolveVoxyRendererMethods();
        if (voxyGetRenderSystemHandle == null || voxyShutdownRendererHandle == null) {
            return;
        }
        WARM_CACHE.evictForActive(
            activeRenderer,
            collectKnownRenderers(),
            currentGeneration,
            VoxyCompat::hasVoxyRenderSystem,
            lr -> invokeRendererVoid(voxyShutdownRendererHandle, lr, "voxy$shutdownRenderer")
        );
    }

    private static List<LevelRenderer> collectKnownRenderers() {
        Set<LevelRenderer> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        List<LevelRenderer> all = new ArrayList<>();
        for (LevelRenderer lr : WARM_CACHE.snapshotKeys()) {
            if (lr != null && seen.add(lr)) {
                all.add(lr);
            }
        }
        for (LevelRenderer lr : ClientWorldLoader.WORLD_RENDERER_MAP.values()) {
            if (lr != null && seen.add(lr)) {
                all.add(lr);
            }
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.levelRenderer != null && seen.add(mc.levelRenderer)) {
            all.add(mc.levelRenderer);
        }
        return all;
    }

    /**
     * Pure access-order LRU tracker for visited dimensions' {@code VoxyRenderSystem}s (unit-testable
     * without Minecraft/Voxy classes).
     * <p>
     * Generations are stored in a separate map so querying a renderer's generation during eviction
     * never disturbs the access-order {@link LinkedHashMap} LRU ordering.
     */
    static final class WarmRendererCache<T> {
        private final int maxWarm;
        private final LinkedHashMap<T, Boolean> lru = new LinkedHashMap<>(8, 0.75f, true);
        private final Map<T, Integer> generations = new java.util.HashMap<>();

        WarmRendererCache(int maxWarm) {
            this.maxWarm = Math.max(1, maxWarm);
        }

        void touch(T renderer, int generation) {
            lru.put(renderer, Boolean.TRUE);
            generations.put(renderer, generation);
        }

        void touchIfPresent(T renderer) {
            if (lru.containsKey(renderer)) {
                lru.get(renderer);
            }
        }

        @Nullable
        Integer getGeneration(T renderer) {
            return generations.get(renderer);
        }

        void remove(T renderer) {
            lru.remove(renderer);
            generations.remove(renderer);
        }

        void clear() {
            lru.clear();
            generations.clear();
        }

        int size() {
            return lru.size();
        }

        List<T> snapshotKeys() {
            return new ArrayList<>(lru.keySet());
        }

        /**
         * Prepares the cache for {@code active} to hold a {@code VoxyRenderSystem} at {@code currentGeneration}:
         * <ol>
         *   <li>Prunes cache entries that no longer have a live system.</li>
         *   <li>Shuts down any inactive renderer that holds a live system outside the cache (unvisited)
         *       or with a stale Iris pipeline generation.</li>
         *   <li>Evicts the least-recently-used inactive warm renderer(s) until at most {@code maxWarm - 1}
         *       inactive renderers remain warm (leaving room for {@code active}).</li>
         * </ol>
         */
        void evictForActive(
            T active,
            Iterable<T> allRenderers,
            int currentGeneration,
            Predicate<T> hasSystem,
            Consumer<T> shutdown
        ) {
            // Drop any dead cache entries first so LRU size reflects actual live systems
            Iterator<T> pruneIt = lru.keySet().iterator();
            while (pruneIt.hasNext()) {
                T key = pruneIt.next();
                if (key != active && !hasSystem.test(key)) {
                    pruneIt.remove();
                    generations.remove(key);
                }
            }

            // Shut down any inactive renderer that is either unvisited (not in cache) or stale-generation
            for (T lr : allRenderers) {
                if (lr == active || !hasSystem.test(lr)) {
                    continue;
                }
                Integer recordedGen = generations.get(lr);
                if (recordedGen == null || recordedGen != currentGeneration) {
                    lru.remove(lr);
                    generations.remove(lr);
                    shutdown.accept(lr);
                }
            }

            // Count remaining live inactive warm renderers in LRU->MRU order; keep at most (maxWarm - 1)
            List<T> inactiveLru = new ArrayList<>();
            for (T lr : lru.keySet()) {
                if (lr != active && hasSystem.test(lr)) {
                    inactiveLru.add(lr);
                }
            }

            int allowedInactive = maxWarm - 1;
            int excess = inactiveLru.size() - allowedInactive;
            for (int i = 0; i < excess; i++) {
                T victim = inactiveLru.get(i);
                lru.remove(victim);
                generations.remove(victim);
                shutdown.accept(victim);
            }
        }
    }

    private static void resolveVoxyRendererMethods() {
        if (voxyRendererMethodsResolved) {
            return;
        }
        voxyRendererMethodsResolved = true;
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            voxyGetRenderSystemHandle = lookup.unreflect(LevelRenderer.class.getMethod("voxy$getRenderSystem"))
                .asType(MethodType.methodType(Object.class, LevelRenderer.class));
            voxyShutdownRendererHandle = lookup.unreflect(LevelRenderer.class.getMethod("voxy$shutdownRenderer"))
                .asType(MethodType.methodType(void.class, LevelRenderer.class));
            voxyCreateRendererHandle = lookup.unreflect(LevelRenderer.class.getMethod("voxy$createRenderer"))
                .asType(MethodType.methodType(void.class, LevelRenderer.class));
        }
        catch (Throwable t) {
            LOGGER.warn("Could not resolve Voxy IVoxyRenderSystemHolder methods on LevelRenderer", t);
            voxyGetRenderSystemHandle = null;
            voxyShutdownRendererHandle = null;
            voxyCreateRendererHandle = null;
        }
    }

    private static boolean isVoxySessionActive() {
        if (!voxyInstanceMethodResolved) {
            voxyInstanceMethodResolved = true;
            try {
                Class<?> voxyCommon = Class.forName("me.cortex.voxy.commonImpl.VoxyCommon");
                voxyGetInstanceHandle = MethodHandles.publicLookup()
                    .unreflect(voxyCommon.getMethod("getInstance"))
                    .asType(MethodType.methodType(Object.class));
            }
            catch (Throwable t) {
                LOGGER.debug("VoxyCommon.getInstance() unavailable: {}", t.toString());
                voxyGetInstanceHandle = null;
            }
        }
        if (voxyGetInstanceHandle == null) {
            // Fail open on unexpected Voxy versions so creation is never permanently blocked.
            return true;
        }
        try {
            return voxyGetInstanceHandle.invokeExact() != null;
        }
        catch (Throwable t) {
            LOGGER.debug("Failed to query VoxyCommon.getInstance(): {}", t.toString());
            return true;
        }
    }

    private static boolean hasVoxyRenderSystem(LevelRenderer renderer) {
        if (voxyGetRenderSystemHandle == null) {
            return false;
        }
        try {
            return voxyGetRenderSystemHandle.invokeExact(renderer) != null;
        }
        catch (Throwable t) {
            LOGGER.warn("Failed to query voxy$getRenderSystem()", t);
            return false;
        }
    }

    private static void invokeRendererVoid(MethodHandle handle, LevelRenderer renderer, String name) {
        try {
            handle.invokeExact(renderer);
        }
        catch (Throwable t) {
            LOGGER.warn("Failed to invoke {} on LevelRenderer", name, t);
        }
    }

    private static void resolveIrisViewportFields() {
        if (!voxyIrisFieldsResolved) {
            voxyIrisFieldsResolved = true;
            try {
                Class<?> irisUtil = Class.forName("me.cortex.voxy.client.core.util.IrisUtil");
                irisCapturedViewportField = irisUtil.getField("CAPTURED_VIEWPORT_PARAMETERS");
                irisUsedViewportField = irisUtil.getField("USED_IRIS_VIEWPORT");
            }
            catch (Throwable t) {
                LOGGER.debug("Voxy IrisUtil fields unavailable: {}", t.toString());
                irisCapturedViewportField = null;
                irisUsedViewportField = null;
            }
        }
    }

    // Iris captures this data in static fields. A nested or distant camera must neither
    // consume the main pass's capture nor leave its own camera in those fields on return.
    public static @Nullable Runnable preserveMainViewport() {
        if (!hooksRegistered.get()) {
            return null;
        }
        resolveIrisViewportFields();
        if (irisCapturedViewportField == null || irisUsedViewportField == null) {
            return null;
        }
        return preserveViewport(
            irisCapturedViewportField, irisUsedViewportField, () -> IrisInterface.invoker.getPipelineGeneration()
        );
    }

    static @Nullable Runnable preserveViewport(
        Field viewport, Field usedFlag, java.util.function.IntSupplier pipelineGeneration
    ) {
        try {
            Object capture = viewport.get(null);
            boolean used = usedFlag.getBoolean(null);
            int generation = pipelineGeneration.getAsInt();
            if (capture != null || used) {
                viewport.set(null, null);
                usedFlag.setBoolean(null, false);
            }
            return () -> {
                try {
                    boolean samePipeline = generation == pipelineGeneration.getAsInt();
                    viewport.set(null, samePipeline ? capture : null);
                    usedFlag.setBoolean(null, samePipeline && used);
                }
                catch (ReflectiveOperationException | RuntimeException ex) {
                    LOGGER.debug("Failed to restore the Voxy main viewport", ex);
                }
            };
        }
        catch (ReflectiveOperationException | RuntimeException ex) {
            LOGGER.debug("Failed to read the Voxy main viewport", ex);
            return null;
        }
    }

    private static void clearCapturedIrisViewport() {
        resolveIrisViewportFields();
        try {
            if (irisCapturedViewportField != null) {
                irisCapturedViewportField.set(null, null);
            }
            if (irisUsedViewportField != null) {
                irisUsedViewportField.setBoolean(null, false);
            }
        }
        catch (Throwable t) {
            LOGGER.debug("Failed to reset Voxy IrisUtil viewport state: {}", t.toString());
        }
    }
}
