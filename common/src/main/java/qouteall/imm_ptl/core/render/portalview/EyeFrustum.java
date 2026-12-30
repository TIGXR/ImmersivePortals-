package qouteall.imm_ptl.core.render.portalview;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** Conservative culling for off-centre eyes. The actual rendering projection stays untouched. */
final class EyeFrustum {
    private static final float EPSILON = 1.0e-5f;

    private EyeFrustum() {}

    static boolean needsEyeFrustum(Matrix4fc projection, Matrix4fc view) {
        return Math.abs(projection.m20()) > EPSILON || Math.abs(projection.m21()) > EPSILON
            || Math.abs(view.m10()) > EPSILON;
    }

    /** Union the two sets of perspective side slopes without copying the eye's reversed depth. */
    static void includeLensShift(Matrix4f cull, Matrix4fc eye) {
        if (Math.abs(eye.m20()) <= EPSILON && Math.abs(eye.m21()) <= EPSILON) {
            return;
        }
        if (!perspective(eye) || !perspective(cull)) {
            return;
        }
        float left = Math.min((cull.m20() - 1) / cull.m00(), (eye.m20() - 1) / eye.m00());
        float right = Math.max((cull.m20() + 1) / cull.m00(), (eye.m20() + 1) / eye.m00());
        float bottom = Math.min((cull.m21() - 1) / cull.m11(), (eye.m21() - 1) / eye.m11());
        float top = Math.max((cull.m21() + 1) / cull.m11(), (eye.m21() + 1) / eye.m11());
        float width = right - left;
        float height = top - bottom;
        if (width > EPSILON && height > EPSILON && Float.isFinite(width) && Float.isFinite(height)) {
            cull.m00(2 / width).m20((right + left) / width);
            cull.m11(2 / height).m21((top + bottom) / height);
        }
    }

    private static boolean perspective(Matrix4fc m) {
        return m.m00() > EPSILON && m.m11() > EPSILON && Math.abs(m.m23() + 1) < EPSILON
            && Math.abs(m.m33()) < EPSILON && PortalFrustumGuard.isFiniteMatrix(m);
    }
}
