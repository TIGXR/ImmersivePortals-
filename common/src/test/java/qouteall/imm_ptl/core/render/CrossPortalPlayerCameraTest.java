package qouteall.imm_ptl.core.render;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrossPortalPlayerCameraTest {
    @Test
    void cameraMustClearInterpolatedOrProjectedBodyIncludingHeadgear() {
        AABB player = new AABB(-0.3, 0, -0.3, 0.3, 1.8, 0.3);
        assertFalse(CrossPortalEntityRenderer.cameraClearsBody(player, new Vec3(0, 1.62, 0)));
        assertFalse(CrossPortalEntityRenderer.cameraClearsBody(player, new Vec3(0, 1.62, 0.35)));
        assertTrue(CrossPortalEntityRenderer.cameraClearsBody(player, new Vec3(0, 1.62, 4)));
        AABB projected = player.move(0, 0, 4);
        assertFalse(CrossPortalEntityRenderer.cameraClearsBody(projected, new Vec3(0, 1.62, 4)));
    }
}
