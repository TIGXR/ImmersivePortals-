package qouteall.imm_ptl.core.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SkyRenderer;
import org.jetbrains.annotations.Nullable;

/**
 * Vanilla's SkyRenderer does not draw into the frame graph's main target: every sky draw call (disc, sun, moon,
 * stars, sunrise, dark disc, end sky) uses the RenderTarget passed to its constructor, i.e. whatever
 * {@code GameRenderer.mainRenderTarget()} returned when {@code LevelRenderer.addSkyPass} first created it.
 * A renderer can switch targets when entering a dimension or reusing a pooled portal texture.
 * Rebind the sky when that renderer imports its main target, before building the sky pass.
 */
public final class SkyRendererTargets {
    private SkyRendererTargets() {
    }

    public static void sync(@Nullable LevelRenderer levelRenderer, @Nullable RenderTarget target) {
        if (levelRenderer == null || target == null) {
            return;
        }
        SkyRenderer skyRenderer = levelRenderer.skyRenderer();
        if (skyRenderer != null && skyRenderer.renderTarget != target) {
            skyRenderer.renderTarget = target;
        }
    }
}
