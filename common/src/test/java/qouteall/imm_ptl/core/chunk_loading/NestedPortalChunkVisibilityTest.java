package qouteall.imm_ptl.core.chunk_loading;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NestedPortalChunkVisibilityTest {
    @Test
    void upscalingNeverShrinksANearbyViewBeforeTheUsualCaps() {
        for (int distance : new int[]{2, 4, 8, 16, 32}) {
            assertEquals(distance, ChunkVisibility.getUpscaledLoadingDistance(distance, 9.0));
            assertEquals(distance, ChunkVisibility.getUpscaledLoadingDistance(distance, 16.0));
        }
        assertEquals(11, ChunkVisibility.getUpscaledLoadingDistance(4, 128.0));
    }

    @Test
    void nonGlobalIndirectPortalSearchCentersOnParentExitInsteadOfShiftedVirtualCamera() {
        // Player standing 20 blocks from Portal A in Overworld: transformedPlayerPos is 20 blocks
        // BEHIND Portal A's Nether exit. Searching from transformedPlayerPos missed nested Portal B
        // standing in front of Portal A's exit until the player approached/entered the Nether.
        Vec3 transformedPlayerPos = new Vec3(-20.0, 64.0, 0.0);
        Vec3 parentDestPos = new Vec3(0.0, 64.0, 0.0);

        assertEquals(
            parentDestPos,
            ChunkVisibility.getIndirectPortalSearchPos(false, transformedPlayerPos, parentDestPos),
            "Non-global portal indirect search must center on parent portal destination"
        );
        assertEquals(
            transformedPlayerPos,
            ChunkVisibility.getIndirectPortalSearchPos(true, transformedPlayerPos, parentDestPos),
            "Global portal indirect search must continue centering on transformed player position"
        );
    }

    @Test
    void indirectPortalRangeAndRadiusKeepNestedPortalsLoadedAcrossPerformanceLevels() {
        assertTrue(
            PerformanceLevel.getIndirectVisiblePortalRangeChunks(PerformanceLevel.good) >= 4,
            "Good performance level must find nested portals at least 4 chunks (64 blocks) from parent exit"
        );
        assertTrue(
            PerformanceLevel.getIndirectVisiblePortalRangeChunks(PerformanceLevel.medium) >= 2,
            "Medium (initial default) performance level must find nested portals at least 2 chunks from parent exit"
        );
        assertTrue(
            PerformanceLevel.getIndirectVisiblePortalRangeChunks(PerformanceLevel.bad) >= 1,
            "Even bad performance level must keep non-zero indirect portal search range"
        );

        // Radius must always be >= 2 (5x5 chunks) so the inner 3x3 arrival chunks around Portal B's
        // destination have all 8 neighbors needed for section compilation and isDestinationReady.
        for (int loadDistance : new int[]{2, 4, 6, 7, 8, 12, 16}) {
            int radius = ChunkVisibility.getIndirectPortalTargetRadius(loadDistance);
            assertTrue(
                radius >= 2,
                "Indirect portal target radius must be >= 2 for loadDistance=" + loadDistance + ", got " + radius
            );
        }
        assertEquals(4, ChunkVisibility.getIndirectPortalTargetRadius(12));
    }

    @Test
    void transientMediumServerLoadDoesNotDropIndirectPortalLoading() {
        assertFalse(
            ChunkVisibility.shouldSkipIndirectLoading(PerformanceLevel.good),
            "Good server performance must load indirect portals"
        );
        assertFalse(
            ChunkVisibility.shouldSkipIndirectLoading(PerformanceLevel.medium),
            "Medium server performance (40-50ms ticks during chunk load) must not drop/flicker indirect portals"
        );
        assertTrue(
            ChunkVisibility.shouldSkipIndirectLoading(PerformanceLevel.bad),
            "Bad server performance (>50ms ticks) still throttles indirect portal loading"
        );
    }
}
