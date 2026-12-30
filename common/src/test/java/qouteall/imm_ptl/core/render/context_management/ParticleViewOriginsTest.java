package qouteall.imm_ptl.core.render.context_management;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ParticleViewOriginsTest {
    private static ResourceKey<Level> dimension(String path) {
        return ResourceKey.create(Registries.DIMENSION, Identifier.fromNamespaceAndPath("test", path));
    }

    @Test
    void onlyNearbyParticlesInARenderedDimensionPassTheExtraDistanceCheck() {
        var views = new ParticleViewOrigins();
        var a = dimension("a");
        var b = dimension("b");
        views.add(a, new Vec3(10000, 64, 10));
        views.add(a, new Vec3(-10000, 64, 10));
        assertEquals(0, views.distanceSquared(a, -10000, 64, 10, 65536));
        assertEquals(1024, views.distanceSquared(a, 10000, 96, 10, 65536));
        assertEquals(65536, views.distanceSquared(a, 10000, 96.1, 10, 65536));
        assertEquals(65536, views.distanceSquared(b, 10000, 64, 10, 65536));
        assertEquals(9, views.distanceSquared(a, 10000, 64, 10, 9));
        views.clear();
        assertEquals(65536, views.distanceSquared(a, 10000, 64, 10, 65536));
    }

    @Test
    void cameraBudgetMatchesParticleExtractionAndResetsBetweenFrames() {
        var views = new ParticleViewOrigins();
        var dim = dimension("dim");
        for (int i = 0; i < ParticleViewOrigins.LIMIT; i++) {
            views.add(dim, new Vec3(0, 10, i));
        }
        views.add(dim, new Vec3(1000, 64, 0));
        assertEquals(65536, views.distanceSquared(dim, 1000, 64, 0, 65536));
        views.clear();
        views.add(dim, new Vec3(1000, 64, 0));
        assertEquals(0, views.distanceSquared(dim, 1000, 64, 0, 65536));
    }
}
