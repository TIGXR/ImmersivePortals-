package qouteall.imm_ptl.core.render.portalview;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.portal.animation.UnilateralPortalState;
import qouteall.q_misc_util.my_util.Plane;

/** Camera-dependent near plane for looking into an outward-facing volume. */
final class BoxViewClip {
    private BoxViewClip() {}

    static @Nullable Plane forExterior(UnilateralPortalState box, Vec3 camera) {
        Vec3 eye = box.transformGlobalToLocal(camera);
        double w = box.width() * 0.5;
        double h = box.height() * 0.5;
        double t = box.thickness() * 0.5;
        if (!(w > 0 && h > 0 && t > 0)) return null;

        // The nearest point is on a face, edge or corner. A supporting plane
        // through it keeps every point of the box and rejects objects between
        // the eye and that plane. Its normal changes continuously at edges.
        Vec3 surface = new Vec3(
            Math.clamp(eye.x, -w, w),
            Math.clamp(eye.y, -h, h),
            Math.clamp(eye.z, -t, t)
        );
        Vec3 inward = surface.subtract(eye);
        double distanceSq = inward.lengthSqr();
        if (!Double.isFinite(distanceSq) || distanceSq < 0.05 * 0.05) return null;
        return new Plane(box.transformLocalToGlobal(surface), box.transformVecLocalToGlobal(inward));
    }
}
