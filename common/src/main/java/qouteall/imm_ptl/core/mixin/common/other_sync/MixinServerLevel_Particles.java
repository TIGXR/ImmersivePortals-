package qouteall.imm_ptl.core.mixin.common.other_sync;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlChunkTracking;

@Mixin(ServerLevel.class)
public class MixinServerLevel_Particles {
    // Only the final broadcast overload. Never forward a packet targeted at one player.
    @ModifyReturnValue(
        method = "sendParticles(Lnet/minecraft/core/particles/ParticleOptions;ZZDDDIDDDDDDLnet/minecraft/network/protocol/game/ClientboundLevelParticlesPacket$RandomizationType;)I",
        at = @At("RETURN")
    )
    private int ip_includePortalViewers(int count, @Local ClientboundLevelParticlesPacket packet) {
        return count + ImmPtlChunkTracking.sendParticlesToPortalViewers((ServerLevel) (Object) this, packet);
    }
}
