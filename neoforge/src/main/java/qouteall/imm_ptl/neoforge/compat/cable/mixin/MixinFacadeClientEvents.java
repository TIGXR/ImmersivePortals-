package qouteall.imm_ptl.neoforge.compat.cable.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.neoforge.compat.cable.LevelFacades;

@Pseudo
@Mixin(targets = "com.portingdeadmods.cable_facades.events.GameClientEvents", remap = false)
abstract class MixinFacadeClientEvents {
    @WrapMethod(method = "geometryEvent")
    private static void ip_levelGeometry(AddSectionGeometryEvent event, Operation<Void> original) {
        if (event.getLevel() instanceof LevelFacades.Holder holder) {
            holder.ip_facades().withContext(() -> original.call(event));
        }
        else {
            original.call(event);
        }
    }

    @Inject(method = "onDimensionChange", at = @At("HEAD"), cancellable = true)
    private static void ip_keepLiveDimensions(CallbackInfo ci) {
        // In 2.1.4 the Clone handler clears all facades. The data now belongs to
        // the level and goes away on chunk unload or disposal of the level.
        ci.cancel();
    }
}
