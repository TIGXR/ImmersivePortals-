package qouteall.imm_ptl.core.render.context_management;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.CHelper;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.block_manipulation.BlockManipulationClient;
import qouteall.imm_ptl.core.portal.Mirror;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalLike;
import qouteall.imm_ptl.core.portal.shape.BoxPortalShape;
import qouteall.imm_ptl.core.render.VisibleSectionDiscovery;
import qouteall.imm_ptl.core.render.renderer.PortalRenderer;
import qouteall.q_misc_util.my_util.Plane;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

public class PortalRendering {
    private static final List<Portal> portalLayers = new ArrayList<>();
    private static boolean isRenderingCache = false;
    private static boolean hideLocalPlayer;
    private static boolean isRenderingOddNumberOfMirrorsCache = false;
    
    public static void pushPortalLayer(Portal portal) {
        portalLayers.add(portal);
        updateCache();
    }
    
    public static void popPortalLayer() {
        portalLayers.removeLast();
        updateCache();
    }
    
    private static void updateCache() {
        isRenderingCache = getPortalLayer() != 0;
        hideLocalPlayer = shouldHideLocalPlayer(IPGlobal.renderYourselfInPortal, portalLayers);
        
        int mirrorNum = 0;
        for (Portal portal : portalLayers) {
            if (portal instanceof Mirror) {
                mirrorNum++;
            }
        }
        isRenderingOddNumberOfMirrorsCache = (mirrorNum % 2 == 1);
    }
    
    //0 for rendering outer world
    //1 for rendering world inside portal
    //2 for rendering world inside the portal inside portal
    public static int getPortalLayer() {
        return portalLayers.size();
    }
    
    public static boolean isRendering() {
        return isRenderingCache;
    }
    
    public static boolean shouldHideLocalPlayer() {
        return hideLocalPlayer;
    }

    // An inner portal cannot undo an outer portal's restriction. Recompute on pop as well as push.
    static boolean shouldHideLocalPlayer(boolean enabled, List<? extends PortalLike> layers) {
        if (layers.isEmpty()) return false;
        if (!enabled) return true;
        for (PortalLike layer : layers) {
            if (!layer.getDoRenderPlayer()) return true;
        }
        return false;
    }

    public static boolean isRenderingOddNumberOfMirrors() {
        return isRenderingOddNumberOfMirrorsCache;
    }
    
    public static int getMaxPortalLayer() {
        if (RenderStates.isLaggy) {
            return 1;
        }
        return IPGlobal.maxPortalLayer;
    }
    
    /**
     * @return The innermost portal that's currently being rendered.
     * Must use after checking {@link #isRendering()}
     */
    public static @NotNull Portal getRenderingPortal() {
        return portalLayers.getLast();
    }
    
    public static void onBeginPortalWorldRendering() {
        // The debug command needs a stable snapshot, even as nested views pop off the stack.
        int depth = portalLayers.size();
        List<WeakReference<Portal>> snapshot = new ArrayList<>(depth);
        for (int i = 0; i < depth; i++) {
            Portal layer = portalLayers.get(i);
            snapshot.add(new WeakReference<>(layer));
            if (!RenderStates.renderedScalingPortal && layer.hasScaling()) {
                RenderStates.renderedScalingPortal = true;
            }
        }
        RenderStates.portalRenderInfos.add(snapshot);
        RenderStates.portalsRenderedThisFrame++;

        CHelper.checkGlError();
    }
    
    public static void onEndPortalWorldRendering() {
        RenderStates.renderedDimensions.add(
            portalLayers.getLast().getDestDim()
        );
    }
    
    public static Vec3 getRenderingCameraPos() {
        return null;
    }
    
    public static double getExtraModelViewScaling() {
        double scale = 1.0;
        for (Portal portal : portalLayers) {
            if (!PortalRenderer.shouldApplyScaleToModelView(portal)) {
                scale *= portal.getScale();
            }
        }
        return scale;
    }
    
    /**
     * This only has effects with Sodium. In vanilla it uses {@link VisibleSectionDiscovery}.
     * <br>
     * As I tested, cave culling can optimize 20% when you are very close to the portal.
     * But its optimization is negligible when you are 5 blocks from the portal.
     * <br>
     * And if something is behind the portal destination, cave culling may cull wrongly.
     * If the camera is close to the portal, having wrong culling is nearly impossible.
     * <br>
     * So the conclusion is to only enable cave culling when close to the portal.
     */
    public static boolean shouldEnableSodiumCaveCulling() {
        if (isRendering()) {
            Portal renderingPortal = getRenderingPortal();
            
            if (renderingPortal.getPortalShape() instanceof BoxPortalShape) {
                return false;
            }
            
            Vec3 currentCameraPos = CHelper.getCurrentCameraPos();
            Vec3 originalCameraPos = renderingPortal.inverseTransformPoint(currentCameraPos);
            double distance = renderingPortal.getDistanceToNearestPointInPortal(originalCameraPos);
            return distance < 5;
        }
        return false;
    }
    
    public static boolean shouldRenderHitResult() {
        return !isRendering() || BlockManipulationClient.outlineForView(null) != null;
    }

    public static @Nullable Plane getActiveClippingPlane() {
        
        Portal renderingPortal = getRenderingPortal();
        
        Plane plane = renderingPortal.getInnerClipping();
        
        if (plane == null) {
            if (portalLayers.size() >= 2) {
                // It's a workaround for scale box rendering
                // The portal rendering group has no inner clipping
                // Then we need to inherit clipping plane from outer layers
                int i = portalLayers.size() - 2;
                while (i >= 0) {
                    Portal portal = portalLayers.get(i);
                    Plane outerPlane = portal.getInnerClipping();
                    
                    if (outerPlane != null) {
                        // transform that plane to the current rendering coordinate
                        // the inner clipping plane should be in the outermost portal's destination coordinate
                        for (int j = i + 1; j < portalLayers.size(); j++) {
                            Portal portal1 = portalLayers.get(j);
                            outerPlane = new Plane(
                                portal1.transformPoint(outerPlane.pos()),
                                portal1.transformLocalVecNonScale(outerPlane.normal())
                            );
                        }
                        
                        return outerPlane;
                    }
                    
                    i--;
                }
            }
        }
        
        return plane;
    }
    
    public static boolean isInvalidRecursionRendering(
        Portal toRender
    ) {
        if (portalLayers.size() < 2) {
            return false;
        }
        
        Portal last = portalLayers.get(portalLayers.size() - 1);
        Portal secondLast = portalLayers.get(portalLayers.size() - 2);
        
        return toRender == secondLast && Portal.isReversePortal(toRender, last);
    }
}
