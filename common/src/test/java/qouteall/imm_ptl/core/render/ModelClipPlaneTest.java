package qouteall.imm_ptl.core.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class ModelClipPlaneTest {
    record Point(float x, float y, float u, float v, int color, int light) {}

    private static VertexConsumer capture(List<Point> output) {
        return (VertexConsumer) Proxy.newProxyInstance(
            VertexConsumer.class.getClassLoader(), new Class<?>[]{VertexConsumer.class}, (proxy, method, args) -> {
                if (method.getName().equals("addVertex") && args.length == 11) {
                    output.add(new Point((float) args[0], (float) args[1], (float) args[4], (float) args[5],
                        (int) args[3], (int) args[7]));
                    return null;
                }
                throw new AssertionError(method);
            }
        );
    }

    private static List<Point> clip(Vec3 point, Vec3 normal) {
        List<Point> output = new ArrayList<>();
        ModelClipPlane plane = new ModelClipPlane(point, normal);
        plane.prepare(new PoseStack().last(), Vec3.ZERO);
        VertexConsumer sink = plane.clip(capture(output));
        for (int i = 0; i < 4; i++) {
            float x = i == 1 || i == 2 ? 1 : -1;
            float y = i >= 2 ? 1 : -1;
            sink.addVertex(x, y, 0, x == 1 ? 0xffff8000 : 0xff000000, (x + 1) / 2, (y + 1) / 2,
                0, x == 1 ? 0x00f000f0 : 0, 0, 0, 1);
        }
        return output;
    }

    private static float area(List<Point> vertices) {
        float area = 0;
        assertEquals(0, vertices.size() % 4);
        for (int base = 0; base < vertices.size(); base += 4) {
            for (int i = 0; i < 4; i++) {
                var a = vertices.get(base + i);
                var b = vertices.get(base + (i + 1) % 4);
                area += a.x * b.y - a.y * b.x;
            }
        }
        return area / 2;
    }

    @Test
    void opposingSidesKeepComplementaryTextureCoordinatesLightAndColor() {
        var right = clip(Vec3.ZERO, new Vec3(1, 0, 0));
        var left = clip(Vec3.ZERO, new Vec3(-1, 0, 0));
        assertEquals(2, area(right));
        assertEquals(2, area(left));
        assertTrue(right.stream().allMatch(p -> p.x >= 0));
        assertTrue(left.stream().allMatch(p -> p.x <= 0));
        assertEquals(2, right.stream().filter(p -> p.x == 0).count());
        for (Point p : right) {
            assertEquals((p.y + 1) / 2, p.v);
            if (p.x == 0) {
                assertEquals(0.5f, p.u);
                assertEquals(0xff804000, p.color);
                assertEquals(0x00780078, p.light);
            }
        }
    }

    @Test
    void trianglePentagonTangentAndWholeQuadsKeepWindingAndCoverage() {
        Vec3 diagonal = new Vec3(1, 1, 0).normalize();
        Vec3 corner = new Vec3(1, 0, 0);
        var triangle = clip(corner, diagonal);
        var pentagon = clip(corner, diagonal.scale(-1));
        assertEquals(4, triangle.size());
        assertEquals(8, pentagon.size());
        assertEquals(0.5f, area(triangle), 0.00001f);
        assertEquals(3.5f, area(pentagon), 0.00001f);
        assertEquals(2, area(clip(Vec3.ZERO, diagonal)));
        assertTrue(clip(new Vec3(1, 1, 0), diagonal).isEmpty());
        assertEquals(4, area(clip(new Vec3(-2, 0, 0), corner)));
        assertTrue(clip(new Vec3(2, 0, 0), corner).isEmpty());
    }

    @Test
    void precisionNearWorldBorderAndViewTransformArePreserved() {
        Vec3 eye = new Vec3(29_999_970, 100, -29_999_970);
        ModelClipPlane plane = new ModelClipPlane(eye.add(0.125, 0, 0), new Vec3(1, 0, 0));
        PoseStack stack = new PoseStack();
        stack.translate(0.25, 0, 0);
        plane.prepare(stack.last(), eye);
        assertEquals(0, plane.distance(0.375f, 0, 0), 1e-6);
        assertTrue(plane.distance(0.37f, 0, 0) < 0);
        assertTrue(plane.distance(0.38f, 0, 0) > 0);
    }

    @Test
    void extremePointTestAgreesWithAllEightCorners() {
        Random rng = new Random(420);
        for (int i = 0; i < 2000; i++) {
            Vec3 normal = new Vec3(rng.nextGaussian(), rng.nextGaussian(), rng.nextGaussian()).normalize();
            Vec3 origin = new Vec3(rng.nextGaussian(), rng.nextGaussian(), rng.nextGaussian());
            AABB bounds = new AABB(-rng.nextDouble(), -rng.nextDouble(), -rng.nextDouble(),
                rng.nextDouble(), rng.nextDouble(), rng.nextDouble());
            boolean anyBehind = false;
            for (int n = 0; n < 8; n++) {
                Vec3 p = new Vec3((n & 1) == 0 ? bounds.minX : bounds.maxX,
                    (n & 2) == 0 ? bounds.minY : bounds.maxY, (n & 4) == 0 ? bounds.minZ : bounds.maxZ);
                anyBehind |= p.subtract(origin).dot(normal) < 0;
            }
            boolean centerInFront = bounds.getCenter().subtract(origin).dot(normal) >= 0;
            assertEquals(centerInFront && anyBehind, CrossPortalEntityRenderer.straddles(bounds, origin, normal));
        }
    }
}
