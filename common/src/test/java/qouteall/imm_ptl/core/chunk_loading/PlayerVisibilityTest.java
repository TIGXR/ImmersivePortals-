package qouteall.imm_ptl.core.chunk_loading;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.fail;

// Mixin methods run inside Minecraft's transformed classes. Check the compiled hooks
// here so each loader catches an accidental return to chunk-only visibility.
class PlayerVisibilityTest {
    @Test
    void newAndExistingTrackersRespectEntityVisibility() throws IOException {
        String tracker = "mixin/common/entity_sync/MixinTrackedEntity";
        assertCalls(tracker, "ip_updateEntityTrackingStatus", "recWatches");
        assertCalls(tracker, "watches", "recWatches");
        assertCalls(tracker, "recWatches", "broadcastToPlayer");
    }

    @Test
    void stalePortalsCannotOpenARemovedDestinationWhileEntityRemovalIsInFlight() throws IOException {
        assertCalls("portal/Portal", "canTeleportEntity", "hasDestinationDimension");
        assertCalls("portal/Portal", "tick", "clearClientCluster");
        assertCalls("portal/Portal", "isInteractableBy", "canTeleportEntity");
        assertCalls("collision/PortalCollisionHandler", "handleOtherSideMove", "hasDestinationDimension");
        assertCalls("block_manipulation/BlockManipulationClient", "updateTargetedBlockThroughPortal", "getOptionalWorld");
        assertCalls("ClientWorldLoader", "disposeDimensionDynamically", "clearTarget");
    }

    @Test
    void portalUpdatesFilterViewersBetweenTrackingPasses() throws IOException {
        assertCalls("McHelper", "sendToTrackers", "sendToTrackingPlayersFiltered");
        assertCalls("mixin/common/entity_sync/MixinTrackedEntity", "ip_resendSpawnPacketToTrackers", "broadcastToPlayer");
    }

    @Test
    void globalSearchHonorsTheSamePredicateAsEntitySearch() throws IOException {
        assertCalls("chunk_loading/ChunkVisibility", "getNearbyPortals", "test");
    }

    @Test
    void loginAndResyncBothSelectGlobalPortalsForTheRecipient() throws IOException {
        String storage = "portal/global_portals/GlobalPortalStorage";
        assertCalls(storage, "onPlayerLoggedIn", "visibleTo");
        assertCalls(storage, "syncToAllPlayers", "visibleTo");
        assertCalls(storage, "visibleTo", "broadcastToPlayer");
    }

    @Test
    void geometricallyMatchingPortalsMustAlsoBelongToTheSamePlayer() throws IOException {
        String manipulation = "portal/PortalManipulation";
        assertCalls(manipulation, "findFlippedPortal", "canAutoLink");
        assertCalls(manipulation, "findReversePortal", "canAutoLink");
        assertCalls(manipulation, "findParallelPortal", "canAutoLink");
    }

    @Test
    void queuedCrossingsRecheckPortalAccessBeforeMovingAnEntity() throws IOException {
        String manager = "teleportation/ServerTeleportationManager";
        assertCalls(manager, "teleportRegularEntity", "isRemoved");
        assertCalls(manager, "teleportRegularEntity", "isTeleportable");
        assertCalls(manager, "teleportRegularEntity", "allowsEntityAccess");
        assertCalls("portal/Portal", "broadcastToPlayer", "allowsEntityAccess");
        assertCalls("portal/Portal", "canTeleportEntity", "allowsEntityAccess");
    }

    private static void assertCalls(String type, String method, String target) throws IOException {
        ClassNode node = new ClassNode();
        try (var stream = PlayerVisibilityTest.class.getResourceAsStream("/qouteall/imm_ptl/core/" + type + ".class")) {
            assertNotNull(stream, type);
            new ClassReader(stream).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        for (var candidate : node.methods) {
            if (!candidate.name.equals(method) && !candidate.name.startsWith("lambda$" + method + "$")) continue;
            for (var insn : candidate.instructions) {
                if (insn instanceof MethodInsnNode call && call.name.equals(target)) return;
            }
        }
        fail(type + "." + method + " must call " + target);
    }
}
