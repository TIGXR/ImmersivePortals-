package qouteall.imm_ptl.core.render.portalview;

import java.util.ArrayList;
import java.util.List;

/** Stable nearest-first selection for the small per-view limit. No second shape distance query. */
final class NearestViews<T> {
    private final int limit;
    private final List<T> views = new ArrayList<>();
    private double[] distances;

    NearestViews(int limit) {
        this.limit = limit;
    }

    /** Returns the unselected candidate (possibly a displaced one), or null if all fit. */
    T offer(T view, double distance) {
        if (limit <= 0 || !Double.isFinite(distance)) {
            return view;
        }
        if (distances == null) {
            distances = new double[limit];
        }
        int size = views.size();
        if (size == limit && distance >= distances[size - 1]) {
            return view;
        }
        int index = size;
        T displaced = size == limit ? views.remove(--index) : null;
        while (index > 0 && distance < distances[index - 1]) {
            distances[index] = distances[index - 1];
            index--;
        }
        distances[index] = distance;
        views.add(index, view);
        return displaced;
    }

    List<T> views() {
        return views;
    }
}
