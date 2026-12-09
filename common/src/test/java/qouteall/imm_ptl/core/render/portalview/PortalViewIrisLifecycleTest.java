package qouteall.imm_ptl.core.render.portalview;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import qouteall.imm_ptl.core.render.portalview.PortalViewIrisPolicy.DimensionPipelinePool;
import qouteall.imm_ptl.core.render.portalview.PortalViewIrisPolicy.DimensionPipelinePool.Slot;
import qouteall.imm_ptl.core.render.portalview.PortalViewIrisPolicy.ShaderViewPlan;

import java.io.InputStream;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PortalViewIrisLifecycleTest {
    @Test
    void irisPipelineLimitsAndTimeBasedIdleTimeoutAvoidRepeatRecompiles() {
        assertEquals(10, PortalViewIrisPolicy.MAX_CACHED_PIPELINES);
        assertTrue(
            PortalViewIrisPolicy.IDLE_EXPIRY_NANOS >= TimeUnit.SECONDS.toNanos(60),
            "Idle timeout must be at least 60 seconds"
        );

        long t0 = 1_000_000_000_000L;
        assertFalse(PortalViewIrisPolicy.isIdleExpired(
            t0, t0 + TimeUnit.SECONDS.toNanos(15), PortalViewIrisPolicy.IDLE_EXPIRY_NANOS
        ));
        assertFalse(PortalViewIrisPolicy.isIdleExpired(
            t0, t0 + PortalViewIrisPolicy.IDLE_EXPIRY_NANOS, PortalViewIrisPolicy.IDLE_EXPIRY_NANOS
        ));
        assertTrue(PortalViewIrisPolicy.isIdleExpired(
            t0, t0 + PortalViewIrisPolicy.IDLE_EXPIRY_NANOS + 1L, PortalViewIrisPolicy.IDLE_EXPIRY_NANOS
        ));
    }

    @Test
    void defersFirstTimeIrisCompileForPlaceholderPortalsUntilWarmupFramesShown() {
        for (int f = 0; f < PortalViewIrisPolicy.FIRST_COMPILE_WARMUP_FRAMES; f++) {
            assertTrue(
                PortalViewIrisPolicy.shouldDeferFirstIrisCompile(true, false, false, f),
                "Expected defer on warmup frame " + f
            );
        }
        assertFalse(
            PortalViewIrisPolicy.shouldDeferFirstIrisCompile(
                true, false, false, PortalViewIrisPolicy.FIRST_COMPILE_WARMUP_FRAMES
            )
        );
        assertTrue(
            PortalViewIrisPolicy.shouldDeferFirstIrisCompile(
                true, false, true, PortalViewIrisPolicy.FIRST_COMPILE_WARMUP_FRAMES
            )
        );

        // Warm reusable pipeline (exact UUID or idle same-dimension pool hit): NEVER defers
        assertFalse(PortalViewIrisPolicy.shouldDeferFirstIrisCompile(true, true, false, 0));
        assertFalse(PortalViewIrisPolicy.shouldDeferFirstIrisCompile(true, true, true, 0));

        // Non-placeholder portal (custom / one-way / API): NEVER defers
        assertFalse(PortalViewIrisPolicy.shouldDeferFirstIrisCompile(false, false, false, 0));
        assertFalse(PortalViewIrisPolicy.shouldDeferFirstIrisCompile(false, false, true, 0));
    }

    @Test
    void releasesOrphanedIrisTargetsWhenPipelineGenerationChanges() {
        assertFalse(PortalViewIrisPolicy.shouldReleaseTargetsForGenerationChange(-1, 0));
        assertFalse(PortalViewIrisPolicy.shouldReleaseTargetsForGenerationChange(-1, 5));
        assertFalse(PortalViewIrisPolicy.shouldReleaseTargetsForGenerationChange(4, 4));
        assertTrue(PortalViewIrisPolicy.shouldReleaseTargetsForGenerationChange(4, 5));
    }

    @Test
    void dimensionPoolReusesIdleSameDimensionSlotAcrossFacesAndSeparatesSameFrameViews() {
        DimensionPipelinePool<String, String> pool = new DimensionPipelinePool<>(6);
        UUID faceA = UUID.randomUUID();
        UUID faceB = UUID.randomUUID();
        UUID faceC = UUID.randomUUID();
        long t = 10_000_000_000L;

        // Frame 1: faceA compiles nether-0
        assertNull(pool.findReusable(faceA, "minecraft:the_nether", 1L));
        Slot<String, String> nether0 = new Slot<>("minecraft:the_nether", "pipe-n0", "target-n0", faceA, 1L, t);
        pool.add(nether0);

        // Frame 2: same faceA gets exact match, NOT reassigned (preserves TAA/camera history)
        Slot<String, String> hitA = pool.findReusable(faceA, "minecraft:the_nether", 2L);
        assertSame(nether0, hitA);
        assertFalse(pool.markUsed(hitA, faceA, 2L, t + 1));

        // Frame 3: player walks around to faceB (different UUID, same dimension) -> reuses nether-0!
        Slot<String, String> hitB = pool.findReusable(faceB, "minecraft:the_nether", 3L);
        assertSame(nether0, hitB);
        assertTrue(pool.markUsed(hitB, faceB, 3L, t + 2), "Reassignment to a new portal UUID must trigger temporal reset");
        // Top-level faceB target is pinned until onAfterMainLevelRender finishes compositing it
        pool.markInFlight(nether0);

        // Same Frame 3: second Nether portal faceC visible simultaneously -> nether-0 is pinned in-flight!
        assertNull(pool.findReusable(faceC, "minecraft:the_nether", 3L));
        Slot<String, String> nether1 = new Slot<>("minecraft:the_nether", "pipe-n1", "target-n1", faceC, 3L, t + 3);
        pool.add(nether1);
        pool.markInFlight(nether1);
        assertEquals(2, pool.countForDimension("minecraft:the_nether"));

        // Frame 3 finishes drawing views -> unpin top-level slots
        pool.releaseInFlight(nether0);
        pool.releaseInFlight(nether1);

        // Frame 4: both faceB and faceC visible -> each keeps its own exact-UUID slot
        assertSame(nether0, pool.findReusable(faceB, "minecraft:the_nether", 4L));
        assertFalse(pool.markUsed(nether0, faceB, 4L, t + 4));
        assertSame(nether1, pool.findReusable(faceC, "minecraft:the_nether", 4L));
        assertFalse(pool.markUsed(nether1, faceC, 4L, t + 5));
    }

    @Test
    void dimensionPoolReusesCompletedNestedSlotSameFrameWithTemporalResetWhileProtectingPinnedViews() {
        DimensionPipelinePool<String, String> pool = new DimensionPipelinePool<>(10);
        long t = 50_000_000_000L;
        UUID portalA = UUID.randomUUID();
        UUID portalB = UUID.randomUUID();
        UUID nestedA1 = UUID.randomUUID();
        UUID nestedB1 = UUID.randomUUID();

        // Frame 5: portalA (Overworld -> Nether) renders nestedA1 (Nether -> Overworld) in ow0 and pins it
        Slot<String, String> ow0 = new Slot<>("minecraft:overworld", "pipe-ow0", "target-ow0", nestedA1, 5L, t);
        pool.add(ow0);
        pool.markInFlight(ow0);

        // While nestedA1 is still awaiting portalA's post-render drawViews, ow0 cannot be reused or evicted
        assertNull(pool.findReusable(nestedB1, "minecraft:overworld", 5L));

        // portalA finishes rendering into n0, composites nestedA1, unpins ow0, and pins top-level n0
        Slot<String, String> n0 = new Slot<>("minecraft:the_nether", "pipe-n0", "target-n0", portalA, 5L, t + 1);
        pool.add(n0);
        pool.releaseInFlight(ow0);
        pool.markInFlight(n0);

        // Same Frame 5: portalB's nested child nestedB1 immediately reuses unpinned ow0 with mandatory temporal reset
        Slot<String, String> reusedForB1 = pool.findReusable(nestedB1, "minecraft:overworld", 5L);
        assertSame(ow0, reusedForB1);
        assertTrue(
            pool.markUsed(reusedForB1, nestedB1, 5L, t + 2),
            "Same-frame reuse across portal UUIDs must trigger temporal reset"
        );

        // Even same-UUID reuse on the SAME frame MUST still return true to trigger temporal reset
        assertSame(ow0, pool.findReusable(nestedB1, "minecraft:overworld", 5L));
        assertTrue(
            pool.markUsed(ow0, nestedB1, 5L, t + 3),
            "Same-frame reuse with identical UUID must still trigger temporal reset"
        );

        // Top-level portalA's n0 remains strictly protected while pinned in-flight
        assertNull(pool.findReusable(portalB, "minecraft:the_nether", 5L));

        // When both a prior-frame idle slot and a same-frame unpinned slot exist, prior-frame slot is preferred
        Slot<String, String> owPrior = new Slot<>("minecraft:overworld", "pipe-owPrior", "target-owPrior", nestedA1, 4L, t - 10);
        pool.add(owPrior);
        assertSame(
            owPrior,
            pool.findReusable(nestedA1, "minecraft:overworld", 5L),
            "Prior-frame exact-UUID slot must be preferred over same-frame completed slot"
        );
        assertSame(
            owPrior,
            pool.findReusable(UUID.randomUUID(), "minecraft:overworld", 5L),
            "Prior-frame idle slot must be preferred over same-frame completed slot"
        );
    }

    @Test
    void sessionWarmRetentionKeepsOnePipelinePerDimensionAndExpiresOnlyExtras() {
        DimensionPipelinePool<String, String> pool = new DimensionPipelinePool<>(6);
        long t0 = 1_000_000_000_000L;
        long timeout = PortalViewIrisPolicy.IDLE_EXPIRY_NANOS;

        Slot<String, String> ow = new Slot<>("minecraft:overworld", "p-ow", "t-ow", UUID.randomUUID(), 1L, t0);
        Slot<String, String> n0 = new Slot<>("minecraft:the_nether", "p-n0", "t-n0", UUID.randomUUID(), 1L, t0);
        Slot<String, String> n1 = new Slot<>("minecraft:the_nether", "p-n1", "t-n1", UUID.randomUUID(), 1L, t0 + 10);
        Slot<String, String> end = new Slot<>("minecraft:the_end", "p-end", "t-end", UUID.randomUUID(), 1L, t0);
        pool.add(ow);
        pool.add(n0);
        pool.add(n1);
        pool.add(end);

        // 10 hours later: ONLY the extra Nether slot expires; 1 warm slot per dimension stays for the whole session
        long tenHoursLater = t0 + TimeUnit.HOURS.toNanos(10);
        List<Slot<String, String>> expired = pool.removeExpiredExtras(tenHoursLater, timeout);
        assertEquals(1, expired.size());
        assertSame(n0, expired.get(0));
        assertEquals(3, pool.size());
        assertEquals(1, pool.countForDimension("minecraft:overworld"));
        assertEquals(1, pool.countForDimension("minecraft:the_nether"));
        assertEquals(1, pool.countForDimension("minecraft:the_end"));

        // Further ticks still retain all 3 warm per-dimension slots
        assertTrue(pool.removeExpiredExtras(tenHoursLater + timeout * 2, timeout).isEmpty());
        assertEquals(3, pool.size());

        // Dynamic dimension removal removes only that dimension; clear removes everything
        List<Slot<String, String>> removedEnd = pool.removeDimension("minecraft:the_end");
        assertEquals(1, removedEnd.size());
        assertSame(end, removedEnd.get(0));
        assertEquals(2, pool.size());

        List<Slot<String, String>> cleared = pool.removeAllInactive();
        assertEquals(2, cleared.size());
        assertTrue(pool.isEmpty());
    }

    @Test
    void evictionPrefersDuplicateDimensionSlotsAndNeverEvictsCurrentFrameSlots() {
        DimensionPipelinePool<String, String> pool = new DimensionPipelinePool<>(3);
        long t0 = 100L;

        // 1 Overworld (oldest overall) + 2 Nether (newer, duplicate)
        Slot<String, String> ow = new Slot<>("minecraft:overworld", "p-ow", "t-ow", UUID.randomUUID(), 1L, t0);
        Slot<String, String> n0 = new Slot<>("minecraft:the_nether", "p-n0", "t-n0", UUID.randomUUID(), 2L, t0 + 1);
        Slot<String, String> n1 = new Slot<>("minecraft:the_nether", "p-n1", "t-n1", UUID.randomUUID(), 5L, t0 + 2);
        pool.add(ow);
        pool.add(n0);
        pool.add(n1);

        // Incoming End portal on frame 5: must evict duplicate Nether slot n0 (NOT sole Overworld slot ow, NOT frame-5 n1)
        Slot<String, String> victim = pool.evictIfNeeded("minecraft:the_end", 5L);
        assertSame(n0, victim);
        assertEquals(1, pool.countForDimension("minecraft:overworld"));
        assertEquals(1, pool.countForDimension("minecraft:the_nether"));
    }

    @Test
    void scaledDimensionClampsPercentageAndPreservesFullSizeAt100() {
        assertEquals(2560, PortalViewIrisPolicy.scaledDimension(2560, 100));
        assertEquals(1440, PortalViewIrisPolicy.scaledDimension(1440, 100));
        assertEquals(2560, PortalViewIrisPolicy.scaledDimension(2560, 150));
        assertEquals(1280, PortalViewIrisPolicy.scaledDimension(2560, 50));
        assertEquals(1920, PortalViewIrisPolicy.scaledDimension(2560, 75));
        assertEquals(640, PortalViewIrisPolicy.scaledDimension(2560, 10));
        assertEquals(1, PortalViewIrisPolicy.scaledDimension(1, 25));
    }

    @Test
    void shaderStateToggleResetsViewResourcesEvenWithoutGenerationBump() {
        // Steady-state vanilla (OFF -> OFF) or steady shaders (ON -> ON): no reset
        assertFalse(PortalViewIrisPolicy.shouldResetViewResourcesForShaderTransition(false, false, false, false, false));
        assertFalse(PortalViewIrisPolicy.shouldResetViewResourcesForShaderTransition(true, true, false, false, true));

        // Mid-session shader toggle ON -> OFF: MUST reset even if generationChanged == false and irisResourcesAllocated == false
        assertTrue(PortalViewIrisPolicy.shouldResetViewResourcesForShaderTransition(true, false, false, false, false));
        // Mid-session shader toggle OFF -> ON: MUST reset pooled vanilla targets
        assertTrue(PortalViewIrisPolicy.shouldResetViewResourcesForShaderTransition(false, true, false, false, false));
        // Generation change or pending release or leftover Iris allocations while OFF
        assertTrue(PortalViewIrisPolicy.shouldResetViewResourcesForShaderTransition(true, true, true, false, false));
        assertTrue(PortalViewIrisPolicy.shouldResetViewResourcesForShaderTransition(false, false, false, true, false));
        assertTrue(PortalViewIrisPolicy.shouldResetViewResourcesForShaderTransition(false, false, false, false, true));
    }

    @Test
    void restoresMainRendererOnlyWhenPortalViewTouchedIt() {
        assertFalse(PortalViewIrisPolicy.shouldRestoreMainRendererAfterViews(false, true));
        assertFalse(PortalViewIrisPolicy.shouldRestoreMainRendererAfterViews(true, false));
        assertTrue(PortalViewIrisPolicy.shouldRestoreMainRendererAfterViews(true, true));
    }

    @Test
    void shaderViewPlanKeepsPortalsBeyondBudgetAsFallbacksWithoutDroppingThem() {
        // Normal shader budget (2 live views): slots 0..1 live, slots 2+ fallback (never dropped/hollow)
        assertFalse(PortalViewIrisPolicy.shouldUseShaderFallbackForSlot(0, 2));
        assertFalse(PortalViewIrisPolicy.shouldUseShaderFallbackForSlot(1, 2));
        assertTrue(PortalViewIrisPolicy.shouldUseShaderFallbackForSlot(2, 2));
        assertTrue(PortalViewIrisPolicy.shouldUseShaderFallbackForSlot(7, 2));

        // Reduced shader budget (1 live view): slot 0 live, slots 1+ fallback
        assertFalse(PortalViewIrisPolicy.shouldUseShaderFallbackForSlot(0, 1));
        assertTrue(PortalViewIrisPolicy.shouldUseShaderFallbackForSlot(1, 1));
        assertTrue(PortalViewIrisPolicy.shouldUseShaderFallbackForSlot(2, 1));

        // Zero budget: every portal falls back
        assertTrue(PortalViewIrisPolicy.shouldUseShaderFallbackForSlot(0, 0));

        List<String> fiveVisible = List.of("portal-1", "portal-2", "portal-3", "portal-4", "portal-5");
        ShaderViewPlan<String> normalPlan = PortalViewIrisPolicy.planShaderViews(fiveVisible, 2);
        assertEquals(List.of("portal-1", "portal-2"), normalPlan.livePortals());
        assertEquals(List.of("portal-3", "portal-4", "portal-5"), normalPlan.fallbackPortals());
        assertEquals(fiveVisible.size(), normalPlan.livePortals().size() + normalPlan.fallbackPortals().size());

        ShaderViewPlan<String> reducedPlan = PortalViewIrisPolicy.planShaderViews(fiveVisible, 1);
        assertEquals(List.of("portal-1"), reducedPlan.livePortals());
        assertEquals(List.of("portal-2", "portal-3", "portal-4", "portal-5"), reducedPlan.fallbackPortals());

        ShaderViewPlan<String> twoVisible = PortalViewIrisPolicy.planShaderViews(List.of("portal-1", "portal-2"), 2);
        assertEquals(List.of("portal-1", "portal-2"), twoVisible.livePortals());
        assertTrue(twoVisible.fallbackPortals().isEmpty());
    }

    @Test
    void nestedIrisFallbackViewsCollectAndDrawPostFinalPassInsteadOfInsideFrameGraph() {
        // Depth 1 -> 2 inside an Iris view collects nested portals as zero-VRAM placeholder fallbacks
        assertTrue(PortalViewIrisPolicy.shouldCollectNestedIrisFallbackViews(true, 1, 2));
        assertFalse(PortalViewIrisPolicy.shouldCollectNestedIrisFallbackViews(true, 2, 2));
        assertFalse(PortalViewIrisPolicy.shouldCollectNestedIrisFallbackViews(true, 1, 1));
        assertFalse(PortalViewIrisPolicy.shouldCollectNestedIrisFallbackViews(false, 1, 2));

        // MixinLevelRenderer_Portal.ip_addPortalViewPass activation:
        // - Main view without shaders: runs inside LevelRenderer frame graph
        assertTrue(PortalViewIrisPolicy.shouldAddLevelRendererViewPass(false, false, true, false, false));
        // - Main view with shaders & renderLevel hooks: deferred to onAfterMainLevelRender (after Iris final pass)
        assertFalse(PortalViewIrisPolicy.shouldAddLevelRendererViewPass(false, true, true, false, false));
        // - Main view with shaders when renderLevel hooks unavailable: fallback to frame graph
        assertTrue(PortalViewIrisPolicy.shouldAddLevelRendererViewPass(false, true, false, false, false));
        // - Non-Iris nested destination: runs inside destination frame graph iff nested views exist
        assertTrue(PortalViewIrisPolicy.shouldAddLevelRendererViewPass(true, false, true, true, false));
        assertFalse(PortalViewIrisPolicy.shouldAddLevelRendererViewPass(true, false, true, false, false));
        // - Iris destination view: NEVER inside frame graph (Iris finalizeLevelRendering() would overwrite it!)
        assertFalse(PortalViewIrisPolicy.shouldAddLevelRendererViewPass(true, true, true, true, true));

        // Post-render draw into Iris view TextureTarget activates after successful destRenderer.render(...)
        assertTrue(PortalViewIrisPolicy.shouldDrawPostRenderIrisNestedViews(true, true, true));
        assertFalse(PortalViewIrisPolicy.shouldDrawPostRenderIrisNestedViews(true, false, true));
        assertFalse(PortalViewIrisPolicy.shouldDrawPostRenderIrisNestedViews(true, true, false));
        assertFalse(PortalViewIrisPolicy.shouldDrawPostRenderIrisNestedViews(false, true, true));

        // Default enableNestedShaderPortals == false keeps depth capped at 1 and live shader views at 2
        assertEquals(1, PortalViewIrisPolicy.getEffectiveMaxShaderViewDepth(false, 10, false));
        assertEquals(2, PortalViewIrisPolicy.getEffectiveMaxTotalLiveShaderViews(false, false));
        assertFalse(PortalViewIrisPolicy.canRenderLiveNestedIrisView(true, false, 1, 3, 1, 4));
    }

    @Test
    void optInNestedShaderPortalsBoundDepthAndBudgetWithoutStarvingTopLevelPortals() {
        assertEquals(2, PortalViewIrisPolicy.DEFAULT_MAX_VIEWS_WITH_SHADERS);
        assertEquals(4, PortalViewIrisPolicy.NESTED_MAX_VIEWS_WITH_SHADERS);
        assertEquals(10, PortalViewIrisPolicy.MAX_NESTED_SHADER_DEPTH);
        assertEquals(10, PortalViewIrisPolicy.MAX_LIVE_SHADER_VIEWS_WITH_NESTING);

        // Depth scaling when opt-in is true (0..10) vs false (1) vs reduced (1)
        for (int layer = 0; layer <= 10; layer++) {
            assertEquals(
                layer,
                PortalViewIrisPolicy.getEffectiveMaxShaderViewDepth(false, layer, true),
                "Opt-in nested shader depth must track maxPortalLayer=" + layer
            );
            assertEquals(
                Math.min(1, layer),
                PortalViewIrisPolicy.getEffectiveMaxShaderViewDepth(false, layer, false),
                "Default (opt-in OFF) shader depth must stay capped at 1"
            );
            assertEquals(
                Math.min(1, layer),
                PortalViewIrisPolicy.getEffectiveMaxShaderViewDepth(true, layer, true),
                "Reduced mode shader depth must stay capped at 1 even when opted in"
            );
        }
        assertEquals(10, PortalViewIrisPolicy.getEffectiveMaxShaderViewDepth(false, 15, true));

        // Top-level shader view caps: 2 default, 4 opt-in, 1 reduced
        assertEquals(2, PortalViewIrisPolicy.getEffectiveMaxViewsWithShaders(false));
        assertEquals(2, PortalViewIrisPolicy.getEffectiveMaxViewsWithShaders(false, false));
        assertEquals(4, PortalViewIrisPolicy.getEffectiveMaxViewsWithShaders(false, true));
        assertEquals(1, PortalViewIrisPolicy.getEffectiveMaxViewsWithShaders(true));
        assertEquals(1, PortalViewIrisPolicy.getEffectiveMaxViewsWithShaders(true, false));
        assertEquals(1, PortalViewIrisPolicy.getEffectiveMaxViewsWithShaders(true, true));

        // Total live shader view caps: 2 default, 10 opt-in, 1 reduced
        assertEquals(10, PortalViewIrisPolicy.getEffectiveMaxTotalLiveShaderViews(false, true));
        assertEquals(2, PortalViewIrisPolicy.getEffectiveMaxTotalLiveShaderViews(false, false));
        assertEquals(1, PortalViewIrisPolicy.getEffectiveMaxTotalLiveShaderViews(true, true));
        assertEquals(1, PortalViewIrisPolicy.getEffectiveMaxTotalLiveShaderViews(true, false));

        // Single top-level portal (0 remaining top-level reserved): full subtree budget = 10
        int singlePortalSubtreeBudget = PortalViewIrisPolicy.computeAvailableLiveShaderBudgetForSubtree(10, 0);
        assertEquals(10, singlePortalSubtreeBudget);
        assertTrue(PortalViewIrisPolicy.canRenderLiveNestedIrisView(true, true, 1, 10, 1, singlePortalSubtreeBudget));
        assertTrue(PortalViewIrisPolicy.canRenderLiveNestedIrisView(true, true, 9, 10, 9, singlePortalSubtreeBudget));
        // Clean opaque pane fallback once depth (10) or live shader budget (10) is hit
        assertFalse(PortalViewIrisPolicy.canRenderLiveNestedIrisView(true, true, 10, 10, 5, singlePortalSubtreeBudget));
        assertFalse(PortalViewIrisPolicy.canRenderLiveNestedIrisView(true, true, 2, 10, 10, singlePortalSubtreeBudget));
        assertFalse(PortalViewIrisPolicy.canRenderLiveNestedIrisView(false, true, 1, 10, 1, singlePortalSubtreeBudget));

        // Two side-by-side portals: portal 0 reserves 1 slot for portal 1 -> subtree budget = 9;
        // after portal 0 + 3 nested views (4 used), portal 1 still has 6 live slots left for itself + its nested views
        int twoPortalFirstSubtreeBudget = PortalViewIrisPolicy.computeAvailableLiveShaderBudgetForSubtree(10, 1);
        assertEquals(9, twoPortalFirstSubtreeBudget);
        assertTrue(PortalViewIrisPolicy.canRenderLiveNestedIrisView(true, true, 1, 10, 8, twoPortalFirstSubtreeBudget));
        assertFalse(PortalViewIrisPolicy.canRenderLiveNestedIrisView(true, true, 1, 10, 9, twoPortalFirstSubtreeBudget));
        int twoPortalSecondSubtreeBudget = PortalViewIrisPolicy.computeAvailableLiveShaderBudgetForSubtree(10, 0);
        assertTrue(PortalViewIrisPolicy.canRenderLiveNestedIrisView(true, true, 1, 10, 5, twoPortalSecondSubtreeBudget));

        // Four side-by-side portals all fit within NESTED_MAX_VIEWS_WITH_SHADERS; 5th falls back cleanly
        assertFalse(PortalViewIrisPolicy.shouldUseShaderFallbackForSlot(3, 4));
        assertTrue(PortalViewIrisPolicy.shouldUseShaderFallbackForSlot(4, 4));
        assertEquals(0, PortalViewIrisPolicy.computeAvailableLiveShaderBudgetForSubtree(1, 3));
    }

    @Test
    void fairSubtreeBudgetGrantsFullTenViewsToSinglePortalAndPreventsStarvationAcrossMultiplePortals() {
        // Single visible top-level portal (e.g. facing mirror tunnel): gets full 10-view depth-10 budget
        assertEquals(10, PortalViewIrisPolicy.computeFairSubtreeLiveShaderCap(10, 0, 1));

        // 2 side-by-side portals: portal 0 capped at 5 (1 self + 4 nested), leaving 5 full slots for portal 1
        assertEquals(5, PortalViewIrisPolicy.computeFairSubtreeLiveShaderCap(10, 0, 2));
        assertEquals(10, PortalViewIrisPolicy.computeFairSubtreeLiveShaderCap(10, 5, 1));
        // If portal 0 is shallow (uses only 2), portal 1 inherits the remaining 8 slots up to 10
        assertEquals(10, PortalViewIrisPolicy.computeFairSubtreeLiveShaderCap(10, 2, 1));

        // 3 side-by-side portals: 4 + 3 + 3 = 10 (every portal gets top-level + depth-2+ nested views)
        int cap3_0 = PortalViewIrisPolicy.computeFairSubtreeLiveShaderCap(10, 0, 3);
        assertEquals(4, cap3_0);
        int cap3_1 = PortalViewIrisPolicy.computeFairSubtreeLiveShaderCap(10, cap3_0, 2);
        assertEquals(7, cap3_1);
        int cap3_2 = PortalViewIrisPolicy.computeFairSubtreeLiveShaderCap(10, cap3_1, 1);
        assertEquals(10, cap3_2);

        // 4 side-by-side portals: 3 + 3 + 2 + 2 = 10 (all 4 get top-level + at least 1-2 nested views)
        int cap4_0 = PortalViewIrisPolicy.computeFairSubtreeLiveShaderCap(10, 0, 4);
        assertEquals(3, cap4_0);
        int cap4_1 = PortalViewIrisPolicy.computeFairSubtreeLiveShaderCap(10, cap4_0, 3);
        assertEquals(6, cap4_1);
        int cap4_2 = PortalViewIrisPolicy.computeFairSubtreeLiveShaderCap(10, cap4_1, 2);
        assertEquals(8, cap4_2);
        int cap4_3 = PortalViewIrisPolicy.computeFairSubtreeLiveShaderCap(10, cap4_2, 1);
        assertEquals(10, cap4_3);

        // Default (enableNestedShaderPortals = false, total = 2) and reduced (total = 1) stay unchanged
        assertEquals(1, PortalViewIrisPolicy.computeFairSubtreeLiveShaderCap(2, 0, 2));
        assertEquals(2, PortalViewIrisPolicy.computeFairSubtreeLiveShaderCap(2, 1, 1));
        assertEquals(1, PortalViewIrisPolicy.computeFairSubtreeLiveShaderCap(1, 0, 1));
        assertEquals(10, PortalViewIrisPolicy.computeFairSubtreeLiveShaderCap(10, 10, 1));
    }

    @Test
    void cutoffDepthCollectsOpaquePlaceholderPanesWithoutHollowFrames() {
        // maxPortalLayer == 0 disables portal rendering completely
        assertFalse(PortalViewIrisPolicy.shouldCollectCutoffPlaceholderViews(0, 0, 0));
        assertFalse(PortalViewIrisPolicy.shouldCollectCutoffPlaceholderViews(0, 1, 0));

        // maxPortalLayer == 2: depth 1 still recurses (not at cutoff); depth 2+ collects opaque placeholders
        assertFalse(PortalViewIrisPolicy.shouldCollectCutoffPlaceholderViews(2, 1, 2));
        assertTrue(PortalViewIrisPolicy.shouldCollectCutoffPlaceholderViews(2, 2, 2));
        assertTrue(PortalViewIrisPolicy.shouldCollectCutoffPlaceholderViews(2, 3, 2));

        // maxPortalLayer == 1 (or reduced mode maxViewDepth == 1): depth 1 collects depth-2 placeholders
        assertTrue(PortalViewIrisPolicy.shouldCollectCutoffPlaceholderViews(1, 1, 1));
        assertTrue(PortalViewIrisPolicy.shouldCollectCutoffPlaceholderViews(5, 1, 1));
    }

    @Test
    void mainRendererRestorePolicyRestoresFogBeforeUpdateAndInvalidatesSharedSodiumTerrainGraph() throws Exception {
        assertTrue(PortalViewIrisPolicy.shouldRestoreMainFogAfterViews(1, false, true));
        assertTrue(PortalViewIrisPolicy.shouldRestoreMainFogAfterViews(0, true, true));
        assertFalse(PortalViewIrisPolicy.shouldRestoreMainFogAfterViews(0, false, true));
        assertFalse(PortalViewIrisPolicy.shouldRestoreMainFogAfterViews(3, true, false));

        // Main renderer or any renderer reused across multiple cameras in a frame must invalidate Sodium cull cache
        assertTrue(PortalViewIrisPolicy.shouldInvalidateSodiumTerrainGraph(true, false));
        assertTrue(PortalViewIrisPolicy.shouldInvalidateSodiumTerrainGraph(false, true));
        assertTrue(PortalViewIrisPolicy.shouldInvalidateSodiumTerrainGraph(true, true));
        // Single-portal secondary dimension renderer stays fast without unnecessary cull-cache clears
        assertFalse(PortalViewIrisPolicy.shouldInvalidateSodiumTerrainGraph(false, false));

        // SodiumCompat.invalidateTerrainGraph must be a safe no-op for null or non-Sodium objects
        qouteall.imm_ptl.core.compat.sodium_compatibility.SodiumCompat.invalidateTerrainGraph(null);
        qouteall.imm_ptl.core.compat.sodium_compatibility.SodiumCompat.invalidateTerrainGraph(new Object());

        // When Sodium is on the test classpath (Fabric/NeoForge), verify the exact reflective targets exist
        try {
            Class<?> extClass = Class.forName("net.caffeinemc.mods.sodium.client.world.LevelRendererExtension");
            assertNotNull(extClass.getMethod("sodium$getWorldRenderer"));
            Class<?> swrClass = Class.forName("net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer");
            assertNotNull(swrClass.getMethod("scheduleTerrainUpdate"));
            java.lang.reflect.Field rsmField = swrClass.getDeclaredField("renderSectionManager");
            Class<?> rsmClass = rsmField.getType();
            assertNotNull(rsmClass.getDeclaredMethod("consumeCullTaskResults", boolean.class));
            assertNotNull(rsmClass.getDeclaredField("cullResults"));
            assertNotNull(rsmClass.getMethod("markGraphDirty"));
            assertNotNull(rsmClass.getMethod("notifyChangedCamera"));
            assertNotNull(rsmClass.getDeclaredMethod("invalidateRenderLists"));
        }
        catch (ClassNotFoundException ignored) {
            // Forge 26.1 does not bundle Sodium on the test classpath
        }
    }

    @Test
    void dimensionPoolInFlightSlotsCannotBeReusedOrEvictedUntilReleased() {
        DimensionPipelinePool<String, String> pool = new DimensionPipelinePool<>(2);
        long t0 = 1_000_000_000_000L;
        UUID childId = UUID.randomUUID();
        UUID parentId = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();

        // Child slot rendered in Nether on frame 1
        Slot<String, String> childSlot = new Slot<>("minecraft:the_nether", "p-child", "t-child", childId, 1L, t0);
        pool.add(childSlot);
        Slot<String, String> extraNether = new Slot<>("minecraft:the_nether", "p-extra", "t-extra", otherId, 1L, t0 + 1);
        pool.add(extraNether);

        // Pin childSlot as in-flight while parent composites childSlot's target
        pool.markInFlight(childSlot);
        assertTrue(childSlot.isInFlight());
        assertTrue(pool.hasActive());

        // Same-dimension reuse must skip in-flight childSlot (even on a later frame)
        assertSame(extraNether, pool.findReusable(parentId, "minecraft:the_nether", 2L));
        pool.markInFlight(extraNether);
        assertNull(pool.findReusable(parentId, "minecraft:the_nether", 2L));

        // Eviction at capacity must skip both in-flight slots (even if duplicate dimension & old frame)
        assertNull(pool.evictIfNeeded("minecraft:the_end", 2L));

        // Expiry, removeDimension, and removeAllInactive must preserve in-flight slots
        long wayLater = t0 + PortalViewIrisPolicy.IDLE_EXPIRY_NANOS * 10L;
        assertTrue(pool.removeExpiredExtras(wayLater, PortalViewIrisPolicy.IDLE_EXPIRY_NANOS).isEmpty());
        assertTrue(pool.removeDimension("minecraft:the_nether").isEmpty());
        assertTrue(pool.removeAllInactive().isEmpty());
        assertEquals(2, pool.size());

        // Nested pin refcounting: 2nd markInFlight requires 2 releases before slot becomes reusable/evictable
        pool.markInFlight(childSlot);
        pool.releaseInFlight(childSlot);
        assertTrue(childSlot.isInFlight());
        assertNull(pool.findReusable(childId, "minecraft:the_nether", 2L));

        // Releasing childSlot restores reuse and eviction
        pool.releaseInFlight(childSlot);
        assertFalse(childSlot.isInFlight());
        assertSame(childSlot, pool.findReusable(childId, "minecraft:the_nether", 2L));
        Slot<String, String> evicted = pool.evictIfNeeded("minecraft:the_end", 2L);
        assertSame(childSlot, evicted);
        assertEquals(1, pool.size());

        // clearAllInFlight unpins any remaining slots (defensive frame-boundary cleanup)
        pool.clearAllInFlight();
        assertFalse(extraNether.isInFlight());
        assertFalse(pool.hasActive());
        assertEquals(1, pool.removeAllInactive().size());
        assertTrue(pool.isEmpty());
    }

    @Test
    void portalViewRendererBytecodeHasNoEagerMinecraftFieldAndWiresShaderFallbackAndNestedIrisPolicies() throws Exception {
        ClassNode node;
        try (InputStream in = PortalViewIrisLifecycleTest.class.getClassLoader().getResourceAsStream(
            "qouteall/imm_ptl/core/render/portalview/PortalViewRenderer.class"
        )) {
            assertNotNull(in, "Compiled PortalViewRenderer.class not found");
            node = new ClassNode();
            new ClassReader(in).accept(node, 0);
        }

        // Item 2: no static Minecraft field and no Minecraft.getInstance() in <clinit>
        for (FieldNode f : node.fields) {
            assertFalse(
                "Lnet/minecraft/client/Minecraft;".equals(f.desc),
                "PortalViewRenderer must not hold a static Minecraft field: " + f.name
            );
        }

        boolean callsSlotFallback = false;
        boolean callsCollectNestedIris = false;
        boolean callsPostRenderIrisNested = false;
        boolean callsViewPassPolicy = false;
        boolean callsMaxShaderDepth = false;
        boolean callsTotalLiveShaderViews = false;
        boolean callsCanRenderLiveNested = false;
        boolean callsSubtreeBudget = false;
        boolean callsCutoffPlaceholders = false;
        boolean callsInvalidateSodiumPolicy = false;
        boolean callsSodiumInvalidateGraph = false;
        boolean readsEnableNestedShaderPortals = false;
        boolean callsPinTarget = false;
        boolean callsUnpinTarget = false;
        boolean callsMaxViewDepthInRenderLevelInto = false;
        int liveShaderViewsWritesInInner = 0;
        boolean writesPlaceholderOnlyInInner = false;

        for (MethodNode m : node.methods) {
            int lastNestedPortalViewCallIndex = -1;
            int firstAcquireIrisTargetIndex = -1;
            int lastDeferCompileInRenderLevelInto = -1;
            int lastReusableCheckInRenderLevelInto = -1;
            int insnIndex = 0;

            for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext(), insnIndex++) {
                if (insn instanceof FieldInsnNode fi) {
                    if ("qouteall/imm_ptl/core/IPGlobal".equals(fi.owner)
                        && "enableNestedShaderPortals".equals(fi.name)) {
                        readsEnableNestedShaderPortals = true;
                    }
                    if ("renderPortalViewInner".equals(m.name)) {
                        if ("qouteall/imm_ptl/core/render/portalview/PortalViewRenderer".equals(fi.owner)
                            && "liveShaderViewsThisFrame".equals(fi.name)
                            && insn.getOpcode() == org.objectweb.asm.Opcodes.PUTSTATIC) {
                            liveShaderViewsWritesInInner++;
                        }
                        if ("qouteall/imm_ptl/core/render/portalview/PortalViewRenderer$PortalView".equals(fi.owner)
                            && "placeholderOnly".equals(fi.name)
                            && insn.getOpcode() == org.objectweb.asm.Opcodes.PUTFIELD) {
                            writesPlaceholderOnlyInInner = true;
                        }
                    }
                }
                else if (insn instanceof MethodInsnNode mi) {
                    if ("<clinit>".equals(m.name)) {
                        assertFalse(
                            "net/minecraft/client/Minecraft".equals(mi.owner) && "getInstance".equals(mi.name),
                            "PortalViewRenderer.<clinit> must not eagerly call Minecraft.getInstance()"
                        );
                    }
                    if ("renderPortalViewInner".equals(m.name)) {
                        assertFalse(
                            "acquirePortalViewTarget".equals(mi.name),
                            "renderPortalViewInner must NOT acquire Iris target before nested child rendering"
                        );
                    }
                    if ("renderLevelInto".equals(m.name)) {
                        if ("qouteall/imm_ptl/core/render/portalview/PortalViewRenderer".equals(mi.owner)
                            && "renderPortalView".equals(mi.name)) {
                            lastNestedPortalViewCallIndex = insnIndex;
                        }
                        if ("acquirePortalViewTarget".equals(mi.name) && firstAcquireIrisTargetIndex < 0) {
                            firstAcquireIrisTargetIndex = insnIndex;
                        }
                        if ("shouldDeferFirstIrisCompile".equals(mi.name)) {
                            lastDeferCompileInRenderLevelInto = insnIndex;
                        }
                        if ("hasReusablePortalViewPipeline".equals(mi.name)) {
                            lastReusableCheckInRenderLevelInto = insnIndex;
                        }
                        if ("qouteall/imm_ptl/core/render/portalview/PortalViewRenderer$VrCameraPolicy".equals(mi.owner)
                            && "getEffectiveMaxViewDepth".equals(mi.name)) {
                            callsMaxViewDepthInRenderLevelInto = true;
                        }
                    }
                    if ("qouteall/imm_ptl/core/compat/iris_compatibility/IrisInterface$Invoker".equals(mi.owner)) {
                        if ("pinPortalViewTarget".equals(mi.name)) {
                            callsPinTarget = true;
                        }
                        else if ("unpinPortalViewTarget".equals(mi.name)) {
                            callsUnpinTarget = true;
                        }
                    }
                    if ("qouteall/imm_ptl/core/render/portalview/PortalViewIrisPolicy".equals(mi.owner)) {
                        if ("shouldUseShaderFallbackForSlot".equals(mi.name)) {
                            callsSlotFallback = true;
                        }
                        else if ("shouldCollectNestedIrisFallbackViews".equals(mi.name)) {
                            callsCollectNestedIris = true;
                        }
                        else if ("shouldDrawPostRenderIrisNestedViews".equals(mi.name)) {
                            callsPostRenderIrisNested = true;
                        }
                        else if ("shouldAddLevelRendererViewPass".equals(mi.name)) {
                            callsViewPassPolicy = true;
                        }
                        else if ("getEffectiveMaxShaderViewDepth".equals(mi.name)) {
                            callsMaxShaderDepth = true;
                        }
                        else if ("getEffectiveMaxTotalLiveShaderViews".equals(mi.name)) {
                            callsTotalLiveShaderViews = true;
                        }
                        else if ("canRenderLiveNestedIrisView".equals(mi.name)) {
                            callsCanRenderLiveNested = true;
                        }
                        else if ("computeFairSubtreeLiveShaderCap".equals(mi.name)) {
                            callsSubtreeBudget = true;
                        }
                        else if ("shouldCollectCutoffPlaceholderViews".equals(mi.name)) {
                            callsCutoffPlaceholders = true;
                        }
                        else if ("shouldInvalidateSodiumTerrainGraph".equals(mi.name)) {
                            callsInvalidateSodiumPolicy = true;
                        }
                    }
                    if ("qouteall/imm_ptl/core/compat/sodium_compatibility/SodiumCompat".equals(mi.owner)
                        && "invalidateTerrainGraph".equals(mi.name)) {
                        callsSodiumInvalidateGraph = true;
                    }
                }
            }

            if ("renderLevelInto".equals(m.name)) {
                assertTrue(lastNestedPortalViewCallIndex >= 0, "renderLevelInto must call renderPortalView for nested children");
                assertTrue(firstAcquireIrisTargetIndex >= 0, "renderLevelInto must call acquirePortalViewTarget");
                assertTrue(
                    lastNestedPortalViewCallIndex < firstAcquireIrisTargetIndex,
                    "Nested child rendering must finish before acquirePortalViewTarget in renderLevelInto"
                );
                assertTrue(
                    lastDeferCompileInRenderLevelInto > lastNestedPortalViewCallIndex
                        && lastDeferCompileInRenderLevelInto < firstAcquireIrisTargetIndex,
                    "renderLevelInto must re-check shouldDeferFirstIrisCompile after nested renderPortalView and before acquirePortalViewTarget"
                );
                assertTrue(
                    lastReusableCheckInRenderLevelInto > lastNestedPortalViewCallIndex
                        && lastReusableCheckInRenderLevelInto < firstAcquireIrisTargetIndex,
                    "renderLevelInto must re-check hasReusablePortalViewPipeline after nested renderPortalView and before acquirePortalViewTarget"
                );
            }
        }

        assertTrue(callsSlotFallback, "PortalViewRenderer must route 3rd+ shader portals via shouldUseShaderFallbackForSlot");
        assertTrue(callsCollectNestedIris, "PortalViewRenderer must collect nested Iris fallback portals");
        assertTrue(callsPostRenderIrisNested, "PortalViewRenderer must draw nested Iris fallback panes after final pass");
        assertTrue(callsViewPassPolicy, "PortalViewRenderer.shouldAddViewPass must delegate to shouldAddLevelRendererViewPass");
        assertTrue(readsEnableNestedShaderPortals, "PortalViewRenderer must check IPGlobal.enableNestedShaderPortals");
        assertTrue(callsMaxShaderDepth, "PortalViewRenderer must query getEffectiveMaxShaderViewDepth");
        assertTrue(callsMaxViewDepthInRenderLevelInto, "renderLevelInto must query VrCameraPolicy.getEffectiveMaxViewDepth for nested fallback collection");
        assertTrue(callsTotalLiveShaderViews, "PortalViewRenderer must query getEffectiveMaxTotalLiveShaderViews");
        assertTrue(callsCanRenderLiveNested, "PortalViewRenderer must check canRenderLiveNestedIrisView");
        assertTrue(callsSubtreeBudget, "PortalViewRenderer must allocate fair per-subtree shader budget via computeFairSubtreeLiveShaderCap");
        assertTrue(callsCutoffPlaceholders, "PortalViewRenderer must collect cutoff opaque placeholder panes via shouldCollectCutoffPlaceholderViews");
        assertTrue(callsInvalidateSodiumPolicy, "PortalViewRenderer must gate Sodium cull invalidation via shouldInvalidateSodiumTerrainGraph");
        assertTrue(callsSodiumInvalidateGraph, "PortalViewRenderer must invalidate Sodium terrain graph via SodiumCompat.invalidateTerrainGraph");

        // Bug 1 bytecode ordering contract: in onBeforeExtract finally, setupFog MUST execute BEFORE
        // SodiumCompat.invalidateTerrainGraph and LevelRenderer.update(Camera) so Sodium reads restored main fog.
        for (MethodNode m : node.methods) {
            if ("onBeforeExtract".equals(m.name)) {
                int setupFogIdx = -1;
                int invalidateSodiumIdx = -1;
                int levelUpdateIdx = -1;
                int idx = 0;
                for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext(), idx++) {
                    if (insn instanceof MethodInsnNode mi) {
                        if ("net/minecraft/client/renderer/fog/FogRenderer".equals(mi.owner)
                            && "setupFog".equals(mi.name)) {
                            setupFogIdx = idx;
                        }
                        else if ("qouteall/imm_ptl/core/compat/sodium_compatibility/SodiumCompat".equals(mi.owner)
                            && "invalidateTerrainGraph".equals(mi.name)) {
                            invalidateSodiumIdx = idx;
                        }
                        else if ("net/minecraft/client/renderer/LevelRenderer".equals(mi.owner)
                            && "update".equals(mi.name)) {
                            levelUpdateIdx = idx;
                        }
                    }
                }
                assertTrue(setupFogIdx >= 0, "onBeforeExtract must restore main fog via FogRenderer.setupFog");
                assertTrue(invalidateSodiumIdx >= 0, "onBeforeExtract must call SodiumCompat.invalidateTerrainGraph");
                assertTrue(levelUpdateIdx >= 0, "onBeforeExtract must call mc.levelRenderer.update(camera)");
                assertTrue(
                    setupFogIdx < invalidateSodiumIdx && invalidateSodiumIdx < levelUpdateIdx,
                    "onBeforeExtract must restore main fog BEFORE invalidating Sodium and calling mc.levelRenderer.update(camera)"
                );
            }
        }
        assertTrue(callsPinTarget, "PortalViewRenderer must pin live nested Iris targets via pinPortalViewTarget");
        assertTrue(callsUnpinTarget, "PortalViewRenderer must unpin nested Iris targets via unpinPortalViewTarget");
        assertTrue(liveShaderViewsWritesInInner >= 2, "renderPortalViewInner must both reserve and roll back liveShaderViewsThisFrame on null target");
        assertTrue(writesPlaceholderOnlyInInner, "renderPortalViewInner must mark deferred parent fallback views with placeholderOnly");

        // Bug 2 bytecode contract: recoverFromFailedView, onBeforeExtract, and renderLevelInto must unwind ModelViewStack
        boolean restoreInRecover = false;
        boolean restoreInOnBeforeExtract = false;
        boolean restoreInRenderLevelInto = false;
        for (MethodNode m : node.methods) {
            for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode mi
                    && "qouteall/imm_ptl/core/render/portalview/PortalViewRenderer".equals(mi.owner)
                    && "restoreModelViewStack".equals(mi.name)) {
                    if ("recoverFromFailedView".equals(m.name)) {
                        restoreInRecover = true;
                    }
                    else if ("onBeforeExtract".equals(m.name)) {
                        restoreInOnBeforeExtract = true;
                    }
                    else if ("renderLevelInto".equals(m.name)) {
                        restoreInRenderLevelInto = true;
                    }
                }
            }
        }
        assertTrue(restoreInRecover, "recoverFromFailedView must call restoreModelViewStack");
        assertTrue(restoreInOnBeforeExtract, "onBeforeExtract must call restoreModelViewStack on failure");
        assertTrue(restoreInRenderLevelInto, "renderLevelInto must call restoreModelViewStack when render fails");

        // Top-level Iris pinning contract: renderPortalViewInner pins every live Iris view, and
        // onAfterMainLevelRender + endFrame unpin persistent top-level views reliably.
        boolean pinInInner = false;
        boolean unpinInAfterMainLevel = false;
        boolean unpinInEndFrame = false;
        for (MethodNode m : node.methods) {
            for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode mi) {
                    if ("renderPortalViewInner".equals(m.name)
                        && "pinPortalViewTarget".equals(mi.name)) {
                        pinInInner = true;
                    }
                    if ("unpinPersistentViews".equals(mi.name)) {
                        if ("onAfterMainLevelRender".equals(m.name)) {
                            unpinInAfterMainLevel = true;
                        }
                        else if ("endFrame".equals(m.name)) {
                            unpinInEndFrame = true;
                        }
                    }
                }
            }
        }
        assertTrue(pinInInner, "renderPortalViewInner must pin every committed Iris view target");
        assertTrue(unpinInAfterMainLevel, "onAfterMainLevelRender must unpin top-level Iris views after compositing");
        assertTrue(unpinInEndFrame, "endFrame must defensively unpin any remaining persistent Iris views");
    }

    @Test
    void restoreModelViewStackUnwindsLeakedPushesAndRestoresSavedMatrix() {
        org.joml.Matrix4fStack stack = new org.joml.Matrix4fStack(4);
        org.joml.Matrix4f savedIdentity = new org.joml.Matrix4f(stack);

        // Simulate a failed LevelRenderer.addMainPass that pushed portal camera rotations without popping
        stack.pushMatrix().rotateY(0.75f).rotateX(-0.4f).translate(1.0f, -2.0f, 3.0f);
        stack.pushMatrix().rotateZ(1.1f);

        PortalViewRenderer.restoreModelViewStack(stack, savedIdentity);
        assertTrue(stack.equals(savedIdentity, 1e-6f), "Stack matrix must be restored to saved identity");
        assertThrows(IllegalStateException.class, stack::popMatrix, "Stack depth must be unwound back to 0");

        // Verify all stack slots are usable again (no leaked depth toward max stack size)
        for (int i = 0; i < 3; i++) {
            stack.pushMatrix();
        }
        for (int i = 0; i < 3; i++) {
            stack.popMatrix();
        }

        // Verify non-identity saved matrix is preserved and null saved resets cleanly to identity
        org.joml.Matrix4f customSaved = new org.joml.Matrix4f().translate(4.0f, 5.0f, 6.0f);
        stack.set(customSaved);
        stack.pushMatrix().rotateX(0.9f);
        PortalViewRenderer.restoreModelViewStack(stack, customSaved);
        assertTrue(stack.equals(customSaved, 1e-6f), "Stack matrix must match saved non-identity transform");
        assertThrows(IllegalStateException.class, stack::popMatrix);

        stack.pushMatrix().rotateY(0.5f);
        PortalViewRenderer.restoreModelViewStack(stack, null);
        assertTrue(stack.equals(new org.joml.Matrix4f(), 1e-6f), "Null saved matrix must restore identity");
        assertThrows(IllegalStateException.class, stack::popMatrix);

        // Null stack must be a safe no-op
        PortalViewRenderer.restoreModelViewStack(null, customSaved);
    }

    @Test
    void irisViewPipelinesEnsureSizedTargetResizesInPlaceWithoutDestroyingTarget() throws Exception {
        ClassNode node;
        try (InputStream in = PortalViewIrisLifecycleTest.class.getClassLoader().getResourceAsStream(
            "qouteall/imm_ptl/core/compat/iris_portal_view/IrisViewPipelines.class"
        )) {
            assertNotNull(in, "Compiled IrisViewPipelines.class not found");
            node = new ClassNode();
            new ClassReader(in).accept(node, 0);
        }

        MethodNode ensureSizedTarget = null;
        for (MethodNode m : node.methods) {
            if ("ensureSizedTarget".equals(m.name)) {
                ensureSizedTarget = m;
                break;
            }
        }
        assertNotNull(ensureSizedTarget, "IrisViewPipelines.ensureSizedTarget method not found");

        boolean callsResizeInPlace = false;
        boolean callsDestroyBuffers = false;
        for (AbstractInsnNode insn = ensureSizedTarget.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode mi) {
                if ("resize".equals(mi.name) && "(II)V".equals(mi.desc)) {
                    callsResizeInPlace = true;
                }
                if ("destroyBuffers".equals(mi.name)) {
                    callsDestroyBuffers = true;
                }
            }
        }
        assertTrue(
            callsResizeInPlace,
            "ensureSizedTarget must call existing.resize(width, height) in-place so Iris bumps depthBufferVersion"
        );
        assertFalse(
            callsDestroyBuffers,
            "ensureSizedTarget must NOT destroy and replace an existing TextureTarget on window resize"
        );
    }
}
