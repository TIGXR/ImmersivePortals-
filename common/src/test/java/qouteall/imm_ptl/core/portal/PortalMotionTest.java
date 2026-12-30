package qouteall.imm_ptl.core.portal;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PortalMotionTest {
    @Test
    void capAppliesToTheExitAndPreservesDirectionWithoutAcceleratingSlowExits() {
        Vec3 fast = PortalMotion.limitExitVelocity(new Vec3(30, -40, 0), false);
        assertEquals(15, fast.length(), 1e-9);
        assertEquals(9, fast.x, 1e-9);
        assertEquals(-12, fast.y, 1e-9);
        Vec3 slowed = new Vec3(0.2, 0, 0);
        assertSame(slowed, PortalMotion.limitExitVelocity(slowed, false));
        assertEquals(new Vec3(0.4, 0, 0), PortalMotion.limitExitVelocity(slowed, true));
        assertEquals(Vec3.ZERO, PortalMotion.limitExitVelocity(new Vec3(Double.NaN, 0, 0), false));
    }
}
