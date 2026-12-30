package qouteall.imm_ptl.core.render.portalview;

import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OcclusionSnapshotTest {
    private static final class TestCamera extends Camera {
        void move(Vec3 position) {
            setPosition(position);
        }
    }

    @Test
    void restoringTheMainCameraCannotMoveAnAlreadyScheduledPortalGraph() {
        Vec3 portal = new Vec3(-10000.25, 65.375, -0.01);
        BlockPos block = BlockPos.containing(portal);
        var camera = new TestCamera();
        camera.move(portal);
        var snapshot = PortalTerrain.snapshotForOcclusion(camera);
        camera.move(Vec3.ZERO);
        assertEquals(portal, snapshot.position());
        assertEquals(block, snapshot.blockPosition());
        assertNotSame(camera.blockPosition(), snapshot.blockPosition());
    }
}
