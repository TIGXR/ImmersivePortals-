package qouteall.imm_ptl.core.compat;

import qouteall.imm_ptl.core.platform_specific.EarlyPlatformCheck;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Plugin of the optional compat mixin config (imm_ptl_compat.mixins.json, "required": false).
 * <p>
 * Iris mixins (package {@code compat.mixin.iris}) are only applied when the iris mod is loaded, its version is in
 * {@link #IRIS_SUPPORTED}, and the exact members they target exist in the (untransformed) target class. Without
 * Iris nothing Iris-related is applied, so no Iris class is ever loaded by a mixin. A missing member disables only
 * that mixin; PortalViewRenderer then falls back to the placeholder for shader-pack portals (it checks at runtime
 * that the mixins work, see IrisInterface.getPortalViewUnsupportedReason).
 */
public class IPCompatMixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOGGER = LoggerFactory.getLogger("IPCompatMixinPlugin");

    private static final String IRIS_MIXIN_PACKAGE = "qouteall.imm_ptl.core.compat.mixin.iris.";
    private static final String VOXY_MIXIN_PACKAGE = "qouteall.imm_ptl.core.compat.mixin.voxy.";
    private static final String ENTITYCULLING_MIXIN_PACKAGE = "qouteall.imm_ptl.core.compat.mixin.entityculling.";
    private static final String EUPHORIA_MIXIN_PACKAGE = "qouteall.imm_ptl.core.compat.mixin.euphoria.";
    private static final String FWA_MIXIN_PACKAGE = "qouteall.imm_ptl.core.compat.mixin.fwa.";
    private static final String SOUNDPHYSICS_MIXIN_PACKAGE = "qouteall.imm_ptl.core.compat.mixin.soundphysics.";
    private static final String LITEMATICA_MIXIN_PACKAGE = "qouteall.imm_ptl.core.compat.mixin.litematica.";
    private static final String SODIUM_MIXIN_PACKAGE = "qouteall.imm_ptl.core.compat.mixin.sodium.";
    static final String IRIS_SUPPORTED = ">=1.11.0 <1.13.0";
    private static final String LEVEL_RENDERER = "net/minecraft/client/renderer/LevelRenderer";
    private static final String LEVEL_RENDERER_DESC = "Lnet/minecraft/client/renderer/LevelRenderer;";
    private static final String LEVEL_RENDERER_EXTRACT_DESC =
        "(Lnet/minecraft/client/DeltaTracker;Lnet/minecraft/client/Camera;F)V";
    private static final String LEVEL_RENDERER_UPDATE_DESC = "(Lnet/minecraft/client/Camera;)V";
    private static final String CLIENT_LEVEL_DESC = "Lnet/minecraft/client/multiplayer/ClientLevel;";
    private static final String SODIUM_WORLD_RENDERER_DESC =
        "Lnet/caffeinemc/mods/sodium/client/render/SodiumWorldRenderer;";
    private static final String SOUNDPHYSICS_GET_PROXY_DESC =
        "(Lnet/minecraft/client/Minecraft;)Lcom/sonicether/soundphysics/world/ClientLevelProxy;";
    private static final String FWA_ANIMATIONS_DESC = "Lfr/madu59/fwa/Animations;";
    private static final String FWA_ON_BLOCK_UPDATE_DESC =
        "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/world/level/block/state/BlockState;Z)V";
    private static final String FWA_RENDER_DESC = "(Lfr/madu59/fwa/rendering/AnimationRenderingContext;)V";

    private static final String VOXY_SETUP_VIEWPORT_DESC =
        "(Lorg/joml/Matrix4fc;Lorg/joml/Matrix4fc;Lnet/caffeinemc/mods/sodium/client/util/FogParameters;IIDDD)"
            + "Lme/cortex/voxy/client/core/rendering/Viewport;";
    private static final String VOXY_RENDER_OPAQUE_DESC =
        "(Lme/cortex/voxy/client/core/rendering/Viewport;II)V";
    private static final String VOXY_BUILD_PIPELINE_DESC =
        "(Lnet/irisshaders/iris/pipeline/IrisRenderingPipeline;Lme/cortex/voxy/client/iris/IrisShaderPatch;"
            + "Lnet/irisshaders/iris/uniforms/custom/CustomUniforms;"
            + "Lnet/irisshaders/iris/gl/buffer/ShaderStorageBufferHolder;)"
            + "Lme/cortex/voxy/client/iris/IrisVoxyRenderPipelineData;";
    private static final String LEVEL_RENDERER_RENDER_DESC =
        "(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;Z"
            + "Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lorg/joml/Matrix4fc;"
            + "Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z"
            + "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;)V";
    private static final String EC_IGNORES_CULLING_DESC =
        "(Lnet/minecraft/world/entity/Entity;)Z";

    private static final String WORLD_RENDERING_PIPELINE = "Lnet/irisshaders/iris/pipeline/WorldRenderingPipeline;";
    private static final String TRANSFORM_PATCHER = "net/irisshaders/iris/pipeline/transform/TransformPatcher";
    private static final String COMMON_UNIFORMS_ADD_DYNAMIC_DESC =
        "(Lnet/irisshaders/iris/gl/uniform/DynamicUniformHolder;Lnet/irisshaders/iris/gl/state/FogMode;)V";
    private static final String COMMON_UNIFORMS_ADD_NON_DYNAMIC_DESC =
        "(Lnet/irisshaders/iris/gl/uniform/UniformHolder;Lnet/irisshaders/iris/shaderpack/IdMap;"
            + "Lnet/irisshaders/iris/shaderpack/properties/PackDirectives;"
            + "Lnet/irisshaders/iris/uniforms/FrameUpdateNotifier;)V";
    private static final String COMMON_UNIFORMS_ADD_DRAW_DESC =
        "(Lnet/irisshaders/iris/uniforms/buffer/DrawUniforms;)V";
    private static final String SHADER_CREATOR_CREATE_DESC_1_11_26_1 =
        "(Lnet/irisshaders/iris/pipeline/WorldRenderingPipeline;Ljava/lang/String;Lnet/irisshaders/iris/pipeline/programs/ShaderKey;"
            + "Lnet/irisshaders/iris/shaderpack/programs/ProgramSource;Lnet/irisshaders/iris/shaderpack/loading/ProgramId;"
            + "Lnet/irisshaders/iris/gl/framebuffer/GlFramebuffer;Lnet/irisshaders/iris/gl/framebuffer/GlFramebuffer;"
            + "Lnet/irisshaders/iris/gl/blending/AlphaTest;Lcom/mojang/blaze3d/vertex/VertexFormat;"
            + "Lnet/irisshaders/iris/gl/state/ShaderAttributeInputs;Lnet/irisshaders/iris/uniforms/FrameUpdateNotifier;"
            + "Lnet/irisshaders/iris/pipeline/IrisRenderingPipeline;Ljava/util/function/Supplier;Lnet/irisshaders/iris/gl/state/FogMode;"
            + "ZZZZLnet/irisshaders/iris/uniforms/custom/CustomUniforms;)"
            + "Lnet/irisshaders/iris/pipeline/programs/ShaderSupplier;";
    private static final String SHADER_CREATOR_CREATE_DESC_1_11 =
        "(Lnet/irisshaders/iris/pipeline/WorldRenderingPipeline;Ljava/lang/String;Lnet/irisshaders/iris/pipeline/programs/ShaderKey;"
            + "Lnet/irisshaders/iris/shaderpack/programs/ProgramSource;Lnet/irisshaders/iris/shaderpack/loading/ProgramId;"
            + "Lnet/irisshaders/iris/gl/framebuffer/GlFramebuffer;Lnet/irisshaders/iris/gl/framebuffer/GlFramebuffer;"
            + "Lnet/irisshaders/iris/gl/blending/AlphaTest;Lcom/mojang/blaze3d/vertex/VertexFormat;"
            + "Lnet/irisshaders/iris/gl/state/ShaderAttributeInputs;Lnet/irisshaders/iris/uniforms/FrameUpdateNotifier;"
            + "Lnet/irisshaders/iris/pipeline/IrisRenderingPipeline;Ljava/util/function/Supplier;Lnet/irisshaders/iris/gl/state/FogMode;"
            + "ZZZZLnet/irisshaders/iris/uniforms/custom/CustomUniforms;Lnet/irisshaders/iris/pipeline/transform/Patch;)"
            + "Lnet/irisshaders/iris/pipeline/programs/ShaderSupplier;";
    private static final String SHADER_CREATOR_CREATE_DESC_1_12 =
        "(Lnet/irisshaders/iris/pipeline/WorldRenderingPipeline;Ljava/lang/String;Lnet/irisshaders/iris/pipeline/programs/ShaderKey;"
            + "Lnet/irisshaders/iris/shaderpack/programs/ProgramSource;Lnet/irisshaders/iris/shaderpack/loading/ProgramId;"
            + "Lnet/irisshaders/iris/gl/blending/AlphaTest;Lcom/mojang/renderpearl/api/vertex/VertexFormat;"
            + "Lnet/irisshaders/iris/gl/state/ShaderAttributeInputs;Lnet/irisshaders/iris/uniforms/FrameUpdateNotifier;"
            + "Lnet/irisshaders/iris/pipeline/IrisRenderingPipeline;Ljava/util/function/Supplier;Lnet/irisshaders/iris/gl/state/FogMode;"
            + "ZZZZLnet/irisshaders/iris/uniforms/custom/CustomUniforms;Lnet/irisshaders/iris/pipeline/transform/Patch;)"
            + "Lnet/irisshaders/iris/pipeline/programs/ShaderSupplier;";
    private static final String SODIUM_PROGRAMS_TRANSFORM_DESC =
        "(Lnet/irisshaders/iris/shaderpack/programs/ProgramSource;Lnet/irisshaders/iris/gl/blending/AlphaTest;"
            + "Lnet/irisshaders/iris/shaderpack/programs/ProgramSet;Z)Ljava/util/Map;";
    private static final String PATCH_SODIUM_DESC =
        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;"
            + "Lnet/irisshaders/iris/gl/blending/AlphaTest;Lit/unimi/dsi/fastutil/objects/Object2ObjectMap;Z)Ljava/util/Map;";
    private static final String PATCH_VANILLA_DESC =
        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;"
            + "Lnet/irisshaders/iris/gl/blending/AlphaTest;ZZZLnet/irisshaders/iris/gl/state/ShaderAttributeInputs;"
            + "Lit/unimi/dsi/fastutil/objects/Object2ObjectMap;)Ljava/util/Map;";

    private static Boolean irisSupported = null;
    private static volatile boolean irisUsesFrameUniforms = false;

    public static boolean usesIrisFrameUniforms() {
        return irisUsesFrameUniforms;
    }

    @Override
    public void onLoad(String mixinPackage) {

    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.equals("qouteall.imm_ptl.core.compat.mixin.glass.MixinRemoteSceneServerManager")) {
            if (!EarlyPlatformCheck.isModLoaded("glass")) {
                return false;
            }
            try {
                return matchesGlassRemoteScene(MixinService.getService().getBytecodeProvider().getClassNode(targetClassName));
            }
            catch (Exception e) {
                LOGGER.warn("Cannot inspect {} for the G.L.A.S.S. shutdown guard", targetClassName, e);
                return false;
            }
        }


        if (mixinClassName.startsWith(IRIS_MIXIN_PACKAGE)) {
            return shouldApplyIrisMixin(targetClassName, mixinClassName);
        }
        if (mixinClassName.startsWith(VOXY_MIXIN_PACKAGE)) {
            return shouldApplyVoxyMixin(targetClassName, mixinClassName);
        }
        if (mixinClassName.startsWith(ENTITYCULLING_MIXIN_PACKAGE)) {
            return shouldApplyEntityCullingMixin(targetClassName, mixinClassName);
        }
        if (mixinClassName.startsWith(EUPHORIA_MIXIN_PACKAGE)) {
            return shouldApplyEuphoriaMixin(targetClassName, mixinClassName);
        }
        if (mixinClassName.startsWith(FWA_MIXIN_PACKAGE)) {
            return shouldApplyFwaMixin(targetClassName, mixinClassName);
        }
        if (mixinClassName.startsWith(SOUNDPHYSICS_MIXIN_PACKAGE)) {
            return shouldApplySoundPhysicsMixin(targetClassName, mixinClassName);
        }
        if (mixinClassName.startsWith(LITEMATICA_MIXIN_PACKAGE)) {
            return shouldApplyLitematicaMixin(targetClassName, mixinClassName);
        }
        if (mixinClassName.startsWith(SODIUM_MIXIN_PACKAGE)) {
            return shouldApplySodiumMixin(targetClassName, mixinClassName);
        }

        // optional integrations from the 26.3 fork by Kurokekkon
        if (mixinClassName.contains("VoiceChat")) {
            return EarlyPlatformCheck.isModLoaded("voicechat");
        }
        if (mixinClassName.contains("PolymerCore")) {
            return EarlyPlatformCheck.isModLoaded("polymer-core");
        }
        if (mixinClassName.contains("Polymer")) {
            return EarlyPlatformCheck.isModLoaded("polymer-virtual-entity");
        }

        if (mixinClassName.contains("IrisSodium")) {
            boolean sodiumLoaded = EarlyPlatformCheck.isModLoaded("sodium");
            boolean irisLoaded = EarlyPlatformCheck.isModLoaded("iris");
            return sodiumLoaded && irisLoaded;
        }

        if (mixinClassName.contains("Iris")) {
            boolean irisLoaded = EarlyPlatformCheck.isModLoaded("iris");
            return irisLoaded;
        }

        if (mixinClassName.contains("Sodium")) {
            boolean sodiumLoaded = EarlyPlatformCheck.isModLoaded("sodium");
            return sodiumLoaded;
        }

        if (mixinClassName.contains("Flywheel")) {
            boolean flywheelLoaded = EarlyPlatformCheck.isModLoaded("flywheel");
            return flywheelLoaded;
        }

        if (mixinClassName.contains("CardinalComp")) {
            boolean cardinalCompLoaded = EarlyPlatformCheck.isModLoaded("cardinal-components-base");
            return cardinalCompLoaded;
        }

        return false;
    }

    private static boolean isIrisSupported() {
        if (irisSupported == null) {
            Optional<String> iris = EarlyPlatformCheck.getModVersion("iris");
            if (iris.isEmpty()) {
                if (EarlyPlatformCheck.isModLoaded("iris")) {
                    LOGGER.warn(
                        "Iris is loaded but its version could not be determined; portal views with shader packs are disabled"
                    );
                }
                irisSupported = false;
            }
            else {
                try {
                    irisSupported = EarlyPlatformCheck.isVersionInRange(iris.get(), IRIS_SUPPORTED);
                }
                catch (Throwable e) {
                    LOGGER.warn("Cannot check the Iris version", e);
                    irisSupported = false;
                }
                if (!irisSupported) {
                    LOGGER.warn(
                        "Iris {} is not in the supported range {}: portal views with shader packs are disabled",
                        iris.get(), IRIS_SUPPORTED
                    );
                }
            }
        }
        return irisSupported;
    }

    private static boolean shouldApplyIrisMixin(String targetClassName, String mixinClassName) {
        if (!isIrisSupported()) {
            return false;
        }
        String simpleName = mixinClassName.substring(IRIS_MIXIN_PACKAGE.length());
        boolean ok;
        try {
            ClassNode node = MixinService.getService().getBytecodeProvider().getClassNode(targetClassName);
            ok = switch (simpleName) {
                case "MixinIrisPipelineManager" -> hasField(node, "pipeline", WORLD_RENDERING_PIPELINE)
                    && hasMethod(node, "preparePipeline",
                    "(Lnet/irisshaders/iris/shaderpack/materialmap/NamespacedId;)" + WORLD_RENDERING_PIPELINE)
                    && hasMethod(node, "destroyPipeline", "()V");
                case "MixinIrisRenderingPipeline" -> matchesIrisRenderingPipeline(node);
                case "MixinIrisLevelExtractor" -> matchesIrisLevelExtractor(node);
                case "MixinIrisCommonUniforms" -> {
                    boolean matched = matchesIrisCommonUniforms(node);
                    if (matched) {
                        irisUsesFrameUniforms = isIrisFrameUniformsContract(node);
                    }
                    yield matched;
                }
                case "MixinIrisShaderCreator" -> matchesIrisShaderCreator(node);
                case "MixinIrisSodiumPrograms" -> EarlyPlatformCheck.isModLoaded("sodium")
                    && matchesIrisSodiumPrograms(node);
                case "MixinIrisShadowRenderer" -> matchesIrisShadowRenderer(node);
                case "MixinIrisHandRenderer" -> hasMethod(node, "canRender",
                    "(Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;)Z");
                default -> false;
            };
        }
        catch (Throwable e) {
            LOGGER.warn("Cannot inspect {} for {}", targetClassName, mixinClassName, e);
            ok = false;
        }
        if (!ok) {
            LOGGER.warn("Not applying {}: its target members in {} do not match this Iris version", mixinClassName, targetClassName);
        }
        return ok;
    }

    private static boolean shouldApplyVoxyMixin(
        String targetClassName, String mixinClassName
    ) {
        if (!EarlyPlatformCheck.isModLoaded("voxy")) {
            return false;
        }
        String simpleName = mixinClassName.substring(VOXY_MIXIN_PACKAGE.length());
        if ("MixinVoxyIrisPipelineData".equals(simpleName) && !EarlyPlatformCheck.isModLoaded("iris")) {
            return false;
        }
        boolean ok;
        try {
            var bytecode = MixinService.getService().getBytecodeProvider();
            ok = switch (simpleName) {
                case "MixinVoxyRenderSystem" -> {
                    ClassNode node = bytecode.getClassNode(targetClassName);
                    yield hasMethod(node, "setupViewport", VOXY_SETUP_VIEWPORT_DESC)
                        && hasMethod(node, "renderOpaque", VOXY_RENDER_OPAQUE_DESC);
                }
                case "MixinVoxyIrisPipelineData" -> {
                    ClassNode node = bytecode.getClassNode(targetClassName);
                    yield hasMethod(node, "buildPipeline", VOXY_BUILD_PIPELINE_DESC);
                }
                case "MixinVoxyLevelRenderer" -> {
                    ClassNode voxyMixin = bytecode.getClassNode("me.cortex.voxy.client.mixin.minecraft.MixinLevelRenderer");
                    ClassNode levelRenderer = bytecode.getClassNode(targetClassName);
                    yield hasMethod(voxyMixin, "voxy$createRenderer", "()V")
                        && hasMethod(voxyMixin, "voxy$shutdownRenderer", "()V")
                        && hasMethod(levelRenderer, "renderLevel", LEVEL_RENDERER_RENDER_DESC);
                }
                case "MixinVoxyClientSessionEvents" -> {
                    ClassNode node = bytecode.getClassNode(targetClassName);
                    yield matchesVoxyClientSessionEvents(node);
                }
                default -> false;
            };
        }
        catch (Throwable e) {
            LOGGER.warn("Cannot inspect {} for {}", targetClassName, mixinClassName, e);
            ok = false;
        }
        if (!ok) {
            LOGGER.warn("Not applying {}: its target members do not match this Voxy version", mixinClassName);
        }
        return ok;
    }

    static boolean matchesVoxyClientSessionEvents(ClassNode node) {
        return hasMethod(node, "sessionEnd", "()V");
    }

    private static boolean shouldApplyEntityCullingMixin(
        String targetClassName, String mixinClassName
    ) {
        if (!EarlyPlatformCheck.isModLoaded("entityculling")) {
            return false;
        }
        String simpleName = mixinClassName.substring(ENTITYCULLING_MIXIN_PACKAGE.length());
        boolean ok;
        try {
            var bytecode = MixinService.getService().getBytecodeProvider();
            ok = switch (simpleName) {
                case "MixinEntityCullingHelper" -> {
                    ClassNode node = bytecode.getClassNode(targetClassName);
                    yield hasMethod(node, "ignoresCulling", EC_IGNORES_CULLING_DESC);
                }
                case "MixinEntityCullingBlockEntity" -> {
                    ClassNode cullableMixin = bytecode.getClassNode("dev.tr7zw.entityculling.mixin.CullableMixin");
                    yield hasMethod(cullableMixin, "isForcedVisible", "()Z");
                }
                default -> false;
            };
        }
        catch (Throwable e) {
            LOGGER.warn("Cannot inspect {} for {}", targetClassName, mixinClassName, e);
            ok = false;
        }
        if (!ok) {
            LOGGER.warn("Not applying {}: its target members do not match this EntityCulling version", mixinClassName);
        }
        return ok;
    }

    private static boolean shouldApplyEuphoriaMixin(
        String targetClassName, String mixinClassName
    ) {
        if (!EarlyPlatformCheck.isModLoaded("euphoria_patcher") || !EarlyPlatformCheck.isModLoaded("iris")) {
            return false;
        }
        String simpleName = mixinClassName.substring(EUPHORIA_MIXIN_PACKAGE.length());
        boolean ok;
        try {
            ClassNode node = MixinService.getService().getBytecodeProvider().getClassNode(targetClassName);
            ok = switch (simpleName) {
                case "MixinEuphoriaDimensionShaderRefresh" -> matchesEuphoriaDimensionShaderRefresh(node);
                default -> false;
            };
        }
        catch (Throwable e) {
            LOGGER.warn("Cannot inspect {} for {}", targetClassName, mixinClassName, e);
            ok = false;
        }
        if (!ok) {
            LOGGER.warn("Not applying {}: its target members do not match this Euphoria Patcher version", mixinClassName);
        }
        return ok;
    }

    static boolean matchesEuphoriaDimensionShaderRefresh(ClassNode node) {
        return hasMethod(node, "beforePreparePipeline", "()V")
            || hasMethod(node, "onSetLevelReturn", "()V")
            || hasMethod(node, "processPending", "()V")
            || hasMethod(node, "applySwap", "(Ljava/lang/String;Z)V");
    }

    private static boolean shouldApplyLitematicaMixin(
        String targetClassName, String mixinClassName
    ) {
        if (!EarlyPlatformCheck.isModLoaded("litematica")) {
            return false;
        }
        String simpleName = mixinClassName.substring(LITEMATICA_MIXIN_PACKAGE.length());
        boolean ok;
        try {
            var bytecode = MixinService.getService().getBytecodeProvider();
            ok = switch (simpleName) {
                case "MixinLitematicaLevelRenderer" -> {
                    ClassNode levelRenderer = bytecode.getClassNode(targetClassName);
                    ClassNode litematicaRenderer =
                        bytecode.getClassNode("fi.dy.masa.litematica.render.LitematicaRenderer");
                    yield matchesLitematicaLevelRenderer(levelRenderer, litematicaRenderer);
                }
                case "MixinLitematicaRenderer" -> {
                    ClassNode litematicaRenderer = bytecode.getClassNode(targetClassName);
                    yield matchesLitematicaRenderer(litematicaRenderer);
                }
                default -> false;
            };
        }
        catch (Throwable e) {
            LOGGER.warn("Cannot inspect {} for {}", targetClassName, mixinClassName, e);
            ok = false;
        }
        if (!ok) {
            LOGGER.warn("Not applying {}: its target members do not match this Litematica version", mixinClassName);
        }
        return ok;
    }

    static boolean matchesLitematicaLevelRenderer(ClassNode levelRenderer, ClassNode litematicaRenderer) {
        return hasMethod(levelRenderer, "close", "()V")
            && hasMethod(levelRenderer, "endFrame", "()V")
            && matchesLitematicaRenderer(litematicaRenderer);
    }

    static boolean matchesLitematicaRenderer(ClassNode litematicaRenderer) {
        return hasMethod(litematicaRenderer, "onClose", "()V")
            || hasMethod(litematicaRenderer, "onEndFrame", "()V");
    }

    private static boolean shouldApplySodiumMixin(
        String targetClassName, String mixinClassName
    ) {
        if (!EarlyPlatformCheck.isModLoaded("sodium")) {
            return false;
        }
        String simpleName = mixinClassName.substring(SODIUM_MIXIN_PACKAGE.length());
        boolean ok;
        try {
            var bytecode = MixinService.getService().getBytecodeProvider();
            ok = switch (simpleName) {
                case "MixinSodiumWorldRenderer" -> {
                    ClassNode node = bytecode.getClassNode(targetClassName);
                    yield matchesSodiumWorldRenderer(node);
                }
                case "MixinSodiumLevelExtractor" -> {
                    ClassNode extractor = bytecode.getClassNode(targetClassName);
                    ClassNode extension =
                        bytecode.getClassNode("net.caffeinemc.mods.sodium.client.world.LevelRendererExtension");
                    yield matchesSodiumLevelExtractor(extractor, extension);
                }
                default -> false;
            };
        }
        catch (Throwable e) {
            LOGGER.warn("Cannot inspect {} for {}", targetClassName, mixinClassName, e);
            ok = false;
        }
        if (!ok) {
            LOGGER.warn("Not applying {}: its target members do not match this Sodium version", mixinClassName);
        }
        return ok;
    }

    static boolean matchesSodiumWorldRenderer(ClassNode node) {
        return hasMethod(node, "setLevel", "(" + CLIENT_LEVEL_DESC + ")V")
            && hasMethod(node, "reload", "()V");
    }

    static boolean matchesSodiumLevelExtractor(ClassNode levelRenderer, ClassNode extension) {
        return hasMethod(levelRenderer, "allChanged", "()V")
            && hasMethod(extension, "sodium$getWorldRenderer", "()" + SODIUM_WORLD_RENDERER_DESC);
    }

    private static boolean shouldApplyFwaMixin(
        String targetClassName, String mixinClassName
    ) {
        if (!EarlyPlatformCheck.isModLoaded("fwa")) {
            return false;
        }
        String simpleName = mixinClassName.substring(FWA_MIXIN_PACKAGE.length());
        boolean ok;
        try {
            ClassNode node = MixinService.getService().getBytecodeProvider().getClassNode(targetClassName);
            ok = switch (simpleName) {
                case "MixinFancyWorldAnimationsClient" -> matchesFancyWorldAnimationsClient(node);
                default -> false;
            };
        }
        catch (Throwable e) {
            LOGGER.warn("Cannot inspect {} for {}", targetClassName, mixinClassName, e);
            ok = false;
        }
        if (!ok) {
            LOGGER.warn("Not applying {}: its target members do not match this FWA version", mixinClassName);
        }
        return ok;
    }

    static boolean matchesFancyWorldAnimationsClient(ClassNode node) {
        return hasField(node, "animations", FWA_ANIMATIONS_DESC)
            && hasMethod(node, "onBlockUpdate", FWA_ON_BLOCK_UPDATE_DESC)
            && hasMethod(node, "render", FWA_RENDER_DESC);
    }

    static boolean matchesIrisCommonUniforms(ClassNode node) {
        if (hasMethod(node, "addDynamicUniforms", COMMON_UNIFORMS_ADD_DYNAMIC_DESC)) {
            return true;
        }
        return hasMethod(node, "addNonDynamicUniforms", COMMON_UNIFORMS_ADD_NON_DYNAMIC_DESC)
            && hasMethod(node, "addDrawUniforms", COMMON_UNIFORMS_ADD_DRAW_DESC);
    }

    static boolean isIrisFrameUniformsContract(ClassNode node) {
        return !hasMethod(node, "addDynamicUniforms", COMMON_UNIFORMS_ADD_DYNAMIC_DESC)
            && hasMethod(node, "addNonDynamicUniforms", COMMON_UNIFORMS_ADD_NON_DYNAMIC_DESC)
            && hasMethod(node, "addDrawUniforms", COMMON_UNIFORMS_ADD_DRAW_DESC);
    }

    static boolean matchesIrisShadowRenderer(ClassNode node) {
        String extract = "(Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/culling/Frustum;"
            + "Lnet/minecraft/client/DeltaTracker;Lnet/minecraft/client/renderer/state/level/LevelRenderState;)V";
        String pass = "(Lnet/irisshaders/iris/mixin/LevelRendererAccessor;Lnet/minecraft/client/Camera;"
            + "Lnet/minecraft/client/renderer/state/level/CameraRenderState;";
        String player = "net/minecraft/world/entity/player/Player";
        return invokes(node, "extractVisibleEntities", extract,
                "net/minecraft/client/multiplayer/ClientLevel", "entitiesForRendering", "()Ljava/lang/Iterable;")
            && (invokes(node, "renderShadows", pass + ")V", player, "isInvisible", "()Z")
                || invokes(node, "renderShadowPass", pass + "Z)V", player, "isInvisible", "()Z"));
    }

    static boolean matchesIrisShaderCreator(ClassNode node) {
        return invokes(node, "create", SHADER_CREATOR_CREATE_DESC_1_11_26_1, TRANSFORM_PATCHER, "patchVanilla", PATCH_VANILLA_DESC)
            || matchesIrisShaderCreatorDesc(node, SHADER_CREATOR_CREATE_DESC_1_11)
            || matchesIrisShaderCreatorDesc(node, SHADER_CREATOR_CREATE_DESC_1_12);
    }

    static boolean matchesIrisSodiumPrograms(ClassNode node) {
        return invokes(node, "transformShaders", SODIUM_PROGRAMS_TRANSFORM_DESC, TRANSFORM_PATCHER, "patchSodium", PATCH_SODIUM_DESC);
    }

    private static boolean matchesIrisShaderCreatorDesc(ClassNode node, String createDesc) {
        return invokes(node, "create", createDesc, TRANSFORM_PATCHER, "patchSodium", PATCH_SODIUM_DESC)
            && invokes(node, "create", createDesc, TRANSFORM_PATCHER, "patchVanilla", PATCH_VANILLA_DESC);
    }

    static boolean matchesLevelRendererRender(ClassNode node) {
        return hasMethod(node, "renderLevel", LEVEL_RENDERER_RENDER_DESC);
    }
    static boolean matchesIrisRenderingPipeline(ClassNode node) {
        return invokes(node, "beginLevelRendering", "()V", LEVEL_RENDERER, "allChanged", "()V");
    }

    static boolean matchesIrisLevelExtractor(ClassNode node) {
        return hasMethod(node, "allChanged", "()V")
            && hasMethod(node, "setLevel", "(" + CLIENT_LEVEL_DESC + ")V")
            && hasMethod(node, "extractLevel", LEVEL_RENDERER_EXTRACT_DESC)
            && hasMethod(node, "update", LEVEL_RENDERER_UPDATE_DESC);
    }

    private static boolean shouldApplySoundPhysicsMixin(
        String targetClassName, String mixinClassName
    ) {
        if (!EarlyPlatformCheck.isModLoaded("sound_physics_remastered")) {
            return false;
        }
        String simpleName = mixinClassName.substring(SOUNDPHYSICS_MIXIN_PACKAGE.length());
        boolean ok;
        try {
            ClassNode node = MixinService.getService().getBytecodeProvider().getClassNode(targetClassName);
            ok = switch (simpleName) {
                case "MixinSoundPhysicsLevelAccessUtils" -> matchesSoundPhysicsLevelAccessUtils(node);
                default -> false;
            };
        }
        catch (Throwable e) {
            LOGGER.warn("Cannot inspect {} for {}", targetClassName, mixinClassName, e);
            ok = false;
        }
        if (!ok) {
            LOGGER.warn("Not applying {}: its target members do not match this Sound Physics Remastered version", mixinClassName);
        }
        return ok;
    }

    static boolean matchesSoundPhysicsLevelAccessUtils(ClassNode node) {
        return readsField(
            node,
            "getClientLevelProxy",
            SOUNDPHYSICS_GET_PROXY_DESC,
            "net/minecraft/client/Minecraft",
            "level",
            CLIENT_LEVEL_DESC
        );
    }

    private static boolean readsField(
        ClassNode node, String name, String desc, String owner, String fieldName, String fieldDesc
    ) {
        MethodNode method = findMethod(node, name, desc);
        if (method == null) {
            return false;
        }
        int count = 0;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode field
                && field.getOpcode() == Opcodes.GETFIELD
                && field.owner.equals(owner)
                && field.name.equals(fieldName)
                && field.desc.equals(fieldDesc)) {
                count++;
            }
        }
        return count == 1;
    }

    private static boolean hasField(ClassNode node, String name, String desc) {
        for (FieldNode field : node.fields) {
            if (field.name.equals(name) && field.desc.equals(desc)) {
                return true;
            }
        }
        return false;
    }

    private static MethodNode findMethod(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) {
                return method;
            }
        }
        return null;
    }

    private static boolean hasMethod(ClassNode node, String name, String desc) {
        return findMethod(node, name, desc) != null;
    }

    static boolean matchesGlassRemoteScene(ClassNode node) {
        String desc = "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/LightLayer;"
            + "Lnet/minecraft/core/SectionPos;)V";
        String server = "net/minecraft/server/MinecraftServer";
        return invokes(node, "onLightChanged", desc, server, "isSameThread", "()Z")
            && invokes(node, "onLightChanged", desc, server, "execute", "(Ljava/lang/Runnable;)V")
            && !invokes(node, "onLightChanged", desc, server, "isStopped", "()Z");
    }

    private static boolean invokes(
        ClassNode node, String name, String desc, String owner, String invokedName, String invokedDesc
    ) {
        MethodNode method = findMethod(node, name, desc);
        if (method == null) {
            return false;
        }
        int count = 0;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call
                && call.owner.equals(owner) && call.name.equals(invokedName) && call.desc.equals(invokedDesc)) {
                count++;
            }
        }
        return count == 1;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {

    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {

    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {

    }
}
