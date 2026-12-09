package qouteall.imm_ptl.core.render;

import com.mojang.serialization.Lifecycle;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import org.junit.jupiter.api.Test;
import qouteall.imm_ptl.core.portal.Portal;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression test for Minecraft 26.4 client startup crash:
 * {@code IllegalStateException: Adding duplicate value '...$$Lambda/...' to registry}
 * on {@code minecraft:entity_renderer}.
 */
class PortalEntityRendererProviderTest {

    private static final List<String> PORTAL_IDS = List.of(
        "portal",
        "nether_portal_new",
        "end_portal",
        "mirror",
        "breakable_mirror",
        "global_tracked_portal",
        "border_portal",
        "end_floor_portal",
        "general_breakable_portal"
    );

    @Test
    void createProviderAllocatesDistinctInstancesForMappedRegistry() {
        ResourceKey<Registry<EntityRendererProvider<?>>> registryKey =
            ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("minecraft", "entity_renderer"));
        MappedRegistry<EntityRendererProvider<?>> registry =
            new MappedRegistry<>(registryKey, Lifecycle.stable());
        IdentityHashMap<EntityRendererProvider<Portal>, Integer> seen = new IdentityHashMap<>();

        for (int i = 0; i < PORTAL_IDS.size(); i++) {
            EntityRendererProvider<Portal> provider = PortalEntityRenderer.createProvider();
            assertFalse(
                provider.getClass().getName().contains("$$Lambda"),
                "Provider must be an anonymous class allocation, not a cached non-capturing lambda"
            );
            seen.put(provider, i);
            Registry.register(
                registry,
                Identifier.fromNamespaceAndPath("immersive_portals", PORTAL_IDS.get(i)),
                provider
            );
        }

        assertEquals(PORTAL_IDS.size(), seen.size());
        assertEquals(PORTAL_IDS.size(), registry.size());
    }

    @Test
    void allThreeLoaderClientEntrypointsUseCreateProviderFactory() throws Exception {
        Path repoRoot = Path.of("").toAbsolutePath();
        if (!Files.exists(repoRoot.resolve("settings.gradle")) && repoRoot.getParent() != null) {
            repoRoot = repoRoot.getParent();
        }

        List<Path> clientEntrypoints = List.of(
            repoRoot.resolve("fabric/src/main/java/qouteall/imm_ptl/core/platform_specific/IPModEntryClient.java"),
            repoRoot.resolve("neoforge/src/main/java/qouteall/imm_ptl/neoforge/ImmersivePortalsNeoForgeClient.java"),
            repoRoot.resolve("forge/src/main/java/qouteall/imm_ptl/forge/ImmersivePortalsForgeClient.java")
        );

        for (Path file : clientEntrypoints) {
            assertTrue(Files.exists(file), "Missing client entrypoint: " + file);
            String source = Files.readString(file);
            assertFalse(
                source.contains("PortalEntityRenderer::new"),
                "Cached method reference PortalEntityRenderer::new must not be used in " + file
            );
            assertTrue(
                source.contains("PortalEntityRenderer.createProvider()"),
                "Expected PortalEntityRenderer.createProvider() in " + file
            );
        }
    }
}
