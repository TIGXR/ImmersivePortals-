package qouteall.imm_ptl.core.render.portalview;

import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EyeFrustumTest {
    @Test
    void bothEyesAndVerticalShiftFitWithoutChangingDepthOrTheRenderProjection() {
        for (float shift : new float[]{-0.45f, 0.45f}) {
            Matrix4f eye = new Matrix4f().perspective(1.4f, 1.15f, 0.1f, 800, true)
                .m20(shift).m21(-shift * 0.6f);
            Matrix4f originalEye = new Matrix4f(eye);
            Matrix4f cull = new Matrix4f().perspective(1.2f, 1.3f, 0.05f, 350);
            Matrix4f originalCull = new Matrix4f(cull);
            assertTrue(EyeFrustum.needsEyeFrustum(eye, new Matrix4f()));
            EyeFrustum.includeLensShift(cull, eye);
            for (Matrix4f input : new Matrix4f[]{originalEye, originalCull}) {
                for (int sign : new int[]{-1, 1}) {
                    float x = (input.m20() + sign) / input.m00();
                    float y = (input.m21() + sign) / input.m11();
                    assertTrue(Math.abs(cull.m00() * x - cull.m20()) <= 1.00001f);
                    assertTrue(Math.abs(cull.m11() * y - cull.m21()) <= 1.00001f);
                }
            }
            assertEquals(originalEye, eye);
            assertEquals(originalCull.m22(), cull.m22());
            assertEquals(originalCull.m32(), cull.m32());
        }
    }

    @Test
    void rollNeedsItsOwnCullButCenteredOrthographicAndInvalidLensesAreNotRewritten() {
        Matrix4f cull = new Matrix4f().perspective(1.4f, 1.2f, 0.05f, 500);
        Matrix4f original = new Matrix4f(cull);
        assertFalse(EyeFrustum.needsEyeFrustum(cull, new Matrix4f()));
        assertTrue(EyeFrustum.needsEyeFrustum(cull, new Matrix4f().rotateZ(0.6f)));
        EyeFrustum.includeLensShift(cull, new Matrix4f().perspective(2, 2, 0.1f, 500));
        EyeFrustum.includeLensShift(cull, new Matrix4f().m20(0.25f));
        EyeFrustum.includeLensShift(cull, new Matrix4f(original).m20(Float.NaN));
        assertEquals(original, cull);
    }
}
