package qouteall.imm_ptl.core.compat.mixin.iris;

import com.google.common.collect.Iterables;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.irisshaders.iris.shadows.ShadowRenderer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.compat.iris_portal_view.IrisViewPipelines;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;

/** Iris gathers shadow casters independently of vanilla entity extraction. */
@Mixin(value = ShadowRenderer.class, remap = false)
public class MixinIrisShadowRenderer {
    @Unique
    private static boolean ip_hidePlayerShadow() {
        return PortalRendering.shouldHideLocalPlayer() && IrisViewPipelines.current() != null;
    }

    @ModifyExpressionValue(
        method = "extractVisibleEntities",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;entitiesForRendering()Ljava/lang/Iterable;"),
        require = 0
    )
    private Iterable<Entity> ip_filterShadowCasters(Iterable<Entity> entities) {
        return ip_hidePlayerShadow() ? Iterables.filter(entities, entity -> !(entity instanceof LocalPlayer)) : entities;
    }

    // Packs can enable player shadows alone. Leave Iris's separate vehicle extraction intact.
    @WrapOperation(
        method = {"renderShadows", "renderShadowPass"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;isInvisible()Z"),
        require = 0
    )
    private boolean ip_hidePlayerOnlyShadow(Player player, Operation<Boolean> original) {
        return original.call(player) || (player instanceof LocalPlayer && ip_hidePlayerShadow());
    }
}
