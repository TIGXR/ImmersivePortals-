package qouteall.imm_ptl.core.mixin.client.particle;

import net.minecraft.client.particle.SingleQuadParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import qouteall.imm_ptl.core.render.context_management.LocalPlayerParticles;

@Mixin(SingleQuadParticle.class)
public class MixinSingleQuadParticle implements LocalPlayerParticles.Source {
    @Unique private final boolean ip_localSource = LocalPlayerParticles.isLocalSource();

    @Override
    public boolean ip_isFromLocalPlayer() {
        return ip_localSource;
    }
}
