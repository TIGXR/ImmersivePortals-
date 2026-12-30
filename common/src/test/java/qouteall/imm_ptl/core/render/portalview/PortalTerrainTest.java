package qouteall.imm_ptl.core.render.portalview;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PortalTerrainTest {
    private static Set<BlockPos> sections(Vec3 exit) {
        Set<BlockPos> result = new HashSet<>();
        PortalTerrain.exitSections(exit).forEach(pos -> result.add(pos.immutable()));
        return result;
    }

    @Test
    void goldPlatformExitOnlyNeedsItsOwnSection() {
        assertEquals(Set.of(new BlockPos(3, 13, 0)), sections(new Vec3(55.5, 213, 6.5)));
    }

    @Test
    void exitOnSectionCornerCoversBothSidesOfAllThreeBoundaries() {
        var result = sections(new Vec3(-16, 208, 0));
        assertEquals(8, result.size());
        assertTrue(result.contains(new BlockPos(-2, 12, -1)));
        assertTrue(result.contains(new BlockPos(-1, 13, 0)));
    }
}
