package qouteall.imm_ptl.core.render;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import qouteall.imm_ptl.core.ducks.IECamera;
import qouteall.imm_ptl.core.mixin.client.render.MixinCamera_Portal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ScaledPortalCameraTest {
    @Test
    void missingCameraAccessDoesNotAbortTheCrossing() {
        Object camera = new Object();
        assertDoesNotThrow(() -> IECamera.scaleEyeHeightIfSupported(camera, 0.5));
        assertDoesNotThrow(() -> IECamera.scaleEyeHeightIfSupported(camera, 2.0));
    }

    @Test
    void inverseCrossingRestoresBothEndsOfEyeHeightInterpolation() {
        IECamera camera = new MixinCamera_Portal() {
            @Override protected void setPosition(Vec3 pos) { throw new AssertionError(); }
            @Override public void setEntity(Entity entity) { throw new AssertionError(); }
            @Override public Matrix4f getViewRotationMatrix(Matrix4f dest) { throw new AssertionError(); }
        };
        camera.ip_setCameraY(1.62f, 1.27f);
        IECamera.scaleEyeHeightIfSupported(camera, 0.5);
        assertEquals(0.81f, camera.ip_getCameraY());
        assertEquals(0.635f, camera.ip_getLastCameraY());
        IECamera.scaleEyeHeightIfSupported(camera, 2.0);
        assertEquals(1.62f, camera.ip_getCameraY());
        assertEquals(1.27f, camera.ip_getLastCameraY());
    }
}
