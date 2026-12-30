package qouteall.imm_ptl.core.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.IPCGlobal;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.collision.PortalCollisionEntry;
import qouteall.imm_ptl.core.collision.PortalCollisionHandler;
import qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface;
import qouteall.imm_ptl.core.ducks.IEEntity;
import qouteall.imm_ptl.core.ducks.IEEntityRenderState;
import qouteall.imm_ptl.core.ducks.IEEntityShadow;
import qouteall.imm_ptl.core.portal.Mirror;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;
import qouteall.imm_ptl.core.render.portalview.PortalViewRenderer;
import qouteall.q_misc_util.my_util.DQuaternion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Entities that are partly through a portal (26.2 extract/render split).
 * <p>
 * The part of an entity that went through a portal must appear on the other side. Whenever a LevelExtractor extracts
 * the entities of a level (main view, portal views, nested views: {@code MixinLevelExtractor_CrossPortal}), every
 * entity (of any client level) that collides with a portal leading INTO that level and is partly behind the portal
 * plane gets an extra EntityRenderState: the entity's normal render state (interpolated pose of its own level),
 * moved to the transformed position, lit by the destination level, without a leash, and with the portal's
 * rotation and scale applied around the entity anchor when it is submitted ({@code MixinEntityRenderDispatcher_CrossPortal}).
 * <ul>
 * <li>Seen through the portal: the projection is in the destination view, the oblique clip plane of the view keeps
 * only the part past the portal plane; the part still in front is drawn normally in the main view.</li>
 * <li>Reverse: an entity of the destination going through the reverse portal gets a projection in the main view; the
 * part that is not through yet is behind the pane, which covers it.</li>
 * </ul>
 * The source entity is never modified, nothing is extracted twice in one view (one projection per entity per
 * extraction). Mirrors are skipped (not passable). Enabled both when shaders are off and when Iris shader portal
 * views are active and supported (Iris G-buffer entity programs clip to the portal plane via
 * {@code IrisPortalClipping}); disabled when Iris portal views fall back to placeholders or by the config option
 * {@code correctCrossPortalEntityRendering}. Any error disables the feature for the session (logged once).
 * Planar crossings clip standard packed model quads on both sides, including a camera behind the frame.
 * Vanilla contact shadows are extracted from each level's own floor and clipped using the same plane.
 * Separate custom geometry and items do not share this model path.
 */
public class CrossPortalEntityRenderer {
    private static final Logger LOGGER = LoggerFactory.getLogger(CrossPortalEntityRenderer.class);

    // there is no weak hash set
    private static final WeakHashMap<Entity, Object> collidedEntities = new WeakHashMap<>();

    private static boolean disabled = false;

    public static void init() {
        IPGlobal.POST_CLIENT_TICK_EVENT.register(CrossPortalEntityRenderer::onClientTick);

        IPCGlobal.CLIENT_CLEANUP_EVENT.register(CrossPortalEntityRenderer::cleanUp);

        ClientWorldLoader.CLIENT_DIMENSION_DYNAMIC_REMOVE_EVENT.register(dim -> cleanUp());
    }

    private static void cleanUp() {
        collidedEntities.clear();
    }

    private static void onClientTick() {
        try {
            collidedEntities.entrySet().removeIf(entry -> {
                Entity entity = entry.getKey();
                return entity == null || entity.isRemoved() || !((IEEntity) entity).ip_isCollidingWithPortal();
            });
        }
        catch (Throwable e) {
            disable(e);
            collidedEntities.clear();
        }
    }

    public static void onEntityTickClient(Entity entity) {
        if (disabled || entity instanceof Portal) {
            return;
        }

        if (((IEEntity) entity).ip_isCollidingWithPortal()) {
            collidedEntities.put(entity, null);
        }
    }

    private static void disable(Throwable e) {
        if (!disabled) {
            disabled = true;
            LOGGER.error("Cross-portal entity rendering failed and is disabled for this session", e);
        }
    }

    /**
     * Pure shader-gating decision for cross-portal entity projections: active whenever the feature is enabled
     * and either shaders are off or Iris shader portal views are actively supported (clipping entity G-buffers
     * to the portal plane instead of showing opaque placeholder panes).
     */
    public static boolean shouldEnableForShaderState(
        boolean configEnabled,
        boolean disabled,
        boolean shadersActive,
        boolean irisPortalViewsAvailable
    ) {
        if (disabled || !configEnabled) {
            return false;
        }
        return !shadersActive || irisPortalViewsAvailable;
    }

    private static boolean isEnabled() {
        if (disabled || !IPGlobal.correctCrossPortalEntityRendering) {
            return false;
        }
        try {
            IrisInterface.Invoker iris = IrisInterface.invoker;
            boolean shadersActive = iris.isShaders();
            boolean irisPortalViewsAvailable = shadersActive
                && !PortalViewRenderer.isIrisFailed()
                && iris.getPortalViewUnsupportedReason() == null;
            return shouldEnableForShaderState(
                IPGlobal.correctCrossPortalEntityRendering,
                disabled,
                shadersActive,
                irisPortalViewsAvailable
            );
        }
        catch (Throwable e) {
            return false;
        }
    }

    /**
     * Called at the end of LevelExtractor.extractVisibleEntities for every view.
     *
     * @param level the level being extracted (the destination of the projected entities)
     */
    public static void extractProjections(
        ClientLevel level, Camera camera, Frustum frustum, DeltaTracker deltaTracker,
        EntityRenderDispatcher dispatcher, LevelRenderState output
    ) {
        if (collidedEntities.isEmpty() || !isEnabled()) {
            return;
        }
        try {
            extractProjectionsInner(level, camera, frustum, deltaTracker, dispatcher, output);
        }
        catch (Throwable e) {
            disable(e);
        }
        finally {
            output.lastEntityRenderStateCount = output.entityRenderStates.size();
        }
    }

    private static void extractProjectionsInner(
        ClientLevel level, Camera camera, Frustum frustum, DeltaTracker deltaTracker,
        EntityRenderDispatcher dispatcher, LevelRenderState output
    ) {
        ResourceKey<Level> dim = level.dimension();
        Set<Entity> done = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Entity> entities = new ArrayList<>(collidedEntities.keySet());

        for (Entity entity : entities) {
            if (entity == null || entity.isRemoved() || entity instanceof Portal) {
                continue;
            }
            PortalCollisionHandler collisionHandler = ((IEEntity) entity).ip_getPortalCollisionHandler();
            if (collisionHandler == null) {
                continue;
            }
            float partialTick = getPartialTick(entity, deltaTracker);
            for (PortalCollisionEntry collision : new ArrayList<>(collisionHandler.portalCollisions)) {
                Portal portal = collision.portal;
                if (!canProject(portal, entity) || portal.getDestDim() != dim) {
                    continue;
                }
                if (!isPartlyThrough(entity, portal, partialTick)) {
                    continue;
                }
                addProjection(entity, portal, partialTick, level, camera, frustum, dispatcher, output, done);
                // riders are not ticked as non-passengers (no collision tracking): project them with their vehicle
                for (Entity passenger : entity.getIndirectPassengers()) {
                    if (passenger != entity && !(passenger instanceof Portal)) {
                        addProjection(
                            passenger, portal, getPartialTick(passenger, deltaTracker),
                            level, camera, frustum, dispatcher, output, done
                        );
                    }
                }
                // one projection per entity and view
                break;
            }
        }
    }

    private static float getPartialTick(Entity entity, DeltaTracker deltaTracker) {
        return deltaTracker.getGameTimeDeltaPartialTick(!entity.level().tickRateManager().isEntityFrozen(entity));
    }

    public static boolean canShowFirstPersonBody(Camera camera, DeltaTracker deltaTracker) {
        if (!PortalRendering.isRendering() || PortalRendering.shouldHideLocalPlayer()
            || !(camera.entity() instanceof LocalPlayer player)) {
            return false;
        }
        Vec3 pos = player.getPosition(getPartialTick(player, deltaTracker));
        AABB bounds = player.getBoundingBox().move(pos.subtract(player.position()));
        return cameraClearsBody(bounds, camera.position());
    }

    static boolean cameraClearsBody(AABB bounds, Vec3 cameraPos) {
        // Allow for head rotation, worn gear, scaled players and the camera near plane.
        double margin = Math.max(0.05, bounds.getXsize() * 0.25);
        return !bounds.inflate(margin).contains(cameraPos);
    }

    private static boolean canProject(Portal portal, Entity entity) {
        return portal != null
            && !(portal instanceof Mirror)
            && !portal.isRemoved()
            && portal.level() == entity.level()
            && portal.isPortalValid();
    }

    /**
     * The entity (interpolated) has its anchor in front of the portal plane and some part behind it.
     * The anchor test picks the right face of a two-sided frame (the back face also collides sometimes).
     */
    private static boolean isPartlyThrough(Entity entity, Portal portal, float partialTick) {
        Vec3 pos = entity.getPosition(partialTick);
        AABB box = entity.getBoundingBox().move(pos.subtract(entity.position()));
        return straddles(box, portal.getOriginPos(), portal.getNormal());
    }

    static boolean straddles(AABB box, Vec3 origin, Vec3 normal) {
        if (box.getCenter().subtract(origin).dot(normal) < 0) return false;
        // The corner furthest behind the plane minimizes each term of the dot
        // product independently. No need to build and test all eight corners.
        double x = normal.x >= 0 ? box.minX : box.maxX;
        double y = normal.y >= 0 ? box.minY : box.maxY;
        double z = normal.z >= 0 ? box.minZ : box.maxZ;
        return (x - origin.x) * normal.x + (y - origin.y) * normal.y + (z - origin.z) * normal.z < 0;
    }

    public static void markCrossingModel(Entity entity, float partialTick, EntityRenderState state) {
        IEEntityRenderState access = (IEEntityRenderState) state;
        access.ip_setModelClip(null);
        if (disabled || collidedEntities.isEmpty() || entity instanceof Portal) return;
        try {
            Entity carrier = entity.isPassenger() ? entity.getRootVehicle() : entity;
            PortalCollisionHandler handler = ((IEEntity) carrier).ip_getPortalCollisionHandler();
            if (handler == null || handler.portalCollisions.isEmpty() || !isEnabled()) return;
            for (PortalCollisionEntry collision : handler.portalCollisions) {
                Portal portal = collision.portal;
                if (canProject(portal, carrier) && portal.getPortalShape().isPlanar()
                    && isPartlyThrough(carrier, portal, partialTick)) {
                    access.ip_setModelClip(new ModelClipPlane(portal.getOriginPos(), portal.getNormal()));
                    return;
                }
            }
        }
        catch (Throwable e) {
            disable(e);
        }
    }

    private static AABB transformBox(Portal portal, AABB box) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            Vec3 corner = portal.transformPoint(new Vec3(
                (i & 1) == 0 ? box.minX : box.maxX,
                (i & 2) == 0 ? box.minY : box.maxY,
                (i & 4) == 0 ? box.minZ : box.maxZ
            ));
            minX = Math.min(minX, corner.x);
            minY = Math.min(minY, corner.y);
            minZ = Math.min(minZ, corner.z);
            maxX = Math.max(maxX, corner.x);
            maxY = Math.max(maxY, corner.y);
            maxZ = Math.max(maxZ, corner.z);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    private static void addProjection(
        Entity entity, Portal portal, float partialTick, ClientLevel level, Camera camera, Frustum frustum,
        EntityRenderDispatcher dispatcher, LevelRenderState output, Set<Entity> done
    ) {
        if (entity.isRemoved() || done.contains(entity)) {
            return;
        }
        boolean firstPerson = entity == camera.entity() && !camera.isDetached();
        if (firstPerson && (!PortalRendering.isRendering() || !(entity instanceof LocalPlayer))) {
            return;
        }
        if (entity instanceof LocalPlayer && (entity != camera.entity() || PortalRendering.shouldHideLocalPlayer()
            || (PortalRendering.isRendering() && !portal.getDoRenderPlayer()))) {
            return;
        }

        Vec3 pos = entity.getPosition(partialTick);
        AABB box = entity.getBoundingBox().move(pos.subtract(entity.position()));
        if (box.hasNaN()) {
            return;
        }
        AABB projected = transformBox(portal, box);
        if ((firstPerson && !cameraClearsBody(projected, camera.position())) || !frustum.isVisible(projected.inflate(0.5))) {
            return;
        }

        // the normal render state of the entity, with its interpolated pose in its own level
        EntityRenderState state = dispatcher.extractEntity(entity, partialTick);

        Vec3 newPos = portal.transformPoint(new Vec3(state.x, state.y, state.z));
        state.x = newPos.x;
        state.y = newPos.y;
        state.z = newPos.z;
        state.distanceToCameraSq = newPos.distanceToSqr(camera.position());
        if (state.distanceToCameraSq > 64.0 * 64.0) {
            state.nameTag = null;
            state.scoreText = null;
        }
        // shadows and leashes were computed in the source level
        state.shadowPieces.clear();
        state.shadowRadius = 0;
        state.leashStates = null;
        // lighting of the destination
        BlockPos lightPos = BlockPos.containing(portal.transformPoint(entity.getLightProbePosition(partialTick)));
        int blockLight = entity.isOnFire() ? 15 : level.getBrightness(LightLayer.BLOCK, lightPos);
        int skyLight = level.getBrightness(LightLayer.SKY, lightPos);
        state.lightCoords = LightCoordsUtil.pack(blockLight, skyLight);

        DQuaternion rotation = portal.getRotation();
        double scale = portal.getScaling();
        if (rotation != null || scale != 1.0) {
            ((IEEntityRenderState) state).ip_setCrossPortalTransform(
                rotation == null ? null : rotation.toMcQuaternion(), (float) scale
            );
        }

        // A projection was extracted from the original entity and can carry its
        // source plane. Replace it with the exit plane in destination coordinates.
        ((IEEntityRenderState) state).ip_setModelClip(portal.getPortalShape().isPlanar()
            ? new ModelClipPlane(portal.getDestPos(), portal.getContentDirection()) : null);
        // Recalculate using the exit floor, brightness and camera distance. The
        // original shadow blocks and their positions belong to the source level.
        if (portal.getPortalShape().isPlanar()) {
            ((IEEntityShadow) dispatcher.getRenderer(entity)).ip_extractShadow(state, Minecraft.getInstance(), level);
        }
        output.entityRenderStates.add(state);
        done.add(entity);
    }

    /**
     * Called in EntityRenderDispatcher.submit after the pose is moved to the entity anchor.
     */
    public static void applyProjectionTransform(EntityRenderState state, PoseStack poseStack) {
        try {
            IEEntityRenderState access = (IEEntityRenderState) state;
            if (!access.ip_hasCrossPortalTransform()) {
                return;
            }
            Quaternionf rotation = access.ip_getCrossPortalRotation();
            if (rotation != null) {
                poseStack.mulPose(rotation);
            }
            float scale = access.ip_getCrossPortalScale();
            if (scale != 1.0f) {
                poseStack.scale(scale, scale, scale);
            }
        }
        catch (Throwable e) {
            disable(e);
        }
    }
}
