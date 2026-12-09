package qouteall.imm_ptl.core.render.portalview;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Pure lifecycle policy constants and helpers shared by {@link PortalViewRenderer} and
 * {@code IrisViewPipelines} (no Iris or Minecraft/Blaze3D static initialization so it can be
 * loaded and unit-tested directly without Iris or an OpenGL context).
 */
public final class PortalViewIrisPolicy {
    /**
     * Maximum number of simultaneously cached Iris portal-view camera pipelines across all dimensions.
     * Sized to keep 1 warm pipeline for every vanilla dimension (Overworld, Nether, End) plus headroom
     * for simultaneous multi-portal views and modded dimensions without thrashing.
     */
    public static final int MAX_CACHED_PIPELINES = 10;

    /**
     * Idle timeout before <em>extra</em> simultaneous-view pipelines for a dimension (beyond the 1
     * session-warm pipeline retained per dimension) are released.
     */
    public static final long IDLE_EXPIRY_NANOS = TimeUnit.SECONDS.toNanos(90);

    public static final int FIRST_COMPILE_WARMUP_FRAMES = 2;

    public static final int MIN_SHADER_RESOLUTION_SCALE = 25;
    public static final int MAX_SHADER_RESOLUTION_SCALE = 100;

    /** Maximum pooled non-Iris portal TextureTargets retained across frames. */
    public static final int MAX_POOLED_TARGETS = 12;

    /** Default top-level live Iris shader views per frame (when nested shader portals are OFF). */
    public static final int DEFAULT_MAX_VIEWS_WITH_SHADERS = 2;

    /** Top-level live Iris shader views per frame when {@code enableNestedShaderPortals} is enabled. */
    public static final int NESTED_MAX_VIEWS_WITH_SHADERS = 4;

    /** Maximum live recursion depth when {@code enableNestedShaderPortals} is enabled. */
    public static final int MAX_NESTED_SHADER_DEPTH = 10;

    /** Maximum total live Iris shader views per frame when {@code enableNestedShaderPortals} is enabled. */
    public static final int MAX_LIVE_SHADER_VIEWS_WITH_NESTING = 10;

    private PortalViewIrisPolicy() {}

    public static boolean isIdleExpired(long lastUsedNanos, long nowNanos, long timeoutNanos) {
        return nowNanos - lastUsedNanos > timeoutNanos;
    }

    /**
     * Computes a scaled portal render target width or height from the main framebuffer size and the
     * configured percentage ({@code 25..100}). Returns {@code fullSize} unchanged at {@code 100%}.
     */
    public static int scaledDimension(int fullSize, int scalePercent) {
        int clamped = Math.clamp(scalePercent, MIN_SHADER_RESOLUTION_SCALE, MAX_SHADER_RESOLUTION_SCALE);
        if (clamped >= MAX_SHADER_RESOLUTION_SCALE) {
            return Math.max(1, fullSize);
        }
        return Math.max(1, Math.round(fullSize * (clamped / 100.0f)));
    }

    /**
     * Whether persistent portal-view Iris resources should be released because Iris destroyed its
     * pipelines since the last frame (e.g. shader reload, pack change, or Euphoria dimension swap).
     */
    public static boolean shouldReleaseTargetsForGenerationChange(int lastSeenGeneration, int currentGeneration) {
        return lastSeenGeneration >= 0 && currentGeneration != lastSeenGeneration;
    }

    /**
     * Whether portal view resources (Iris camera pipelines and/or pooled offscreen render targets)
     * must be flushed before rendering this frame. Covers mid-session shader ON &harr; OFF toggles
     * even when Iris' pipeline generation counter did not advance (e.g. optional Iris mixins inactive).
     */
    public static boolean shouldResetViewResourcesForShaderTransition(
        boolean prevShaderPackFrame,
        boolean currentShaderPackFrame,
        boolean generationChanged,
        boolean releasePending,
        boolean irisResourcesAllocated
    ) {
        return prevShaderPackFrame != currentShaderPackFrame
            || generationChanged
            || releasePending
            || (!currentShaderPackFrame && irisResourcesAllocated);
    }

    /**
     * Whether the main {@code LevelRenderer}/{@code LevelExtractor} camera &amp; frustum state must be
     * explicitly invalidated and restored after portal views finish because at least one view (such as
     * a same-dimension portal or nested depth-2 view back into the player's dimension) rendered using
     * {@code client.levelRenderer}.
     */
    public static boolean shouldRestoreMainRendererAfterViews(
        boolean touchedMainRenderer,
        boolean hasMainRenderer
    ) {
        return touchedMainRenderer && hasMainRenderer;
    }

    /**
     * Whether Sodium's {@code RenderSectionManager} async-cull tree cache must be drained and cleared
     * before calling {@code LevelRenderer.update(camera)}. Required whenever a {@code LevelRenderer}
     * is shared across distinct cameras in the same frame (either {@code mc.levelRenderer} rendered
     * by a same-dimension/nested-return portal, or a secondary {@code LevelRenderer} already used by
     * an earlier portal view this frame), while avoiding extra work on single-portal secondary worlds.
     */
    public static boolean shouldInvalidateSodiumTerrainGraph(
        boolean isMainRenderer,
        boolean rendererAlreadyUsedThisFrame
    ) {
        return isMainRenderer || rendererAlreadyUsedThisFrame;
    }

    /**
     * Whether main-world fog must be restored before restoring main {@code LevelRenderer} culling so
     * Sodium's {@code FogStorage.sodium$getFogParameters()} holds the main world's cull distance
     * when {@code mc.levelRenderer.update(camera)} runs.
     */
    public static boolean shouldRestoreMainFogAfterViews(
        int viewsRenderedThisFrame,
        boolean touchedMainRenderer,
        boolean hasMainLevel
    ) {
        return hasMainLevel && (viewsRenderedThisFrame > 0 || touchedMainRenderer);
    }

    /**
     * Immutable partition of visible portals (already sorted nearest-first) under an active Iris
     * shader pack: portals within {@code maxLiveShaderViews} render live through Iris camera
     * pipelines while every remaining visible portal stays in the frame's view list as an opaque
     * placeholder/fallback pane ({@code target == null}) instead of being dropped and appearing hollow.
     */
    public record ShaderViewPlan<T>(List<T> livePortals, List<T> fallbackPortals) {
    }

    /**
     * Returns {@code true} when the portal at 0-based index {@code portalIndex} (in nearest-first
     * order) exceeds the live Iris shader view budget and must render as an opaque placeholder pane
     * ({@code target == null}) rather than a live Iris camera pipeline view.
     */
    public static boolean shouldUseShaderFallbackForSlot(int portalIndex, int maxLiveShaderViews) {
        return portalIndex >= Math.max(0, maxLiveShaderViews);
    }

    /**
     * Splits {@code visiblePortals} (nearest-first) into live Iris shader views and opaque fallback
     * panes without dropping any visible portal.
     */
    public static <T> ShaderViewPlan<T> planShaderViews(List<T> visiblePortals, int maxLiveShaderViews) {
        if (visiblePortals == null || visiblePortals.isEmpty()) {
            return new ShaderViewPlan<>(List.of(), List.of());
        }
        int liveCount = Math.clamp(maxLiveShaderViews, 0, visiblePortals.size());
        List<T> live = liveCount == 0 ? List.of() : List.copyOf(visiblePortals.subList(0, liveCount));
        List<T> fallback = liveCount == visiblePortals.size()
            ? List.of()
            : List.copyOf(visiblePortals.subList(liveCount, visiblePortals.size()));
        return new ShaderViewPlan<>(live, fallback);
    }

    /**
     * Whether an Iris camera-pipeline destination render pass should collect visible nested portals
     * as zero-VRAM placeholder/fallback panes ({@code target == null}) instead of skipping them and
     * leaving portal-inside-portal frames empty/hollow.
     */
    public static boolean shouldCollectNestedIrisFallbackViews(
        boolean irisView,
        int viewDepth,
        int maxViewDepth
    ) {
        return irisView && viewDepth < maxViewDepth;
    }

    /**
     * Whether visible portals inside a destination view at the recursion depth cutoff
     * ({@code viewDepth >= maxViewDepth}) should still be collected as zero-VRAM opaque placeholder
     * panes ({@code target == null}) instead of leaving their obsidian frames hollow.
     * Applies to both shaders-ON and shaders-OFF rendering whenever {@code maxPortalLayer > 0}.
     */
    public static boolean shouldCollectCutoffPlaceholderViews(
        int maxPortalLayer,
        int viewDepth,
        int maxViewDepth
    ) {
        return maxPortalLayer > 0 && viewDepth >= maxViewDepth;
    }

    public static int getEffectiveMaxShaderViewDepth(
        boolean reduced,
        int maxPortalLayer,
        boolean enableNestedShaderPortals
    ) {
        if (maxPortalLayer <= 0) {
            return 0;
        }
        int cap = (reduced || !enableNestedShaderPortals) ? 1 : MAX_NESTED_SHADER_DEPTH;
        return Math.min(cap, maxPortalLayer);
    }

    public static int getEffectiveMaxViewsWithShaders(boolean reduced) {
        return getEffectiveMaxViewsWithShaders(reduced, false);
    }

    public static int getEffectiveMaxViewsWithShaders(
        boolean reduced,
        boolean enableNestedShaderPortals
    ) {
        if (reduced) {
            return 1;
        }
        return enableNestedShaderPortals ? NESTED_MAX_VIEWS_WITH_SHADERS : DEFAULT_MAX_VIEWS_WITH_SHADERS;
    }

    public static int getEffectiveMaxTotalLiveShaderViews(
        boolean reduced,
        boolean enableNestedShaderPortals
    ) {
        if (reduced) {
            return 1;
        }
        return enableNestedShaderPortals ? MAX_LIVE_SHADER_VIEWS_WITH_NESTING : 2;
    }

    public static boolean canRenderLiveNestedIrisView(
        boolean irisView,
        boolean enableNestedShaderPortals,
        int viewDepth,
        int maxShaderViewDepth,
        int liveShaderViewsUsed,
        int availableLiveShaderBudget
    ) {
        return irisView
            && enableNestedShaderPortals
            && viewDepth < maxShaderViewDepth
            && liveShaderViewsUsed < availableLiveShaderBudget;
    }

    public static int computeAvailableLiveShaderBudgetForSubtree(
        int totalLiveShaderBudget,
        int reservedRemainingTopLevel
    ) {
        return Math.max(0, totalLiveShaderBudget - Math.max(0, reservedRemainingTopLevel));
    }

    /**
     * Computes a fair cumulative live-shader-view cap for the current top-level portal's entire
     * subtree so depth-first recursion inside portal #1 cannot starve portal #2..N's nested views:
     * <ul>
     *   <li>With {@code remainingTopLevelPortals == 1} (single visible portal, e.g. a mirror tunnel,
     *       or the last remaining top-level portal), grants all remaining live shader budget up to
     *       {@code totalLiveShaderBudget} (full depth 10 / 10 views).</li>
     *   <li>With {@code remainingTopLevelPortals > 1}, caps this subtree to
     *       {@code ceil(remainingBudget / remainingTopLevelPortals)} views, guaranteeing every
     *       remaining top-level portal receives its fair share (including depth-2+ nested views) while
     *       allowing unused budget from shallower earlier portals to roll forward automatically.</li>
     * </ul>
     */
    public static int computeFairSubtreeLiveShaderCap(
        int totalLiveShaderBudget,
        int liveShaderViewsUsed,
        int remainingTopLevelPortals
    ) {
        int clampedTotal = Math.max(0, totalLiveShaderBudget);
        int used = Math.clamp(liveShaderViewsUsed, 0, clampedTotal);
        int remainingBudget = clampedTotal - used;
        if (remainingBudget <= 0) {
            return used;
        }
        int remainingPortals = Math.max(1, remainingTopLevelPortals);
        int fairShare = (remainingBudget + remainingPortals - 1) / remainingPortals;
        return Math.min(clampedTotal, used + fairShare);
    }

    /**
     * Whether {@code MixinLevelRenderer_Portal.ip_addPortalViewPass} should insert a frame-graph
     * pass inside {@code LevelRenderer.render(...)}.
     * <ul>
     *   <li>Main view with Iris shaders (when {@code GameRenderer.renderLevel} hooks ran): {@code false},
     *       because Iris' {@code finalizeLevelRendering()} final pass overwrites the main target at the
     *       end of {@code LevelRenderer.render(...)}; panes draw afterward in {@code onAfterMainLevelRender}.</li>
     *   <li>Nested Iris destination view: {@code false}, for the exact same reason — Iris' final pass
     *       overwrites the view's offscreen {@code TextureTarget} at the end of {@code destRenderer.render(...)},
     *       so nested fallback panes draw immediately after {@code destRenderer.render(...)} finishes.</li>
     *   <li>Non-Iris nested destination view: {@code true} iff there are nested views to composite.</li>
     * </ul>
     */
    public static boolean shouldAddLevelRendererViewPass(
        boolean isRenderingViews,
        boolean shaderPackFrame,
        boolean mainLevelHooksSeen,
        boolean hasPendingNestedViews,
        boolean currentViewIsIris
    ) {
        if (!isRenderingViews) {
            return !(shaderPackFrame && mainLevelHooksSeen);
        }
        return !currentViewIsIris && hasPendingNestedViews;
    }

    /**
     * Whether nested placeholder/fallback panes collected inside an Iris portal view must be drawn
     * onto the view's offscreen {@code TextureTarget} immediately after {@code destRenderer.render(...)}
     * completes (after Iris' {@code finalizeLevelRendering()} composite/final pass has written color
     * and left destination depth in {@code target}).
     */
    public static boolean shouldDrawPostRenderIrisNestedViews(
        boolean irisView,
        boolean renderedSuccessfully,
        boolean hasNestedViews
    ) {
        return irisView && renderedSuccessfully && hasNestedViews;
    }

    /**
     * Decides whether to render the opaque loading placeholder for a warmup frame instead of
     * synchronously compiling a brand-new Iris camera pipeline on the very first frame a portal
     * appears (or stacking multiple first-time compilations in one frame).
     * <p>
     * When {@code hasReusablePipeline} is {@code true} (either an exact-UUID match or an idle warm
     * pipeline already compiled for the same destination dimension), compilation is avoided completely
     * and warmup deferral is skipped so the portal renders live on frame 1 with 0 ms stall.
     */
    public static boolean shouldDeferFirstIrisCompile(
        boolean usesPlaceholder,
        boolean hasReusablePipeline,
        boolean alreadyCompiledNewThisFrame,
        int placeholderShownFrames
    ) {
        if (hasReusablePipeline || !usesPlaceholder) {
            return false;
        }
        return placeholderShownFrames < FIRST_COMPILE_WARMUP_FRAMES || alreadyCompiledNewThisFrame;
    }

    /**
     * Pure, dimension-pooled LRU cache for Iris portal-view camera pipelines paired 1:1 with their
     * offscreen render targets.
     * <ul>
     *   <li>Reuses exact-UUID slots first (preserving temporal TAA/motion history for that portal face).</li>
     *   <li>Otherwise reuses any idle slot already compiled for the same destination dimension that was
     *       not used earlier on the current frame (eliminating ~1s shader recompiles when walking around
     *       a multi-face portal or looking at different portals to the same dimension).</li>
     *   <li>Retains at least 1 warm slot per seen dimension for the entire world session; idle expiry only
     *       releases <em>extra</em> simultaneous-view slots for a dimension (count &gt; 1).</li>
     *   <li>When full, evicts duplicate extra slots (count &gt; 1) before ever evicting a dimension's
     *       sole warm slot, and never evicts a slot used on the current frame or currently active.</li>
     * </ul>
     */
    public static final class DimensionPipelinePool<P, T> {
        public static final class Slot<P, T> {
            public final Object dimension;
            public final P pipeline;
            public @Nullable T target;
            public @Nullable UUID assignedPortalId;
            public long lastUsedFrame;
            public long lastUsedNanos;
            public boolean active;
            public int inFlightCount;

            public Slot(
                Object dimension,
                P pipeline,
                @Nullable T target,
                @Nullable UUID assignedPortalId,
                long lastUsedFrame,
                long lastUsedNanos
            ) {
                this.dimension = Objects.requireNonNull(dimension, "dimension");
                this.pipeline = Objects.requireNonNull(pipeline, "pipeline");
                this.target = target;
                this.assignedPortalId = assignedPortalId;
                this.lastUsedFrame = lastUsedFrame;
                this.lastUsedNanos = lastUsedNanos;
            }

            public boolean isInFlight() {
                return inFlightCount > 0;
            }
        }

        private final int maxPipelines;
        // Maintained in LRU (index 0) -> MRU (tail) order.
        private final List<Slot<P, T>> slots = new ArrayList<>();

        public DimensionPipelinePool(int maxPipelines) {
            this.maxPipelines = Math.max(1, maxPipelines);
        }

        public int size() {
            return slots.size();
        }

        public boolean isEmpty() {
            return slots.isEmpty();
        }

        public int countForDimension(@Nullable Object dimension) {
            if (dimension == null) {
                return 0;
            }
            int count = 0;
            for (Slot<P, T> slot : slots) {
                if (slot.dimension.equals(dimension)) {
                    count++;
                }
            }
            return count;
        }

        public boolean hasActive() {
            for (Slot<P, T> slot : slots) {
                if (slot.active || slot.isInFlight()) {
                    return true;
                }
            }
            return false;
        }

        public void markInFlight(@Nullable Slot<P, T> slot) {
            if (slot != null) {
                slot.inFlightCount++;
            }
        }

        public void releaseInFlight(@Nullable Slot<P, T> slot) {
            if (slot != null) {
                slot.inFlightCount = Math.max(0, slot.inFlightCount - 1);
            }
        }

        public void clearAllInFlight() {
            for (Slot<P, T> slot : slots) {
                slot.inFlightCount = 0;
            }
        }

        public @Nullable Slot<P, T> findSlotByTarget(@Nullable T target) {
            if (target == null) {
                return null;
            }
            for (Slot<P, T> slot : slots) {
                if (slot.target == target) {
                    return slot;
                }
            }
            return null;
        }

        /**
         * Finds an existing warm slot for {@code dimension} that can serve {@code portalId} on
         * {@code currentFrame} without compiling a new pipeline:
         * <ol>
         *   <li>Exact portal UUID match for {@code dimension} not active, not in-flight, and not yet used this frame.</li>
         *   <li>Least-recently-used idle slot for {@code dimension} not active, not in-flight, and not yet used this frame.</li>
         *   <li>Completed, unpinned same-frame slot ({@code !active && !isInFlight()}) for {@code dimension}
         *       (e.g. a nested child already composited into its parent), reused with mandatory temporal reset.</li>
         * </ol>
         */
        public @Nullable Slot<P, T> findReusable(
            @Nullable UUID portalId,
            @Nullable Object dimension,
            long currentFrame
        ) {
            if (dimension == null) {
                return null;
            }
            Slot<P, T> idlePriorFrameSameDim = null;
            Slot<P, T> sameFrameExactMatch = null;
            Slot<P, T> sameFrameSameDim = null;
            for (Slot<P, T> slot : slots) {
                if (slot.active || slot.isInFlight() || !slot.dimension.equals(dimension)) {
                    continue;
                }
                if (slot.lastUsedFrame != currentFrame) {
                    if (portalId != null && portalId.equals(slot.assignedPortalId)) {
                        return slot;
                    }
                    if (idlePriorFrameSameDim == null) {
                        // slots are ordered LRU -> MRU, so the first match is the least recently used idle slot
                        idlePriorFrameSameDim = slot;
                    }
                }
                else {
                    if (portalId != null && portalId.equals(slot.assignedPortalId) && sameFrameExactMatch == null) {
                        sameFrameExactMatch = slot;
                    }
                    if (sameFrameSameDim == null) {
                        sameFrameSameDim = slot;
                    }
                }
            }
            if (idlePriorFrameSameDim != null) {
                return idlePriorFrameSameDim;
            }
            return sameFrameExactMatch != null ? sameFrameExactMatch : sameFrameSameDim;
        }

        /**
         * Assigns {@code slot} to {@code portalId} for {@code currentFrame}, moves it to MRU, and returns
         * {@code true} if the slot was reassigned from a different portal UUID or reused within the same
         * frame (so the caller resets per-camera temporal history without recompiling shaders).
         */
        public boolean markUsed(Slot<P, T> slot, UUID portalId, long currentFrame, long nowNanos) {
            boolean sameFrameReuse = slot.lastUsedFrame == currentFrame;
            boolean reassigned = sameFrameReuse
                || (slot.assignedPortalId != null && !slot.assignedPortalId.equals(portalId));
            slot.assignedPortalId = portalId;
            slot.lastUsedFrame = currentFrame;
            slot.lastUsedNanos = nowNanos;
            slots.remove(slot);
            slots.add(slot);
            return reassigned;
        }

        /** Adds a newly compiled slot at MRU. */
        public void add(Slot<P, T> slot) {
            slots.add(slot);
        }

        /**
         * Evicts one idle slot if the pool is at capacity ({@code size() >= maxPipelines}).
         * Prefers evicting the oldest idle duplicate slot (a dimension with count &gt; 1), then the
         * oldest idle slot from another dimension, and finally any oldest idle slot not used this frame.
         * Never evicts an active slot or a slot already used on {@code currentFrame}.
         */
        public @Nullable Slot<P, T> evictIfNeeded(Object incomingDimension, long currentFrame) {
            if (slots.size() < maxPipelines) {
                return null;
            }
            Map<Object, Integer> dimCounts = countAllDimensions();

            Slot<P, T> duplicateVictim = null;
            Slot<P, T> otherDimVictim = null;
            Slot<P, T> anyIdleVictim = null;

            for (Slot<P, T> slot : slots) {
                if (slot.active || slot.isInFlight() || slot.lastUsedFrame == currentFrame) {
                    continue;
                }
                if (anyIdleVictim == null) {
                    anyIdleVictim = slot;
                }
                if (otherDimVictim == null && !slot.dimension.equals(incomingDimension)) {
                    otherDimVictim = slot;
                }
                if (duplicateVictim == null && dimCounts.getOrDefault(slot.dimension, 0) > 1) {
                    duplicateVictim = slot;
                    break;
                }
            }

            Slot<P, T> victim = duplicateVictim != null
                ? duplicateVictim
                : (otherDimVictim != null ? otherDimVictim : anyIdleVictim);
            if (victim != null) {
                slots.remove(victim);
            }
            return victim;
        }

        /**
         * Removes and returns idle slots older than {@code timeoutNanos} while always preserving at
         * least 1 warm slot per seen dimension for the duration of the world session.
         */
        public List<Slot<P, T>> removeExpiredExtras(long nowNanos, long timeoutNanos) {
            List<Slot<P, T>> expired = null;
            if (slots.size() <= 1) {
                return List.of();
            }
            Map<Object, Integer> dimCounts = countAllDimensions();
            Iterator<Slot<P, T>> it = slots.iterator();
            while (it.hasNext()) {
                Slot<P, T> slot = it.next();
                if (slot.active || slot.isInFlight()) {
                    continue;
                }
                int count = dimCounts.getOrDefault(slot.dimension, 0);
                if (count > 1 && isIdleExpired(slot.lastUsedNanos, nowNanos, timeoutNanos)) {
                    it.remove();
                    dimCounts.put(slot.dimension, count - 1);
                    if (expired == null) {
                        expired = new ArrayList<>();
                    }
                    expired.add(slot);
                }
            }
            return expired == null ? List.of() : expired;
        }

        /**
         * Removes and returns all non-active slots belonging to {@code dimension} (e.g. when a
         * dynamic dimension is removed from the client).
         */
        public List<Slot<P, T>> removeDimension(@Nullable Object dimension) {
            if (dimension == null || slots.isEmpty()) {
                return List.of();
            }
            List<Slot<P, T>> removed = null;
            Iterator<Slot<P, T>> it = slots.iterator();
            while (it.hasNext()) {
                Slot<P, T> slot = it.next();
                if (!slot.active && !slot.isInFlight() && slot.dimension.equals(dimension)) {
                    it.remove();
                    if (removed == null) {
                        removed = new ArrayList<>();
                    }
                    removed.add(slot);
                }
            }
            return removed == null ? List.of() : removed;
        }

        /** Removes and returns all non-active slots (disconnect / shader reload / Iris destroyPipeline). */
        public List<Slot<P, T>> removeAllInactive() {
            if (slots.isEmpty()) {
                return List.of();
            }
            List<Slot<P, T>> removed = new ArrayList<>(slots.size());
            Iterator<Slot<P, T>> it = slots.iterator();
            while (it.hasNext()) {
                Slot<P, T> slot = it.next();
                if (!slot.active && !slot.isInFlight()) {
                    it.remove();
                    removed.add(slot);
                }
            }
            return removed;
        }

        private Map<Object, Integer> countAllDimensions() {
            Map<Object, Integer> counts = new HashMap<>();
            for (Slot<P, T> slot : slots) {
                counts.merge(slot.dimension, 1, Integer::sum);
            }
            return counts;
        }
    }

    /**
     * Pure, Blaze3D-free target pool for non-Iris offscreen render targets.
     * <ul>
     *   <li>Identity-checked ownership set prevents structural double-push.</li>
     *   <li>{@link #acquire(int, int)} scans without destroying mismatched entries mid-frame.</li>
     *   <li>{@link #trimAndCollectDisposals(int, int)} defers buffer destruction to frame boundary
     *       (after GPU fence) for both mismatched dimensions and excess capacity.</li>
     * </ul>
     */
    public static final class TargetPool<T> {
        private static final class Entry<T> {
            final T target;
            final int width;
            final int height;

            Entry(T target, int width, int height) {
                this.target = target;
                this.width = width;
                this.height = height;
            }
        }

        private final int maxPooledTargets;
        private final ArrayDeque<Entry<T>> pool = new ArrayDeque<>();
        private final Set<T> pooledSet = Collections.newSetFromMap(new IdentityHashMap<>());

        public TargetPool() {
            this(MAX_POOLED_TARGETS);
        }

        public TargetPool(int maxPooledTargets) {
            this.maxPooledTargets = Math.max(0, maxPooledTargets);
        }

        public int maxPooledTargets() {
            return maxPooledTargets;
        }

        public int size() {
            return pool.size();
        }

        public boolean isEmpty() {
            return pool.isEmpty();
        }

        public boolean contains(@Nullable T target) {
            return target != null && pooledSet.contains(target);
        }

        public @Nullable T acquire(int width, int height) {
            if (pool.isEmpty()) {
                return null;
            }
            Iterator<Entry<T>> it = pool.iterator();
            while (it.hasNext()) {
                Entry<T> entry = it.next();
                if (entry.width == width && entry.height == height) {
                    it.remove();
                    pooledSet.remove(entry.target);
                    return entry.target;
                }
            }
            return null;
        }

        public boolean recycle(@Nullable T target, int width, int height) {
            if (target == null || !pooledSet.add(target)) {
                return false;
            }
            pool.addFirst(new Entry<>(target, width, height));
            return true;
        }

        public List<T> trimAndCollectDisposals(int activeWidth, int activeHeight) {
            if (pool.isEmpty()) {
                return List.of();
            }
            List<T> disposals = null;
            if (activeWidth > 0 && activeHeight > 0) {
                Iterator<Entry<T>> it = pool.iterator();
                while (it.hasNext()) {
                    Entry<T> entry = it.next();
                    if (entry.width != activeWidth || entry.height != activeHeight) {
                        it.remove();
                        pooledSet.remove(entry.target);
                        if (disposals == null) {
                            disposals = new ArrayList<>();
                        }
                        disposals.add(entry.target);
                    }
                }
            }
            while (pool.size() > maxPooledTargets) {
                Entry<T> evicted = pool.removeLast();
                pooledSet.remove(evicted.target);
                if (disposals == null) {
                    disposals = new ArrayList<>();
                }
                disposals.add(evicted.target);
            }
            return disposals == null ? List.of() : disposals;
        }

        public List<T> drainAll() {
            if (pool.isEmpty()) {
                return List.of();
            }
            List<T> drained = new ArrayList<>(pool.size());
            for (Entry<T> entry : pool) {
                drained.add(entry.target);
            }
            pool.clear();
            pooledSet.clear();
            return drained;
        }
    }
}
