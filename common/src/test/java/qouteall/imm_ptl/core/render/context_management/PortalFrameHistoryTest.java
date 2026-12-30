package qouteall.imm_ptl.core.render.context_management;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PortalFrameHistoryTest {
    @Test
    void keepsLastFrameUntilNextRotationAndClearsScalingOnEmptyFrames() {
        var previous = RenderStates.lastPortalRenderInfos;
        var current = RenderStates.portalRenderInfos;
        var dimensions = RenderStates.renderedDimensions;
        int count = RenderStates.portalsRenderedThisFrame;
        boolean scaled = RenderStates.renderedScalingPortal;
        try {
            RenderStates.lastPortalRenderInfos = new ArrayList<>();
            RenderStates.portalRenderInfos = new ArrayList<>();
            RenderStates.renderedDimensions = new HashSet<>();
            var first = RenderStates.portalRenderInfos;
            first.add(List.of());
            RenderStates.portalsRenderedThisFrame = 1;
            RenderStates.renderedScalingPortal = true;
            RenderStates.rotatePortalHistory();
            assertSame(first, RenderStates.lastPortalRenderInfos);
            assertEquals(1, first.size());
            assertTrue(RenderStates.portalRenderInfos.isEmpty());
            assertEquals(0, RenderStates.portalsRenderedThisFrame);
            assertFalse(RenderStates.renderedScalingPortal);
            RenderStates.rotatePortalHistory();
            assertSame(first, RenderStates.portalRenderInfos);
            assertTrue(first.isEmpty());
            assertTrue(RenderStates.lastPortalRenderInfos.isEmpty());
        }
        finally {
            RenderStates.portalRenderInfos = current;
            RenderStates.lastPortalRenderInfos = previous;
            RenderStates.renderedDimensions = dimensions;
            RenderStates.portalsRenderedThisFrame = count;
            RenderStates.renderedScalingPortal = scaled;
        }
    }
}
