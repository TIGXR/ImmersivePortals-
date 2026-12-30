package qouteall.imm_ptl.core.render.context_management;

import org.junit.jupiter.api.Test;
import qouteall.imm_ptl.core.portal.PortalLike;

import java.lang.reflect.Proxy;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PortalSelfVisibilityTest {
    private static PortalLike portal(boolean renderPlayer) {
        return (PortalLike) Proxy.newProxyInstance(
            PortalLike.class.getClassLoader(), new Class<?>[]{PortalLike.class}, (proxy, method, args) -> {
                if (method.getName().equals("getDoRenderPlayer")) return renderPlayer;
                throw new AssertionError(method.getName());
            }
        );
    }

    @Test
    void mainViewAlwaysKeepsSelfAndPortalLayersCanOnlyRestrictVisibility() {
        PortalLike open = portal(true);
        PortalLike hidden = portal(false);
        assertFalse(PortalRendering.shouldHideLocalPlayer(false, List.of()));
        assertFalse(PortalRendering.shouldHideLocalPlayer(true, List.of()));
        assertFalse(PortalRendering.shouldHideLocalPlayer(true, List.of(open, open)));
        assertTrue(PortalRendering.shouldHideLocalPlayer(false, List.of(open)));
        assertTrue(PortalRendering.shouldHideLocalPlayer(true, List.of(hidden)));
        assertTrue(PortalRendering.shouldHideLocalPlayer(true, List.of(hidden, open)));
        assertTrue(PortalRendering.shouldHideLocalPlayer(true, List.of(open, hidden)));
    }

    private record Particle(boolean ip_isFromLocalPlayer) implements LocalPlayerParticles.Source {}

    @Test
    void particleSourceSurvivesExtractionAndResetsAfterNestedOrFailedTicks() {
        assertFalse(LocalPlayerParticles.isLocalSource());
        List<Object> particles = new java.util.ArrayList<>();
        LocalPlayerParticles.duringTick(true, () -> {
            particles.add(new Particle(LocalPlayerParticles.isLocalSource()));
            LocalPlayerParticles.duringTick(false, () -> particles.add(new Particle(LocalPlayerParticles.isLocalSource())));
            assertTrue(LocalPlayerParticles.isLocalSource());
        });
        assertFalse(LocalPlayerParticles.isLocalSource());
        assertFalse(LocalPlayerParticles.isNonLocal(particles.get(0)));
        assertTrue(LocalPlayerParticles.isNonLocal(particles.get(1)));
        assertTrue(LocalPlayerParticles.isNonLocal(new Object()));
        assertThrows(IllegalStateException.class, () -> LocalPlayerParticles.duringTick(true, () -> {
            throw new IllegalStateException();
        }));
        assertFalse(LocalPlayerParticles.isLocalSource());
    }
}
