package qouteall.imm_ptl.core.mixin.client.particle;

import net.minecraft.client.particle.ItemPickupParticle;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import qouteall.imm_ptl.core.render.context_management.LocalPlayerParticles;

@Mixin(ItemPickupParticle.class)
public class MixinItemPickupParticle implements LocalPlayerParticles.Source {
    @Shadow @Final private Entity target;

    @Override
    public boolean ip_isFromLocalPlayer() {
        return target instanceof LocalPlayer;
    }
}
