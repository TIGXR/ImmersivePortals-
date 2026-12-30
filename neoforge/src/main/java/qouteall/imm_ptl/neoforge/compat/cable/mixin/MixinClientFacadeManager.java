package qouteall.imm_ptl.neoforge.compat.cable.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.neoforge.compat.cable.LevelFacades;

import java.util.Map;

@Pseudo
@Mixin(targets = "com.portingdeadmods.cable_facades.utils.ClientFacadeManager", remap = false)
abstract class MixinClientFacadeManager {
    @ModifyExpressionValue(method = "*", at = @At(
        value = "FIELD", opcode = Opcodes.GETSTATIC,
        target = "Lcom/portingdeadmods/cable_facades/utils/ClientFacadeManager;FACADED_BLOCKS:Ljava/util/Map;"
    ))
    private static Map<?, ?> ip_levelBlocks(Map<?, ?> original) {
        LevelFacades level = LevelFacades.current();
        return level == null ? original : level.blocks;
    }

    @ModifyExpressionValue(method = "*", at = @At(
        value = "FIELD", opcode = Opcodes.GETSTATIC,
        target = "Lcom/portingdeadmods/cable_facades/utils/ClientFacadeManager;LOADED_BLOCKS:Ljava/util/Map;"
    ))
    private static Map<?, ?> ip_loadedFacades(Map<?, ?> original) {
        LevelFacades level = LevelFacades.current();
        return level == null ? original : level.loaded;
    }

    @Inject(method = "trackPos", at = @At("HEAD"), cancellable = true)
    private static void ip_trackBlock(BlockPos pos, CallbackInfo ci) {
        LevelFacades level = LevelFacades.current();
        if (level != null) {
            // 2.1.4 indexes incremental changes with block X/Z instead of chunk X/Z.
            level.track(pos);
            ci.cancel();
        }
    }
}
