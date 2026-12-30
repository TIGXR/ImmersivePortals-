package qouteall.imm_ptl.core.teleportation;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import qouteall.imm_ptl.core.portal.animation.UnilateralPortalState;
import qouteall.imm_ptl.core.portal.shape.RectangularPortalShape;
import qouteall.q_misc_util.my_util.DQuaternion;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PendingPortalCrossingTest {
    private static final UnilateralPortalState DOOR = new UnilateralPortalState(
        null, Vec3.ZERO, DQuaternion.identity, 3, 3
    );

    private static boolean pending(Vec3 frame, Vec3 previous, Vec3 current) {
        return TeleportationUtil.crossesBeforeNextPosition(
            RectangularPortalShape.INSTANCE, DOOR, frame, previous, current
        );
    }

    // Portal-local Z is the signed distance from the east-facing doorway.
    private static Vec3 eye(double x) {
        return new Vec3(0, 0.12, x - 448.5);
    }

    @Test
    void sprintDetectsTheCrossingEvenWhenTheLastFrameMissesIt() {
        assertTrue(pending(eye(448.79), eye(448.698), eye(448.417)));
        // Last rendered frame is still in front. The next step would hit the wall at 448.3.
        assertTrue(pending(eye(448.507), eye(448.417), eye(448.136)));
        assertFalse(pending(eye(448.417), eye(448.136), eye(447.855)));
    }

    @Test
    void largeJumpsKeepNormalMovementSync() {
        assertFalse(pending(eye(448.6), eye(448.55), eye(438.55)));
        assertFalse(pending(eye(459), eye(448.4), eye(448.35)));
    }

    @Test
    void approachRetreatAndTravelAlongsideTheFrameAreUnaffected() {
        assertFalse(pending(eye(449), eye(448.8), eye(448.52)));
        assertFalse(pending(eye(448.4), eye(448.45), eye(448.6)));
        Vec3 edge = new Vec3(1.5001, 0, 0);
        assertFalse(pending(edge.add(0, 0, 0.3), edge.add(0, 0, 0.2), edge.add(0, 0, -0.1)));
    }

    @Test
    void aTurnAroundTheDoorFrameDoesNotTraceAShortcut() {
        Vec3 before = new Vec3(1.4, 0, 0.1);
        Vec3 after = new Vec3(1.4, 0, -0.1);
        assertFalse(pending(before, new Vec3(1.6, 0, 0.01), after));
        assertTrue(pending(before, after, before));
    }
}
