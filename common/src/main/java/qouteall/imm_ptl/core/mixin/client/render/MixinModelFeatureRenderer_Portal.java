package qouteall.imm_ptl.core.mixin.client.render;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import qouteall.imm_ptl.core.ducks.IEEntityRenderState;
import qouteall.imm_ptl.core.render.ModelClipPlane;

@Mixin(ModelFeatureRenderer.class)
abstract class MixinModelFeatureRenderer_Portal {
    @ModifyArg(
        method = "renderModel",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/model/Model;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;"
                + "Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V"
        ),
        index = 1
    )
    private VertexConsumer ip_clipCrossingModel(
        VertexConsumer original, @Local(argsOnly = true) SubmitNodeStorage.ModelSubmit<?> submit,
        @Local(argsOnly = true) RenderType renderType
    ) {
        if (submit.state() instanceof IEEntityRenderState state) {
            ModelClipPlane plane = state.ip_getModelClip();
            if (plane != null && renderType.mode() == VertexFormat.Mode.QUADS) {
                return plane.clip(original);
            }
        }
        return original;
    }
}
