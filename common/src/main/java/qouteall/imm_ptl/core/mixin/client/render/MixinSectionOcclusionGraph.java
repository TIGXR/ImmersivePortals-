package qouteall.imm_ptl.core.mixin.client.render;

import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import qouteall.imm_ptl.core.render.portalview.PortalViewRenderer;

@Mixin(SectionOcclusionGraph.class)
public abstract class MixinSectionOcclusionGraph {
    // The worker may still be reading the main camera when the next portal
    // extraction overwrites the shared LevelRenderState, even across dimensions.
    @ModifyArg(
        method = "update",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/SectionOcclusionGraph;scheduleFullUpdate(Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V"
        ),
        index = 0
    )
    private CameraRenderState ip_snapshotOcclusionCamera(CameraRenderState camera) {
        CameraRenderState snapshot = new CameraRenderState();
        PortalViewRenderer.VrCameraPolicy.copyCameraRenderState(camera, snapshot);
        return snapshot;
    }
}
