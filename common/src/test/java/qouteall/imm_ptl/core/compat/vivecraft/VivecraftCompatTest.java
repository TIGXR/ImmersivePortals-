package qouteall.imm_ptl.core.compat.vivecraft;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VivecraftCompatTest {
    public static class Pose {
        public final Vec3 origin;
        public final float walk;
        public final float worldScale;
        public final float rotation_radians;
        public Pose(Vec3 origin, float walk, float scale, float rotation) {
            this.origin = origin;
            this.walk = walk;
            this.worldScale = scale;
            this.rotation_radians = rotation;
        }
    }

    public static class Tracking {
        public boolean seated;
        public float seatedRot = 35;
        public float worldRotation = 35;
        public float walkMultiplier = 1.25f;
        public Vec3 roomOrigin = new Vec3(-3.25, 72, 4.5);
        public Pose vrdata_world_pre = new Pose(roomOrigin, 1, 2, 0.6f);
        public Pose vrdata_world_post = new Pose(roomOrigin.add(0, 0, 0.5), 1, 3, 0.7f);
        public Pose vrdata_world_render;
    }

    private static final Vec3 FROM = new Vec3(-3, 72, 4);
    private static final Vec3 TO = new Vec3(7125, -11, -8124);

    @Test
    void bothWorldTicksMoveTogetherWithoutChangingRoomScaleOrSeatedCalibration() throws Exception {
        Tracking t = new Tracking();
        VivecraftCompat.moveRoom(t, t, t, FROM, TO, Math.PI / 2);
        assertEquals(125, t.worldRotation, 1e-5);
        assertEquals(35, t.seatedRot);
        assertEquals(0, t.roomOrigin.distanceTo(TO.add(0.5, 0, 0.25)), 1e-9);
        assertEquals(t.roomOrigin, t.vrdata_world_pre.origin);
        assertEquals(0, t.vrdata_world_post.origin.distanceTo(TO.add(1, 0, 0.25)), 1e-9);
        assertEquals(2, t.vrdata_world_pre.worldScale);
        assertEquals(3, t.vrdata_world_post.worldScale);
        assertEquals(1.25f, t.vrdata_world_pre.walk);
        assertEquals(0.6 + Math.PI / 2, t.vrdata_world_pre.rotation_radians, 1e-6);
        assertEquals(0.7 + Math.PI / 2, t.vrdata_world_post.rotation_radians, 1e-6);
        assertNull(t.vrdata_world_render);
        VivecraftCompat.moveRoom(t, t, t, TO, FROM, -Math.PI / 2);
        assertEquals(0, new Tracking().roomOrigin.distanceTo(t.roomOrigin), 1e-8);
        assertEquals(35, t.worldRotation, 1e-5);
    }

    @Test
    void seatedTurnAndStraightCrossingMoveTheLiveRenderSample() throws Exception {
        Tracking t = new Tracking();
        t.seated = true;
        t.vrdata_world_render = new Pose(t.roomOrigin.add(0, 0.25, 0), 1, 1.5f, 0.5f);
        VivecraftCompat.moveRoom(t, t, t, FROM, TO, -Math.PI / 2);
        assertEquals(-55, t.seatedRot, 1e-5);
        assertEquals(-55, t.worldRotation, 1e-5);
        assertEquals(0, t.vrdata_world_render.origin.distanceTo(TO.add(-0.5, 0.25, -0.25)), 1e-9);
        VivecraftCompat.moveRoom(t, t, t, TO, FROM, 0);
        assertEquals(-55, t.seatedRot, 1e-5);
        assertEquals(0, t.vrdata_world_render.origin.distanceTo(FROM.add(-0.5, 0.25, -0.25)), 1e-9);
        assertEquals(1.5f, t.vrdata_world_render.worldScale);
    }

    @Test
    void extractsOnlyHorizontalTurnEvenIfThePortalIsPitched() {
        Vec3 right = new Vec3(1, 0, 0);
        Vec3 forward = new Vec3(0, 0, 1);
        assertEquals(Math.PI / 2, VivecraftCompat.horizontalYaw(right, forward.scale(-1)), 1e-9);
        assertEquals(-Math.PI / 2, VivecraftCompat.horizontalYaw(right.scale(-1), forward), 1e-9);
        assertEquals(Math.PI / 2, VivecraftCompat.horizontalYaw(new Vec3(0, 1, 0), forward.scale(-1)), 1e-9);
        assertEquals(0, VivecraftCompat.horizontalYaw(forward.scale(-1), right), 1e-9);
    }

    @Test
    void missingPoseFieldsLeaveTheCurrentRoomUntouched() {
        Tracking t = new Tracking();
        Object unsupported = new Object() { public float worldRotation; };
        Vec3 saved = t.roomOrigin;
        assertThrows(NoSuchFieldException.class, () -> VivecraftCompat.moveRoom(t, unsupported, t, FROM, TO, 1));
        assertSame(saved, t.roomOrigin);
    }
}
