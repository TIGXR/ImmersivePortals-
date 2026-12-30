package qouteall.imm_ptl.neoforge.compat.cable.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import qouteall.imm_ptl.neoforge.compat.cable.LevelFacades;

@Mixin(RenderSectionRegion.class)
abstract class MixinRenderSectionRegion implements LevelFacades.Holder {
    @Shadow @Final private ClientLevel level;

    @Override
    public LevelFacades ip_facades() {
        return ((LevelFacades.Holder) level).ip_facades();
    }
}
