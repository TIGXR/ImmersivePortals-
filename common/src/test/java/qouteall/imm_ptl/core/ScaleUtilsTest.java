package qouteall.imm_ptl.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ScaleUtilsTest {
    @Test
    void keepsTheReturnTripScaleButBoundsMotionAtTheVanillaBodyLimits() {
        assertEquals(25, ScaleUtils.normalizedScale(25));
        assertEquals(16, ScaleUtils.motionScale(25));
        assertEquals(1.0 / 16, ScaleUtils.motionScale(1.0 / 25));
        assertEquals(1, ScaleUtils.normalizedScale(25 * (1.0 / 25)));
        assertEquals(1, ScaleUtils.normalizedScale(1.00000004));
        for (double bad : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertEquals(1, ScaleUtils.motionScale(bad));
        }
    }
}
