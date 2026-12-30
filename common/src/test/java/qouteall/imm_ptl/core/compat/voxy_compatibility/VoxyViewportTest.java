package qouteall.imm_ptl.core.compat.voxy_compatibility;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class VoxyViewportTest {
    public static Object viewport;
    public static boolean used;

    @Test
    void restoresTheMainCaptureAfterNestedViewsButDropsItAfterShaderReload() throws Exception {
        var generation = new AtomicInteger(30);
        var capture = getClass().getField("viewport");
        var flag = getClass().getField("used");
        Object original = viewport = new Object();
        used = true;
        Runnable restoreMain = VoxyCompat.preserveViewport(capture, flag, generation::get);
        assertNotNull(restoreMain);
        assertNull(viewport);
        assertFalse(used);

        Object parent = viewport = new Object();
        Runnable restoreParent = VoxyCompat.preserveViewport(capture, flag, generation::get);
        assertNotNull(restoreParent);
        viewport = new Object();
        used = true;
        restoreParent.run();
        assertSame(parent, viewport);
        assertFalse(used);
        restoreMain.run();
        assertSame(original, viewport);
        assertTrue(used);

        Runnable restoreAfterReload = VoxyCompat.preserveViewport(capture, flag, generation::get);
        assertNotNull(restoreAfterReload);
        generation.incrementAndGet();
        viewport = new Object();
        used = true;
        restoreAfterReload.run();
        assertNull(viewport);
        assertFalse(used);
    }
}
