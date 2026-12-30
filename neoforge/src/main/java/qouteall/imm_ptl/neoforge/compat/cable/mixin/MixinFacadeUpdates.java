package qouteall.imm_ptl.neoforge.compat.cable.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.neoforge.compat.cable.FacadeSync;

@Pseudo
@Mixin(targets = "com.portingdeadmods.cable_facades.utils.FacadeUtils", remap = false)
abstract class MixinFacadeUpdates {
    @WrapOperation(
        method = {
            "addFacade(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                + "Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/resources/Identifier;)V",
            "addDirectionalFacade(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                + "Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;"
                + "Lnet/minecraft/resources/Identifier;)V",
            "removeFacade", "removeDirectionalFacade"
        },
        at = @At(value = "INVOKE", target = FacadeSync.SEND),
        require = 4
    )
    private static void ip_sendFacadeChange(
        ServerLevel level, ChunkPos pos, CustomPacketPayload first, CustomPacketPayload[] extra,
        Operation<Void> original
    ) {
        original.call(level, pos, first, extra);
        FacadeSync.sendChanges(level, pos, first, extra);
    }
}
