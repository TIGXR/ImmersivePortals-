package qouteall.imm_ptl.core.teleportation;

import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static qouteall.imm_ptl.core.teleportation.ServerTeleportationManager.mayReachPortal;

class ServerPortalCrossingTest {
    private static final AABB NEAR = new AABB(4, 61, 5.8, 12, 71, 10.2);
    private static final AABB INNER = new AABB(7.9, 65, 7.7, 8.1, 65.2, 7.9);
    private static final AABB OUTER = new AABB(7.9, 65, 3.6, 8.1, 65.2, 3.8);

    @Test
    void includesFastCrossingsWithoutRaisingTheSpeedLimit() {
        assertTrue(mayReachPortal(NEAR, INNER, 0.25 * 0.25, false));
        assertTrue(mayReachPortal(NEAR, OUTER, 4.47 * 4.47, false));
        assertTrue(mayReachPortal(NEAR, OUTER, 20, false));
        assertFalse(mayReachPortal(NEAR, INNER, 4.48 * 4.48, false));
    }

    @Test
    void avoidsTracingDistantSlowMoversButRetainsProjectileLookahead() {
        assertFalse(mayReachPortal(NEAR, OUTER, 4, false));
        assertFalse(mayReachPortal(NEAR, INNER, 0, false));
        assertTrue(mayReachPortal(NEAR, OUTER, 0, true));
    }
}
