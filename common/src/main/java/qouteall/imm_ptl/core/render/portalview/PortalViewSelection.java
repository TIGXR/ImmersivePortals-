package qouteall.imm_ptl.core.render.portalview;

import java.util.List;
import java.util.function.Predicate;

/** Split visible openings before any destination, render target or Iris pipeline work. */
final class PortalViewSelection<T> {
    private static final double EXIT_MARGIN = 1.0 / 16.0;
    private static final float REVEAL_SECONDS = 0.25f;

    static float advanceReveal(float current, float deltaSeconds) {
        // Don't count a slow first shader compile as time spent watching the fade.
        float step = Math.clamp(deltaSeconds, 0.0f, 1.0f / 30.0f);
        return Math.min(1.0f, current + step / REVEAL_SECONDS);
    }

    // Blend inside the selected radius. Reversing direction retraces the same curve,
    // even if the destination was loaded on a previous visit.
    static float liveOpacity(int radius, double distance, float loaded) {
        if (radius <= 0) return loaded;
        double width = Math.min(1.5, radius * 0.6);
        double progress = Math.clamp((radius - distance) / width, 0.0, 1.0);
        double t = Math.min(progress, loaded);
        return (float) (t * t * (3.0 - 2.0 * t));
    }

    private final NearestViews<T> live;
    private final double renderRange;
    private final int liveDistance;
    private final Predicate<T> isNether;
    private final List<T> previousLive;
    private final List<T> textured;

    PortalViewSelection(int limit, double renderRange, int liveDistance, Predicate<T> isNether,
                        List<T> previousLive, List<T> textured) {
        this.live = new NearestViews<>(limit);
        this.renderRange = renderRange;
        this.liveDistance = liveDistance;
        this.isNether = isNether;
        this.previousLive = previousLive;
        this.textured = textured;
    }

    double searchRange(double visibleBlocks) {
        // Reduced rendering caps live views at 16, but the texture should still be visible beyond 16.
        return liveDistance > 0 ? Math.max(renderRange, visibleBlocks) : renderRange;
    }

    void offer(T portal, double distance) {
        if (!Double.isFinite(distance)) return;
        boolean manual = liveDistance > 0 && isNether.test(portal);
        if (distance > renderRange || (manual && !withinLiveDistance(portal, distance))) {
            if (manual) textured.add(portal);
            return;
        }
        T displaced = live.offer(portal, distance);
        if (liveDistance > 0 && displaced != null && isNether.test(displaced)) {
            textured.add(displaced);
        }
    }

    private boolean withinLiveDistance(T portal, double distance) {
        // A small margin on the way out avoids flicker from tiny camera movements.
        return distance <= liveDistance
            || (distance <= liveDistance + EXIT_MARGIN && previousLive.contains(portal));
    }

    List<T> live() {
        return live.views();
    }
}
