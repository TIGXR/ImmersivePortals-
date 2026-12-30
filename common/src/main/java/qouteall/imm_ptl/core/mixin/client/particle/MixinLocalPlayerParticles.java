package qouteall.imm_ptl.core.mixin.client.particle;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import qouteall.imm_ptl.core.render.context_management.LocalPlayerParticles;

@Mixin(LocalPlayer.class)
public class MixinLocalPlayerParticles {
    @WrapMethod(method = "tick")
    private void ip_trackPlayerParticles(Operation<Void> original) {
        LocalPlayerParticles.duringTick(true, () -> original.call());
    }
}
