package qouteall.imm_ptl.core.compat;

import qouteall.imm_ptl.core.platform_specific.EarlyPlatformCheck;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface.WorldSettingsSnapshot;
import qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface.WorldSettingsTracker;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PortalCompatMixinsTest {
    @Test
    void skipsAllChangedOnlyWhenSpecificExtractorMatchesCompleteWorldRenderingSettings() {
        Object overworldExtractor = new Object();
        Object netherExtractor = new Object();
        Object stateIdsA = new Object();
        Object stateIdsB = new Object();
        Object typeIdsA = new Object();
        Object typeIdsB = new Object();
        Object emptyTypeIds = new Object();
        Object irisFormat = new Object();
        Object compactFormat = new Object();

        WorldSettingsSnapshot vanilla = new WorldSettingsSnapshot(
            null, emptyTypeIds, compactFormat, 1.0f, false, false, false
        );
        WorldSettingsSnapshot packA = new WorldSettingsSnapshot(
            stateIdsA, typeIdsA, irisFormat, 0.8f, false, true, false
        );
        WorldSettingsSnapshot packB = new WorldSettingsSnapshot(
            stateIdsB, typeIdsB, irisFormat, 0.8f, false, true, false
        );

        WorldSettingsTracker tracker = new WorldSettingsTracker();

        // Main world or portal view render: skip once that exact extractor is synced to complete settings
        tracker.recordSynced(overworldExtractor, packA);
        assertTrue(tracker.shouldSkipAllChanged(overworldExtractor, packA));

        // Unknown / unsynced extractor: must not skip
        assertFalse(tracker.shouldSkipAllChanged(netherExtractor, packA));

        // Incomplete material maps: must not skip
        WorldSettingsSnapshot incompleteA = new WorldSettingsSnapshot(
            null, typeIdsA, irisFormat, 0.8f, false, true, false
        );
        WorldSettingsSnapshot incompleteB = new WorldSettingsSnapshot(
            stateIdsA, null, irisFormat, 0.8f, false, true, false
        );
        tracker.recordSynced(netherExtractor, incompleteA);
        assertFalse(tracker.shouldSkipAllChanged(netherExtractor, incompleteA));
        tracker.recordSynced(netherExtractor, incompleteB);
        assertFalse(tracker.shouldSkipAllChanged(netherExtractor, incompleteB));

        // Same-dimension portal or synced secondary dimension with identical settings: skip
        tracker.recordSynced(netherExtractor, packA);
        assertTrue(tracker.shouldSkipAllChanged(overworldExtractor, packA));
        assertTrue(tracker.shouldSkipAllChanged(netherExtractor, packA));

        // Scenario A: Shaders OFF -> ON or Pack A -> Pack B while looking away from portal.
        // Overworld reloads to Pack B first, updating global WorldRenderingSettings, while Nether
        // is still synced to Vanilla / Pack A: Nether MUST NOT skip allChanged().
        tracker.recordSynced(overworldExtractor, packB);
        assertTrue(tracker.shouldSkipAllChanged(overworldExtractor, packB));
        assertFalse(tracker.shouldSkipAllChanged(netherExtractor, packB));

        // After Nether reloads once for Pack B, subsequent portal views or crossings skip
        tracker.recordSynced(netherExtractor, packB);
        assertTrue(tracker.shouldSkipAllChanged(netherExtractor, packB));

        // Unload/clear resets tracking for that extractor only
        tracker.clearExtractor(netherExtractor);
        assertFalse(tracker.shouldSkipAllChanged(netherExtractor, packB));
        assertTrue(tracker.shouldSkipAllChanged(overworldExtractor, packB));

        // Shaders OFF -> ON transition: Nether created under Vanilla must not skip under Pack A
        tracker.recordSynced(netherExtractor, vanilla);
        assertFalse(tracker.shouldSkipAllChanged(netherExtractor, packA));
    }

    @Test
    void doesNotSkipWhenNonMaterialWorldRenderingSettingsChange() {
        Object extractor = new Object();
        Object stateIds = new Object();
        Object typeIds = new Object();
        Object formatA = new Object();
        Object formatB = new Object();

        WorldSettingsSnapshot base = new WorldSettingsSnapshot(
            stateIds, typeIds, formatA, 0.8f, false, true, false
        );
        WorldSettingsTracker tracker = new WorldSettingsTracker();
        tracker.recordSynced(extractor, base);
        assertTrue(tracker.shouldSkipAllChanged(extractor, base));

        // Every one of the 5 non-material reload-triggering settings must invalidate the skip
        assertFalse(tracker.shouldSkipAllChanged(
            extractor, new WorldSettingsSnapshot(stateIds, typeIds, formatB, 0.8f, false, true, false)
        ));
        assertFalse(tracker.shouldSkipAllChanged(
            extractor, new WorldSettingsSnapshot(stateIds, typeIds, formatA, 0.5f, false, true, false)
        ));
        assertFalse(tracker.shouldSkipAllChanged(
            extractor, new WorldSettingsSnapshot(stateIds, typeIds, formatA, 0.8f, true, true, false)
        ));
        assertFalse(tracker.shouldSkipAllChanged(
            extractor, new WorldSettingsSnapshot(stateIds, typeIds, formatA, 0.8f, false, false, false)
        ));
        assertFalse(tracker.shouldSkipAllChanged(
            extractor, new WorldSettingsSnapshot(stateIds, typeIds, formatA, 0.8f, false, true, true)
        ));
    }

    @Test
    void detectsPreExtractResyncWhenShadersAreDisabledAndReenabled() {
        Object overworldExtractor = new Object();
        Object netherExtractor = new Object();
        Object stateIdsA = new Object();
        Object typeIdsA = new Object();
        Object emptyTypeIds = new Object();
        Object irisFormat = new Object();
        Object compactFormat = new Object();

        WorldSettingsSnapshot packA = new WorldSettingsSnapshot(
            stateIdsA, typeIdsA, irisFormat, 0.8f, false, true, false
        );
        // Pack A right after IrisRenderingPipeline.<init> before beginLevelRendering sets blockTypeIds
        WorldSettingsSnapshot packAPreBegin = new WorldSettingsSnapshot(
            stateIdsA, emptyTypeIds, irisFormat, 0.8f, false, true, false
        );
        // VanillaRenderingPipeline resets vertexFormat/blockTypeIds/AO/flags but leaves blockStateIds non-null
        WorldSettingsSnapshot vanillaAfterPackA = new WorldSettingsSnapshot(
            stateIdsA, emptyTypeIds, compactFormat, 1.0f, false, false, false
        );

        WorldSettingsTracker tracker = new WorldSettingsTracker();
        tracker.recordSynced(overworldExtractor, packA);
        tracker.recordSynced(netherExtractor, packA);

        // User disables shaders: Overworld reloads to vanilla, Nether is still on Iris extended vertex format
        tracker.recordSynced(overworldExtractor, vanillaAfterPackA);
        assertFalse(tracker.needsPreExtractResync(false, overworldExtractor, vanillaAfterPackA));
        assertTrue(tracker.needsPreExtractResync(false, netherExtractor, vanillaAfterPackA));

        // After Nether resyncs once to vanilla, no further resync is needed
        tracker.recordSynced(netherExtractor, vanillaAfterPackA);
        assertFalse(tracker.needsPreExtractResync(false, netherExtractor, vanillaAfterPackA));

        // User re-enables Pack A: Overworld reloads to packAPreBegin (irisFormat), Nether is still on COMPACT.
        // Before Nether's extract() runs, Nether MUST resync vertexFormat so Sodium's GlBufferArena (stride 36)
        // does not receive stale COMPACT (stride 20) chunk uploads and throw IllegalArgumentException in GpuBuffer.slice.
        tracker.recordSynced(overworldExtractor, packAPreBegin);
        assertFalse(tracker.needsPreExtractResync(true, overworldExtractor, packAPreBegin));
        assertTrue(tracker.needsPreExtractResync(true, netherExtractor, packAPreBegin));

        // Even after a portal view populates blockTypeIds (packA), Overworld already has matching irisFormat,
        // so pre-extract does NOT trigger a redundant reload on Overworld before beginLevelRendering runs.
        assertFalse(tracker.needsPreExtractResync(true, overworldExtractor, packA));

        // User re-enables Pack A: Nether (still on COMPACT before resync) also MUST NOT skip allChanged()
        assertFalse(tracker.shouldSkipAllChanged(netherExtractor, packA));
    }

    @Test
    void glassGuardOnlyTargetsAnUnguardedWorkerResubmission() {
        ClassNode node = new ClassNode();
        assertFalse(IPCompatMixinPlugin.matchesGlassRemoteScene(node));
        String owner = "net/minecraft/server/MinecraftServer";
        MethodNode handler = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "onLightChanged",
            "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/LightLayer;"
                + "Lnet/minecraft/core/SectionPos;)V", null, null);
        node.methods.add(handler);
        handler.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, owner, "isSameThread", "()Z", false));
        assertFalse(IPCompatMixinPlugin.matchesGlassRemoteScene(node));
        handler.instructions.add(new MethodInsnNode(
            Opcodes.INVOKEVIRTUAL, owner, "execute", "(Ljava/lang/Runnable;)V", false
        ));
        assertTrue(IPCompatMixinPlugin.matchesGlassRemoteScene(node));
        handler.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, owner, "isStopped", "()Z", false));
        assertFalse(IPCompatMixinPlugin.matchesGlassRemoteScene(node));
    }

    @Test
    void matchesEuphoriaDimensionShaderRefreshBytecodeContract() {
        ClassNode empty = new ClassNode();
        assertFalse(IPCompatMixinPlugin.matchesEuphoriaDimensionShaderRefresh(empty));

        ClassNode wrongDesc = new ClassNode();
        wrongDesc.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "beforePreparePipeline", "(Ljava/lang/String;)V", null, null));
        assertFalse(IPCompatMixinPlugin.matchesEuphoriaDimensionShaderRefresh(wrongDesc));

        for (String methodName : List.of("beforePreparePipeline", "onSetLevelReturn", "processPending")) {
            ClassNode single = new ClassNode();
            single.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, methodName, "()V", null, null));
            assertTrue(IPCompatMixinPlugin.matchesEuphoriaDimensionShaderRefresh(single), "Expected match for " + methodName);
        }

        ClassNode applySwapOnly = new ClassNode();
        applySwapOnly.methods.add(new MethodNode(
            Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "applySwap", "(Ljava/lang/String;Z)V", null, null
        ));
        assertTrue(IPCompatMixinPlugin.matchesEuphoriaDimensionShaderRefresh(applySwapOnly));
    }

    @Test
    void matchesLitematicaAndSodiumBytecodeContracts() {
        ClassNode emptyLr = new ClassNode();
        ClassNode emptyLitematica = new ClassNode();
        assertFalse(IPCompatMixinPlugin.matchesLitematicaRenderer(emptyLitematica));
        assertFalse(IPCompatMixinPlugin.matchesLitematicaLevelRenderer(emptyLr, emptyLitematica));

        ClassNode litematicaWithClose = new ClassNode();
        litematicaWithClose.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "onClose", "()V", null, null));
        assertTrue(IPCompatMixinPlugin.matchesLitematicaRenderer(litematicaWithClose));

        ClassNode lrOnlyClose = new ClassNode();
        lrOnlyClose.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "close", "()V", null, null));
        assertFalse(IPCompatMixinPlugin.matchesLitematicaLevelRenderer(lrOnlyClose, litematicaWithClose));

        lrOnlyClose.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "endFrame", "()V", null, null));
        assertTrue(IPCompatMixinPlugin.matchesLitematicaLevelRenderer(lrOnlyClose, litematicaWithClose));

        ClassNode sodiumWr = new ClassNode();
        assertFalse(IPCompatMixinPlugin.matchesSodiumWorldRenderer(sodiumWr));
        sodiumWr.methods.add(new MethodNode(
            Opcodes.ACC_PUBLIC, "setLevel", "(Lnet/minecraft/client/multiplayer/ClientLevel;)V", null, null
        ));
        assertFalse(IPCompatMixinPlugin.matchesSodiumWorldRenderer(sodiumWr));
        sodiumWr.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "reload", "()V", null, null));
        assertTrue(IPCompatMixinPlugin.matchesSodiumWorldRenderer(sodiumWr));

        ClassNode extractor = new ClassNode();
        ClassNode extension = new ClassNode();
        assertFalse(IPCompatMixinPlugin.matchesSodiumLevelExtractor(extractor, extension));
        extractor.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "allChanged", "()V", null, null));
        extractor.fields.add(new FieldNode(
            Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL,
            "levelRenderer",
            "Lnet/minecraft/client/renderer/LevelRenderer;",
            null,
            null
        ));
        assertFalse(IPCompatMixinPlugin.matchesSodiumLevelExtractor(extractor, extension));
        extension.methods.add(new MethodNode(
            Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT,
            "sodium$getWorldRenderer",
            "()Lnet/caffeinemc/mods/sodium/client/render/SodiumWorldRenderer;",
            null,
            null
        ));
        assertTrue(IPCompatMixinPlugin.matchesSodiumLevelExtractor(extractor, extension));
    }

    @Test
    void matchesIrisRenderingPipelineAllChangedContract() {
        ClassNode noMethod = new ClassNode();
        assertFalse(IPCompatMixinPlugin.matchesIrisRenderingPipeline(noMethod));

        ClassNode zeroCalls = new ClassNode();
        zeroCalls.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "beginLevelRendering", "()V", null, null));
        assertFalse(IPCompatMixinPlugin.matchesIrisRenderingPipeline(zeroCalls));

        ClassNode oneCall = new ClassNode();
        MethodNode m1 = new MethodNode(Opcodes.ACC_PUBLIC, "beginLevelRendering", "()V", null, null);
        m1.instructions.add(new MethodInsnNode(
            Opcodes.INVOKEVIRTUAL,
            "net/minecraft/client/renderer/extract/LevelExtractor",
            "allChanged",
            "()V",
            false
        ));
        oneCall.methods.add(m1);
        assertTrue(IPCompatMixinPlugin.matchesIrisRenderingPipeline(oneCall));

        ClassNode twoCalls = new ClassNode();
        MethodNode m2 = new MethodNode(Opcodes.ACC_PUBLIC, "beginLevelRendering", "()V", null, null);
        m2.instructions.add(new MethodInsnNode(
            Opcodes.INVOKEVIRTUAL,
            "net/minecraft/client/renderer/extract/LevelExtractor",
            "allChanged",
            "()V",
            false
        ));
        m2.instructions.add(new MethodInsnNode(
            Opcodes.INVOKEVIRTUAL,
            "net/minecraft/client/renderer/extract/LevelExtractor",
            "allChanged",
            "()V",
            false
        ));
        twoCalls.methods.add(m2);
        assertFalse(IPCompatMixinPlugin.matchesIrisRenderingPipeline(twoCalls));
    }

    @Test
    void matchesIrisLevelExtractorAndSoundPhysicsContracts() {
        ClassNode partialExtractor = new ClassNode();
        partialExtractor.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "allChanged", "()V", null, null));
        assertFalse(IPCompatMixinPlugin.matchesIrisLevelExtractor(partialExtractor));

        partialExtractor.methods.add(new MethodNode(
            Opcodes.ACC_PUBLIC,
            "setLevel",
            "(Lnet/minecraft/client/multiplayer/ClientLevel;)V",
            null,
            null
        ));
        assertFalse(IPCompatMixinPlugin.matchesIrisLevelExtractor(partialExtractor));

        partialExtractor.methods.add(new MethodNode(
            Opcodes.ACC_PUBLIC,
            "extract",
            "(Lnet/minecraft/client/DeltaTracker;Lnet/minecraft/client/Camera;F)V",
            null,
            null
        ));
        assertTrue(IPCompatMixinPlugin.matchesIrisLevelExtractor(partialExtractor));

        ClassNode emptySoundPhysics = new ClassNode();
        assertFalse(IPCompatMixinPlugin.matchesSoundPhysicsLevelAccessUtils(emptySoundPhysics));

        ClassNode validSoundPhysics = new ClassNode();
        MethodNode proxyMethod = new MethodNode(
            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
            "getClientLevelProxy",
            "(Lnet/minecraft/client/Minecraft;)Lcom/sonicether/soundphysics/world/ClientLevelProxy;",
            null,
            null
        );
        proxyMethod.instructions.add(new FieldInsnNode(
            Opcodes.GETFIELD,
            "net/minecraft/client/Minecraft",
            "level",
            "Lnet/minecraft/client/multiplayer/ClientLevel;"
        ));
        validSoundPhysics.methods.add(proxyMethod);
        assertTrue(IPCompatMixinPlugin.matchesSoundPhysicsLevelAccessUtils(validSoundPhysics));

        ClassNode partialFwa = new ClassNode();
        assertFalse(IPCompatMixinPlugin.matchesFancyWorldAnimationsClient(partialFwa));
        partialFwa.fields.add(new FieldNode(
            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
            "animations",
            "Lfr/madu59/fwa/Animations;",
            null,
            null
        ));
        partialFwa.methods.add(new MethodNode(
            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
            "onBlockUpdate",
            "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;"
                + "Lnet/minecraft/world/level/block/state/BlockState;Z)V",
            null,
            null
        ));
        assertFalse(IPCompatMixinPlugin.matchesFancyWorldAnimationsClient(partialFwa));
        partialFwa.methods.add(new MethodNode(
            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
            "render",
            "(Lfr/madu59/fwa/rendering/AnimationRenderingContext;)V",
            null,
            null
        ));
        assertTrue(IPCompatMixinPlugin.matchesFancyWorldAnimationsClient(partialFwa));
    }

    @Test
    void irisPipelineManagerMixinRunsAheadOfDefaultPriorityMixins() throws IOException {
        ClassNode node = readClassNode("qouteall/imm_ptl/core/compat/mixin/iris/MixinIrisPipelineManager.class");
        Map<String, Object> mixinAnn = getAnnotationValues(node.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Mixin;");
        assertNotNull(mixinAnn, "@Mixin annotation missing");
        Integer priority = (Integer) mixinAnn.get("priority");
        assertNotNull(priority, "Explicit @Mixin priority must be set");
        assertTrue(priority < 1000, "MixinIrisPipelineManager priority must be < 1000, got " + priority);

        MethodNode cameraMethod = findMethod(node, "ip_cameraPipeline");
        assertNotNull(cameraMethod, "ip_cameraPipeline method missing");
        Map<String, Object> injectAnn = getAnnotationValues(
            cameraMethod.visibleAnnotations, "Lorg/spongepowered/asm/mixin/injection/Inject;"
        );
        assertNotNull(injectAnn, "@Inject annotation missing on ip_cameraPipeline");
        assertEquals(List.of("preparePipeline"), injectAnn.get("method"));
        assertEquals(Boolean.TRUE, injectAnn.get("cancellable"));
        assertEquals(0, injectAnn.get("require"));
        Integer order = (Integer) injectAnn.get("order");
        assertNotNull(order, "Explicit @Inject order must be set");
        assertTrue(order < 1000, "ip_cameraPipeline @Inject order must be < 1000, got " + order);

        MethodNode skipPrepareAllChanged = findMethod(node, "ip_skipRedundantPreparePipelineAllChanged");
        assertNotNull(skipPrepareAllChanged, "ip_skipRedundantPreparePipelineAllChanged method missing");
        Map<String, Object> wrapAnn = getAnnotationValues(
            skipPrepareAllChanged.visibleAnnotations,
            "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;"
        );
        assertNotNull(wrapAnn, "@WrapOperation annotation missing on ip_skipRedundantPreparePipelineAllChanged");
        assertEquals(List.of("preparePipeline"), wrapAnn.get("method"));
        assertEquals(0, wrapAnn.get("require"));
    }

    @Test
    void compatMixinsAreRegisteredInMixinConfigWithExpectedTargets() throws IOException {
        String json;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("imm_ptl_compat.mixins.json")) {
            assertNotNull(in, "imm_ptl_compat.mixins.json not found on classpath");
            json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertTrue(json.contains("\"iris.MixinIrisPipelineManager\""));
        assertTrue(json.contains("\"iris.MixinIrisRenderingPipeline\""));
        assertTrue(json.contains("\"iris.MixinIrisLevelExtractor\""));
        assertTrue(json.contains("\"iris.MixinIrisShadowRenderer\""));
        assertTrue(json.contains("\"euphoria.MixinEuphoriaDimensionShaderRefresh\""));
        assertTrue(json.contains("\"fwa.MixinFancyWorldAnimationsClient\""));
        assertTrue(json.contains("\"litematica.MixinLitematicaLevelRenderer\""));
        assertTrue(json.contains("\"litematica.MixinLitematicaRenderer\""));
        assertTrue(json.contains("\"sodium.MixinSodiumWorldRenderer\""));
        assertTrue(json.contains("\"sodium.MixinSodiumLevelExtractor\""));
        assertTrue(json.contains("\"soundphysics.MixinSoundPhysicsLevelAccessUtils\""));
        assertTrue(json.contains("\"voxy.MixinVoxyLevelRenderer\""));
        assertTrue(json.contains("\"voxy.MixinVoxyClientSessionEvents\""));

        ClassNode euphoriaMixin = readClassNode(
            "qouteall/imm_ptl/core/compat/mixin/euphoria/MixinEuphoriaDimensionShaderRefresh.class"
        );
        assertNotNull(getAnnotationValues(euphoriaMixin.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Pseudo;"));
        Map<String, Object> euphoriaTarget = getAnnotationValues(
            euphoriaMixin.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Mixin;"
        );
        assertEquals(
            List.of("com.euphoriapatches.euphoria_patcher.integration.iris.DimensionShaderRefresh"),
            euphoriaTarget.get("targets")
        );
        assertNotNull(findMethod(euphoriaMixin, "ip_skipEquivalentDimensionSwap"));

        ClassNode litematicaLrMixin = readClassNode(
            "qouteall/imm_ptl/core/compat/mixin/litematica/MixinLitematicaLevelRenderer.class"
        );
        assertNotNull(findMethod(litematicaLrMixin, "ip_guardLitematicaSecondaryClose"));
        assertNotNull(findMethod(litematicaLrMixin, "ip_guardLitematicaSecondaryEndFrame"));

        ClassNode litematicaRendererMixin = readClassNode(
            "qouteall/imm_ptl/core/compat/mixin/litematica/MixinLitematicaRenderer.class"
        );
        assertNotNull(getAnnotationValues(litematicaRendererMixin.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Pseudo;"));
        Map<String, Object> litematicaTarget = getAnnotationValues(
            litematicaRendererMixin.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Mixin;"
        );
        assertEquals(
            List.of("fi.dy.masa.litematica.render.LitematicaRenderer"),
            litematicaTarget.get("targets")
        );
        assertNotNull(findMethod(litematicaRendererMixin, "ip_skipOnCloseForSecondaryLevelRenderer"));
        assertNotNull(findMethod(litematicaRendererMixin, "ip_skipOnEndFrameForSecondaryLevelRenderer"));

        ClassNode sodiumWrMixin = readClassNode(
            "qouteall/imm_ptl/core/compat/mixin/sodium/MixinSodiumWorldRenderer.class"
        );
        assertNotNull(findMethod(sodiumWrMixin, "ip_markFreshSecondaryWorldRenderer"));
        assertNotNull(findMethod(sodiumWrMixin, "ip_skipRedundantInitialReload"));

        ClassNode sodiumExtractorMixin = readClassNode(
            "qouteall/imm_ptl/core/compat/mixin/sodium/MixinSodiumLevelExtractor.class"
        );
        assertNotNull(findMethod(sodiumExtractorMixin, "ip_clearSkipOnExplicitAllChanged"));

        ClassNode fwaMixin = readClassNode(
            "qouteall/imm_ptl/core/compat/mixin/fwa/MixinFancyWorldAnimationsClient.class"
        );
        assertNotNull(getAnnotationValues(fwaMixin.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Pseudo;"));
        Map<String, Object> fwaTarget = getAnnotationValues(
            fwaMixin.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Mixin;"
        );
        assertEquals(
            List.of("fr.madu59.fwa.FancyWorldAnimationsClient"),
            fwaTarget.get("targets")
        );
        assertNotNull(findMethod(fwaMixin, "ip_guardOnBlockUpdate"));
        assertNotNull(findMethod(fwaMixin, "ip_guardRender"));

        ClassNode soundPhysicsMixin = readClassNode(
            "qouteall/imm_ptl/core/compat/mixin/soundphysics/MixinSoundPhysicsLevelAccessUtils.class"
        );
        assertNotNull(getAnnotationValues(soundPhysicsMixin.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Pseudo;"));
        Map<String, Object> soundPhysicsTarget = getAnnotationValues(
            soundPhysicsMixin.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Mixin;"
        );
        assertEquals(
            List.of("com.sonicether.soundphysics.utils.LevelAccessUtils"),
            soundPhysicsTarget.get("targets")
        );
        assertNotNull(findMethod(soundPhysicsMixin, "ip_usePlayerPhysicalLevel"));

        ClassNode voxyMixin = readClassNode(
            "qouteall/imm_ptl/core/compat/mixin/voxy/MixinVoxyLevelRenderer.class"
        );
        assertNotNull(findMethod(voxyMixin, "ip_preventShutdownDuringPortalView"));
        assertNotNull(findMethod(voxyMixin, "ip_afterShutdownVoxyRenderer"));
        assertNotNull(findMethod(voxyMixin, "ip_afterCreateVoxyRenderer"));

        ClassNode voxySessionMixin = readClassNode(
            "qouteall/imm_ptl/core/compat/mixin/voxy/MixinVoxyClientSessionEvents.class"
        );
        assertNotNull(getAnnotationValues(voxySessionMixin.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Pseudo;"));
        Map<String, Object> voxySessionTarget = getAnnotationValues(
            voxySessionMixin.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Mixin;"
        );
        assertEquals(
            List.of("me.cortex.voxy.client.ClientSessionEvents"),
            voxySessionTarget.get("targets")
        );
        assertNotNull(findMethod(voxySessionMixin, "ip_shutdownWarmVoxyRenderersBeforeSessionEnd"));

        ClassNode emptyVoxySession = new ClassNode();
        assertFalse(IPCompatMixinPlugin.matchesVoxyClientSessionEvents(emptyVoxySession));
        emptyVoxySession.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "sessionEnd", "()V", null, null));
        assertTrue(IPCompatMixinPlugin.matchesVoxyClientSessionEvents(emptyVoxySession));

        // Verify MixinMinecraft injects on the 2-arg updateLevelInEngines(ClientLevel, boolean) overload
        // so Minecraft.disconnect(Screen, boolean, boolean) triggers ClientWorldLoader.cleanUp() too.
        ClassNode mcMixin = readClassNode("qouteall/imm_ptl/core/mixin/client/MixinMinecraft.class");
        MethodNode onSetWorld = findMethod(mcMixin, "onSetWorld");
        assertNotNull(onSetWorld, "MixinMinecraft.onSetWorld missing");
        Map<String, Object> onSetWorldInject = getAnnotationValues(
            onSetWorld.visibleAnnotations, "Lorg/spongepowered/asm/mixin/injection/Inject;"
        );
        assertNotNull(onSetWorldInject, "@Inject missing on MixinMinecraft.onSetWorld");
        assertEquals(
            List.of("Lnet/minecraft/client/Minecraft;updateLevelInEngines(Lnet/minecraft/client/multiplayer/ClientLevel;Z)V"),
            onSetWorldInject.get("method")
        );

        ClassNode irisPipelineMixin = readClassNode(
            "qouteall/imm_ptl/core/compat/mixin/iris/MixinIrisRenderingPipeline.class"
        );
        assertNotNull(findMethod(irisPipelineMixin, "ip_skipRedundantAllChanged"));

        ClassNode irisPipelineManagerMixin = readClassNode(
            "qouteall/imm_ptl/core/compat/mixin/iris/MixinIrisPipelineManager.class"
        );
        assertNotNull(findMethod(irisPipelineManagerMixin, "ip_recordMainPipelinePrepared"));

        ClassNode irisExtractorMixin = readClassNode(
            "qouteall/imm_ptl/core/compat/mixin/iris/MixinIrisLevelExtractor.class"
        );
        assertNotNull(findMethod(irisExtractorMixin, "ip_syncSettingsBeforeExtract"));
        assertNotNull(findMethod(irisExtractorMixin, "ip_recordIrisSettingsAfterAllChanged"));
        assertNotNull(findMethod(irisExtractorMixin, "ip_recordIrisSettingsAfterSetLevel"));
    }

    @Test
    void matchesLiveMinecraftContractsAndRenderPearlShaders() throws IOException {
        assertTrue(
            IPCompatMixinPlugin.matchesIrisLevelExtractor(
                readClassNode("net/minecraft/client/renderer/extract/LevelExtractor.class")
            ),
            "IPCompatMixinPlugin.matchesIrisLevelExtractor must match live MC 26.3 LevelExtractor"
        );
        assertTrue(
            IPCompatMixinPlugin.matchesLevelRendererRender(
                readClassNode("net/minecraft/client/renderer/LevelRenderer.class")
            ),
            "IPCompatMixinPlugin.matchesLevelRendererRender must match live MC 26.3 LevelRenderer.render"
        );

        // Verify Iris 1.11.7+26.3, 1.12.3+26.3, and 1.12.3+26.4 ShaderCreator contracts
        String createDesc1_11 =
            "(Lnet/irisshaders/iris/pipeline/WorldRenderingPipeline;Ljava/lang/String;Lnet/irisshaders/iris/pipeline/programs/ShaderKey;"
                + "Lnet/irisshaders/iris/shaderpack/programs/ProgramSource;Lnet/irisshaders/iris/shaderpack/loading/ProgramId;"
                + "Lnet/irisshaders/iris/gl/framebuffer/GlFramebuffer;Lnet/irisshaders/iris/gl/framebuffer/GlFramebuffer;"
                + "Lnet/irisshaders/iris/gl/blending/AlphaTest;Lcom/mojang/renderpearl/api/vertex/VertexFormat;"
                + "Lnet/irisshaders/iris/gl/state/ShaderAttributeInputs;Lnet/irisshaders/iris/uniforms/FrameUpdateNotifier;"
                + "Lnet/irisshaders/iris/pipeline/IrisRenderingPipeline;Ljava/util/function/Supplier;Lnet/irisshaders/iris/gl/state/FogMode;"
                + "ZZZZLnet/irisshaders/iris/uniforms/custom/CustomUniforms;Lnet/irisshaders/iris/pipeline/transform/Patch;)"
                + "Lnet/irisshaders/iris/pipeline/programs/ShaderSupplier;";
        String createDesc1_12 =
            "(Lnet/irisshaders/iris/pipeline/WorldRenderingPipeline;Ljava/lang/String;Lnet/irisshaders/iris/pipeline/programs/ShaderKey;"
                + "Lnet/irisshaders/iris/shaderpack/programs/ProgramSource;Lnet/irisshaders/iris/shaderpack/loading/ProgramId;"
                + "Lnet/irisshaders/iris/gl/blending/AlphaTest;Lcom/mojang/renderpearl/api/vertex/VertexFormat;"
                + "Lnet/irisshaders/iris/gl/state/ShaderAttributeInputs;Lnet/irisshaders/iris/uniforms/FrameUpdateNotifier;"
                + "Lnet/irisshaders/iris/pipeline/IrisRenderingPipeline;Ljava/util/function/Supplier;Lnet/irisshaders/iris/gl/state/FogMode;"
                + "ZZZZLnet/irisshaders/iris/uniforms/custom/CustomUniforms;Lnet/irisshaders/iris/pipeline/transform/Patch;)"
                + "Lnet/irisshaders/iris/pipeline/programs/ShaderSupplier;";
        String createDesc1_12_mc26_4 =
            "(Lnet/irisshaders/iris/pipeline/WorldRenderingPipeline;Ljava/lang/String;Lnet/irisshaders/iris/pipeline/programs/ShaderKey;"
                + "Lnet/irisshaders/iris/shaderpack/programs/ProgramSource;Lnet/irisshaders/iris/shaderpack/loading/ProgramId;"
                + "Lnet/irisshaders/iris/gl/blending/AlphaTest;Lcom/mojang/blaze3d/vertex/VertexFormat;"
                + "Lnet/irisshaders/iris/gl/state/ShaderAttributeInputs;Lnet/irisshaders/iris/uniforms/FrameUpdateNotifier;"
                + "Lnet/irisshaders/iris/pipeline/IrisRenderingPipeline;Ljava/util/function/Supplier;Lnet/irisshaders/iris/gl/state/FogMode;"
                + "ZZZZLnet/irisshaders/iris/uniforms/custom/CustomUniforms;Lnet/irisshaders/iris/pipeline/transform/Patch;)"
                + "Lnet/irisshaders/iris/pipeline/programs/ShaderSupplier;";
        ClassNode shaderCreator = new ClassNode();
        assertFalse(IPCompatMixinPlugin.matchesIrisShaderCreator(shaderCreator));
        for (String createDesc : List.of(createDesc1_11, createDesc1_12, createDesc1_12_mc26_4)) {
            ClassNode candidate = new ClassNode();
            MethodNode createMethod = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "create", createDesc, null, null);
            createMethod.instructions.add(new MethodInsnNode(
                Opcodes.INVOKESTATIC,
                "net/irisshaders/iris/pipeline/transform/TransformPatcher",
                "patchSodium",
                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;"
                    + "Lnet/irisshaders/iris/gl/blending/AlphaTest;Lit/unimi/dsi/fastutil/objects/Object2ObjectMap;Ljava/util/Set;Z)Ljava/util/Map;",
                false
            ));
            createMethod.instructions.add(new MethodInsnNode(
                Opcodes.INVOKESTATIC,
                "net/irisshaders/iris/pipeline/transform/TransformPatcher",
                "patchVanilla",
                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;"
                    + "Lnet/irisshaders/iris/gl/blending/AlphaTest;ZZZLnet/irisshaders/iris/gl/state/ShaderAttributeInputs;"
                    + "Lit/unimi/dsi/fastutil/objects/Object2ObjectMap;Ljava/util/Set;)Ljava/util/Map;",
                false
            ));
            candidate.methods.add(createMethod);
            assertTrue(IPCompatMixinPlugin.matchesIrisShaderCreator(candidate), "Expected ShaderCreator match for " + createDesc);
        }

        // Verify live Iris 1.12.5+26.4.1 & Sodium 0.9.4+26.4 classes on test classpath match IPCompatMixinPlugin
        assertTrue(
            IPCompatMixinPlugin.matchesIrisShaderCreator(
                readClassNode("net/irisshaders/iris/pipeline/programs/ShaderCreator.class")
            ),
            "IPCompatMixinPlugin.matchesIrisShaderCreator must match live Iris 1.12.5+26.4.1 ShaderCreator"
        );
        ClassNode liveCommonUniforms = readClassNode("net/irisshaders/iris/uniforms/CommonUniforms.class");
        assertTrue(
            IPCompatMixinPlugin.matchesIrisCommonUniforms(liveCommonUniforms),
            "IPCompatMixinPlugin.matchesIrisCommonUniforms must match live Iris 1.12.5+26.4.1 CommonUniforms"
        );
        assertTrue(
            IPCompatMixinPlugin.isIrisFrameUniformsContract(liveCommonUniforms),
            "Live Iris 1.12.5+26.4.1 CommonUniforms must use FrameUniforms contract"
        );
        assertTrue(
            IPCompatMixinPlugin.matchesIrisRenderingPipeline(
                readClassNode("net/irisshaders/iris/pipeline/IrisRenderingPipeline.class")
            ),
            "IPCompatMixinPlugin.matchesIrisRenderingPipeline must match live Iris 1.12.5+26.4.1 IrisRenderingPipeline"
        );
        assertTrue(
            IPCompatMixinPlugin.matchesSodiumWorldRenderer(
                readClassNode("net/caffeinemc/mods/sodium/client/render/SodiumWorldRenderer.class")
            ),
            "IPCompatMixinPlugin.matchesSodiumWorldRenderer must match live Sodium 0.9.4+26.4 SodiumWorldRenderer"
        );
        assertTrue(
            IPCompatMixinPlugin.matchesSodiumLevelExtractor(
                readClassNode("net/minecraft/client/renderer/extract/LevelExtractor.class"),
                readClassNode("net/caffeinemc/mods/sodium/client/world/LevelRendererExtension.class")
            ),
            "IPCompatMixinPlugin.matchesSodiumLevelExtractor must match live MC 26.4.1 + Sodium 0.9.4"
        );

        // MC 26.3 moved getViewBlockingState to LevelExtractor and InterpolationHandler became an interface
        ClassNode levelExtractor = readClassNode("net/minecraft/client/renderer/extract/LevelExtractor.class");
        assertTrue(
            levelExtractor.methods.stream().anyMatch(
                m -> m.name.equals("getViewBlockingState")
                    && m.desc.equals("(Lnet/minecraft/client/player/LocalPlayer;Lnet/minecraft/client/renderer/culling/Frustum;)Lnet/minecraft/world/level/block/state/BlockState;")
            ),
            "LevelExtractor.getViewBlockingState(LocalPlayer, Frustum) must exist in MC 26.3"
        );
        ClassNode interpHandler = readClassNode("net/minecraft/world/entity/AbstractInterpolationHandler.class");
        assertTrue(
            interpHandler.methods.stream().anyMatch(
                m -> m.name.equals("interpolateTo")
                    && m.desc.equals("(Lnet/minecraft/world/entity/PositionPath;FF)V")
            ),
            "AbstractInterpolationHandler.interpolateTo(PositionPath, float, float) must exist in MC 26.3"
        );

        // Verify all 7 Immersive Portals core shaders conform to MC 26.3 RenderPearl GLSL syntax
        for (String shader : List.of(
            "assets/immersive_portals/shaders/core/portal_view.vsh",
            "assets/immersive_portals/shaders/core/portal_view.fsh",
            "assets/immersive_portals/shaders/core/portal_placeholder.vsh",
            "assets/immersive_portals/shaders/core/portal_placeholder.fsh",
            "assets/immersive_portals/shaders/core/portal_end_placeholder.vsh",
            "assets/immersive_portals/shaders/core/portal_end_placeholder.fsh",
            "assets/immersive_portals/shaders/core/portal_overlay.fsh"
        )) {
            try (InputStream in = PortalCompatMixinsTest.class.getClassLoader().getResourceAsStream(shader)) {
                assertNotNull(in, "Missing core shader resource: " + shader);
                String src = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                assertFalse(src.contains("#moj_import"), "Legacy #moj_import found in " + shader);
                assertTrue(src.contains("#include <minecraft:"), "Expected MC 26.3 #include in " + shader);
                assertTrue(src.contains("GL_ARB_separate_shader_objects"), "Expected separate_shader_objects extension in " + shader);
                assertTrue(src.contains("layout(location = 0)"), "Expected explicit layout(location = 0) in " + shader);
            }
        }
    }

    @Test
    void matchesIris1_11And1_12VersionRangeAndCommonUniformsContracts() throws Exception {
        assertTrue(EarlyPlatformCheck.isVersionInRange("1.11.0+mc26.2", IPCompatMixinPlugin.IRIS_SUPPORTED));
        assertTrue(EarlyPlatformCheck.isVersionInRange("1.11.7+mc26.3", IPCompatMixinPlugin.IRIS_SUPPORTED));
        assertTrue(EarlyPlatformCheck.isVersionInRange("1.11.7+26.3-neoforge", IPCompatMixinPlugin.IRIS_SUPPORTED));
        assertTrue(EarlyPlatformCheck.isVersionInRange("1.12.0+mc26.3", IPCompatMixinPlugin.IRIS_SUPPORTED));
        assertTrue(EarlyPlatformCheck.isVersionInRange("1.12.3+mc26.3", IPCompatMixinPlugin.IRIS_SUPPORTED));
        assertTrue(EarlyPlatformCheck.isVersionInRange("1.12.3+26.3-neoforge", IPCompatMixinPlugin.IRIS_SUPPORTED));
        assertFalse(EarlyPlatformCheck.isVersionInRange("1.10.9+mc26.1", IPCompatMixinPlugin.IRIS_SUPPORTED));
        assertFalse(EarlyPlatformCheck.isVersionInRange("1.13.0+mc26.3", IPCompatMixinPlugin.IRIS_SUPPORTED));

        String addDynamicDesc =
            "(Lnet/irisshaders/iris/gl/uniform/DynamicUniformHolder;Lnet/irisshaders/iris/gl/state/FogMode;)V";
        String addNonDynamicDesc =
            "(Lnet/irisshaders/iris/gl/uniform/UniformHolder;Lnet/irisshaders/iris/shaderpack/IdMap;"
                + "Lnet/irisshaders/iris/shaderpack/properties/PackDirectives;"
                + "Lnet/irisshaders/iris/uniforms/FrameUpdateNotifier;)V";
        String addDrawDesc =
            "(Lnet/irisshaders/iris/uniforms/buffer/DrawUniforms;)V";

        ClassNode empty = new ClassNode();
        assertFalse(IPCompatMixinPlugin.matchesIrisCommonUniforms(empty));
        assertFalse(IPCompatMixinPlugin.isIrisFrameUniformsContract(empty));

        // Iris 1.11.7: has both addDynamicUniforms and addNonDynamicUniforms -> uses legacy dynamic uniform hook
        ClassNode iris111 = new ClassNode();
        iris111.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "addDynamicUniforms", addDynamicDesc, null, null));
        iris111.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "addNonDynamicUniforms", addNonDynamicDesc, null, null));
        assertTrue(IPCompatMixinPlugin.matchesIrisCommonUniforms(iris111));
        assertFalse(IPCompatMixinPlugin.isIrisFrameUniformsContract(iris111));

        // Iris 1.12.3: addDynamicUniforms removed; uses addNonDynamicUniforms + addDrawUniforms (FrameUniforms UBO)
        ClassNode iris112 = new ClassNode();
        iris112.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "addNonDynamicUniforms", addNonDynamicDesc, null, null));
        assertFalse(IPCompatMixinPlugin.matchesIrisCommonUniforms(iris112));
        assertFalse(IPCompatMixinPlugin.isIrisFrameUniformsContract(iris112));
        iris112.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "addDrawUniforms", addDrawDesc, null, null));
        assertTrue(IPCompatMixinPlugin.matchesIrisCommonUniforms(iris112));
        assertTrue(IPCompatMixinPlugin.isIrisFrameUniformsContract(iris112));

        // Verify MixinIrisCommonUniforms exposes optional injectors for both 1.11.x and 1.12.x
        ClassNode commonUniformsMixin = readClassNode(
            "qouteall/imm_ptl/core/compat/mixin/iris/MixinIrisCommonUniforms.class"
        );
        MethodNode legacyHook = findMethod(commonUniformsMixin, "ip_addPortalClipping");
        assertNotNull(legacyHook, "ip_addPortalClipping missing");
        Map<String, Object> legacyInject = getAnnotationValues(
            legacyHook.visibleAnnotations, "Lorg/spongepowered/asm/mixin/injection/Inject;"
        );
        assertEquals(List.of("addDynamicUniforms"), legacyInject.get("method"));
        assertEquals(0, legacyInject.get("require"));

        MethodNode frameHook = findMethod(commonUniformsMixin, "ip_addPortalClippingFrame");
        assertNotNull(frameHook, "ip_addPortalClippingFrame missing");
        Map<String, Object> frameInject = getAnnotationValues(
            frameHook.visibleAnnotations, "Lorg/spongepowered/asm/mixin/injection/Inject;"
        );
        assertEquals(List.of("addNonDynamicUniforms"), frameInject.get("method"));
        assertEquals(0, frameInject.get("require"));
    }

    @Test
    void irisShadowFilterRequiresBothEntityAndPlayerOnlyPaths() throws IOException {
        ClassNode shadow = readClassNode("net/irisshaders/iris/shadows/ShadowRenderer.class");
        assertTrue(IPCompatMixinPlugin.matchesIrisShadowRenderer(shadow));
        shadow.methods.removeIf(method -> method.name.equals("renderShadows") || method.name.equals("renderShadowPass"));
        assertFalse(IPCompatMixinPlugin.matchesIrisShadowRenderer(shadow));
    }

    private static ClassNode readClassNode(String resourcePath) throws IOException {
        try (InputStream in = PortalCompatMixinsTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Compiled class not found: " + resourcePath);
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            return node;
        }
    }

    private static MethodNode findMethod(ClassNode node, String name) {
        for (MethodNode m : node.methods) {
            if (m.name.equals(name)) {
                return m;
            }
        }
        return null;
    }

    private static Map<String, Object> getAnnotationValues(List<AnnotationNode> annotations, String desc) {
        if (annotations == null) {
            return null;
        }
        for (AnnotationNode ann : annotations) {
            if (ann.desc.equals(desc)) {
                Map<String, Object> map = new HashMap<>();
                if (ann.values != null) {
                    for (int i = 0; i + 1 < ann.values.size(); i += 2) {
                        map.put((String) ann.values.get(i), ann.values.get(i + 1));
                    }
                }
                return map;
            }
        }
        return null;
    }
}
