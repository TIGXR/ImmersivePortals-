package qouteall.imm_ptl.core.mixin.client.render;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.CrossFrameResourcePool;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.Lightmap;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.phys.HitResult;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.block_manipulation.BlockManipulationClient;
import qouteall.imm_ptl.core.ducks.IEGameRendererPortal;
import qouteall.imm_ptl.core.render.portalview.PortalViewRenderer;

@Mixin(GameRenderer.class)
public abstract class MixinGameRenderer_Portal implements IEGameRendererPortal {
    @Shadow
    @Final
    private FogRenderer fogRenderer;
    
    @Shadow
    @Final
    private CrossFrameResourcePool resourcePool;
    
    @Shadow
    @Final
    private Minecraft minecraft;
    
    @Shadow
    @Final
    private Lightmap lightmap;
    
    @Shadow
    @Final
    private LightmapRenderStateExtractor lightmapRenderStateExtractor;
    
    @Shadow
    public abstract net.minecraft.client.renderer.state.GameRenderState gameRenderState();
    
    @Shadow
    @Final
    private net.minecraft.client.renderer.GlobalSettingsUniform globalSettingsUniform;
    
    @Unique
    private final ProjectionMatrixBuffer[] ip_portalProjectionBuffers = new ProjectionMatrixBuffer[2];
    
    @Shadow
    @Final
    private net.minecraft.client.Camera mainCamera;

    @Shadow
    private void bobHurt(
        net.minecraft.client.renderer.state.level.CameraRenderState cameraState, com.mojang.blaze3d.vertex.PoseStack poseStack
    ) {
    }

    @Shadow
    private void bobView(
        net.minecraft.client.renderer.state.level.CameraRenderState cameraState, com.mojang.blaze3d.vertex.PoseStack poseStack
    ) {
    }

    @Override
    public Matrix4f ip_applyScreenEffects(
        Matrix4f projection, net.minecraft.client.renderer.state.level.CameraRenderState cameraState, float worldPartialTicks
    ) {
        // same as the start of GameRenderer.renderLevel
        net.minecraft.client.renderer.state.OptionsRenderState options = gameRenderState().optionsRenderState;
        Matrix4f result = new Matrix4f(projection);

        com.mojang.blaze3d.vertex.PoseStack bobStack = new com.mojang.blaze3d.vertex.PoseStack();
        bobHurt(cameraState, bobStack);
        if (options.bobView) {
            bobView(cameraState, bobStack);
        }
        result.mul(bobStack.last().pose());

        net.minecraft.client.player.LocalPlayer player = minecraft.player;
        if (player != null) {
            float screenEffectScale = options.screenEffectScale;
            float portalIntensity = net.minecraft.util.Mth.lerp(
                worldPartialTicks, player.oPortalEffectIntensity, player.portalEffectIntensity
            );
            float nauseaIntensity = player.getEffectBlendFactor(
                net.minecraft.world.effect.MobEffects.NAUSEA, worldPartialTicks
            );
            float spinningEffectIntensity = Math.max(portalIntensity, nauseaIntensity) * (screenEffectScale * screenEffectScale);
            if (spinningEffectIntensity > 0.0F) {
                float skew = 5.0F / (spinningEffectIntensity * spinningEffectIntensity + 5.0F) - spinningEffectIntensity * 0.04F;
                skew *= skew;
                org.joml.Vector3f axis = new org.joml.Vector3f(0.0F, net.minecraft.util.Mth.SQRT_OF_TWO / 2.0F, net.minecraft.util.Mth.SQRT_OF_TWO / 2.0F);
                float angle = player.getSpinningEffectAngle(worldPartialTicks) * (float) (Math.PI / 180.0);
                result.rotate(angle, axis);
                result.scale(1.0F / skew, 1.0F, 1.0F);
                result.rotate(-angle, axis);
            }
        }
        return result;
    }

    // Teleportation must be checked every FRAME, before the camera is updated for the frame. Checking only once per
    // tick lets the interpolated camera sit past the portal plane (still in the old dimension) for several frames,
    // which shows as a culled window and a wobble when standing on the portal plane.
    // Also runs the per-frame work of the upstream GameRenderer.render HEAD hook that had no caller since the 26.x render
    // split (restored as in the 26.3 port by CaseBacon): one-shot render tasks, the stable timer, per-frame portal animation
    // (must run before the teleport check) and PRE_GAME_RENDER_EVENT.
    @Inject(method = "update", at = @At("HEAD"))
    private void ip_teleportBeforeCameraUpdate(DeltaTracker deltaTracker, CallbackInfo ci) {
        if (qouteall.imm_ptl.core.compat.vivecraft.VivecraftCompat.isEyePass()) return;
        qouteall.imm_ptl.core.IPGlobal.PRE_TOTAL_RENDER_TASK_LIST.processTasks();
        if (minecraft.isGameLoadFinished() && minecraft.level != null && minecraft.player != null) {
            float partialTick = mainCamera.getCameraEntityPartialTicks(deltaTracker);
            qouteall.imm_ptl.core.render.context_management.RenderStates.setPartialTick(partialTick);
            qouteall.imm_ptl.core.portal.animation.StableClientTimer.update(
                minecraft.level.getGameTime(), deltaTracker.getGameTimeDeltaPartialTick(true)
            );
            qouteall.imm_ptl.core.portal.animation.ClientPortalAnimationManagement.update();
            qouteall.imm_ptl.core.teleportation.ClientTeleportationManager.manageTeleportation(false);
            qouteall.imm_ptl.core.IPGlobal.PRE_GAME_RENDER_EVENT.invoker().run();
        }
    }

    // vanilla only resizes the player's level renderer (entity outline target, occlusion graph); also resize the level
    // renderers of the other dimensions (from the 26.3 port by CaseBacon)
    @Inject(method = "resize(II)V", at = @At("RETURN"))
    private void ip_resizeOtherLevelRenderers(int width, int height, CallbackInfo ci) {
        if (!qouteall.imm_ptl.core.ClientWorldLoader.getIsInitialized()) {
            return;
        }
        for (net.minecraft.client.renderer.LevelRenderer levelRenderer :
            qouteall.imm_ptl.core.ClientWorldLoader.WORLD_RENDERER_MAP.values()) {
            if (levelRenderer != minecraft.levelRenderer) {
                levelRenderer.resize(width, height);
            }
        }
    }

    // the destinations of portals are rendered immediately after extractCamera(...) (so both vanilla and
    // VR eye passes have fresh CameraRenderState pos, viewRotationMatrix, projectionMatrix, and fog)
    // and before the main level is extracted, as every extraction overwrites the shared level render state
    @Inject(
        method = "extract",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;extractCamera(Lnet/minecraft/client/DeltaTracker;F)V",
            shift = At.Shift.AFTER
        )
    )
    private void ip_onBeforeExtract(DeltaTracker deltaTracker, boolean advanceGameTime, CallbackInfo ci) {
        if (minecraft.isGameLoadFinished() && advanceGameTime && minecraft.level != null) {
            PortalViewRenderer.onBeforeExtract((GameRenderer) (Object) this, deltaTracker);
            // Portal views can drain the gizmo collector. Submit only for the main level, with this frame's time.
            if (minecraft.player != null) {
                qouteall.imm_ptl.peripheral.wand.PortalWandClient.renderMarkingGizmos(mainCamera);
            }
        }
    }

    @Inject(method = "close", at = @At("TAIL"))
    private void ip_closePortalProjectionBuffers(CallbackInfo ci) {
        for (int i = 0; i < ip_portalProjectionBuffers.length; i++) {
            if (ip_portalProjectionBuffers[i] != null) {
                ip_portalProjectionBuffers[i].close();
                ip_portalProjectionBuffers[i] = null;
            }
        }
    }

    // Around the main LevelRenderer.render (anchored on the profiler section before render and on render3dHud right
    // after it, not on the render call itself which Iris wraps with a WrapOperation): with a shader pack Iris' final
    // pass overwrites the main target at the end of LevelRenderer.render, so the portal panes are drawn after it.
    // require = 0: if missing, the panes stay in the level's frame graph (PortalViewRenderer.shouldAddViewPass).
    @Inject(
        method = "renderLevel",
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=level"),
        require = 0
    )
    private void ip_beforeMainLevelRender(CallbackInfo ci) {
        PortalViewRenderer.onBeforeMainLevelRender();
    }

    @Inject(
        method = "renderLevel",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;render3dHud(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lnet/minecraft/client/renderer/state/OptionsRenderState;Z)V"
        ),
        require = 0
    )
    private void ip_afterMainLevelRender(CallbackInfo ci) {
        PortalViewRenderer.onAfterMainLevelRender((GameRenderer) (Object) this);
    }

    // make the level renderer draw into the offscreen target when rendering a portal destination
    @Inject(method = "mainRenderTarget", at = @At("HEAD"), cancellable = true)
    private void ip_overrideMainRenderTarget(CallbackInfoReturnable<RenderTarget> cir) {
        RenderTarget override = PortalViewRenderer.getActiveTargetOverride();
        RenderTarget target = override != null ? override : mainRenderTarget;
        // SkyRenderer draws into the RenderTarget it captured when it was created (not the frame graph's target).
        // LevelRenderer.render asks for mainRenderTarget() first, so keep the current renderer's sky on that target.
        qouteall.imm_ptl.core.render.SkyRendererTargets.sync(minecraft.levelRenderer, target);
        if (override != null) {
            cir.setReturnValue(override);
        }
    }

    @Shadow
    @Final
    private RenderTarget mainRenderTarget;

    @Override
    public void ip_onPlayerChangedDimension(net.minecraft.client.multiplayer.ClientLevel toWorld, net.minecraft.world.phys.Vec3 eyePos) {
        // The camera's environment probe (fog/sky/cloud colour, sun angle, lightmap factors) still holds the OLD level and
        // position and is only re-ticked in the next client tick: the first frame(s) in the new dimension were rendered with
        // the old dimension's values (Nether -> Overworld: SKY_COLOR 0 = black sky, dark red fog ending at 96, sky light 0).
        net.minecraft.world.attribute.EnvironmentAttributeProbe probe = mainCamera.attributeProbe();
        probe.reset();
        probe.tick(toWorld, eyePos);
        // the main lightmap is only re-extracted once per tick as well
        ((IELightmapRenderStateExtractor) lightmapRenderStateExtractor).ip_setNeedsUpdate(true);
    }
    
    @Override
    public FogRenderer ip_getFogRenderer() {
        return fogRenderer;
    }
    
    @Override
    @Invoker("shouldRenderBlockOutline")
    public abstract boolean ip_shouldRenderBlockOutline();

    @ModifyExpressionValue(
        method = "shouldRenderBlockOutline",
        at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;hitResult:Lnet/minecraft/world/phys/HitResult;")
    )
    private HitResult ip_selectPortalBlock(HitResult original) {
        return BlockManipulationClient.outlineForView(original);
    }

    @Override
    public GraphicsResourceAllocator ip_getResourcePool() {
        return resourcePool;
    }
    
    @Override
    public GpuBufferSlice ip_getPortalProjectionBuffer(Matrix4f projectionMatrix, int slot) {
        if (ip_portalProjectionBuffers[slot] == null) {
            ip_portalProjectionBuffers[slot] = new ProjectionMatrixBuffer("immersive portals view " + slot);
        }
        return ip_portalProjectionBuffers[slot].getBuffer(projectionMatrix);
    }

    @Override
    public void ip_renderLightmap(Lightmap destLightmap, net.minecraft.client.renderer.state.LightmapRenderState state) {
        IELightmapRenderStateExtractor access = (IELightmapRenderStateExtractor) lightmapRenderStateExtractor;
        access.ip_setNeedsUpdate(true);
        lightmapRenderStateExtractor.extract(state, 1.0F);
        destLightmap.render(state);
        // the extraction consumed the flag, the main view must still update its own lightmap this frame
        access.ip_setNeedsUpdate(true);
    }
    
    // sample the lightmap of the dimension that is being rendered into a portal view
    @Inject(method = "lightmap", at = @At("HEAD"), cancellable = true)
    private void ip_overrideLightmap(CallbackInfoReturnable<GpuTextureView> cir) {
        GpuTextureView override = PortalViewRenderer.getActiveLightmapOverride();
        if (override != null) {
            cir.setReturnValue(override);
        }
    }
    
    @Override
    public void ip_updateGlobalSettingsForView(
        DeltaTracker deltaTracker, net.minecraft.world.phys.Vec3 cameraPos, int targetWidth, int targetHeight
    ) {
        net.minecraft.client.renderer.state.GameRenderState state = gameRenderState();
        globalSettingsUniform.update(
            targetWidth > 0 ? targetWidth : state.windowRenderState.width,
            targetHeight > 0 ? targetHeight : state.windowRenderState.height,
            state.optionsRenderState.glintStrength,
            minecraft.level == null ? 0L : minecraft.level.getGameTime(),
            deltaTracker.getGameTimeDeltaPartialTick(false),
            state.optionsRenderState.menuBackgroundBlurriness,
            cameraPos,
            state.optionsRenderState.textureFiltering == net.minecraft.client.TextureFilteringMethod.RGSS
        );
    }

    @Override
    public void ip_updateGlobalSettingsScreenSize(
        int targetWidth, int targetHeight, net.minecraft.world.phys.Vec3 cameraPos
    ) {
        net.minecraft.client.renderer.state.GameRenderState state = gameRenderState();
        globalSettingsUniform.update(
            targetWidth > 0 ? targetWidth : state.windowRenderState.width,
            targetHeight > 0 ? targetHeight : state.windowRenderState.height,
            state.optionsRenderState.glintStrength,
            state.shouldRenderLevel ? state.levelRenderState.gameTime : 0L,
            state.shouldRenderLevel ? state.levelRenderState.worldPartialTicks : 0.0F,
            state.optionsRenderState.menuBackgroundBlurriness,
            cameraPos,
            state.optionsRenderState.textureFiltering == net.minecraft.client.TextureFilteringMethod.RGSS
        );
    }
}
