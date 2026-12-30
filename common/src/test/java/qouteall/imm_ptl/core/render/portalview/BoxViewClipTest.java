package qouteall.imm_ptl.core.render.portalview;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import qouteall.imm_ptl.core.portal.animation.UnilateralPortalState;
import qouteall.q_misc_util.my_util.DQuaternion;

import static org.junit.jupiter.api.Assertions.*;

class BoxViewClipTest {
    private static final ResourceKey<Level> DIMENSION =
        ResourceKey.create(Registries.DIMENSION, Identifier.parse("test:box"));

    @Test
    void rejectsTheNearWallFromEitherDirectionAndPreservesTheFrontHalfOfTheBox() {
        var box = new UnilateralPortalState(DIMENSION, Vec3.ZERO, DQuaternion.identity, 3, 3, 3);
        for (int sign : new int[]{1, -1}) {
            var clip = BoxViewClip.forExterior(box, new Vec3(0, 0, sign * 9));
            assertNotNull(clip);
            assertTrue(clip.getDistanceTo(new Vec3(0, 0, sign * 3)) < 0);
            assertTrue(clip.getDistanceTo(new Vec3(0, 0, sign * 1.4)) > 0);
            assertTrue(clip.getDistanceTo(new Vec3(0, 0, -sign * 7)) > 0);
        }
        assertNull(BoxViewClip.forExterior(box, Vec3.ZERO));
        assertNull(BoxViewClip.forExterior(box, new Vec3(1.5, 0, 0)));
        assertNull(BoxViewClip.forExterior(box, new Vec3(Double.NaN, 0, 0)));
    }

    @Test
    void clippedSideFollowsRotatedAndScaledBoxAtWorldBorderWithoutLosingCorners() {
        var box = new UnilateralPortalState(
            DIMENSION, new Vec3(-29_000_000, 61, 20_000_000),
            DQuaternion.rotationByDegrees(new Vec3(1, 2, -3).normalize(), 57), 12, 3, 7
        );
        for (int a = 0; a < 360; a += 3) {
            double angle = Math.toRadians(a);
            Vec3 eye = box.transformLocalToGlobal(Math.cos(angle) * 11, 4 * Math.sin(angle * 2), Math.sin(angle) * 11);
            var clip = BoxViewClip.forExterior(box, eye);
            assertNotNull(clip);
            assertTrue(clip.getDistanceTo(eye) < 0);
            for (int i = 0; i < 8; i++) {
                var corner = box.transformLocalToGlobal(
                    (i & 1) == 0 ? 6 : -6, (i & 2) == 0 ? 1.5 : -1.5, (i & 4) == 0 ? 3.5 : -3.5
                );
                assertTrue(clip.getDistanceTo(corner) > -1e-5);
            }
        }
    }

    @Test
    void planeDoesNotSnapWhenCameraRoundsAnEdge() {
        var box = new UnilateralPortalState(DIMENSION, Vec3.ZERO, DQuaternion.identity, 3, 3, 3);
        var before = BoxViewClip.forExterior(box, new Vec3(1.499, 0, 4));
        var after = BoxViewClip.forExterior(box, new Vec3(1.501, 0, 4));
        assertNotNull(before);
        assertNotNull(after);
        assertTrue(before.normal().dot(after.normal()) > 0.99999);
    }
}
