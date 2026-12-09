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
        assertEquals(6, PortalViewIrisPolicy.MAX_CACHED_PIPELINES);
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

        // Same Frame 3: second Nether portal faceC visible simultaneously -> nether-0 already used on frame 3!
        assertNull(pool.findReusable(faceC, "minecraft:the_nether", 3L));
        Slot<String, String> nether1 = new Slot<>("minecraft:the_nether", "pipe-n1", "target-n1", faceC, 3L, t + 3);
        pool.add(nether1);
        assertEquals(2, pool.countForDimension("minecraft:the_nether"));

        // Frame 4: both faceB and faceC visible -> each keeps its own exact-UUID slot
        assertSame(nether0, pool.findReusable(faceB, "minecraft:the_nether", 4L));
        assertFalse(pool.markUsed(nether0, faceB, 4L, t + 4));
        assertSame(nether1, pool.findReusable(faceC, "minecraft:the_nether", 4L));
        assertFalse(pool.markUsed(nether1, faceC, 4L, t + 5));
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
        assertEquals(3, PortalViewIrisPolicy.MAX_NESTED_SHADER_DEPTH);
        assertEquals(4, PortalViewIrisPolicy.MAX_LIVE_SHADER_VIEWS_WITH_NESTING);

        // Depth scaling when opt-in is true vs false vs reduced
        assertEquals(0, PortalViewIrisPolicy.getEffectiveMaxShaderViewDepth(false, 0, true));
        assertEquals(1, PortalViewIrisPolicy.getEffectiveMaxShaderViewDepth(false, 1, true));
        assertEquals(2, PortalViewIrisPolicy.getEffectiveMaxShaderViewDepth(false, 2, true));
        assertEquals(3, PortalViewIrisPolicy.getEffectiveMaxShaderViewDepth(false, 3, true));
        assertEquals(3, PortalViewIrisPolicy.getEffectiveMaxShaderViewDepth(false, 10, true));
        assertEquals(1, PortalViewIrisPolicy.getEffectiveMaxShaderViewDepth(false, 10, false));
        assertEquals(1, PortalViewIrisPolicy.getEffectiveMaxShaderViewDepth(true, 10, true));

        // Live shader view totals and top-level view caps
        assertEquals(2, PortalViewIrisPolicy.getEffectiveMaxViewsWithShaders(false));
        assertEquals(1, PortalViewIrisPolicy.getEffectiveMaxViewsWithShaders(true));
        assertEquals(4, PortalViewIrisPolicy.getEffectiveMaxTotalLiveShaderViews(false, true));
        assertEquals(2, PortalViewIrisPolicy.getEffectiveMaxTotalLiveShaderViews(false, false));
        assertEquals(1, PortalViewIrisPolicy.getEffectiveMaxTotalLiveShaderViews(true, true));
        assertEquals(1, PortalViewIrisPolicy.getEffectiveMaxTotalLiveShaderViews(true, false));

        // Single top-level portal (0 remaining top-level reserved): full subtree budget = 4
        int singlePortalSubtreeBudget = PortalViewIrisPolicy.computeAvailableLiveShaderBudgetForSubtree(4, 0);
        assertEquals(4, singlePortalSubtreeBudget);
        assertTrue(PortalViewIrisPolicy.canRenderLiveNestedIrisView(true, true, 1, 3, 1, singlePortalSubtreeBudget));
        assertTrue(PortalViewIrisPolicy.canRenderLiveNestedIrisView(true, true, 2, 3, 3, singlePortalSubtreeBudget));
        // Clean opaque pane fallback once depth (3) or live shader budget (4) is hit
        assertFalse(PortalViewIrisPolicy.canRenderLiveNestedIrisView(true, true, 3, 3, 2, singlePortalSubtreeBudget));
        assertFalse(PortalViewIrisPolicy.canRenderLiveNestedIrisView(true, true, 2, 3, 4, singlePortalSubtreeBudget));
        assertFalse(PortalViewIrisPolicy.canRenderLiveNestedIrisView(false, true, 1, 3, 1, singlePortalSubtreeBudget));

        // Two top-level portals: portal 0 reserves 1 slot for portal 1, so portal 0's subtree budget = 3
        // (leaving 1 slot guaranteed for top-level portal 1 without starvation)
        int twoPortalFirstSubtreeBudget = PortalViewIrisPolicy.computeAvailableLiveShaderBudgetForSubtree(4, 1);
        assertEquals(3, twoPortalFirstSubtreeBudget);
        assertTrue(PortalViewIrisPolicy.canRenderLiveNestedIrisView(true, true, 1, 3, 2, twoPortalFirstSubtreeBudget));
        assertFalse(PortalViewIrisPolicy.canRenderLiveNestedIrisView(true, true, 1, 3, 3, twoPortalFirstSubtreeBudget));
        assertEquals(0, PortalViewIrisPolicy.computeAvailableLiveShaderBudgetForSubtree(1, 3));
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
                        else if ("computeAvailableLiveShaderBudgetForSubtree".equals(mi.name)) {
                            callsSubtreeBudget = true;
                        }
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
        assertTrue(callsSubtreeBudget, "PortalViewRenderer must reserve top-level shader budget via computeAvailableLiveShaderBudgetForSubtree");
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
