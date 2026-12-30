package qouteall.imm_ptl.core.render.portalview;

import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OcclusionSnapshotTest {
    @Test
    void restoringTheMainCameraCannotMoveAnAlreadyScheduledPortalGraph() {
        Vec3 portal = new Vec3(-10000.25, 65.375, -0.01);
        BlockPos block = BlockPos.containing(portal);
        var camera = new CameraRenderState();
        var mutable = block.mutable();
        camera.pos = portal;
        camera.blockPos = mutable;
        camera.smartCull = true;
        var snapshot = new CameraRenderState();
        PortalViewRenderer.VrCameraPolicy.copyCameraRenderState(camera, snapshot);
        mutable.set(0, 0, 0);
        camera.pos = Vec3.ZERO;
        camera.smartCull = false;
        assertEquals(portal, snapshot.pos);
        assertEquals(block, snapshot.blockPos);
        assertNotSame(mutable, snapshot.blockPos);
        assertTrue(snapshot.smartCull);
    }
}
