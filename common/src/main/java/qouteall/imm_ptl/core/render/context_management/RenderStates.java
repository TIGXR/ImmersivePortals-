package qouteall.imm_ptl.core.render.context_management;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.CHelper;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.block_manipulation.BlockManipulationClient;
import qouteall.imm_ptl.core.ducks.IEEntity;
import qouteall.imm_ptl.core.ducks.IEGameRenderer;
import qouteall.imm_ptl.core.miscellaneous.ClientPerformanceMonitor;
import qouteall.imm_ptl.core.mixin.client.particle.IEParticle;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.animation.StableClientTimer;
import qouteall.imm_ptl.core.render.ForceMainThreadRebuild;
import qouteall.imm_ptl.core.render.MyRenderHelper;
import qouteall.imm_ptl.core.render.QueryManager;
import qouteall.q_misc_util.Helper;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class RenderStates {
    
    private static final Logger LOGGER = LogUtils.getLogger();
    
    public static int frameIndex = 0;
    public static final ParticleViewOrigins particleViews = new ParticleViewOrigins();
    
    public static ResourceKey<Level> originalPlayerDimension;
    public static Vec3 originalPlayerPos = Vec3.ZERO;
    public static Vec3 originalPlayerLastTickPos = Vec3.ZERO;
    public static GameType originalGameMode;
    public static AABB originalPlayerBoundingBox;
    
    /**
     * It is not always equal to {@link Minecraft#getFrameTime()}.
     * It will be 0 right after ticking.
     */
    private static float partialTick = 0;
    
    public static Set<ResourceKey<Level>> renderedDimensions = new HashSet<>();
    public static List<List<WeakReference<Portal>>> lastPortalRenderInfos = new ArrayList<>();
    public static List<List<WeakReference<Portal>>> portalRenderInfos = new ArrayList<>();
    public static int portalsRenderedThisFrame = 0;// mixins to sodium use that
    
    public static Vec3 lastCameraPos = Vec3.ZERO;
    public static Vec3 cameraPosDelta = Vec3.ZERO;
    
    public static boolean shouldForceDisableCull = false;
    
    public static long renderStartNanoTime;
    
    public static double viewBobFactor;
    
    public static Matrix4f basicProjectionMatrix;
    
    public static Camera originalCamera;
    
    public static String debugText;
    
    public static boolean isLaggy = false;
    
    public static boolean isRenderingEntities = false;
    
    public static boolean renderedScalingPortal = false;
    
    public static boolean isRenderingPortalWeather = false;
    
    public static void updatePreRenderInfo(
        float newPartialTick
    ) {
        partialTick = newPartialTick;
        syncOriginalPlayerState();
    }

    /**
     * Resets the per-frame portal rendering bookkeeping. Must be called once per frame before any portal view is
     * rendered (PortalViewRenderer.onBeforeExtract). Upstream did this in updatePreRenderInfo, which the 26.x port
     * stubbed out: portalRenderInfos then grew by one entry per portal view per frame forever, so
     * getRenderedPortalNum() exceeded every limit after a few frames (MixinParticleEngine cancelled particle
     * extraction in all portal views, and the list leaked memory).
     */
    public static void onFrameStart() {
        renderStartNanoTime = System.nanoTime();
        rotatePortalHistory();
        // Distant Horizons captures the real player's block, chunk and camera coordinates
        // through this hook. It must run before temporary portal cameras take over.
        if (!ClientWorldLoader.getIsWorldSwitched()) {
            updatePreRenderInfo(partialTick);
        }
    }

    static void rotatePortalHistory() {
        var reusable = lastPortalRenderInfos;
        lastPortalRenderInfos = portalRenderInfos;
        reusable.clear();
        portalRenderInfos = reusable;
        portalsRenderedThisFrame = 0;
        renderedScalingPortal = false;
        renderedDimensions.clear();
        particleViews.clear();
    }

    private static void syncOriginalPlayerState() {
        if (ClientWorldLoader.getIsWorldSwitched()) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (client == null) {
            return;
        }
        LocalPlayer player = client.player;
        if (player == null || player.level() == null) {
            return;
        }
        originalPlayerDimension = player.level().dimension();
        originalPlayerPos = player.position();
        originalPlayerLastTickPos = McHelper.lastTickPosOf(player);
        originalPlayerBoundingBox = player.getBoundingBox();
    }

    //protect the player from mirror room lag attack
    private static void updateIsLaggy() {
    }
    
    private static void updateViewBobbingFactor(Entity cameraEntity) {
//        if (!IrisInterface.invoker.isIrisPresent()) {
//            if (renderedScalingPortal) {
//                setViewBobFactor(0);
//                renderedScalingPortal = false;
//                return;
//            }
//        }
        
        Vec3 cameraPosVec = cameraEntity.getEyePosition(getPartialTick());
        double minPortalDistance = CHelper.getClientNearbyPortals(16)
            .map(portal -> portal.getDistanceToNearestPointInPortal(cameraPosVec))
            .min(Double::compareTo).orElse(100.0);
        if (minPortalDistance < 2) {
            if (minPortalDistance < 1) {
                setViewBobFactor(0);
            }
            else {
                setViewBobFactor(minPortalDistance - 1);
            }
        }
        else {
            setViewBobFactor(1);
        }
    }
    
    public static double getViewBobbingOffsetMultiplier() {
        if (!IPGlobal.viewBobbingReduce) {
            return 1;
        }
    
        if (!WorldRenderInfo.isViewBobbingEnabled()) {
            return 0;
        }
        
        double allScaling = PortalRendering.getExtraModelViewScaling();
        
        return viewBobFactor * allScaling;
    }
    
    private static void setViewBobFactor(double arg) {
        if (arg < viewBobFactor) {
            viewBobFactor = arg;
        }
        else {
            viewBobFactor = Mth.lerp(0.1, viewBobFactor, arg);
        }
    }
    
    public static void onTotalRenderEnd() {
    }
    
    public static int getRenderedPortalNum() {
        return portalRenderInfos.size();
    }
    
    public static boolean isDimensionRendered(ResourceKey<Level> dimensionType) {
        if (dimensionType == originalPlayerDimension) {
            return true;
        }
        return renderedDimensions.contains(dimensionType);
    }
    
    public static boolean shouldRenderParticle(Particle particle) {
        if (((IEParticle) particle).portal_getWorld() != Minecraft.getInstance().level) {
            return false;
        }
        if (PortalRendering.isRendering()) {
            Portal renderingPortal = PortalRendering.getRenderingPortal();
            Vec3 particlePos = particle.getBoundingBox().getCenter();
            return renderingPortal.isOnDestinationSide(particlePos, 0.5);
        }
        return true;
    }
    
    public static void setPartialTick(float partialTick_) {
        partialTick = partialTick_;
    }
    
    /**
     * This does not always equal Minecraft.getFrameTime.
     * It will be 0 right after ticking.
     */
    public static float getPartialTick() {
        return partialTick;
    }
    
    public static List<String> collectDebugText() {
        List<String> result = new ArrayList<>();
        result.add("Rendered Portals: " + lastPortalRenderInfos.size());
        
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            Portal collidingPortal = ((IEEntity) player).ip_getCollidingPortal();
            if (collidingPortal != null) {
                String text = "Colliding " + collidingPortal.toString();
                result.addAll(Helper.splitStringByLen(text, 50));
            }
        }
        
        result.add("Occlusion Query Stall: " + QueryManager.queryStallCounter);
        result.add("Client Perf %s %d %d".formatted(
            ClientPerformanceMonitor.level,
            ClientPerformanceMonitor.getAverageFps(),
            ClientPerformanceMonitor.getAverageFreeMemoryMB()
        ));
        
        result.add(StableClientTimer.getDebugString());
        
        String blockPointingInfo = BlockManipulationClient.getDebugString();
        if (blockPointingInfo != null) {
            result.add(blockPointingInfo);
        }
        
        if (debugText != null && !debugText.isEmpty()) {
            result.addAll(Helper.splitStringByLen(
                "Debug: " + debugText,
                50
            ));
        }
        
        return result;
    }
}
