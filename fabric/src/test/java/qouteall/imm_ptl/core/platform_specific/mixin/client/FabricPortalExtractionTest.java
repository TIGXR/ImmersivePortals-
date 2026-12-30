package qouteall.imm_ptl.core.platform_specific.mixin.client;

import com.google.gson.JsonParser;
import net.fabricmc.fabric.impl.client.rendering.LevelRendererExtensions;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class FabricPortalExtractionTest {
    private static final class Extractor extends MixinFabricPortalExtraction implements LevelRendererExtensions {
        private int calls;
        private DeltaTracker lastTracker;

        @Override
        public void fabric_prepareLevelExtractionContext(DeltaTracker tracker) {
            calls++;
            lastTracker = tracker;
        }
    }

    @Test
    void preparesTheDestinationContextBeforeOutlineListenersOnlyInPortalViews() throws Exception {
        assertRegistered(MixinFabricPortalExtraction.class);
        var target = LevelExtractor.class.getDeclaredMethod("extract", DeltaTracker.class, Camera.class, float.class);
        var hook = MixinFabricPortalExtraction.class.getDeclaredMethod(
            "ip_preparePortalExtraction", DeltaTracker.class, Camera.class, float.class, CallbackInfo.class
        );
        var inject = hook.getAnnotation(Inject.class);
        assertArrayEquals(new String[]{target.getName()}, inject.method());
        assertEquals("HEAD", inject.at()[0].value());
        hook.setAccessible(true);

        // Exercise the actual handler without creating a Minecraft client or a GPU renderer.
        var extractor = new Extractor();
        var rendering = PortalRendering.class.getDeclaredField("isRenderingCache");
        rendering.setAccessible(true);
        boolean previous = rendering.getBoolean(null);
        try {
            rendering.setBoolean(null, false);
            hook.invoke(extractor, DeltaTracker.ZERO, null, 0f, null);
            assertEquals(0, extractor.calls);
            rendering.setBoolean(null, true);
            hook.invoke(extractor, DeltaTracker.ONE, null, 1f, null);
            assertEquals(1, extractor.calls);
            assertSame(DeltaTracker.ONE, extractor.lastTracker);
            hook.invoke(extractor, DeltaTracker.ZERO, null, 0f, null);
            assertEquals(2, extractor.calls);
            assertSame(DeltaTracker.ZERO, extractor.lastTracker);
        }
        finally {
            rendering.setBoolean(null, previous);
        }
    }

    @Test
    void canStartWithFabricApiWithoutTheSyntheticInvalidateDispatcher() throws Exception {
        assertRegistered(MixinFabricInvalidateRenderStateCallback.class);
        var hook = MixinFabricInvalidateRenderStateCallback.class.getDeclaredMethod(
            "onInvokeEvent", net.fabricmc.fabric.api.client.rendering.v1.InvalidateRenderStateCallback[].class,
            CallbackInfo.class
        );
        assertEquals(0, hook.getAnnotation(Inject.class).require());
    }

    private static void assertRegistered(Class<?> mixin) throws IOException {
        try (var input = FabricPortalExtractionTest.class.getResourceAsStream("/imm_ptl_fabric.mixins.json")) {
            assertNotNull(input);
            var config = JsonParser.parseString(new String(input.readAllBytes(), StandardCharsets.UTF_8))
                .getAsJsonObject();
            String prefix = config.get("package").getAsString() + ".";
            assertTrue(config.getAsJsonArray("client").asList().stream()
                .anyMatch(entry -> mixin.getName().equals(prefix + entry.getAsString())));
        }
    }
}
