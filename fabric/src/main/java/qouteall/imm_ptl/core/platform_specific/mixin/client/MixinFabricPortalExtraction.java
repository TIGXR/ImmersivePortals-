package qouteall.imm_ptl.core.platform_specific.mixin.client;

import net.fabricmc.fabric.impl.client.rendering.LevelRendererExtensions;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;

/**
 * Fabric prepares only the player's extraction context in GameRenderer. Portal
 * views call the destination extractor directly. Its listeners (e.g. RebornCore)
 * need the active camera, level and tick delta before any outline event fires.
 */
@Mixin(LevelExtractor.class)
abstract class MixinFabricPortalExtraction {
    @Inject(method = "extract", at = @At("HEAD"))
    private void ip_preparePortalExtraction(
        DeltaTracker tracker, Camera camera, float partialTick, CallbackInfo ci
    ) {
        if (PortalRendering.isRendering() && this instanceof LevelRendererExtensions extensions) {
            extensions.fabric_prepareLevelExtractionContext(tracker);
        }
    }
}
