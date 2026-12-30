package qouteall.imm_ptl.core.mixin.client.render;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.feature.ShadowFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import qouteall.imm_ptl.core.render.CrossingShadow;

@Mixin(ShadowFeatureRenderer.class)
abstract class MixinShadowFeatureRenderer_Portal {
    @ModifyVariable(method = "prepare", at = @At("HEAD"), argsOnly = true)
    private VertexConsumer ip_clipShadow(
        VertexConsumer original, @Local(argsOnly = true) ShadowFeatureRenderer.Submit shadow
    ) {
        return shadow.pieces() instanceof CrossingShadow crossing ? crossing.clip(original) : original;
    }
}
