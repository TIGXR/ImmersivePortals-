package qouteall.imm_ptl.core;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

/** Check the actual loader's mapped methods, without starting Minecraft or optional mods. */
class PortalIntegrationHooksTest {
    private static final String CORE = "qouteall/imm_ptl/core/";

    private static MethodNode method(String owner, String name) throws IOException {
        try (var in = PortalIntegrationHooksTest.class.getClassLoader().getResourceAsStream(owner + ".class")) {
            assertNotNull(in, owner);
            var node = new ClassNode();
            new ClassReader(in).accept(node, ClassReader.SKIP_FRAMES);
            return node.methods.stream().filter(m -> name.equals(m.name)).findFirst().orElseThrow();
        }
    }

    private static int call(MethodNode method, String name) {
        for (var insn : method.instructions) {
            if (insn instanceof MethodInsnNode invoke && name.equals(invoke.name)) {
                return method.instructions.indexOf(insn);
            }
        }
        return fail("Missing " + name + " in " + method.name);
    }

    @Test
    void eachRendererBindsItsOwnSkyBeforeTheFrameGraphImportsItsTarget() throws IOException {
        var render = method("net/minecraft/client/renderer/LevelRenderer", "render");
        assertTrue(call(render, "mainRenderTarget") < call(render, "importExternal"));
        assertTrue(call(render, "importExternal") < call(render, "addSkyPass"));
        var bind = method(CORE + "mixin/client/render/MixinLevelRenderer_Portal", "ip_bindSkyToFrameTarget");
        call(bind, "sync");
        for (var insn : bind.instructions) {
            if (insn instanceof org.objectweb.asm.tree.FieldInsnNode field) {
                assertNotEquals("levelRenderer", field.name, "must use the renderer of this view");
            }
        }
    }

    @Test
    void sameWorldTeleportsKeepEntityPairingsAndRequestAnImmediateRefresh() throws IOException {
        // A second teleportTo injection used to run the dimension cleanup twice
        // on a cross-world command. The vanilla entry point already delegates.
        call(method("net/minecraft/world/entity/Entity", "teleportTo"), "teleport");
        var owner = CORE + "mixin/common/MixinServerPlayerEntity_MA";
        var hook = method(owner, "onChangeDimensionByVanilla");
        int removed = call(hook, "isRemoved");
        int target = call(hook, "newLevel");
        int cleanup = call(hook, "onBeforeDimensionTravel");
        assertTrue(removed < target && target < cleanup);
        int refresh = -1;
        for (var insn : hook.instructions) {
            if (insn instanceof org.objectweb.asm.tree.FieldInsnNode field &&
                field.name.equals("shouldUpdateImmediately") && field.getOpcode() == org.objectweb.asm.Opcodes.PUTFIELD) {
                refresh = hook.instructions.indexOf(insn);
            }
        }
        assertTrue(target < refresh && refresh < cleanup);
        var next = hook.instructions.get(refresh).getNext();
        while (next != null && next.getOpcode() < 0) next = next.getNext();
        assertNotNull(next);
        assertEquals(org.objectweb.asm.Opcodes.RETURN, next.getOpcode());
        call(method(owner, "onBeforeDimensionTravel"), "removePlayerFromChunkTrackersAndEntityTrackers");
    }

    @Test
    void crossingModelsHaveAVertexStreamAfterExtraction() throws IOException {
        var dispatcher = "net/minecraft/client/renderer/entity/EntityRenderDispatcher";
        call(method(dispatcher, "extractEntity"), "createRenderState");
        var render = method("net/minecraft/client/renderer/feature/ModelFeatureRenderer", "prepareModel");
        call(render, "state");
        call(render, "renderToBuffer");
        call(method("net/minecraft/client/model/geom/ModelPart$Cube", "compile"), "addVertex");
    }

    @Test
    void creationGuardPrecedesBothKindsOfPortalRemoval() throws IOException {
        var tick = method(CORE + "portal/Portal", "tick");
        assertTrue(call(tick, "areServerDimensionsReady") < call(tick, "isPortalValid"));
        String storage = CORE + "portal/global_portals/GlobalPortalStorage";
        var clear = method(storage, "clearAbnormalPortals");
        assertTrue(call(clear, "areServerDimensionsReady") < call(clear, "removeIf"));
        call(method(storage, "tick"), "clearAbnormalPortals");
    }

    @Test
    void localRecipientsAndBorderRequestsUseTheHookedTrackingPredicate() throws IOException {
        String map = "net/minecraft/server/level/ChunkMap";
        assertEquals("(Lnet/minecraft/server/level/ServerPlayer;II)Z", method(map, "isChunkTracked").desc);
        var players = method(map, "getPlayers");
        call(players, "isChunkTracked");
        call(players, "isChunkOnTrackedBorder");
        call(method(map, "isChunkOnTrackedBorder"), "isChunkTracked");
        var hook = method(CORE + "mixin/common/chunk_sync/MixinChunkMap_C", "ip_isChunkTracked");
        assertTrue(call(hook, "isSameThread") < call(hook, "isPlayerWatchingChunk"));
    }

    @Test
    void portalCamerasUseTheActiveViewAndCaptureTheRealPlayerBeforeSwapping() throws IOException {
        String renderer = CORE + "render/portalview/PortalViewRenderer";
        var extract = method(renderer, "onBeforeExtract");
        assertTrue(call(extract, "onFrameStart") < call(extract, "collectPortalsToRender"));
        call(method(CORE + "render/context_management/RenderStates", "onFrameStart"), "updatePreRenderInfo");
        call(method(renderer, "collectPortalsToRender"), "foreachNearbyPortals");
        call(extract, "preserveMainViewport");
        call(extract, "includeLensShift");
        var override = method(CORE + "mixin/client/render/MixinCamera_Portal", "ip_beginPortalOverride");
        assertTrue(call(override, "tick") < call(override, "push"));
    }
}
