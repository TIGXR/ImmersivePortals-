package qouteall.imm_ptl.core.mixin.client.particle;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.particle.TrackingEmitter;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import qouteall.imm_ptl.core.render.context_management.LocalPlayerParticles;

@Mixin(TrackingEmitter.class)
public class MixinTrackingEmitter {
    @Shadow @Final private Entity entity;

    @WrapMethod(method = "tick")
    private void ip_trackEmitterParticles(Operation<Void> original) {
        LocalPlayerParticles.duringTick(entity instanceof LocalPlayer, () -> original.call());
    }
}
