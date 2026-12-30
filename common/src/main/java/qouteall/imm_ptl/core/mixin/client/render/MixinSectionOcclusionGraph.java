package qouteall.imm_ptl.core.mixin.client.render;

import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import qouteall.imm_ptl.core.render.portalview.PortalTerrain;

@Mixin(SectionOcclusionGraph.class)
public abstract class MixinSectionOcclusionGraph {
    // Vanilla queues the shared Camera. A portal override can change its block
    // position before the worker initializes the queue, leaving the graph empty.
    @ModifyArg(
        method = "update",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/SectionOcclusionGraph;scheduleFullUpdate(ZLnet/minecraft/client/Camera;Lnet/minecraft/world/phys/Vec3;Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;)V"
        ),
        index = 1
    )
    private Camera ip_snapshotOcclusionCamera(Camera camera) {
        return PortalTerrain.snapshotForOcclusion(camera);
    }
}
