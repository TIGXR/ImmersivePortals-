package qouteall.imm_ptl.core;

import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;

/** One pass per client tick. Dimension keys are interned and a tie keeps encounter order. */
final class RemotePortalSelection<D, P> {
    private record Choice<P>(P portal, double distance) {}

    private final IdentityHashMap<D, Choice<P>> choices = new IdentityHashMap<>(3);

    void offer(D dimension, P portal, double distance) {
        if (!Double.isFinite(distance)) {
            return;
        }
        Choice<P> best = choices.get(dimension);
        if (best == null || distance < best.distance()) {
            choices.put(dimension, new Choice<>(portal, distance));
        }
    }

    @Nullable P get(D dimension) {
        Choice<P> best = choices.get(dimension);
        return best == null ? null : best.portal();
    }
}
