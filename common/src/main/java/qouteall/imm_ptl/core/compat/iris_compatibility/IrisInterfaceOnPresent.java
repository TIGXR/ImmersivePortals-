/*
 * Adapted from the Immersive Portals port for Minecraft 26.3 (other-ports/ImmersivePortalsMod,
 * compat/iris_compatibility/IrisInterfaceOnPresent.java), Copyright 2020 qouteall and contributors,
 * licensed under the Apache License, Version 2.0 (http://www.apache.org/licenses/LICENSE-2.0).
 * Changes: Iris 1.11.4 / Minecraft 26.2 APIs, runtime check of the optional mixins, pipeline generation counter.
 */
package qouteall.imm_ptl.core.compat.iris_compatibility;

import com.mojang.blaze3d.pipeline.TextureTarget;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.shadows.ShadowRenderer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector4fc;
import qouteall.imm_ptl.core.compat.iris_portal_view.IrisPortalClipping;
import qouteall.imm_ptl.core.compat.iris_portal_view.IrisViewPipelines;

import java.util.UUID;

/**
 * Only loaded when Iris is present (instantiated reflectively by IPModEntryClient).
 */
public class IrisInterfaceOnPresent extends IrisInterface.Invoker {
    @Override
    public boolean isIrisPresent() {
        return true;
    }

    @Override
    public boolean isShaders() {
        // the loaded pack; IrisApi.isShaderPackInUse depends on the pipeline of the last rendered dimension
        return Iris.getCurrentPack().isPresent();
    }

    @Override
    public boolean isRenderingShadowMap() {
        return ShadowRenderer.ACTIVE;
    }

    @Override
    public void reloadPipelines() {
        Iris.getPipelineManager().destroyPipeline();
    }

    @Nullable
    @Override
    public String getShaderpackName() {
        return Iris.getCurrentPackName();
    }

    @Override
    public @Nullable String getPortalViewUnsupportedReason() {
        String pipelines = IrisViewPipelines.getUnsupportedReason();
        if (pipelines != null) {
            return pipelines;
        }
        return IrisPortalClipping.getUnsupportedReason();
    }

    @Override
    public int getPipelineGeneration() {
        return IrisViewPipelines.getGeneration();
    }

    @Override
    public Runnable preserveCameraState() {
        return isShaders() ? IrisViewPipelines.preserveGlobals() : () -> {};
    }

    @Override
    public @Nullable TextureTarget acquirePortalViewTarget(
        UUID portalId, @Nullable ClientLevel destWorld, int width, int height, long currentFrame
    ) {
        return IrisViewPipelines.acquireTarget(portalId, destWorld, width, height, currentFrame);
    }

    @Override
    public Runnable beginPortalView(UUID portalId, TextureTarget target, long currentFrame) {
        return IrisViewPipelines.begin(portalId, target, currentFrame);
    }

    @Override
    public void pinPortalViewTarget(@Nullable TextureTarget target) {
        IrisViewPipelines.pinTarget(target);
    }

    @Override
    public void unpinPortalViewTarget(@Nullable TextureTarget target) {
        IrisViewPipelines.unpinTarget(target);
    }

    @Override
    public boolean consumeDidCompileNewPipeline() {
        return IrisViewPipelines.consumeDidCompileNewPipeline();
    }

    @Override
    public void setShaderClipping(@Nullable Vector4fc coefficients) {
        IrisPortalClipping.setCoefficients(coefficients);
    }

    @Override
    public void onFrameStart(long frame) {
        IrisViewPipelines.onFrameStart(frame);
    }

    @Override
    public boolean hasReusablePortalViewPipeline(
        UUID portalId, @Nullable ClientLevel destWorld, long currentFrame
    ) {
        return IrisViewPipelines.hasReusablePipeline(portalId, destWorld, currentFrame);
    }

    @Override
    public boolean isMainPipelineReadyForCurrentDimension() {
        return IrisViewPipelines.isMainPipelineReadyForCurrentDimension();
    }

    @Override
    public void releaseDimensionPortalViews(ResourceKey<Level> dimension) {
        IrisViewPipelines.releaseDimension(dimension);
    }

    @Override
    public void releaseAllPortalViews() {
        IrisViewPipelines.clear();
    }

    @Override
    public void syncExtractorBeforeExtract(LevelExtractor extractor) {
        IrisViewPipelines.syncExtractorBeforeExtract(extractor);
    }
}
