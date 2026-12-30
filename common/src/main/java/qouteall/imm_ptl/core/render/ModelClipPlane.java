package qouteall.imm_ptl.core.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import qouteall.imm_ptl.core.compat.sodium_compatibility.SodiumInterface;

/** A crossing model keeps the half on its own side of a planar portal. */
public final class ModelClipPlane {
    private final Vec3 origin;
    private final Vec3 normal;
    private final Vector3f direction = new Vector3f();
    private float offset;
    private boolean ready;
    private PoseStack shadowPose;

    /** Use the floor of the destination world even if the model is tilted or scaled. */
    public void prepareShadow(PoseStack.Pose pose, double x, double y, double z) {
        shadowPose = new PoseStack();
        shadowPose.last().set(pose);
        shadowPose.translate(x, y, z);
    }

    public PoseStack shadowPose(PoseStack fallback) {
        return shadowPose == null ? fallback : shadowPose;
    }

    public ModelClipPlane(Vec3 origin, Vec3 normal) {
        this.origin = origin;
        this.normal = normal;
    }

    /** Capture the view before the dispatcher moves the pose to the entity's anchor. */
    public void prepare(PoseStack.Pose pose, Vec3 eye) {
        // Subtract in doubles first. Converting the world-space point to floats at
        // the world border would move the clipping plane by more than a block.
        Vector3f point = pose.pose().transformPosition(
            (float) (origin.x - eye.x), (float) (origin.y - eye.y), (float) (origin.z - eye.z), new Vector3f()
        );
        pose.transformNormal((float) normal.x, (float) normal.y, (float) normal.z, direction);
        offset = -point.dot(direction);
        ready = Float.isFinite(offset) && direction.lengthSquared() > 0;
    }

    float distance(float x, float y, float z) {
        return direction.dot(x, y, z) + offset;
    }

    public VertexConsumer clip(VertexConsumer buffer) {
        if (!ready) return buffer;
        if (SodiumInterface.invoker.isSodiumPresent()) {
            return SodiumClippedModelQuads.create(buffer, this);
        }
        return new ClippedModelQuads(buffer, this);
    }
}
