package qouteall.imm_ptl.core.render.portalview;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.platform_specific.IPConfig;
import qouteall.imm_ptl.core.render.portalview.PortalViewIrisPolicy.TargetPool;
import qouteall.imm_ptl.core.render.portalview.PortalViewRenderer.VrCameraPolicy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PortalVrCameraTest {

    @Test
    void scaledTeleportCanUpdateBothCameraEyeHeights() throws IOException {
        ClassNode mixin = readClassNode("qouteall/imm_ptl/core/mixin/client/render/MixinCamera_Portal.class");
        assertTrue(mixin.interfaces.contains("qouteall/imm_ptl/core/ducks/IECamera"),
            "ScaleUtils uses IECamera on the main camera during a scaled teleport");

        ClassNode camera = readClassNode("net/minecraft/client/Camera.class");
        for (String field : List.of("eyeHeight", "eyeHeightOld")) {
            assertTrue(camera.fields.stream().anyMatch(f -> f.name.equals(field) && f.desc.equals("F")));
            assertTrue(mixin.fields.stream().anyMatch(f -> f.name.equals(field) && f.desc.equals("F")));
        }
    }

    @Test
    void cameraPortalMixinRunsBeforeDefaultPriorityVrMixinsAndInterceptsGetViewRotationMatrix() throws IOException {
        ClassNode mixinNode = readClassNode("qouteall/imm_ptl/core/mixin/client/render/MixinCamera_Portal.class");
        Map<String, Object> mixinAnn = getAnnotationValues(
            mixinNode.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Mixin;"
        );
        assertNotNull(mixinAnn, "@Mixin annotation missing on MixinCamera_Portal");
        Integer priority = (Integer) mixinAnn.get("priority");
        assertNotNull(priority, "MixinCamera_Portal must declare an explicit @Mixin priority");
        assertTrue(
            priority < 1000,
            "MixinCamera_Portal priority must be < 1000 to precede default-priority VR camera mixins, got " + priority
        );

        MethodNode overrideMethod = findMethod(mixinNode, "ip_overrideViewRotationMatrix");
        assertNotNull(overrideMethod, "MixinCamera_Portal must define ip_overrideViewRotationMatrix");
        Map<String, Object> injectAnn = getAnnotationValues(
            overrideMethod.visibleAnnotations, "Lorg/spongepowered/asm/mixin/injection/Inject;"
        );
        assertNotNull(injectAnn, "@Inject annotation missing on ip_overrideViewRotationMatrix");
        assertEquals(List.of("getViewRotationMatrix"), injectAnn.get("method"));
        assertEquals(Boolean.TRUE, injectAnn.get("cancellable"));
        Integer order = (Integer) injectAnn.get("order");
        assertNotNull(order, "Explicit @Inject order must be set on ip_overrideViewRotationMatrix");
        assertTrue(order < 1000, "ip_overrideViewRotationMatrix @Inject order must be < 1000, got " + order);

        @SuppressWarnings("unchecked")
        List<AnnotationNode> atList = (List<AnnotationNode>) injectAnn.get("at");
        assertNotNull(atList);
        assertEquals(1, atList.size());
        Map<String, Object> atValues = toAnnotationMap(atList.get(0));
        assertEquals("HEAD", atValues.get("value"));

        // Verify live MC 26.3 Camera exposes the exact methods MixinCamera_Portal shadows/intercepts
        ClassNode cameraNode = readClassNode("net/minecraft/client/Camera.class");
        assertTrue(
            cameraNode.methods.stream().anyMatch(
                m -> m.name.equals("getViewRotationMatrix") && m.desc.equals("(Lorg/joml/Matrix4f;)Lorg/joml/Matrix4f;")
            ),
            "MC 26.3 Camera.getViewRotationMatrix(Matrix4f) must exist"
        );
        assertTrue(
            cameraNode.methods.stream().anyMatch(
                m -> m.name.equals("createProjectionMatrixForCulling") && m.desc.equals("()Lorg/joml/Matrix4f;")
            ),
            "MC 26.3 Camera.createProjectionMatrixForCulling() must exist"
        );

        // Verify portal view matrix composition and quaternion extraction across rotated VR head poses,
        // mirrored portals, and scaling portals
        Matrix4f vrHeadViewA = new Matrix4f().rotateZ(0.35f).rotateX(0.22f).rotateY(-0.91f);
        Matrix4f portalRotation = new Matrix4f().rotateY((float) Math.toRadians(90.0));
        Matrix4f viewB = vrHeadViewA.mul(portalRotation, new Matrix4f());

        Quaternionf extractedRotB = ObliqueProjection.extractCameraRotation(viewB);
        Matrix4f reconstructedFromQuat = new Matrix4f().rotation(new Quaternionf(extractedRotB).conjugate());
        assertMatrixEquals(viewB, reconstructedFromQuat, 1e-5f);

        // Mirrored portal (det < 0) and scaled portal (det != 1): full viewB retains reflection/scale
        // while extractedRotB keeps a valid right-handed forward/up basis for Camera fields
        Matrix4f mirroredViewB = new Matrix4f(viewB).scale(-1.0f, 1.0f, 1.0f);
        assertTrue(mirroredViewB.determinant() < 0.0f);
        Quaternionf mirroredRotB = ObliqueProjection.extractCameraRotation(mirroredViewB);
        Vector3f forwardFromRot = new Vector3f(0.0f, 0.0f, -1.0f).rotate(mirroredRotB);
        Vector3f expectedForward = new Vector3f(-mirroredViewB.m02(), -mirroredViewB.m12(), -mirroredViewB.m22())
            .normalize();
        assertEquals(expectedForward.x, forwardFromRot.x, 1e-5f);
        assertEquals(expectedForward.y, forwardFromRot.y, 1e-5f);
        assertEquals(expectedForward.z, forwardFromRot.z, 1e-5f);
    }

    @Test
    void extractsFreshCameraRenderStateProjectionAndDeepCopiesMainEyeState() throws IOException {
        // Left and right VR eye states with distinct asymmetric reversed-Z projections and tilted head matrices
        Matrix4f leftEyeProj = buildAsymmetricReversedZProjection(-0.024f, 0.018f, -0.022f, 0.020f, 0.02f, 512.0f, true);
        Matrix4f rightEyeProj = buildAsymmetricReversedZProjection(-0.018f, 0.024f, -0.022f, 0.020f, 0.02f, 512.0f, true);
        Matrix4f leftEyeView = new Matrix4f().rotateZ(0.18f).rotateX(-0.25f).rotateY(0.75f);

        CameraRenderState eyeState = new CameraRenderState();
        BlockPos.MutableBlockPos mutableBlockPos = new BlockPos.MutableBlockPos(12, 70, -34);
        eyeState.blockPos = mutableBlockPos;
        eyeState.pos = new Vec3(12.25, 70.62, -33.75);
        eyeState.xRot = -14.3f;
        eyeState.yRot = 43.0f;
        eyeState.initialized = true;
        eyeState.isPanoramicMode = false;
        eyeState.isFrustumCaptured = false;
        eyeState.isFirstPerson = true;
        eyeState.smartCull = true;
        eyeState.orientation.set(new Quaternionf().rotateYXZ(-0.75f, 0.25f, -0.18f));
        eyeState.cameraEntityPartialTicks = 0.5f;
        Matrix4f leftCullProj = new Matrix4f().frustum(-0.024f, 0.018f, -0.022f, 0.020f, 0.02f, 512.0f, true);
        Frustum eyeFrustum = new Frustum(leftEyeView, leftCullProj);
        eyeFrustum.prepare(eyeState.pos.x, eyeState.pos.y, eyeState.pos.z);
        eyeState.cullFrustum.set(eyeFrustum);
        eyeState.fogType = FogType.ATMOSPHERIC;
        FogData eyeFog = new FogData();
        eyeFog.environmentalStart = 12.0f;
        eyeFog.environmentalEnd = 180.0f;
        eyeFog.renderDistanceStart = 160.0f;
        eyeFog.renderDistanceEnd = 192.0f;
        eyeFog.skyEnd = 220.0f;
        eyeFog.cloudEnd = 300.0f;
        eyeFog.color.set(0.6f, 0.75f, 0.95f, 1.0f);
        eyeState.fogData = eyeFog;
        eyeState.hudFov = 70.0f;
        eyeState.depthFar = 512.0f;
        eyeState.projectionMatrix.set(leftEyeProj);
        eyeState.viewRotationMatrix.set(leftEyeView);
        eyeState.entityRenderState.isLiving = true;
        eyeState.entityRenderState.isPlayer = true;
        eyeState.entityRenderState.hurtTime = 2.5f;
        eyeState.entityRenderState.hurtDuration = 10;
        eyeState.entityRenderState.hurtDir = 90.0f;
        eyeState.entityRenderState.backwardsInterpolatedWalkDistance = 1.75f;
        eyeState.entityRenderState.bob = 0.04f;

        // Direct extraction yields exact eye projection without mutating CameraRenderState or doing P * V^-1
        Matrix4f extractedLeft = VrCameraPolicy.extractMainCameraProjection(eyeState);
        assertNotSame(eyeState.projectionMatrix, extractedLeft);
        assertMatrixEquals(leftEyeProj, extractedLeft, 0.0f);

        // Snapshot before portal views overwrite shared CameraRenderState
        CameraRenderState snapshot = new CameraRenderState();
        VrCameraPolicy.copyCameraRenderState(eyeState, snapshot);
        assertNotSame(mutableBlockPos, snapshot.blockPos);
        assertFalse(snapshot.blockPos instanceof BlockPos.MutableBlockPos);
        assertNotSame(eyeFog, snapshot.fogData);
        assertNotSame(eyeFog.color, snapshot.fogData.color);

        // Simulate portal view rendering clobbering the shared CameraRenderState and mutable BlockPos
        mutableBlockPos.set(999, 1, 999);
        eyeState.pos = new Vec3(-500.0, 40.0, 200.0);
        eyeState.blockPos = new BlockPos(-500, 40, 200);
        eyeState.smartCull = false;
        eyeState.fogType = FogType.LAVA;
        eyeState.fogData.color.set(1.0f, 0.0f, 0.0f, 1.0f);
        eyeState.projectionMatrix.set(rightEyeProj);
        eyeState.viewRotationMatrix.identity();
        eyeState.entityRenderState.bob = 0.0f;

        // Snapshot remains pristine for subsequent portal views in the same eye pass
        assertEquals(new Vec3(12.25, 70.62, -33.75), snapshot.pos);
        assertEquals(new BlockPos(12, 70, -34), snapshot.blockPos);
        assertMatrixEquals(leftEyeProj, snapshot.projectionMatrix, 0.0f);
        assertMatrixEquals(leftEyeView, snapshot.viewRotationMatrix, 0.0f);
        assertEquals(0.95f, snapshot.fogData.color.z, 1e-6f);

        // Restoring before main LevelExtractor.extract recovers the exact eye state
        VrCameraPolicy.copyCameraRenderState(snapshot, eyeState);
        assertEquals(new Vec3(12.25, 70.62, -33.75), eyeState.pos);
        assertEquals(new BlockPos(12, 70, -34), eyeState.blockPos);
        assertTrue(eyeState.smartCull);
        assertEquals(FogType.ATMOSPHERIC, eyeState.fogType);
        assertEquals(180.0f, eyeState.fogData.environmentalEnd, 1e-6f);
        assertEquals(0.6f, eyeState.fogData.color.x, 1e-6f);
        assertEquals(0.04f, eyeState.entityRenderState.bob, 1e-6f);
        assertEquals(2.5f, eyeState.entityRenderState.hurtTime, 1e-6f);
        assertMatrixEquals(leftEyeProj, eyeState.projectionMatrix, 0.0f);
        assertMatrixEquals(leftEyeView, eyeState.viewRotationMatrix, 0.0f);

        // Confirm PortalViewRenderer bytecode no longer calls Camera.getViewRotationProjectionMatrix
        ClassNode rendererNode = readClassNode("qouteall/imm_ptl/core/render/portalview/PortalViewRenderer.class");
        for (MethodNode m : rendererNode.methods) {
            for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode mi) {
                    assertNotEquals(
                        "getViewRotationProjectionMatrix",
                        mi.name,
                        "PortalViewRenderer must not reverse stale Camera.getViewRotationProjectionMatrix() in " + m.name
                    );
                }
            }
        }
    }

    @Test
    void asymmetricVrCullingProjectionScalingAndFallbackAndViewportNormalization() throws IOException {
        float left = -0.024f;
        float right = 0.018f;
        float bottom = -0.022f;
        float top = 0.020f;
        float zNear = 0.02f;
        float zFar = 512.0f;

        Vec3 camPos = new Vec3(10.0, 64.0, -20.0);
        Matrix4f rotatedView = new Matrix4f().rotateX(0.15f).rotateY(-0.6f);

        for (boolean zZeroToOne : new boolean[]{false, true}) {
            Matrix4f vrAsymCull = new Matrix4f().frustum(left, right, bottom, top, zNear, zFar, zZeroToOne);

            // Unscaled (1x): preserves asymmetric off-axis VR frustum verbatim
            Matrix4f unscaled = VrCameraPolicy.buildPortalCullingProjection(
                vrAsymCull, 1.0f, 70.0f, 70.0f, 2160, 2240, zZeroToOne
            );
            assertMatrixEquals(vrAsymCull, unscaled, 1e-6f);
            assertNotEquals(0.0f, unscaled.m20(), "Asymmetric horizontal offset must be preserved");
            assertTrue(PortalFrustumGuard.isValidFrustumInputs(rotatedView, unscaled, camPos));

            // Scaling portals (0.25x and 4.0x): scaling m32 matches scaling all frustum bounds by viewScale
            for (float scale : new float[]{0.25f, 4.0f}) {
                Matrix4f scaled = VrCameraPolicy.buildPortalCullingProjection(
                    vrAsymCull, scale, 70.0f, 70.0f, 2160, 2240, zZeroToOne
                );
                Matrix4f expected = new Matrix4f().frustum(
                    left * scale, right * scale, bottom * scale, top * scale,
                    zNear * scale, zFar * scale, zZeroToOne
                );
                assertMatrixEquals(expected, scaled, 1e-5f);

                Matrix4f scaledView = new Matrix4f(rotatedView).scale(scale);
                assertTrue(PortalFrustumGuard.isValidFrustumInputs(scaledView, scaled, camPos));
            }
        }

        // Degenerate/non-finite camera culling projections must fall back to a safe valid perspective matrix
        Matrix4f zeroFovDegenerate = new Matrix4f().perspective(0.0f, 16.0f / 9.0f, 0.05f, 512.0f, false);
        Matrix4f singularZeroFar = new Matrix4f().perspective((float) Math.toRadians(70.0), 1.0f, 0.05f, 0.0f, false);
        Matrix4f nanMatrix = new Matrix4f().m00(Float.NaN);
        for (Matrix4f bad : new Matrix4f[]{null, new Matrix4f().zero(), zeroFovDegenerate, singularZeroFar, nanMatrix}) {
            Matrix4f fallback = VrCameraPolicy.buildPortalCullingProjection(
                bad, 1.0f, 0.0f, 70.0f, 1920, 1080, false
            );
            assertTrue(
                PortalFrustumGuard.isValidFrustumInputs(rotatedView, fallback, camPos),
                "Fallback culling projection must always satisfy PortalFrustumGuard"
            );
        }

        // Orthographic culling matrix (isometric) is not altered by perspective m32 scaling
        Matrix4f ortho = new Matrix4f().ortho(-20.0f, 20.0f, -15.0f, 15.0f, -1000.0f, 1000.0f, true);
        Matrix4f scaledOrtho = VrCameraPolicy.buildPortalCullingProjection(
            ortho, 4.0f, 70.0f, 70.0f, 1920, 1080, true
        );
        assertMatrixEquals(ortho, scaledOrtho, 1e-6f);

        // Viewport / Globals.ScreenSize override guard for VR eye framebuffers vs desktop window
        assertFalse(VrCameraPolicy.shouldOverrideGlobalsScreenSize(1920, 1080, 1920, 1080));
        assertTrue(VrCameraPolicy.shouldOverrideGlobalsScreenSize(2160, 2240, 1280, 720));
        assertTrue(VrCameraPolicy.shouldOverrideGlobalsScreenSize(2160, 1080, 1920, 1080));
        assertTrue(VrCameraPolicy.shouldOverrideGlobalsScreenSize(1920, 2240, 1920, 1080));
        assertFalse(VrCameraPolicy.shouldOverrideGlobalsScreenSize(0, 2240, 1280, 720));
        assertFalse(VrCameraPolicy.shouldOverrideGlobalsScreenSize(2160, -1, 1280, 720));

        // Verify portal_view.fsh normalizes fragment coordinates by Globals.ScreenSize
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(
            "assets/immersive_portals/shaders/core/portal_view.fsh"
        )) {
            assertNotNull(in, "portal_view.fsh missing");
            String fsh = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(fsh.contains("gl_FragCoord.xy / max(ScreenSize, vec2(1.0))"));
        }
    }

    @Test
    void gameRendererExtractBytecodeConfirmsExtractCameraBeforeLevelExtractorAndNoVivecraftHardDep()
        throws IOException {
        // Verify live MC 26.3 GameRenderer.extract calls extractCamera BEFORE levelExtractor.extract
        ClassNode gameRendererNode = readClassNode("net/minecraft/client/renderer/GameRenderer.class");
        MethodNode extractMethod = gameRendererNode.methods.stream()
            .filter(m -> m.name.equals("extract") && m.desc.equals("(Lnet/minecraft/client/DeltaTracker;Z)V"))
            .findFirst()
            .orElse(null);
        assertNotNull(extractMethod, "MC 26.3 GameRenderer.extract(DeltaTracker, boolean) must exist");

        int extractCameraOrder = -1;
        int levelExtractOrder = -1;
        int insnIndex = 0;
        for (AbstractInsnNode insn = extractMethod.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode mi) {
                if (mi.owner.equals("net/minecraft/client/renderer/GameRenderer")
                    && mi.name.equals("extractCamera")
                    && mi.desc.equals("(Lnet/minecraft/client/DeltaTracker;F)V")) {
                    extractCameraOrder = insnIndex;
                }
                else if (mi.owner.equals("net/minecraft/client/renderer/extract/LevelExtractor")
                    && mi.name.equals("extract")
                    && mi.desc.equals("(Lnet/minecraft/client/DeltaTracker;Lnet/minecraft/client/Camera;F)V")) {
                    levelExtractOrder = insnIndex;
                }
            }
            insnIndex++;
        }
        assertTrue(extractCameraOrder >= 0, "GameRenderer.extract must invoke extractCamera(DeltaTracker, float)");
        assertTrue(levelExtractOrder >= 0, "GameRenderer.extract must invoke LevelExtractor.extract(...)");
        assertTrue(
            extractCameraOrder < levelExtractOrder,
            "GameRenderer.extract must call extractCamera before LevelExtractor.extract"
        );

        // Verify GameRenderer.renderLevel applies bobHurt/bobView on top of CameraRenderState.projectionMatrix
        // (confirming CameraRenderState.projectionMatrix is undistorted before renderLevel)
        MethodNode renderLevelMethod = gameRendererNode.methods.stream()
            .filter(m -> m.name.equals("renderLevel") && m.desc.equals("()V"))
            .findFirst()
            .orElse(null);
        assertNotNull(renderLevelMethod, "MC 26.3 GameRenderer.renderLevel() must exist");
        boolean callsBobHurt = false;
        boolean callsBobView = false;
        for (AbstractInsnNode insn = renderLevelMethod.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode mi && mi.owner.equals("net/minecraft/client/renderer/GameRenderer")) {
                if (mi.name.equals("bobHurt")) {
                    callsBobHurt = true;
                }
                else if (mi.name.equals("bobView")) {
                    callsBobView = true;
                }
            }
        }
        assertTrue(callsBobHurt && callsBobView, "GameRenderer.renderLevel must apply bobHurt and bobView");

        // Verify MixinGameRenderer_Portal injects ip_onBeforeExtract AFTER extractCamera(...)
        ClassNode grMixinNode = readClassNode("qouteall/imm_ptl/core/mixin/client/render/MixinGameRenderer_Portal.class");
        MethodNode onBeforeExtract = findMethod(grMixinNode, "ip_onBeforeExtract");
        assertNotNull(onBeforeExtract, "MixinGameRenderer_Portal.ip_onBeforeExtract missing");
        Map<String, Object> injectAnn = getAnnotationValues(
            onBeforeExtract.visibleAnnotations, "Lorg/spongepowered/asm/mixin/injection/Inject;"
        );
        assertNotNull(injectAnn, "@Inject annotation missing on ip_onBeforeExtract");
        assertEquals(List.of("extract"), injectAnn.get("method"));

        @SuppressWarnings("unchecked")
        List<AnnotationNode> atList = (List<AnnotationNode>) injectAnn.get("at");
        assertNotNull(atList);
        assertEquals(1, atList.size());
        Map<String, Object> atValues = toAnnotationMap(atList.get(0));
        assertEquals("INVOKE", atValues.get("value"));
        assertEquals(
            "Lnet/minecraft/client/renderer/GameRenderer;extractCamera(Lnet/minecraft/client/DeltaTracker;F)V",
            atValues.get("target")
        );
        Object shift = atValues.get("shift");
        assertNotNull(shift, "@At shift must be set to AFTER");
        String[] shiftEnum = (String[]) shift;
        assertEquals("AFTER", shiftEnum[1]);

        // Zero hard Vivecraft dependency in any VR portal class bytecode
        for (String cls : List.of(
            "qouteall/imm_ptl/core/render/portalview/PortalViewRenderer.class",
            "qouteall/imm_ptl/core/render/portalview/PortalViewRenderer$VrCameraPolicy.class",
            "qouteall/imm_ptl/core/mixin/client/render/MixinCamera_Portal.class",
            "qouteall/imm_ptl/core/mixin/client/render/MixinGameRenderer_Portal.class"
        )) {
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(cls)) {
                assertNotNull(in, "Missing compiled class: " + cls);
                String raw = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
                assertFalse(raw.contains("org/vivecraft/"), "Hard Vivecraft dependency found in " + cls);
            }
        }
    }

    @Test
    void reducedPortalRenderingCapsViewsAndDisablesNestedDepth() {
        // Normal mode
        assertEquals(8, VrCameraPolicy.getEffectiveMaxViews(false, false));
        assertEquals(8, VrCameraPolicy.getEffectiveMaxViews(false, false, true));
        assertEquals(2, VrCameraPolicy.getEffectiveMaxViews(true, false));
        assertEquals(2, VrCameraPolicy.getEffectiveMaxViews(true, false, false));
        assertEquals(4, VrCameraPolicy.getEffectiveMaxViews(true, false, true));
        assertEquals(5, VrCameraPolicy.getEffectiveMaxViewDepth(false, 5));
        assertEquals(1, VrCameraPolicy.getEffectiveMaxViewDepth(false, 1));
        assertEquals(0, VrCameraPolicy.getEffectiveMaxViewDepth(false, 0));
        assertEquals(40, VrCameraPolicy.getEffectiveMaxViewsPerFrame(false));
        assertEquals(10, VrCameraPolicy.getEffectiveMaxViewsPerFrame(false, 2));

        // Reduced portal rendering mode: caps views to 2 (1 with shaders) and disables nested depth (maxDepth = 1)
        assertEquals(2, VrCameraPolicy.getEffectiveMaxViews(false, true));
        assertEquals(2, VrCameraPolicy.getEffectiveMaxViews(false, true, true));
        assertEquals(1, VrCameraPolicy.getEffectiveMaxViews(true, true));
        assertEquals(1, VrCameraPolicy.getEffectiveMaxViews(true, true, true));
        assertEquals(1, VrCameraPolicy.getEffectiveMaxViewDepth(true, 5));
        assertEquals(1, VrCameraPolicy.getEffectiveMaxViewDepth(true, 1));
        assertEquals(0, VrCameraPolicy.getEffectiveMaxViewDepth(true, 0));
        assertEquals(2, VrCameraPolicy.getEffectiveMaxViewsPerFrame(true));
        assertEquals(2, VrCameraPolicy.getEffectiveMaxViewsPerFrame(true, 10));
    }

    @Test
    void defaultPortalLayerIsTwoAndVrCameraPolicyScalesDepthAndBudgetToTen() {
        assertEquals(2, IPGlobal.maxPortalLayer);
        assertEquals(2, new IPConfig().maxPortalLayer);
        assertEquals(10, VrCameraPolicy.DEFAULT_MAX_VIEW_DEPTH);
        assertEquals(1, VrCameraPolicy.REDUCED_MAX_VIEW_DEPTH);
        assertEquals(2, VrCameraPolicy.REDUCED_MAX_VIEWS_PER_FRAME);

        for (int layer = 0; layer <= 10; layer++) {
            assertEquals(
                layer,
                VrCameraPolicy.getEffectiveMaxViewDepth(false, layer),
                "Normal mode must allow full recursion depth for maxPortalLayer=" + layer
            );
            assertEquals(
                Math.min(1, layer),
                VrCameraPolicy.getEffectiveMaxViewDepth(true, layer),
                "Reduced mode must cap recursion depth at 1 for maxPortalLayer=" + layer
            );
            assertEquals(
                2,
                VrCameraPolicy.getEffectiveMaxViewsPerFrame(true, layer),
                "Reduced mode per-frame view cap must remain 2 for maxPortalLayer=" + layer
            );
        }

        // Above 10 clamps cleanly to DEFAULT_MAX_VIEW_DEPTH (10)
        assertEquals(10, VrCameraPolicy.getEffectiveMaxViewDepth(false, 15));

        // Non-reduced view budget scaling: 0 at layer 0, 10 at depth 1-2, scaling 4x per layer up to 40 at depth 10
        assertEquals(0, VrCameraPolicy.getEffectiveMaxViewsPerFrame(false, 0));
        assertEquals(10, VrCameraPolicy.getEffectiveMaxViewsPerFrame(false, 1));
        assertEquals(10, VrCameraPolicy.getEffectiveMaxViewsPerFrame(false, 2));
        assertEquals(12, VrCameraPolicy.getEffectiveMaxViewsPerFrame(false, 3));
        assertEquals(20, VrCameraPolicy.getEffectiveMaxViewsPerFrame(false, 5));
        assertEquals(40, VrCameraPolicy.getEffectiveMaxViewsPerFrame(false, 10));
        assertEquals(40, VrCameraPolicy.getEffectiveMaxViewsPerFrame(false, 15));
    }

    @Test
    void targetPoolRecyclesDepthTenTreeWithBoundedAllocationsAndDeferredDisposal() {
        final class FakeTarget {
            final int width;
            final int height;
            boolean destroyed;

            FakeTarget(int width, int height) {
                this.width = width;
                this.height = height;
            }
        }

        TargetPool<FakeTarget> pool = new TargetPool<>(12);
        int[] totalAllocations = {0};
        int[] liveInFlight = {0};
        int[] peakLive = {0};
        int[] totalViewsRendered = {0};

        // Simulate a depth-10 recursive tree (2 children at depths 0..1, 1 child at depths 2..9)
        // where each parent composites its children and immediately recycles their targets in finally.
        class Simulator {
            void renderNode(int depth, boolean throwMidComposite) {
                totalViewsRendered[0]++;
                List<FakeTarget> children = new ArrayList<>();
                try {
                    if (depth < 10) {
                        int branches = depth <= 1 ? 2 : 1;
                        for (int b = 0; b < branches; b++) {
                            renderNode(depth + 1, false);
                            FakeTarget childTarget = pool.acquire(1920, 1080);
                            if (childTarget == null) {
                                childTarget = new FakeTarget(1920, 1080);
                                totalAllocations[0]++;
                            }
                            liveInFlight[0]++;
                            peakLive[0] = Math.max(peakLive[0], liveInFlight[0]);
                            children.add(childTarget);
                        }
                    }
                    if (throwMidComposite) {
                        throw new IllegalStateException("simulated render failure");
                    }
                }
                finally {
                    for (FakeTarget child : children) {
                        assertTrue(pool.recycle(child, child.width, child.height), "First recycle must succeed");
                        assertFalse(pool.recycle(child, child.width, child.height), "Double-push must be rejected");
                        liveInFlight[0]--;
                    }
                }
            }
        }

        Simulator sim = new Simulator();
        sim.renderNode(0, false);
        assertEquals(0, liveInFlight[0]);
        assertTrue(totalViewsRendered[0] > 20, "Simulated branching tree should render > 20 views");
        // At any moment, only the active ancestor chain (<= depth + 1 = 11) + 1 sibling target can be live
        assertTrue(
            peakLive[0] <= 12 && totalAllocations[0] <= 12,
            "Immediate child recycling must bound allocations to O(depth + 1), allocated=" + totalAllocations[0]
        );
        assertEquals(totalAllocations[0], pool.size());

        // Exception path: must recycle acquired children without leaking or double-pushing
        int sizeBeforeException = pool.size();
        try {
            sim.renderNode(0, true);
        }
        catch (IllegalStateException expected) {
            // expected
        }
        assertEquals(0, liveInFlight[0]);
        assertEquals(sizeBeforeException, pool.size(), "Exception path must neither leak nor duplicate pooled targets");

        // Mismatched-size targets must NOT be destroyed mid-frame when acquire(newW, newH) misses
        assertNull(pool.acquire(2560, 1440));
        assertEquals(sizeBeforeException, pool.size(), "Mid-frame resolution miss must preserve old targets for deferred disposal");

        // Frame boundary trimAndCollectDisposals(2560, 1440) drains all mismatched 1920x1080 targets
        List<FakeTarget> mismatchedDisposals = pool.trimAndCollectDisposals(2560, 1440);
        assertEquals(sizeBeforeException, mismatchedDisposals.size());
        assertTrue(pool.isEmpty());
        for (FakeTarget t : mismatchedDisposals) {
            t.destroyed = true;
        }

        // Retention cap shrink: recycle 15 matching targets, verify trimAndCollectDisposals caps at 12 and collects 3
        TargetPool<FakeTarget> cappedPool = new TargetPool<>(12);
        List<FakeTarget> fifteen = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            FakeTarget t = new FakeTarget(1280, 720);
            fifteen.add(t);
            assertTrue(cappedPool.recycle(t, t.width, t.height));
        }
        assertEquals(15, cappedPool.size());
        List<FakeTarget> excessDisposals = cappedPool.trimAndCollectDisposals(1280, 720);
        assertEquals(3, excessDisposals.size());
        assertEquals(12, cappedPool.size());
        for (FakeTarget t : excessDisposals) {
            assertFalse(cappedPool.contains(t));
        }
    }

    private static Matrix4f buildAsymmetricReversedZProjection(
        float left, float right, float bottom, float top, float zNear, float zFar, boolean zZeroToOne
    ) {
        // Reversed-Z swaps near and far planes in the frustum call (physical near maps to z_ndc = 1)
        return new Matrix4f().frustum(
            left * (zFar / zNear), right * (zFar / zNear),
            bottom * (zFar / zNear), top * (zFar / zNear),
            zFar, zNear, zZeroToOne
        );
    }

    private static void assertMatrixEquals(Matrix4f expected, Matrix4f actual, float eps) {
        float[] e = expected.get(new float[16]);
        float[] a = actual.get(new float[16]);
        for (int i = 0; i < 16; i++) {
            assertEquals(e[i], a[i], eps, "Matrix element [" + i + "] mismatch");
        }
    }

    private static ClassNode readClassNode(String resourcePath) throws IOException {
        try (InputStream in = PortalVrCameraTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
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
                return toAnnotationMap(ann);
            }
        }
        return null;
    }

    private static Map<String, Object> toAnnotationMap(AnnotationNode ann) {
        Map<String, Object> map = new HashMap<>();
        if (ann.values != null) {
            for (int i = 0; i + 1 < ann.values.size(); i += 2) {
                map.put((String) ann.values.get(i), ann.values.get(i + 1));
            }
        }
        return map;
    }
}
