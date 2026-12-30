package qouteall.imm_ptl.core.portal;

import net.minecraft.world.phys.Vec3;

final class PortalMotion {
    private static final double MAX_SPEED = 15;

    private PortalMotion() {}

    /** The exit velocity includes portal scaling. Never accelerate an already slowed exit to the cap. */
    static Vec3 limitExitVelocity(Vec3 exit, boolean minecart) {
        double speedSquared = exit.lengthSqr();
        if (!Double.isFinite(speedSquared)) {
            return Vec3.ZERO;
        }
        if (speedSquared > MAX_SPEED * MAX_SPEED) {
            return exit.scale(MAX_SPEED / Math.sqrt(speedSquared));
        }
        // Give slow minecarts enough momentum to clear a Nether portal.
        return minecart && speedSquared < 0.5 ? exit.scale(2) : exit;
    }
}
