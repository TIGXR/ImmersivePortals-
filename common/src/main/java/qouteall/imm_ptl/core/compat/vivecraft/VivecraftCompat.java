package qouteall.imm_ptl.core.compat.vivecraft;

import com.mojang.logging.LogUtils;
import net.minecraft.world.phys.Vec3;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;
import qouteall.imm_ptl.core.portal.Portal;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;

/** A portal moves the player with setPosRaw, bypassing Vivecraft's normal origin update. */
public final class VivecraftCompat {
    private VivecraftCompat() {}

    private static boolean unavailable;
    private static Field running;
    private static Field passType;
    private static Object worldOnly;

    // In each eye pass Vivecraft temporarily moves the camera entity to the
    // tracked eye, then restores its saved position. Only the initial update
    // has real player coordinates and can safely advance portal state.
    public static boolean isEyePass() {
        if (!isRunning()) return false;
        try {
            if (passType == null) {
                passType = Class.forName("org.vivecraft.client_xr.render_pass.RenderPassManager")
                    .getField("RENDER_PASS_TYPE");
                worldOnly = passType.getType().getField("WORLD_ONLY").get(null);
            }
            return passType.get(null) == worldOnly;
        }
        catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            disable(e);
            return false;
        }
    }

    private static boolean isRunning() {
        if (unavailable) return false;
        try {
            if (running == null) {
                if (!IPPlatform.get().isModLoaded("vivecraft")) {
                    unavailable = true;
                    return false;
                }
                running = Class.forName("org.vivecraft.client_vr.VRState").getField("VR_RUNNING");
            }
            return running.getBoolean(null);
        }
        catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            disable(e);
            return false;
        }
    }

    private static void disable(Throwable cause) {
        unavailable = true;
        LogUtils.getLogger().warn("Cannot move Vivecraft's play space with the portal. Disabling this integration.", cause);
    }

    public static void onPortalTeleport(Portal portal, Vec3 before, Vec3 after) {
        if (!isRunning()) return;
        try {
            // The public pose API is read-only. Resolve the optional implementation
            // only on a local crossing and never start VR or write its config.
            Class<?> holder = Class.forName("org.vivecraft.client_vr.ClientDataHolderVR");
            Object client = holder.getMethod("getInstance").invoke(null);
            Object player = holder.getField("vrPlayer").get(client);
            Object settings = holder.getField("vrSettings").get(client);
            if (player == null || settings == null) return;

            double yaw = horizontalYaw(
                portal.transformLocalVecNonScale(new Vec3(0, 0, 1)),
                portal.transformLocalVecNonScale(new Vec3(1, 0, 0))
            );
            moveRoom(player, settings, holder.getField("vr").get(client), before, after, yaw);
        }
        catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            disable(e);
        }
    }

    // Extract only the turn around world up. Never tilt the player's physical floor.
    static double horizontalYaw(Vec3 forward, Vec3 right) {
        double sin = forward.x - right.z;
        double cos = forward.z + right.x;
        return sin * sin + cos * cos > 1.0e-12 ? Math.atan2(sin, cos) : 0;
    }

    static Vec3 moveOrigin(Vec3 origin, Vec3 before, Vec3 after, double yaw) {
        Vec3 offset = origin.subtract(before);
        double c = Math.cos(yaw);
        double s = Math.sin(yaw);
        return after.add(c * offset.x + s * offset.z, offset.y, c * offset.z - s * offset.x);
    }

    private static float turnDegrees(float degrees, double yaw) {
        return (float) ((degrees + Math.toDegrees(yaw)) % 360);
    }

    static void moveRoom(Object player, Object settings, Object provider, Vec3 before, Vec3 after, double yaw)
        throws ReflectiveOperationException {
        Class<?> vr = player.getClass();
        Class<?> options = settings.getClass();
        Field rotation = options.getField("worldRotation");
        float newRotation = turnDegrees(rotation.getFloat(settings), yaw);
        float walk = options.getField("walkMultiplier").getFloat(settings);
        Field seated = options.getField("seated").getBoolean(settings) ? provider.getClass().getField("seatedRot") : null;
        float newSeatedRotation = seated == null ? 0 : turnDegrees(seated.getFloat(provider), yaw);
        Field origin = vr.getField("roomOrigin");
        Vec3 newOrigin = moveOrigin((Vec3) origin.get(player), before, after, yaw);

        // Prepare every world-space sample before changing live state. Otherwise
        // interpolation can sweep back to the entrance, or postTick can turn twice.
        Field[] samples = {
            vr.getField("vrdata_world_pre"), vr.getField("vrdata_world_post"), vr.getField("vrdata_world_render")
        };
        Class<?> data = samples[0].getType();
        Constructor<?> pose = data.getConstructor(Vec3.class, float.class, float.class, float.class);
        Field position = data.getField("origin");
        Field scale = data.getField("worldScale");
        Field angle = data.getField("rotation_radians");
        Object[] updated = new Object[samples.length];
        for (int i = 0; i < samples.length; i++) {
            Object sample = samples[i].get(player);
            if (sample == null) continue;
            updated[i] = pose.newInstance(
                moveOrigin((Vec3) position.get(sample), before, after, yaw),
                walk, scale.getFloat(sample), (float) (angle.getFloat(sample) + yaw)
            );
        }
        origin.set(player, newOrigin);
        rotation.setFloat(settings, newRotation);
        if (seated != null) seated.setFloat(provider, newSeatedRotation);
        for (int i = 0; i < samples.length; i++) {
            if (updated[i] != null) samples[i].set(player, updated[i]);
        }
    }
}
