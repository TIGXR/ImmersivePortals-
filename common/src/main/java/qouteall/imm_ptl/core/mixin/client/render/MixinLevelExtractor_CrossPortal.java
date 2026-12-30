package qouteall.imm_ptl.core.mixin.client.render;

import com.google.common.collect.Iterables;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.block_manipulation.BlockManipulationClient;
import qouteall.imm_ptl.core.render.CrossPortalEntityRenderer;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;
import qouteall.imm_ptl.core.render.portalview.PortalTerrain;
import qouteall.imm_ptl.core.render.portalview.PortalViewRenderer;

@Mixin(LevelExtractor.class)
public class MixinLevelExtractor_CrossPortal implements qouteall.imm_ptl.core.ducks.IELevelExtractorPortal {
    @Shadow
    private @Nullable ClientLevel level;

    @Shadow
    @Final
    private LevelRenderer levelRenderer;

    @Shadow
    private double prevCamRotX;

    @Shadow
    private @Nullable SectionUpdateTracker sectionUpdateTracker;

    @Override
    public void ip_invalidateFrustumCache() {
        this.prevCamRotX = Double.MIN_VALUE;
    }

    @Inject(method = "setSectionDirty(IIIZ)V", at = @At("TAIL"))
    private void ip_dirtyPortalTerrain(int x, int y, int z, boolean fromPlayer, CallbackInfo ci) {
        PortalTerrain.dirty((LevelExtractor) (Object) this, x, y, z, fromPlayer);
    }

    @Override
    public void ip_markPortalSectionDirty(int x, int y, int z, boolean fromPlayer) {
        if (sectionUpdateTracker != null) sectionUpdateTracker.setDirty(x, y, z, fromPlayer);
    }

    @Inject(method = "allChanged", at = @At("TAIL"))
    private void ip_resetPortalTerrain(CallbackInfo ci) {
        PortalTerrain.invalidate((LevelExtractor) (Object) this);
    }

    @Inject(method = "extract", at = @At("TAIL"))
    private void ip_preparePortalExits(DeltaTracker tracker, Camera camera, float partialTick, CallbackInfo ci) {
        if (sectionUpdateTracker != null && !PortalViewRenderer.isRenderingViews()) {
            PortalViewRenderer.preparePortalExits(levelRenderer, sectionUpdateTracker, camera.position());
        }
    }

    @ModifyExpressionValue(
        method = "extractVisibleEntities",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;entitiesForRendering()Ljava/lang/Iterable;")
    )
    private Iterable<Entity> ip_filterLocalPlayer(Iterable<Entity> entities) {
        return PortalRendering.shouldHideLocalPlayer()
            ? Iterables.filter(entities, entity -> !(entity instanceof LocalPlayer))
            : entities;
    }

    // Vanilla's first-person check refers to the real eye, even when this view has a different origin.
    @ModifyExpressionValue(
        method = "extractVisibleEntities",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;isDetached()Z")
    )
    private boolean ip_allowBodyInPortal(
        boolean detached, Camera camera, Frustum frustum, DeltaTracker deltaTracker, LevelRenderState output
    ) {
        return detached || CrossPortalEntityRenderer.canShowFirstPersonBody(camera, deltaTracker);
    }

    @ModifyExpressionValue(
        method = "extractBlockOutline",
        at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;hitResult:Lnet/minecraft/world/phys/HitResult;")
    )
    private HitResult ip_selectPortalBlock(HitResult original) {
        return BlockManipulationClient.outlineForView(original);
    }

    // every view (main view, portal views, nested views) extracts its level's entities here: add the projections of
    // entities that are partly through a portal leading into this level
    @Inject(method = "extractVisibleEntities", at = @At("TAIL"), require = 0)
    private void ip_onExtractVisibleEntitiesEnd(
        Camera camera, Frustum frustum, DeltaTracker deltaTracker, LevelRenderState output, CallbackInfo ci
    ) {
        if (level == null) {
            return;
        }
        CrossPortalEntityRenderer.extractProjections(
            level, camera, frustum, deltaTracker, levelRenderer.entityRenderDispatcher(), output
        );
    }
}
