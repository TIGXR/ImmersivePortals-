package qouteall.imm_ptl.core.mixin.client.render;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.ducks.IEEntityRenderState;
import qouteall.imm_ptl.core.ducks.IEEntityShadow;

@Mixin(EntityRenderer.class)
abstract class MixinEntityRenderer_CrossPortal implements IEEntityShadow {
    @Invoker("extractShadow")
    @Override
    public abstract void ip_extractShadow(EntityRenderState state, Minecraft minecraft, Level level);

    @ModifyExpressionValue(
        method = "extractShadow",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;"
            + "getShadowRadius(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;)F")
    )
    private float ip_scaleProjectedShadow(float radius, @Local(argsOnly = true) EntityRenderState state) {
        IEEntityRenderState access = (IEEntityRenderState) state;
        return access.ip_hasCrossPortalTransform() ? radius * access.ip_getCrossPortalScale() : radius;
    }
}
