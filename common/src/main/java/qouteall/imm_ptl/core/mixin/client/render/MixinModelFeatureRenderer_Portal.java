package qouteall.imm_ptl.core.mixin.client.render;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import qouteall.imm_ptl.core.ducks.IEEntityRenderState;
import qouteall.imm_ptl.core.render.ModelClipPlane;

@Mixin(ModelFeatureRenderer.class)
abstract class MixinModelFeatureRenderer_Portal {
    @ModifyArg(
        method = "prepareModel",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/model/Model;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;"
                + "Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V"
        ),
        index = 1
    )
    private VertexConsumer ip_clipCrossingModel(
        VertexConsumer original, @Local(argsOnly = true) ModelFeatureRenderer.Submit<?> submit
    ) {
        if (submit.state() instanceof IEEntityRenderState state) {
            ModelClipPlane plane = state.ip_getModelClip();
            if (plane != null && submit.renderType().primitiveTopology() == PrimitiveTopology.QUADS) {
                return plane.clip(original);
            }
        }
        return original;
    }
}
