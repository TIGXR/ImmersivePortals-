package qouteall.imm_ptl.core.mixin.client.collisions;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.ducks.IEEntity;
import qouteall.imm_ptl.core.teleportation.ClientTeleportationManager;

@Mixin(LocalPlayer.class)
public class MixinLocalPlayer {
    // Keep input and sprint sync. Stop before vanilla advances its last-sent position,
    // so the next normal update uses the player's actual destination coordinates.
    @Inject(
        method = "sendPosition",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isControlledCamera()Z"),
        cancellable = true
    )
    private void ip_beforeSendPosition(CallbackInfo ci) {
        if (ClientTeleportationManager.hasPendingPortalCrossing((LocalPlayer) (Object) this)) {
            ci.cancel();
        }
    }

    // avoid beingpushed out of blocks by the blocks on the other facing of the portal
    @Inject(
        method = "Lnet/minecraft/client/player/LocalPlayer;suffocatesAt(Lnet/minecraft/core/BlockPos;)Z",
        at = @At("HEAD"),
        cancellable = true
    )
    private void onCannotFitAt(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (((IEEntity) this).ip_isRecentlyCollidingWithPortal()) {
            cir.setReturnValue(false);
            cir.cancel();
        }
    }
}
