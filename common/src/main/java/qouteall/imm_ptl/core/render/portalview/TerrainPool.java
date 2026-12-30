package qouteall.imm_ptl.core.render.portalview;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Assigns simultaneous vanilla portal views to section grids without moving the player's grid. */
final class TerrainPool<O, T extends TerrainPool.Grid<O>> {
    static abstract class Grid<O> implements AutoCloseable {
        final O owner;
        Vec3 center;
        long lastUsed;

        Grid(O owner) {
            this.owner = owner;
        }

        @Override
        public abstract void close();
    }

    private final int capacity;
    final List<T> grids = new ArrayList<>();
    private final IdentityHashMap<O, Vec3> borrowed = new IdentityHashMap<>();
    private boolean playerGridUsed;

    TerrainPool(int capacity) {
        this.capacity = capacity;
    }

    // ViewArea spans the entire height of the level. Only X and Z affect its placement.
    private static double horizontalDistanceSq(Vec3 a, Vec3 b) {
        double x = a.x - b.x;
        double z = a.z - b.z;
        return x * x + z * z;
    }

    /** Null means to use the destination world's own renderer. Only remote worlds can lend it. */
    @Nullable T acquire(
        O owner, boolean remote, Vec3 camera, int distance, long frame, Supplier<T> create
    ) {
        T nearest = null;
        T idle = null;
        double best = Double.POSITIVE_INFINITY;
        int active = 0;
        for (int i = 0; i < grids.size(); i++) {
            T grid = grids.get(i);
            if (grid.lastUsed == frame) {
                active++;
            }
            else if (idle == null || grid.lastUsed < idle.lastUsed) {
                idle = grid;
            }
            if (grid.owner != owner) continue;
            double d = horizontalDistanceSq(camera, grid.center);
            if (d < best) {
                nearest = grid;
                best = d;
            }
        }

        // Remote requests may arrive first during recursion. Always leave one slot available
        // for the player's level, whose own renderer must stay centered on the main camera.
        boolean reservePlayer = remote && !playerGridUsed && active == capacity - 1;
        double radius = distance * 8.0;
        if (reservePlayer && (nearest == null || nearest.lastUsed != frame || best > radius * radius)) {
            return null;
        }
        if (nearest == null || best > radius * radius) {
            if (remote) {
                Vec3 base = borrowed.putIfAbsent(owner, camera);
                if (base == null || horizontalDistanceSq(camera, base) <= radius * radius) return null;
            }
            // Don't evict a different window just because it appears later in this frame's draw order.
            if (idle != null && idle.owner == owner && (frame - idle.lastUsed > 1 || grids.size() == capacity)) {
                nearest = idle;
            }
            else if (grids.size() < capacity || idle != null) {
                if (grids.size() == capacity) {
                    grids.remove(idle);
                    idle.close();
                }
                nearest = create.get();
                grids.add(nearest);
            }
        }
        if (nearest == null) return null;
        nearest.center = camera;
        nearest.lastUsed = frame;
        if (!remote) playerGridUsed = true;
        return nearest;
    }

    void beginFrame(long frame, int maxIdle, Predicate<T> invalid) {
        if (!borrowed.isEmpty()) borrowed.clear();
        playerGridUsed = false;
        for (int i = grids.size() - 1; i >= 0; i--) {
            T grid = grids.get(i);
            if (frame - grid.lastUsed > maxIdle || invalid.test(grid)) {
                grids.remove(i);
                grid.close();
            }
        }
    }

    void clear() {
        borrowed.clear();
        playerGridUsed = false;
        while (!grids.isEmpty()) grids.removeLast().close();
    }
}
