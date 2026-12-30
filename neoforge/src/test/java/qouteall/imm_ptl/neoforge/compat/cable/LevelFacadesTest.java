package qouteall.imm_ptl.neoforge.compat.cable;

import net.minecraft.core.BlockPos;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LevelFacadesTest {
    @Test
    void blockBootstrapCanReadFacadesBeforeAClientExists() {
        assertNull(LevelFacades.current());
    }

    @Test
    void workersResolveIdenticalPositionsAgainstTheirOwnDimension() {
        LevelFacades local = new LevelFacades();
        LevelFacades remote = new LevelFacades();
        BlockPos pos = new BlockPos(-17, 70, 16);
        local.blocks.put(pos, "iron");
        remote.blocks.put(pos, "gold");
        local.withContext(() -> {
            var worker = CompletableFuture.supplyAsync(() -> remote.withContext(
                () -> LevelFacades.current().blocks.remove(pos)
            ));
            assertEquals("gold", worker.join());
            assertNull(remote.blocks.get(pos));
            assertEquals("iron", LevelFacades.current().blocks.get(pos));
            return null;
        });
    }

    @Test
    void workerContextSurvivesNestedRenderingAndExceptions() {
        LevelFacades outer = new LevelFacades();
        LevelFacades nested = new LevelFacades();
        outer.withContext(() -> {
            assertSame(outer, LevelFacades.current());
            assertThrows(IllegalStateException.class, () -> nested.withContext(() -> {
                assertSame(nested, LevelFacades.current());
                throw new IllegalStateException();
            }));
            assertSame(outer, LevelFacades.current());
            return null;
        });
    }
}
