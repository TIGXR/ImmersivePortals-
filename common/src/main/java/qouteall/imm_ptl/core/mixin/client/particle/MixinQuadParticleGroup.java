package qouteall.imm_ptl.core.mixin.client.particle;

import com.google.common.collect.Iterators;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.particle.QuadParticleGroup;
import net.minecraft.client.particle.SingleQuadParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.render.context_management.LocalPlayerParticles;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;

import java.util.Iterator;

@Mixin(QuadParticleGroup.class)
public class MixinQuadParticleGroup {
    @ModifyExpressionValue(
        method = "extractRenderState",
        at = @At(value = "INVOKE", target = "Ljava/util/Queue;iterator()Ljava/util/Iterator;")
    )
    private Iterator<SingleQuadParticle> ip_filterPersonalParticles(Iterator<SingleQuadParticle> particles) {
        return PortalRendering.shouldHideLocalPlayer()
            ? Iterators.filter(particles, LocalPlayerParticles::isNonLocal)
            : particles;
    }
}
