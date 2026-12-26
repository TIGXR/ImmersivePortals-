package qouteall.imm_ptl.core.portal;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PortalClusterFaceTest {
    private static final Vec3 CENTER = new Vec3(8, 66, 8);
    private static final Vec3 NORMAL = new Vec3(-1, 0, 1).normalize();

    @Test
    void overlappingBoundingBoxesDoNotConnectSeparateDiagonalFaces() {
        Vec3 otherCenter = CENTER.add(NORMAL.scale(2));
        Vec3 flipped = NORMAL.scale(-1);
        assertFalse(PortalManipulation.matchesClusterFace(CENTER, flipped, otherCenter, flipped));
    }

    @Test
    void coplanarOffsetAndCrossingFacesDoNotMatch() {
        assertFalse(PortalManipulation.matchesClusterFace(CENTER, NORMAL, CENTER.add(1, 0, 1), NORMAL));
        assertFalse(PortalManipulation.matchesClusterFace(CENTER, NORMAL, CENTER, new Vec3(0, 0, 1)));
        assertFalse(PortalManipulation.matchesClusterFace(CENTER, NORMAL, CENTER, NORMAL.scale(-1)));
    }

    @Test
    void coincidentFacesAndSmallPositionErrorsStillMatch() {
        assertTrue(PortalManipulation.matchesClusterFace(CENTER, NORMAL, CENTER, NORMAL));
        Vec3 flipped = NORMAL.scale(-1);
        assertTrue(PortalManipulation.matchesClusterFace(CENTER, flipped, CENTER.add(1e-7, 0, 0), flipped));
    }
}
