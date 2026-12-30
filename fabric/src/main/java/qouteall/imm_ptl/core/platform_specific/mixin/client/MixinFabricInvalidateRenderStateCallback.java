package qouteall.imm_ptl.core.platform_specific.mixin.client;

import net.fabricmc.fabric.api.client.rendering.v1.InvalidateRenderStateCallback;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.ClientWorldLoader;

@Pseudo
@Mixin(value = InvalidateRenderStateCallback.class, remap = false)
public interface MixinFabricInvalidateRenderStateCallback {
    // Only the original array-backed event has this dispatcher. Recent Fabric API
    // versions (also bundled by Distant Horizons) use EventFactory.create instead.
    // Never make loading the client depend on a synthetic lambda being present.
    @Inject(
        method = "lambda$static$1([Lnet/fabricmc/fabric/api/client/rendering/v1/InvalidateRenderStateCallback;)V",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private static void onInvokeEvent(InvalidateRenderStateCallback[] event, CallbackInfo ci) {
        if (ClientWorldLoader.getIsCreatingClientWorld()) {
            ci.cancel();
        }
    }
}
