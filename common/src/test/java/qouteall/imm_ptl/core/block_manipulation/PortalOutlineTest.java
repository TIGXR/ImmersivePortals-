package qouteall.imm_ptl.core.block_manipulation;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PortalOutlineTest {
    @Test
    void outlineBelongsOnlyToTheDirectPortalUnderTheCursor() {
        UUID target = UUID.randomUUID();
        var hit = new BlockHitResult(Vec3.ZERO, Direction.UP, BlockPos.ZERO, false);
        assertSame(hit, BlockManipulationClient.matchingOutline(target, UUID.fromString(target.toString()), 1, hit));
        assertNull(BlockManipulationClient.matchingOutline(target, UUID.randomUUID(), 1, hit));
        assertNull(BlockManipulationClient.matchingOutline(target, target, 2, hit));
        assertNull(BlockManipulationClient.matchingOutline(target, target, 0, hit));
        assertNull(BlockManipulationClient.matchingOutline(target, target, 1, null));
        assertNull(BlockManipulationClient.matchingOutline(target, target, 1,
            BlockHitResult.miss(Vec3.ZERO, Direction.UP, BlockPos.ZERO)));
    }
}
