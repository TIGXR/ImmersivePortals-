package qouteall.imm_ptl.neoforge.compat.cable.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.neoforge.compat.cable.LevelFacades;

@Mixin(ClientLevel.class)
abstract class MixinClientLevel implements LevelFacades.Holder {
    @Unique private final LevelFacades ip_levelFacades = new LevelFacades();

    @Override
    public LevelFacades ip_facades() {
        return ip_levelFacades;
    }

    @Inject(method = "unload", at = @At("HEAD"))
    private void ip_unloadFacades(LevelChunk chunk, CallbackInfo ci) {
        // Portal watch removal uses a redirected forget-chunk packet and may not
        // fire a native ChunkWatchEvent.UnWatch for the remote player.
        ip_levelFacades.unload(chunk.getPos());
    }
}
