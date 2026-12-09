package qouteall.imm_ptl.core.render;

import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import qouteall.imm_ptl.core.render.portalview.PortalFrustumGuard;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IsometricProjectionTest {

    @Test
    void reverseZIsometricProjectionOrdersCloserGeometryHigherInBothOpenGlAndVulkan() {
        for (boolean zZeroToOne : new boolean[]{false, true}) {
            Matrix4f proj = TransformationManager.createIsometricProjection(1920, 1080, 50.0f, zZeroToOne, true);
            assertTrue(PortalFrustumGuard.isInvertibleFiniteMatrix(proj));

            // In MC 26.2 Reverse-Z, eye-space z = -distance along camera look direction.
            // Closer points must map to strictly GREATER NDC z than farther points.
            Vector4f nearPt = proj.transform(new Vector4f(0, 0, -TransformationManager.ISOMETRIC_NEAR, 1));
            Vector4f midClose = proj.transform(new Vector4f(0, 0, -10.0f, 1));
            Vector4f midFar = proj.transform(new Vector4f(0, 0, -200.0f, 1));
            Vector4f farPt = proj.transform(new Vector4f(0, 0, -TransformationManager.ISOMETRIC_FAR, 1));

            assertEquals(1.0f, nearPt.w, 1e-6f);
            assertEquals(1.0f, nearPt.z, 1e-5f);
            assertEquals(zZeroToOne ? 0.0f : -1.0f, farPt.z, 1e-5f);
            assertTrue(nearPt.z > midClose.z && midClose.z > midFar.z && midFar.z > farPt.z,
                "Expected strictly decreasing Reverse-Z depth for zZeroToOne=" + zZeroToOne);
        }
    }

    @Test
    void isometricCullingProjectionContainsOrthoBoxWithoutDeadLooping() {
        Matrix4f view = new Matrix4f().rotateX(0.6f).rotateY(0.78f);
        Matrix4f cullProj = TransformationManager.createIsometricProjection(1920, 1080, 50.0f, false, false);
        assertTrue(PortalFrustumGuard.isValidFrustumInputs(view, cullProj, new net.minecraft.world.phys.Vec3(0, 80, 0)));

        Matrix4f combined = new Matrix4f(cullProj).mul(view);
        FrustumIntersection fi = new FrustumIntersection(combined);
        // Origin and nearby blocks (both ahead and behind camera in ortho space) must be visible
        assertTrue(fi.testAab(-8, -8, -8, 8, 8, 8));
        assertTrue(fi.testAab(-1, -1, 10, 1, 1, 12));
        // Far outside lateral ortho half-width (~44.4 blocks) must be culled
        assertFalse(fi.testAab(500, 500, 0, 510, 510, 10));
    }

    @Test
    void handlesZeroViewportAndInvalidViewLengthSafely() {
        Matrix4f m = TransformationManager.createIsometricProjection(0, 0, -5.0f, true, true);
        assertTrue(PortalFrustumGuard.isInvertibleFiniteMatrix(m));
    }

    @Test
    void isometricMixinTargetsAndRegistrationMatchMc26_3Bytecode() throws Exception {
        ClassNode grNode = readClassNode("net/minecraft/client/renderer/GameRenderer.class");
        boolean hasExtractCamera = false;
        boolean renderLevelCallsGetBuffer = false;
        int renderLevelSetProjCalls = 0;

        for (MethodNode m : grNode.methods) {
            if (m.name.equals("extractCamera")
                && m.desc.equals("(Lnet/minecraft/client/DeltaTracker;F)V")) {
                hasExtractCamera = true;
            }
            if (m.name.equals("renderLevel")
                && m.desc.equals("()V")) {
                for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (insn instanceof MethodInsnNode mi) {
                        if (mi.owner.equals("net/minecraft/client/renderer/ProjectionMatrixBuffer")
                            && mi.name.equals("getBuffer")
                            && mi.desc.equals("(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;")) {
                            renderLevelCallsGetBuffer = true;
                        }
                        if (mi.owner.equals("com/mojang/blaze3d/systems/RenderSystem")
                            && mi.name.equals("setProjectionMatrix")
                            && mi.desc.equals("(Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lcom/mojang/blaze3d/ProjectionType;)V")) {
                            renderLevelSetProjCalls++;
                        }
                    }
                }
            }
        }
        assertTrue(hasExtractCamera);
        assertTrue(renderLevelCallsGetBuffer);
        assertTrue(renderLevelSetProjCalls >= 1);

        ClassNode camNode = readClassNode("net/minecraft/client/Camera.class");
        boolean hasCullFrustum = camNode.methods.stream().anyMatch(
            m -> m.name.equals("createCullFrustum") && m.desc.equals("()Lnet/minecraft/client/renderer/culling/Frustum;")
        );
        boolean hasViewRotProj = camNode.methods.stream().anyMatch(
            m -> m.name.equals("getViewRotationProjectionMatrix") && m.desc.equals("(Lorg/joml/Matrix4f;)Lorg/joml/Matrix4f;")
        );
        assertTrue(hasCullFrustum);
        assertTrue(hasViewRotProj);

        try (InputStream in = IsometricProjectionTest.class.getClassLoader().getResourceAsStream("imm_ptl.mixins.json")) {
            assertNotNull(in);
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(json.contains("\"client.render.isometric.MixinGameRenderer_Isometric\""));
        }
    }

    private static ClassNode readClassNode(String resourcePath) throws Exception {
        try (InputStream in = IsometricProjectionTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Missing class resource: " + resourcePath);
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            return node;
        }
    }
}
