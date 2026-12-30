package qouteall.imm_ptl.core.mixin.client.render;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.ShadowFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import qouteall.imm_ptl.core.render.CrossingShadow;

@Mixin(ShadowFeatureRenderer.class)
abstract class MixinShadowFeatureRenderer_Portal {
    @ModifyArg(
        method = "renderTranslucent",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/feature/ShadowFeatureRenderer;"
                + "shadowVertex(Lorg/joml/Matrix4fc;Lcom/mojang/blaze3d/vertex/VertexConsumer;IFFFFF)V"
        ),
        index = 1,
        require = 4
    )
    private VertexConsumer ip_clipShadow(VertexConsumer original, @Local SubmitNodeStorage.ShadowSubmit shadow) {
        return shadow.pieces() instanceof CrossingShadow crossing ? crossing.clip(original) : original;
    }
}
