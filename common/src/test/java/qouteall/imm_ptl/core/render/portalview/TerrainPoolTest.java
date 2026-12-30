package qouteall.imm_ptl.core.render.portalview;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TerrainPoolTest {
    private static final class Grid extends TerrainPool.Grid<Object> {
        int closed;

        Grid(Object owner) {
            super(owner);
        }

        @Override
        public void close() {
            closed++;
        }
    }

    private final Object main = new Object();
    private final Object nether = new Object();
    private final TerrainPool<Object, Grid> pool = new TerrainPool<>(8);
    private long frame;

    private void begin() {
        pool.beginFrame(++frame, 120, grid -> false);
    }

    private Grid view(Object owner, int x, int y, int z) {
        return pool.acquire(owner, owner != main, new Vec3(x, y, z), 8, frame, () -> new Grid(owner));
    }

    @Test
    void independentDistantViewsSurviveChangesInDrawOrder() {
        begin();
        Grid[] first = new Grid[8];
        for (int i = 0; i < first.length; i++) {
            first[i] = view(main, i * 10000, 80, 0);
            assertNotNull(first[i]);
        }
        assertEquals(8, Set.of(first).size());
        begin();
        for (int i = 7; i >= 0; i--) {
            assertSame(first[i], view(main, i * 10000 - 1, 81, 2));
        }
        assertNotNull(view(main, -15000, 80, -15000));
        assertEquals(8, pool.grids.size());
    }

    @Test
    void remoteWorldLendsOneGridAndNearbyWindowsShareAcrossHeight() {
        begin();
        assertNull(view(nether, 0, 60, 0));
        assertNull(view(nether, 0, 260, 0));
        Grid remote = view(nether, 0, 60, -10000);
        assertNotNull(remote);
        Grid local = view(main, 0, 60, -10000);
        assertNotSame(remote, local);
        assertSame(local, view(main, 0, -50, -10000));
        begin();
        assertSame(remote, view(nether, 0, 60, -10000));
        assertNull(view(nether, 1, 60, 0));
    }

    @Test
    void recursionCannotTakeThePlayersLastSlotOrReuseAnotherLevel() {
        for (int pass = 0; pass < 3; pass++) {
            begin();
            Set<Grid> unique = new HashSet<>();
            for (int i = 0; i < 12; i++) {
                Object level = new Object();
                assertNull(view(level, 0, 0, 0));
                Grid borrowed = view(level, 10000, 0, 0);
                if (borrowed != null) {
                    assertSame(level, borrowed.owner);
                    assertTrue(unique.add(borrowed));
                }
            }
            assertEquals(7, unique.size());
            Grid player = view(main, 0, 0, 0);
            assertNotNull(player);
            assertSame(main, player.owner);
            assertEquals(8, pool.grids.size());
        }
    }

    @Test
    void disconnectedAndIdleGridsCloseExactlyOnce() {
        begin();
        Grid old = view(main, 0, 100, 0);
        view(nether, 0, 60, 0);
        Grid removed = view(nether, 512, 60, 0);
        pool.beginFrame(++frame, 120, grid -> grid.owner == nether);
        assertEquals(1, removed.closed);
        assertEquals(0, old.closed);
        begin();
        assertSame(old, view(main, 3000, 100, 0));
        frame += 120;
        begin();
        assertEquals(1, old.closed);
        Grid current = view(main, 20000, 60, 0);
        pool.clear();
        pool.clear();
        assertEquals(1, old.closed);
        assertEquals(1, current.closed);
        assertEquals(1, removed.closed);
        assertTrue(pool.grids.isEmpty());
    }
}
