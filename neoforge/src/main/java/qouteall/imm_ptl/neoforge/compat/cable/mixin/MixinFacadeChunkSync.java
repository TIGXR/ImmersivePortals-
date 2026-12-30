package qouteall.imm_ptl.neoforge.compat.cable.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.neoforge.compat.cable.FacadeSync;

@Pseudo
@Mixin(targets = "com.portingdeadmods.cable_facades.events.server.ServerInGameEvents", remap = false)
abstract class MixinFacadeChunkSync {
    @WrapOperation(method = "loadChunk", at = @At(value = "INVOKE", target = FacadeSync.SEND))
    private static void ip_sendWatchedFacades(
        ServerLevel level, ChunkPos pos, CustomPacketPayload first, CustomPacketPayload[] extra,
        Operation<Void> original, @Local(argsOnly = true) ChunkWatchEvent.Sent event
    ) {
        // A Sent event identifies the one recipient of this snapshot. The native
        // chunk map cannot find a player looking in from a different dimension.
        if (event.getPlayer().level() != level && level.getServer().isSameThread()) {
            FacadeSync.send(level, event.getPlayer(), first, extra);
        }
        else {
            original.call(level, pos, first, extra);
        }
    }
}
