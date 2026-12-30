package qouteall.imm_ptl.core.render.portalview;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PortalViewSelectionTest {
    @Test
    void aSlowShaderCompileCannotSkipTheInitialFade() {
        float progress = PortalViewSelection.advanceReveal(0, 0.8f);
        assertTrue(PortalViewSelection.liveOpacity(2, 0.7, progress) < 0.05);
        assertEquals(progress, PortalViewSelection.advanceReveal(progress, 0));
        for (int i = 0; i < 15; i++) {
            progress = PortalViewSelection.advanceReveal(progress, 1.0f / 60.0f);
        }
        assertEquals(1.0f, progress);
    }

    @Test
    void liveViewFadesContinuouslyOnApproachAndRetreatEvenWhenCached() {
        for (int radius : new int[]{1, 2, 5, 16}) {
            assertEquals(0f, PortalViewSelection.liveOpacity(radius, radius + 0.05, 1));
            assertEquals(0f, PortalViewSelection.liveOpacity(radius, radius, 1));
            assertEquals(1f, PortalViewSelection.liveOpacity(radius, 0.3, 1));
            double width = Math.min(1.5, radius * 0.6);
            float previous = 0;
            for (int i = 0; i <= 100; i++) {
                float opacity = PortalViewSelection.liveOpacity(radius, radius - width * i / 100, 1);
                assertTrue(opacity >= previous && opacity - previous <= 0.016);
                if (i == 50) assertEquals(0.5f, opacity, 0.0001f);
                previous = opacity;
            }
            assertEquals(0f, PortalViewSelection.liveOpacity(radius, 0.1, 0));
        }
        assertEquals(0.3f, PortalViewSelection.liveOpacity(0, 32, 0.3f));
    }

    private final List<String> textured = new ArrayList<>();

    private PortalViewSelection<String> room(int blocks, String... previous) {
        return new PortalViewSelection<>(2, 16, blocks, p -> p.startsWith("nether"), List.of(previous), textured);
    }

    @Test
    void autoPreservesTheReducedRangeAndViewLimit() {
        var selection = room(0);
        assertEquals(16, selection.searchRange(192));
        selection.offer("nether A", 16);
        selection.offer("nether B", 12);
        selection.offer("mirror", 4);
        selection.offer("nether C", 18);
        assertEquals(List.of("mirror", "nether B"), selection.live());
        assertTrue(textured.isEmpty());
    }

    @Test
    void distantPanesDoNotConsumeLiveSlotsEvenWhenEveryPortalIsDistant() {
        var selection = room(2);
        assertEquals(192, selection.searchRange(192));
        for (int i = 3; i <= 40; i++) selection.offer("nether " + i, i);
        assertTrue(selection.live().isEmpty());
        assertEquals(38, textured.size());
        selection.offer("nether A", 2);
        selection.offer("nether B", 1);
        assertEquals(List.of("nether B", "nether A"), selection.live());
        assertEquals(38, textured.size());
    }

    @Test
    void crowdedRoomsKeepBothDisplacedAndRejectedNetherPanesVisible() {
        var selection = room(5);
        selection.offer("nether A", 5);
        selection.offer("nether B", 4);
        selection.offer("nether C", 1);
        selection.offer("nether D", 4);
        assertEquals(List.of("nether C", "nether B"), selection.live());
        assertEquals(List.of("nether A", "nether D"), textured);
    }

    @Test
    void onlyNetherPortalsUseTheManualDistance() {
        var selection = room(1);
        selection.offer("nether A", 1.01);
        selection.offer("mirror", 8);
        selection.offer("custom", 16);
        selection.offer("end", 17);
        selection.offer("nether invalid", Double.NaN);
        assertEquals(List.of("mirror", "custom"), selection.live());
        assertEquals(List.of("nether A"), textured);
    }

    @Test
    void approachingIsInclusiveAndRetreatingHasASmallDeadBand() {
        for (int radius : new int[]{1, 2, 5, 16}) {
            textured.clear();
            var selection = new PortalViewSelection<String>(8, 192, radius, p -> true,
                List.of("jitter", "leaving"), textured);
            selection.offer("approaching", radius + 0.01);
            selection.offer("boundary", radius);
            selection.offer("jitter", radius + 0.05);
            selection.offer("leaving", radius + 0.07);
            assertEquals(List.of("boundary", "jitter"), selection.live());
            assertEquals(List.of("approaching", "leaving"), textured);
        }
    }
}
