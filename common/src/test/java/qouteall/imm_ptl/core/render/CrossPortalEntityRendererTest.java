package qouteall.imm_ptl.core.render;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrossPortalEntityRendererTest {

    @Test
    void shouldEnableWhenConfigEnabledAndShadersOff() {
        assertTrue(CrossPortalEntityRenderer.shouldEnableForShaderState(true, false, false, false));
        assertTrue(CrossPortalEntityRenderer.shouldEnableForShaderState(true, false, false, true));
    }

    @Test
    void shouldEnableWhenConfigEnabledShadersOnAndIrisPortalViewsAvailable() {
        assertTrue(CrossPortalEntityRenderer.shouldEnableForShaderState(true, false, true, true));
    }

    @Test
    void shouldDisableWhenShadersOnAndIrisPortalViewsUnavailableOrFailed() {
        assertFalse(CrossPortalEntityRenderer.shouldEnableForShaderState(true, false, true, false));
    }

    @Test
    void shouldDisableWhenConfigDisabledOrSessionDisabled() {
        assertFalse(CrossPortalEntityRenderer.shouldEnableForShaderState(false, false, false, false));
        assertFalse(CrossPortalEntityRenderer.shouldEnableForShaderState(false, false, true, true));
        assertFalse(CrossPortalEntityRenderer.shouldEnableForShaderState(true, true, false, false));
        assertFalse(CrossPortalEntityRenderer.shouldEnableForShaderState(true, true, true, true));
        assertFalse(CrossPortalEntityRenderer.shouldEnableForShaderState(false, true, true, true));
    }

    @Test
    void isEnabledBytecodeChecksIrisPortalViewReadinessAndFailureState() throws IOException {
        ClassNode node = readClassNode("qouteall/imm_ptl/core/render/CrossPortalEntityRenderer.class");
        MethodNode isEnabled = node.methods.stream()
            .filter(m -> m.name.equals("isEnabled") && m.desc.equals("()Z"))
            .findFirst()
            .orElse(null);
        assertNotNull(isEnabled, "CrossPortalEntityRenderer.isEnabled() must exist");

        boolean callsHelper = false;
        boolean checksIrisFailed = false;
        boolean checksUnsupportedReason = false;
        for (AbstractInsnNode insn = isEnabled.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode mi) {
                if (mi.owner.equals("qouteall/imm_ptl/core/render/CrossPortalEntityRenderer")
                    && mi.name.equals("shouldEnableForShaderState")
                    && mi.desc.equals("(ZZZZ)Z")) {
                    callsHelper = true;
                }
                else if (mi.owner.equals("qouteall/imm_ptl/core/render/portalview/PortalViewRenderer")
                    && mi.name.equals("isIrisFailed")
                    && mi.desc.equals("()Z")) {
                    checksIrisFailed = true;
                }
                else if (mi.owner.equals("qouteall/imm_ptl/core/compat/iris_compatibility/IrisInterface$Invoker")
                    && mi.name.equals("getPortalViewUnsupportedReason")
                    && mi.desc.equals("()Ljava/lang/String;")) {
                    checksUnsupportedReason = true;
                }
            }
        }
        assertTrue(callsHelper, "isEnabled() must delegate to shouldEnableForShaderState(ZZZZ)Z");
        assertTrue(checksIrisFailed, "isEnabled() must guard against PortalViewRenderer.isIrisFailed()");
        assertTrue(checksUnsupportedReason, "isEnabled() must check IrisInterface.Invoker.getPortalViewUnsupportedReason()");
    }

    @Test
    void irisEntityGbufferShadersReceivePortalClippingAndShadowPassesStayUnclipped() throws Exception {
        // Loader-independent bytecode check: MixinIrisShaderCreator clips vanilla/entity G-buffer programs
        // while excluding shadow passes and SKY* programs.
        ClassNode creatorNode = readClassNode("qouteall/imm_ptl/core/compat/mixin/iris/MixinIrisShaderCreator.class");
        MethodNode shouldClipMethod = creatorNode.methods.stream()
            .filter(m -> m.name.equals("ip_shouldClip"))
            .findFirst()
            .orElse(null);
        assertNotNull(shouldClipMethod, "MixinIrisShaderCreator.ip_shouldClip must exist");
        boolean checksSkyPrefix = false;
        for (AbstractInsnNode insn = shouldClipMethod.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof LdcInsnNode ldc && "SKY".equals(ldc.cst)) {
                checksSkyPrefix = true;
            }
        }
        assertTrue(checksSkyPrefix, "ip_shouldClip must exclude only SKY* programs and shadow passes");

        MethodNode clipVanilla = creatorNode.methods.stream()
            .filter(m -> m.name.equals("ip_clipVanilla"))
            .findFirst()
            .orElse(null);
        assertNotNull(clipVanilla, "MixinIrisShaderCreator.ip_clipVanilla must exist");
        boolean callsPatch = false;
        for (AbstractInsnNode insn = clipVanilla.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode mi
                && mi.owner.equals("qouteall/imm_ptl/core/compat/iris_portal_view/IrisPortalClipping")
                && mi.name.equals("patch")) {
                callsPatch = true;
            }
        }
        assertTrue(callsPatch, "ip_clipVanilla must route entity/vanilla G-buffer programs through IrisPortalClipping.patch");

        // When Iris is on the runtime test classpath (:common, :fabric), also execute live clipping & gating checks.
        if (CrossPortalEntityRendererTest.class.getClassLoader()
            .getResource("net/irisshaders/iris/pipeline/transform/PatchShaderType.class") != null) {
            @SuppressWarnings({"rawtypes", "unchecked"})
            Class<? extends Enum> patchTypeClass =
                (Class<? extends Enum>) Class.forName("net.irisshaders.iris.pipeline.transform.PatchShaderType");
            @SuppressWarnings("unchecked")
            Object vertexKey = Enum.valueOf(patchTypeClass, "VERTEX");
            @SuppressWarnings("unchecked")
            Object fragmentKey = Enum.valueOf(patchTypeClass, "FRAGMENT");

            Map<Object, String> entitySources = new HashMap<>();
            entitySources.put(vertexKey, "#version 450 core\nvoid main() { gl_Position = vec4(0.0); }\n");
            entitySources.put(fragmentKey, "#version 450 core\nvoid main() { }\n");

            Class<?> clippingClass = Class.forName("qouteall.imm_ptl.core.compat.iris_portal_view.IrisPortalClipping");
            Method patchMethod = clippingClass.getMethod("patch", String.class, Map.class);
            @SuppressWarnings("unchecked")
            Map<Object, String> patched = (Map<Object, String>) patchMethod.invoke(null, "gbuffers_entities", entitySources);
            assertNotNull(patched);
            String vert = patched.get(vertexKey);
            String frag = patched.get(fragmentKey);
            assertNotNull(vert);
            assertNotNull(frag);
            assertTrue(vert.contains("uniform vec4 iportal_ClipCoefficients;"));
            assertTrue(vert.contains("out float iportal_ClipDistance;"));
            assertTrue(frag.contains("in float iportal_ClipDistance;"));
            assertTrue(frag.contains("discard;"));

            // Verify live Iris ShaderKey declares expected entity and sky keys without loading MixinExtras
            ClassNode shaderKeyNode = readClassNode("net/irisshaders/iris/pipeline/programs/ShaderKey.class");
            assertTrue(shaderKeyNode.fields.stream().anyMatch(f -> f.name.equals("ENTITIES_SOLID")));
            assertTrue(shaderKeyNode.fields.stream().anyMatch(f -> f.name.equals("ENTITIES_CUTOUT")));
            assertTrue(shaderKeyNode.fields.stream().anyMatch(f -> f.name.equals("ENTITIES_TRANSLUCENT")));
            assertTrue(shaderKeyNode.fields.stream().anyMatch(f -> f.name.equals("SKY_BASIC")));
        }
    }

    private static ClassNode readClassNode(String resourcePath) throws IOException {
        try (InputStream in = CrossPortalEntityRendererTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Missing class resource: " + resourcePath);
            ClassReader reader = new ClassReader(in);
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            return node;
        }
    }
}
