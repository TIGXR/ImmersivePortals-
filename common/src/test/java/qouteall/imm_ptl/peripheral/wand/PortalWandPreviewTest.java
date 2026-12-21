package qouteall.imm_ptl.peripheral.wand;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.LineGizmo;
import net.minecraft.gizmos.SimpleGizmoCollector;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import qouteall.imm_ptl.core.mc_utils.WireRenderingHelper;
import qouteall.imm_ptl.core.render.context_management.RenderStates;
import qouteall.q_misc_util.my_util.animation.Animated;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PortalWandPreviewTest {
    @Test
    void snapMarkerDrawsTwelveEdgesCenteredOnTheTarget() {
        Vec3 camera = new Vec3(117.5, 71, -12);
        Vec3 target = new Vec3(120.5, 72, -17);
        int color = 0xfffb00ff;
        PoseStack poses = new PoseStack();
        var output = new SimpleGizmoCollector();
        try (var scope = Gizmos.withCollector(output)) {
            var collector = new WandLineCollector(camera);
            WireRenderingHelper.renderSmallCubeFrame(collector.lines(), camera, target, color, 1, poses);
            collector.flush();
        }

        assertTrue(poses.isEmpty());
        var edges = output.drainGizmos();
        assertEquals(12, edges.size());
        Set<Vec3> corners = new HashSet<>();
        for (var edge : edges) {
            var line = assertInstanceOf(LineGizmo.class, edge.gizmo());
            assertEquals(color, line.color());
            assertNotEquals(line.start(), line.end());
            corners.add(line.start());
            corners.add(line.end());
        }
        assertEquals(8, corners.size());
        Vec3 center = corners.stream().reduce(Vec3.ZERO, Vec3::add).scale(1.0 / corners.size());
        assertTrue(center.distanceTo(target) < 1e-5);
    }

    @Test
    void frameStartAdvancesWandInterpolation() {
        long previous = RenderStates.renderStartNanoTime;
        try {
            RenderStates.renderStartNanoTime = System.nanoTime() - 1_000_000_000L;
            var cursor = new Animated<>(Animated.VEC3_NULLABLE_TYPE_INFO,
                () -> RenderStates.renderStartNanoTime, t -> t, Vec3.ZERO);
            Vec3 target = new Vec3(2, 3, 4);
            cursor.setTarget(target, 100_000_000L);
            assertEquals(Vec3.ZERO, cursor.getCurrent());
            RenderStates.onFrameStart();
            assertEquals(target, cursor.getCurrent());
        }
        finally {
            RenderStates.renderStartNanoTime = previous;
        }
    }
}
