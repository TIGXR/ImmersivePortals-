package qouteall.imm_ptl.core.chunk_loading;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PortalLoadBudgetTest {
    @Test
    void radiusRespectsServerClientAndConfigAndKeepsScaleAllowance() {
        var fast = PerformanceLevel.good;
        var slow = PerformanceLevel.bad;
        assertEquals(8, ChunkVisibility.cappedRadius(20, 8, false, fast, fast));
        assertEquals(2, ChunkVisibility.cappedRadius(20, 8, false, fast, slow));
        assertEquals(2, ChunkVisibility.cappedRadius(20, 8, false, slow, fast));
        assertEquals(7, ChunkVisibility.cappedRadius(20, 8, false, fast, PerformanceLevel.medium));
        assertEquals(4, ChunkVisibility.cappedRadius(20, 8, true, fast, slow));
        assertEquals(1, ChunkVisibility.cappedRadius(1, 8, true, fast, fast));
        assertEquals(0, ChunkVisibility.cappedRadius(8, 0, true, fast, fast));
    }

    @Test
    void concentricRequestsVisitEachChunkOnceWithoutMergingOtherViews() {
        ResourceKey<Level> a = ResourceKey.create(Registries.DIMENSION, Identifier.parse("test:one"));
        ResourceKey<Level> b = ResourceKey.create(Registries.DIMENSION, Identifier.parse("test:two"));
        var small = new ChunkLoader(a, -12, 2, 2);
        var large = new ChunkLoader(a, -12, 2, 8);
        var other = new ChunkLoader(b, -12, 2, 2);
        var adjacent = new ChunkLoader(a, -11, 2, 2);
        for (var order : List.of(List.of(small, large, small), List.of(large, small, large))) {
            var loaders = new HashMap<DimensionalChunkPos, ChunkLoader>();
            for (var loader : order) ImmPtlChunkTracking.includeLoader(loaders, loader);
            assertEquals(1, loaders.size());
            assertSame(large, loaders.get(small.getCenter()));
            int[] visits = {0};
            for (var loader : loaders.values()) {
                loader.foreachChunkPos((dimension, x, z, d) -> {
                    assertSame(a, dimension);
                    assertEquals(Math.max(Math.abs(x + 12), Math.abs(z - 2)), d);
                    visits[0]++;
                });
            }
            assertEquals(289, visits[0]);
            ImmPtlChunkTracking.includeLoader(loaders, other);
            ImmPtlChunkTracking.includeLoader(loaders, adjacent);
            assertEquals(3, loaders.size());
        }
    }
}
