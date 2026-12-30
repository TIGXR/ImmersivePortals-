package qouteall.imm_ptl.core.compat.mixin.glass;

import com.llamalad7.mixinextras.injector.WrapWithCondition;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * G.L.A.S.S. 1.1.1 resubmits remote scene changes received from worker threads.
 * After stop, MinecraftServer.execute runs inline on the worker, so the callback
 * keeps submitting itself. No active scene can consume these late updates.
 */
@Pseudo
@Mixin(targets = "dev.imb11.sync.remote.RemoteSceneServerManager", remap = false)
public abstract class MixinRemoteSceneServerManager {
    @WrapWithCondition(
        method = {"onLightChanged", "onBlockChanged", "onBiomesChanged"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;execute(Ljava/lang/Runnable;)V"),
        require = 0
    )
    private static boolean ip_allowSceneUpdate(MinecraftServer server, Runnable task) {
        return !server.isStopped();
    }
}
