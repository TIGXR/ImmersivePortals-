package qouteall.imm_ptl.neoforge.compat.cable.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.neoforge.compat.cable.LevelFacades;

@Pseudo
@Mixin(targets = "com.portingdeadmods.cable_facades.utils.FacadeUtils", remap = false)
abstract class MixinClientFacadeLookup {
    @Inject(method = "getFacadeData", cancellable = true, at = @At(
        value = "INVOKE",
        target = "Lcom/portingdeadmods/cable_facades/utils/ClientFacadeManager;"
            + "get(Lnet/minecraft/core/BlockPos;)Lcom/portingdeadmods/cable_facades/data/FacadeData;"
    ))
    private static void ip_lookupFacade(BlockGetter world, BlockPos pos, CallbackInfoReturnable<Object> cir) {
        // Explicit level queries (including lighting and section compilation) take
        // precedence over the camera. The server's saved data branch is untouched.
        if (world instanceof LevelChunk chunk) world = chunk.getLevel();
        if (world instanceof LevelFacades.Holder holder) {
            LevelFacades level = holder.ip_facades();
            if (level != null) cir.setReturnValue(level.blocks.get(pos));
        }
    }
}
