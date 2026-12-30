package qouteall.imm_ptl.core.mixin.client.render;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.ducks.IEEntityRenderState;
import qouteall.imm_ptl.core.render.CrossPortalEntityRenderer;
import qouteall.imm_ptl.core.render.CrossingShadow;
import qouteall.imm_ptl.core.render.ModelClipPlane;

import java.util.List;

@Mixin(EntityRenderDispatcher.class)
public class MixinEntityRenderDispatcher_CrossPortal {
    @Inject(method = "extractEntity", at = @At("RETURN"))
    private void ip_clipSourceModel(Entity entity, float partialTick, CallbackInfoReturnable<EntityRenderState> cir) {
        CrossPortalEntityRenderer.markCrossingModel(entity, partialTick, cir.getReturnValue());
    }

    @Inject(method = "submit", at = @At("HEAD"))
    private void ip_prepareModelPlane(
        EntityRenderState state, CameraRenderState camera, double x, double y, double z,
        PoseStack poses, SubmitNodeCollector collector, CallbackInfo ci
    ) {
        IEEntityRenderState access = (IEEntityRenderState) state;
        ModelClipPlane clip = access.ip_getModelClip();
        if (clip == null) return;
        clip.prepare(poses.last(), camera.pos);
        if (access.ip_hasCrossPortalTransform() && !state.shadowPieces.isEmpty()) {
            clip.prepareShadow(poses.last(), x, y, z);
        }
    }

    @ModifyArg(
        method = "submit",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;"
            + "submitShadow(Lcom/mojang/blaze3d/vertex/PoseStack;FLjava/util/List;)V"),
        index = 0
    )
    private PoseStack ip_shadowPose(PoseStack pose, @Local(argsOnly = true) EntityRenderState state) {
        ModelClipPlane clip = ((IEEntityRenderState) state).ip_getModelClip();
        return clip == null ? pose : clip.shadowPose(pose);
    }

    @ModifyArg(
        method = "submit",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;"
            + "submitShadow(Lcom/mojang/blaze3d/vertex/PoseStack;FLjava/util/List;)V"),
        index = 2
    )
    private List<EntityRenderState.ShadowPiece> ip_clipShadow(
        List<EntityRenderState.ShadowPiece> pieces, @Local(argsOnly = true) EntityRenderState state
    ) {
        ModelClipPlane clip = ((IEEntityRenderState) state).ip_getModelClip();
        return clip == null ? pieces : new CrossingShadow(pieces, clip);
    }

    // right after the pose is moved to the entity anchor: rotation/scale of cross-portal projections
    @Inject(
        method = "submit",
        at = @At(
            value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(DDD)V",
            ordinal = 0,
            shift = At.Shift.AFTER
        ),
        require = 0
    )
    private void ip_onSubmitAfterTranslate(
        EntityRenderState renderState, CameraRenderState camera,
        double x, double y, double z, PoseStack poseStack, SubmitNodeCollector submitNodeCollector,
        CallbackInfo ci
    ) {
        CrossPortalEntityRenderer.applyProjectionTransform(renderState, poseStack);
    }
}
