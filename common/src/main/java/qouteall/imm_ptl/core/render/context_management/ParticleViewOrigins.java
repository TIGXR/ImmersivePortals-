package qouteall.imm_ptl.core.render.context_management;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;

/** Reuse just the camera positions of the views that can extract particles this frame. */
public final class ParticleViewOrigins {
    public static final int LIMIT = 4;
    private final ResourceKey<?>[] dimensions = new ResourceKey<?>[LIMIT];
    private final Vec3[] cameras = new Vec3[LIMIT];
    private int count;

    public void add(ResourceKey<Level> dimension, Vec3 camera) {
        if (count == LIMIT) return;
        dimensions[count] = dimension;
        cameras[count] = camera;
        count++;
    }

    public double distanceSquared(ResourceKey<Level> dimension, double x, double y, double z, double original) {
        if (original <= 32 * 32) return original;
        for (int i = 0; i < count; i++) {
            if (dimensions[i] != dimension) continue;
            double distance = cameras[i].distanceToSqr(x, y, z);
            if (distance <= 32 * 32) return distance;
        }
        return original;
    }

    public void clear() {
        if (count == 0) return;
        Arrays.fill(dimensions, 0, count, null);
        Arrays.fill(cameras, 0, count, null);
        count = 0;
    }
}
