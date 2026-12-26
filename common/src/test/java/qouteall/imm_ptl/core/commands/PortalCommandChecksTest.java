package qouteall.imm_ptl.core.commands;

import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PortalCommandChecksTest {
    @Test
    void onlyAssignmentMayReplaceAPublicRoute() {
        UUID player = new UUID(1, 1);
        UUID other = new UUID(1, 2);
        assertFalse(PortalCommandChecks.matchesDestination(null, player, false));
        assertTrue(PortalCommandChecks.matchesDestination(null, player, true));
        for (boolean assign : new boolean[]{false, true}) {
            assertTrue(PortalCommandChecks.matchesDestination(player, player, assign));
            assertFalse(PortalCommandChecks.matchesDestination(other, player, assign));
        }
    }

    @Test
    void rejectsDegenerateSizesAndScaleInEitherDirection() {
        for (double bad : new double[]{0, -0.0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertFalse(PortalCommandChecks.validSize(bad, 4, 1));
            assertFalse(PortalCommandChecks.validSize(4, bad, 1));
            assertFalse(PortalCommandChecks.validSize(4, 4, bad));
        }
        assertFalse(PortalCommandChecks.validSize(2, 4, Double.MAX_VALUE));
        assertFalse(PortalCommandChecks.validSize(2, 4, Double.MIN_VALUE));
        assertFalse(PortalCommandChecks.validSize(Double.MIN_NORMAL, 1, Double.MIN_NORMAL));
    }

    @Test
    void allowsSmallAndFractionalPortals() {
        assertTrue(PortalCommandChecks.validSize(0.125, 0.25, 0.5));
        assertTrue(PortalCommandChecks.validSize(4, 6, 2));
        assertTrue(PortalCommandChecks.validSize(1e-6, 1, 1e-6));
    }
}
