package qouteall.imm_ptl.core.teleportation;

import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.util.profiling.Profiler;
import com.mojang.logging.LogUtils;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.apache.commons.lang3.Validate;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.dimlib.api.DimensionAPI;
import qouteall.imm_ptl.core.IPMcHelper;
import qouteall.imm_ptl.core.IPPerServerInfo;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.ScaleUtils;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlChunkTracking;
import qouteall.imm_ptl.core.chunk_loading.PortalSimulationTickets;
import qouteall.imm_ptl.core.collision.PortalCollisionHandler;
import qouteall.imm_ptl.core.compat.GravityChangerInterface;
import qouteall.imm_ptl.core.ducks.IEEntity;
import qouteall.imm_ptl.core.ducks.IEServerPlayNetworkHandler;
import qouteall.imm_ptl.core.ducks.IEServerPlayerEntity;
import qouteall.imm_ptl.core.mc_utils.ServerTaskList;
import qouteall.imm_ptl.core.platform_specific.IPConfig;
import qouteall.imm_ptl.core.platform_specific.O_O;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;
import qouteall.q_misc_util.MiscHelper;
import qouteall.q_misc_util.my_util.LimitedLogger;
import qouteall.q_misc_util.api.McRemoteProcedureCall;
import qouteall.q_misc_util.my_util.MyTaskList;
import qouteall.q_misc_util.my_util.WithDim;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.stream.Stream;

public class ServerTeleportationManager {
    private static final Logger LOGGER = LogUtils.getLogger();

    // rejected requests come from clients, so a client must not be able to flood the log
    // (from the 26.3 port by CaseBacon)
    private static final LimitedLogger REJECTION_LOGGER = new LimitedLogger(100);
    
    private static final double MAX_STEP_SQUARED = 20;
    private static final double NEAR_MARGIN = 2;

    private final Set<Entity> teleportingEntities = new HashSet<>();
    private final WeakHashMap<Entity, Long> lastTeleportGameTime = new WeakHashMap<>();
    public boolean isFiringMyChangeDimensionEvent = false;
    public final WeakHashMap<ServerPlayer, WithDim<Vec3>> lastPosition = new WeakHashMap<>();
    
    public static ServerTeleportationManager of(MinecraftServer server) {
        return IPPerServerInfo.of(server).teleportationManager;
    }
    
    public static void init() {
        IPPlatform.get().registerEndServerTick(server -> {
            of(server).tick(server);
        });
        
        Portal.SERVER_PORTAL_TICK_SIGNAL.register(
            (portal) -> {
                ServerTeleportationManager serverTeleportationManager = of(portal.level().getServer());
                getEntitiesToTeleport(portal).forEach(entity -> {
                    serverTeleportationManager.startTeleportingRegularEntity(portal, entity);
                });
            }
        );
        
        DimensionAPI.SERVER_PRE_REMOVE_DIMENSION_EVENT.register(
            world -> of(world.getServer()).evacuatePlayersFromDimension(world)
        );
        // Evacuation immediately recalculates each player's visible chunks. It
        // can see a portal back into the level until its registry entry is gone.
        // Clear these watches after evacuation and before the ID is retired.
        DimensionAPI.SERVER_PRE_REMOVE_DIMENSION_EVENT.register(ImmPtlChunkTracking::onDimensionRemove);
    }
    
    public ServerTeleportationManager() {
    
    }
    
    private void tick(MinecraftServer server) {
        teleportingEntities.clear();
        
        manageGlobalPortalTeleportation();
    }
    
    public static boolean shouldEntityTeleport(Portal portal, Entity entity) {
        if (entity.level() != portal.level() || !portal.isTeleportable()) {return false;}
        Vec3 from = entity.getEyePosition(0);
        Vec3 to = entity.getEyePosition(1);
        // Only fire loader travel hooks for candidates whose path intersects the portal.
        boolean crossing = portal.isMovedThroughPortal(from, to) ||
            (entity instanceof Projectile && portal.isMovedThroughPortal(to, to.add(McHelper.getWorldVelocity(entity))));
        return crossing && portal.canTeleportEntity(entity);
    }

    public void startTeleportingRegularEntity(Portal portal, Entity entity) {
        if (entity instanceof ServerPlayer) {
            return;
        }
        if (entity instanceof Portal) {
            return;
        }
        if (entity.getVehicle() != null || doesEntityClusterContainPlayer(entity)) {
            return;
        }
        if (entity.isRemoved()) {
            return;
        }
        if (!(portal.getDestinationWorld() instanceof ServerLevel destination) ||
            !entity.canTeleport(entity.level(), destination)) {
            return;
        }
        if (isJustTeleported(entity, 1)) {
            return;
        }
        //a new born entity may have last tick pos 0 0 0
        if (entity.xo == 0 && entity.yo == 0 && entity.zo == 0) {
            LOGGER.warn("Trying to teleport a fresh new entity {}", entity);
            return;
        }
        
        double motion = McHelper.lastTickPosOf(entity).distanceToSqr(entity.position());
        if (motion > MAX_STEP_SQUARED) {
            return;
        }
        // A portal may tick before the entity, so by task execution it can be a full step farther away.
        Crossing crossing = new Crossing(entity.getEyePosition(0), entity.getEyePosition(1), entity.position(),
            entity.tickCount, destination);
        ServerTaskList.of(portal.level().getServer()).addTask(() -> {
            try {
                teleportRegularEntity(entity, portal, crossing);
            }
            catch (Throwable e) {
                LOGGER.error("", e);
            }
            return true;
        });
    }
    
    private static Stream<Entity> getEntitiesToTeleport(Portal portal) {
        if (!portal.isTeleportable()) {
            return Stream.empty();
        }
        AABB bounds = portal.getBoundingBox();
        AABB near = bounds.inflate(NEAR_MARGIN);
        return portal.level().getEntitiesOfClass(
            Entity.class,
            bounds.inflate(Math.sqrt(MAX_STEP_SQUARED)),
            e -> !(e instanceof Portal) && mayReachPortal(near, e.getBoundingBox(),
                e.position().distanceToSqr(e.xo, e.yo, e.zo), e instanceof Projectile)
        ).stream().filter(
            entity -> shouldEntityTeleport(portal, entity)
        );
    }
    
    // Outside the old two-block margin only fast movers can have crossed.
    // Projectiles may be about to cross even when their previous step was zero.
    static boolean mayReachPortal(AABB near, AABB entityBox, double stepSquared, boolean projectile) {
        return projectile || (stepSquared > 0 && stepSquared <= MAX_STEP_SQUARED &&
            (stepSquared > NEAR_MARGIN * NEAR_MARGIN || near.intersects(entityBox)));
    }

    /**
     * Handles a client portal teleport request.
     * @return null if the player was teleported, otherwise the reason for rejecting the request
     */
    public @Nullable String onPlayerTeleportedInClient(
        ServerPlayer player,
        ResourceKey<Level> dimensionBefore,
        Vec3 eyePosBeforeTeleportation,
        UUID portalId
    ) {
        if (player.getRemovalReason() != null) {
            LOGGER.error("Trying to teleport a removed player {}", player);
            return "player is removed";
        }

        Portal portal = findPortal(player.level().getServer(), dimensionBefore, portalId);

        if (portal == null) {
            REJECTION_LOGGER.lErr(
                LOGGER, "Unable to find portal {} in {} to teleport {}",
                portalId, dimensionBefore.identifier(), player
            );
            // the client has already moved itself, so send it back to the server-side position
            resyncRejectedPlayer(player);
            return "portal not found";
        }
        
        lastTeleportGameTime.put(player, McHelper.getServerGameTime());
        
        Vec3 oldFeetPos = eyePosBeforeTeleportation.subtract(McHelper.getEyeOffset(player));
        
        String failReason = validatePlayerTeleportationAndGetReason(
            player, dimensionBefore, oldFeetPos, portal
        );
        if (failReason == null) {
            if (isTeleporting(player)) {
                LOGGER.info("{} is teleporting frequently", player);
            }
            
            notifyChasersForPlayer(player, portal);
            
            ResourceKey<Level> dimensionTo = portal.getDestDim();
            Vec3 newEyePos = portal.transformPoint(eyePosBeforeTeleportation);
            
            recordLastPosition(player, dimensionBefore, oldFeetPos);
            
            teleportPlayer(player, dimensionTo, newEyePos);
            
            portal.onEntityTeleportedOnServer(player);
            
            ScaleUtils.onServerEntityTeleported(player, portal);
            if (portal.hasScaling() && portal.isTeleportChangesScale()) {
                // Keeping the eyes at the exit moves the feet after teleportPlayer reset them.
                McHelper.adjustVehicle(player);
                player.connection.resetPosition();
            }
            
            if (portal.getTeleportChangesGravity()) {
                Direction oldGravityDir = GravityChangerInterface.invoker.getGravityDirection(player);
                GravityChangerInterface.invoker.setBaseGravityDirectionServer(
                    player, portal.getTransformedGravityDirection(oldGravityDir)
                );
            }
            
        }
        else {
            REJECTION_LOGGER.lErr(
                LOGGER, "Player {} {} {} cannot teleport through portal {}\nReason: {}",
                player, player.level().dimension().identifier(), player.position(),
                portal, failReason
            );
            resyncRejectedPlayer(player);
        }
        return failReason;
    }

    /**
     * Called for a teleport request with an unknown dimension id.
     */
    public void onInvalidTeleportRequest(ServerPlayer player, String reason) {
        REJECTION_LOGGER.lErr(LOGGER, "Rejected teleport request of {}: {}", player, reason);
        if (player.getRemovalReason() == null) {
            resyncRejectedPlayer(player);
        }
    }

    private static void resyncRejectedPlayer(ServerPlayer player) {
        teleportEntityGeneral(player, player.position(), ((ServerLevel) player.level()));
        ScaleUtils.setBaseScale(player, ScaleUtils.getBaseScale(player));
        GravityChangerInterface.invoker.setBaseGravityDirectionServer(
            player, GravityChangerInterface.invoker.getGravityDirection(player)
        );
    }
    
    private @Nullable Portal findPortal(
        MinecraftServer server,
        ResourceKey<Level> dimensionBefore, UUID portalId
    ) {
        ServerLevel originalWorld = server.getLevel(dimensionBefore);
        
        if (originalWorld == null) {
            LOGGER.error("Missing world {} when finding portal", dimensionBefore.identifier());
            return null;
        }
        
        Entity portalEntity = originalWorld.getEntity(portalId);
        if (portalEntity == null) {
            portalEntity = GlobalPortalStorage.get(originalWorld).data
                .stream().filter(
                    p -> p.getUUID().equals(portalId)
                ).findFirst().orElse(null);
        }
        if (portalEntity == null) {
            return null;
        }
        if (portalEntity instanceof Portal) {
            return ((Portal) portalEntity);
        }
        return null;
    }
    
    public void recordLastPosition(ServerPlayer player, ResourceKey<Level> dim, Vec3 pos) {
        lastPosition.put(
            player, new WithDim<>(dim, pos)
        );
    }
    
    /**
     * @return null if valid. if invalid, it's the reason
     */
    private @Nullable String validatePlayerTeleportationAndGetReason(
        ServerPlayer player,
        ResourceKey<Level> dimensionBefore,
        Vec3 posBefore,
        Portal portal
    ) {
        // Mounted players are validated like everyone else. Upstream skipped every check for a player
        // with a vehicle, which let a client teleport through any portal from anywhere
        // (fix from the 26.3 port by CaseBacon, rules in TeleportRequestCheck).
        boolean posFinite = Double.isFinite(posBefore.x) && Double.isFinite(posBefore.y) && Double.isFinite(posBefore.z);
        return TeleportRequestCheck.getRejectReason(new TeleportRequestCheck.Facts(
            posFinite,
            ((IEServerPlayNetworkHandler) player.connection).ip_hasAwaitingTeleport(),
            player.level().dimension() == dimensionBefore,
            portal.canTeleportEntity(player),
            player.getVehicle() != null,
            posFinite ? player.position().distanceTo(posBefore) : Double.NaN,
            posFinite ? portal.getDistanceToNearestPointInPortal(posBefore) : Double.NaN
        ));
    }
    
    public static boolean canPlayerReachPos(
        ServerPlayer player,
        ResourceKey<Level> dimension,
        Vec3 pos
    ) {
        Vec3 playerPos = player.position();
        if (player.level().dimension() == dimension) {
            if (playerPos.distanceToSqr(pos) < 256) {
                return true;
            }
        }
        return IPMcHelper.getNearbyPortals(player, 20)
            .filter(portal -> portal.getDestDim() == dimension)
            .filter(portal -> portal.canTeleportEntity(player))
            .map(portal -> portal.transformPoint(playerPos))
            .anyMatch(mappedPos -> mappedPos.distanceToSqr(pos) < 256);
    }
    
    public static boolean canPlayerReachBlockEntity(
        ServerPlayer player, BlockEntity blockEntity
    ) {
        Level world = blockEntity.getLevel();
        if (world == null) {
            return false;
        }
        return canPlayerReachPos(
            player, world.dimension(),
            Vec3.atCenterOf(blockEntity.getBlockPos())
        );
    }
    
    public void teleportPlayer(
        ServerPlayer player,
        ResourceKey<Level> dimensionTo,
        Vec3 newEyePos
    ) {
        MinecraftServer server = player.level().getServer();
        Profiler.get().push("portal_teleport");
        
        ServerLevel fromWorld = (ServerLevel) player.level();
        ServerLevel toWorld = server.getLevel(dimensionTo);
        
        if (player.level().dimension() == dimensionTo) {
            McHelper.setEyePos(player, newEyePos, newEyePos);
            McHelper.updateBoundingBox(player);
        }
        else {
            changePlayerDimension(player, fromWorld, toWorld, newEyePos);
        }
        
        McHelper.adjustVehicle(player);
        
        // reset the "authentic" player position as the current position
        player.connection.resetPosition();
        
        PortalCollisionHandler.updateCollidingPortalAfterTeleportation(
            player, newEyePos, newEyePos, 1
        );
        
        Profiler.get().pop();
    }
    
    public void forceTeleportPlayer(
        ServerPlayer player, ResourceKey<Level> dimensionTo, Vec3 newPos
    ) {
        forceTeleportPlayer(
            player, dimensionTo, newPos, true
        );
    }
    
    public void forceTeleportPlayer(
        ServerPlayer player, ResourceKey<Level> dimensionTo, Vec3 newPos,
        boolean sendPacket
    ) {
        if (IPConfig.getConfig().serverTeleportLogging) {
            LOGGER.info(
                "Force teleporting {} to {} {}",
                player, dimensionTo.identifier(), newPos
            );
        }
        
        ServerLevel fromWorld = (ServerLevel) player.level();
        ServerLevel toWorld = player.level().getServer().getLevel(dimensionTo);
        
        if (toWorld == null) {
            LOGGER.error(
                "Cannot teleport player {} to non-existing dimension {}",
                player, dimensionTo.identifier()
            );
            return;
        }
        
        if (player.level().dimension() == dimensionTo) {
            player.setPos(newPos.x, newPos.y, newPos.z);
        }
        else {
            changePlayerDimension(player, fromWorld, toWorld, newPos.add(McHelper.getEyeOffset(player)));
        }
        
        if (sendPacket) {
            player.connection.teleport(
                newPos.x,
                newPos.y,
                newPos.z,
                player.getYRot(),
                player.getXRot()
            );
        }
        
        // reset the "authentic" player position as the current position
        player.connection.resetPosition();
        
        Vec3 newEyePos = McHelper.getEyePos(player);
        PortalCollisionHandler.updateCollidingPortalAfterTeleportation(
            player, newEyePos, newEyePos, 1
        );
        
        ImmPtlChunkTracking.immediatelyUpdateForPlayer(player);
    }
    
    /**
     * {@link ServerPlayer#changeDimension}
     */
    private void changePlayerDimension(
        ServerPlayer player,
        ServerLevel fromWorld,
        ServerLevel toWorld,
        Vec3 newEyePos
    ) {
        // avoid the player from untracking all entities when removing from the old world
        // see MixinChunkMap_E
        teleportingEntities.add(player);
        
        Entity vehicle = player.getVehicle();
        if (vehicle != null) {
            ((IEServerPlayerEntity) player).ip_stopRidingWithoutTeleportRequest();
        }
        
        Vec3 oldPos = player.position();
        
        fromWorld.removePlayerImmediately(player, Entity.RemovalReason.CHANGED_DIMENSION);
        ((IEEntity) player).ip_unsetRemoved();
        
        McHelper.setEyePos(player, newEyePos, newEyePos);
        McHelper.updateBoundingBox(player);
        
        player.setServerLevel(toWorld);
        
        // adds the player
        toWorld.addDuringTeleport(player);
        
        if (vehicle != null) {
            Vec3 offset = McHelper.getVehicleOffsetFromPassenger(vehicle, player);
            Vec3 vehiclePos = player.position().add(offset);
            vehicle = teleportVehicleAcrossDimensions(
                vehicle,
                toWorld.dimension(),
                vehiclePos.add(McHelper.getEyeOffset(vehicle))
            );
            McHelper.setPosAndLastTickPos(
                vehicle,
                player.position().add(offset),
                McHelper.lastTickPosOf(player).add(offset)
            );
            ((IEServerPlayerEntity) player).ip_startRidingWithoutTeleportRequest(vehicle);
            McHelper.adjustVehicle(player);
        }
        
        if (IPConfig.getConfig().serverTeleportLogging) {
            LOGGER.info(
                "{} :: ({} {} {} {})->({} {} {} {})",
                player.getName().getContents(),
                fromWorld.dimension().identifier(),
                oldPos.x(), oldPos.y(), oldPos.z(),
                toWorld.dimension().identifier(),
                (int) player.getX(), (int) player.getY(), (int) player.getZ()
            );
        }
        
        O_O.onPlayerTravelOnServer(
            player,
            fromWorld,
            toWorld
        );
        
        //update advancements
        ((IEServerPlayerEntity) player).portal_worldChanged(fromWorld, oldPos);
    }
    
    private void manageGlobalPortalTeleportation() {
        for (ServerLevel world : MiscHelper.getServer().getAllLevels()) {
            if (GlobalPortalStorage.getGlobalPortals(world).isEmpty()) continue;
            for (Entity entity : world.getAllEntities()) {
                if (!(entity instanceof ServerPlayer)) {
                    Portal collidingPortal = ((IEEntity) entity).ip_getCollidingPortal();
                    
                    if (collidingPortal != null && collidingPortal.getIsGlobal()) {
                        if (shouldEntityTeleport(collidingPortal, entity)) {
                            startTeleportingRegularEntity(collidingPortal, entity);
                        }
                    }
                }
            }
        }
    }
    
    public boolean isTeleporting(Entity entity) {
        return teleportingEntities.contains(entity);
    }
    
    private void teleportRegularEntity(Entity entity, Portal portal, Crossing crossing) {
        Validate.isTrue(!(entity instanceof ServerPlayer));
        // Discard stale crossings without firing the loader's travel event a second time.
        if (entity.isRemoved() || portal.isRemoved() || entity.level() != portal.level() ||
            !portal.isTeleportable() || !portal.allowsEntityAccess(entity)) {
            return;
        }

        long currGameTime = McHelper.getServerGameTime();
        if (isJustTeleported(entity, 1) || entity.isPassenger() || doesEntityClusterContainPlayer(entity) ||
            portal.getDestinationWorld() != crossing.destination()) {
            return;
        }
        Vec3 newEyePos = crossing.exitPosition(entity, portal);
        if (newEyePos == null) {
            return;
        }

        // Prepare every replacement before detaching any passenger, including riders of riders.
        Transfer transfer = null;
        if (crossing.destination() != entity.level()) {
            transfer = Transfer.prepare(entity, crossing.destination());
            if (transfer == null) {
                return;
            }
        }
        this.lastTeleportGameTime.put(entity, currGameTime);
        Vec3 oldPos = entity.position();

        TeleportationUtil.transformEntityVelocity(
            portal, entity, TeleportationUtil.PortalPointVelocity.ZERO, oldPos
        );

        // rotate the facing too (velocity is already rotated), copied into the recreated entity by restoreFrom
        transformRegularEntityRotation(entity, portal);

        if (transfer != null) {
            entity = transfer.move(crossing.destination(), newEyePos);
        }

        McHelper.setEyePos(entity, newEyePos, newEyePos);
        McHelper.updateBoundingBox(entity);
        
        portal.onEntityTeleportedOnServer(entity);
        if (entity.isRemoved()) {
            return; // A portal command may have killed or moved the entity again.
        }
        ScaleUtils.onServerEntityTeleported(entity, portal);

        // Snap to the final feet position after scaling, avoiding interpolation through unloaded chunks.
        McHelper.sendToTrackers(
            entity,
            McRemoteProcedureCall.createPacketToSendToClient(
                "qouteall.imm_ptl.core.teleportation.ClientTeleportationManager.RemoteCallables.updateEntityPos",
                entity.level().dimension(),
                entity.getId(),
                entity.position()
            )
        );

        // keep the arrival area simulated for a while, even when no player is in that dimension
        // (otherwise the entity freezes until a player enters, see PortalSimulationTickets)
        PortalSimulationTickets.onEntityTeleported(entity, portal);

        // a new entity may be created
        this.lastTeleportGameTime.put(entity, currGameTime);
    }

    private static void transformRegularEntityRotation(Entity entity, Portal portal) {
        if (portal.getRotation() == null) {
            return;
        }
        // projectiles derive their rotation from the (already transformed) velocity, with their own yaw convention
        if (entity instanceof Projectile) {
            return;
        }
        float oldYaw = entity.getYRot();
        Vec3 newLook = portal.transformLocalVecNonScale(Vec3.directionFromRotation(entity.getXRot(), oldYaw));
        float newYaw = (float) (Math.atan2(-newLook.x, newLook.z) * (180.0 / Math.PI));
        float newPitch = (float) (Math.asin(Math.max(-1, Math.min(1, -newLook.y))) * (180.0 / Math.PI));
        float yawDelta = newYaw - oldYaw;
        entity.setYRot(newYaw);
        entity.setXRot(newPitch);
        entity.yRotO = newYaw;
        entity.xRotO = newPitch;
        entity.setYHeadRot(entity.getYHeadRot() + yawDelta);
        if (entity instanceof net.minecraft.world.entity.LivingEntity living) {
            living.yBodyRot += yawDelta;
            living.yBodyRotO = living.yBodyRot;
        }
    }
    
    private record Crossing(Vec3 from, Vec3 to, Vec3 position, int tick, ServerLevel destination) {
        @Nullable Vec3 exitPosition(Entity entity, Portal portal) {
            // Accept only the captured segment or its immediate, continuous successor.
            boolean advanced = entity.tickCount == tick + 1;
            if (advanced) {
                if (!McHelper.lastTickPosOf(entity).equals(position) ||
                    position.distanceToSqr(entity.position()) > MAX_STEP_SQUARED) {
                    return null;
                }
            }
            else if (entity.tickCount != tick || !entity.position().equals(position)) {
                return null;
            }

            Vec3 hit = portal.rayTrace(from, to);
            Vec3 direction = to.subtract(from);
            if (hit == null && entity instanceof Projectile && advanced) {
                // The projectile look-ahead is a prediction. A block may have stopped it.
                Vec3 now = entity.getEyePosition();
                hit = portal.rayTrace(to, now);
                direction = now.subtract(to);
            }
            if (hit == null) {
                return null;
            }
            // The exit nudge is in destination space, including for half-turns and 3D portals.
            Vec3 outgoing = portal.transformLocalVecNonScale(direction.normalize());
            return portal.transformPoint(hit).add(outgoing.scale(0.05));
        }
    }

    private record Transfer(Entity original, Entity replacement, List<Transfer> passengers) {
        static @Nullable Transfer prepare(Entity entity, ServerLevel destination) {
            if (entity.isRemoved() || entity instanceof Player || destination.getEntity(entity.getUUID()) != null) {
                return null;
            }
            Entity replacement = entity.getType().create(destination, EntitySpawnReason.LOAD);
            if (replacement == null) {
                return null;
            }
            List<Transfer> passengers = new ArrayList<>();
            for (Entity passenger : entity.getPassengers()) {
                Transfer child = prepare(passenger, destination);
                if (child == null) {
                    return null;
                }
                passengers.add(child);
            }
            return new Transfer(entity, replacement, passengers);
        }

        Entity move(ServerLevel destination, Vec3 eyePos) {
            original.unRide();
            moveRecreatedEntity(original, replacement, destination, eyePos);
            for (Transfer child : passengers) {
                child.move(destination, eyePos).startRiding(replacement, true, false);
            }
            return replacement;
        }
    }

    private static void moveRecreatedEntity(Entity original, Entity replacement, ServerLevel destination, Vec3 eyePos) {
        replacement.restoreFrom(original);
        replacement.setId(original.getId());
        McHelper.setEyePos(replacement, eyePos, eyePos);
        McHelper.updateBoundingBox(replacement);
        replacement.setYHeadRot(original.getYHeadRot());
        original.remove(Entity.RemovalReason.CHANGED_DIMENSION);
        destination.addDuringTeleport(replacement);
    }

    /**
     * {@link Entity#changeDimension}
     * Sometimes resuing the same entity object is problematic
     * because entity's AI related things may have world reference inside
     */
    @SuppressWarnings({"resource", "UnnecessaryLocalVariable"})
    public Entity changeEntityDimension(
        Entity entity,
        ResourceKey<Level> toDimension,
        Vec3 newEyePos,
        boolean recreateEntity
    ) {
        if (entity.getRemovalReason() != null) {
            LOGGER.error("Trying to teleport a removed entity {}", entity, new Throwable());
            return entity;
        }
        
        MinecraftServer server = entity.level().getServer();
        Validate.notNull(server, "server is null");
        
        ServerLevel fromWorld = (ServerLevel) entity.level();
        ServerLevel toWorld = server.getLevel(toDimension);
        
        if (toWorld == null) {
            LOGGER.error(
                "Invalid dest dimension {} to teleport entity {} to",
                toDimension.identifier(), entity
            );
            return entity;
        }
        
        entity.unRide();
        
        if (recreateEntity) {
            Entity oldEntity = entity;
            Entity newEntity;
            newEntity = entity.getType().create(toWorld, EntitySpawnReason.LOAD);
            if (newEntity == null) {
                return oldEntity;
            }
            
            moveRecreatedEntity(oldEntity, newEntity, toWorld, newEyePos);
            return newEntity;
        }
        else {
            entity.remove(Entity.RemovalReason.CHANGED_DIMENSION);
            ((IEEntity) entity).ip_unsetRemoved();
            
            McHelper.setEyePos(entity, newEyePos, newEyePos);
            McHelper.updateBoundingBox(entity);
            
            ((IEEntity) entity).ip_setWorld(toWorld);
            
            toWorld.addDuringTeleport(entity);
            
            Validate.isTrue(!entity.isRemoved());
            
            return entity;
        }
    }
    
    public Entity teleportVehicleAcrossDimensions(
        Entity entity,
        ResourceKey<Level> toDimension,
        Vec3 newEyePos
    ) {
        // avoid sending the remove entity packet
        teleportingEntities.add(entity);
        
        ServerLevel fromWorld = (ServerLevel) entity.level();
        ServerLevel toWorld = MiscHelper.getServer().getLevel(toDimension);
        
        Entity oldEntity = entity;
        Entity newEntity;
        newEntity = entity.getType().create(toWorld, EntitySpawnReason.LOAD);
        Validate.isTrue(newEntity != null);
        
        newEntity.restoreFrom(oldEntity);
        newEntity.setId(oldEntity.getId());
        McHelper.setEyePos(newEntity, newEyePos, newEyePos);
        McHelper.updateBoundingBox(newEntity);
        newEntity.setYHeadRot(oldEntity.getYHeadRot());
        
        oldEntity.remove(Entity.RemovalReason.CHANGED_DIMENSION);
        ((IEEntity) oldEntity).ip_unsetRemoved();
        
        toWorld.addDuringTeleport(newEntity);
        
        return newEntity;
    }
    
    private boolean doesEntityClusterContainPlayer(Entity entity) {
        if (entity instanceof Player) {
            return true;
        }
        List<Entity> passengerList = entity.getPassengers();
        if (passengerList.isEmpty()) {
            return false;
        }
        return passengerList.stream().anyMatch(this::doesEntityClusterContainPlayer);
    }
    
    public boolean isJustTeleported(Entity entity, long valveTickTime) {
        long currGameTime = McHelper.getServerGameTime();
        Long lastTeleportGameTime = this.lastTeleportGameTime.getOrDefault(entity, -100000L);
        return currGameTime - lastTeleportGameTime < valveTickTime;
    }
    
    public static Entity teleportEntityGeneral(Entity entity, Vec3 targetPos, ServerLevel targetWorld) {
        if (entity instanceof ServerPlayer serverPlayer) {
            of(serverPlayer.level().getServer()).forceTeleportPlayer(
                serverPlayer, targetWorld.dimension(), targetPos
            );
            return entity;
        }
        else {
            return teleportRegularEntityTo(entity, targetWorld.dimension(), targetPos);
        }
    }
    
    @SuppressWarnings("unchecked")
    public static <E extends Entity> E teleportRegularEntityTo(
        E entity, ResourceKey<Level> targetDim, Vec3 targetPos
    ) {
        if (entity.level().dimension() == targetDim) {
            entity.snapTo(
                targetPos.x,
                targetPos.y,
                targetPos.z,
                entity.getYRot(),
                entity.getXRot()
            );
            entity.setYHeadRot(entity.getYRot());
            return entity;
        }
        
        return (E) of(entity.level().getServer()).changeEntityDimension(
            entity,
            targetDim,
            targetPos.add(McHelper.getEyeOffset(entity)),
            true
        );
    }
    
    // make the mobs chase the player through portal
    // (only works in simple cases)
    private static void notifyChasersForPlayer(
        ServerPlayer player,
        Portal portal
    ) {
        List<Mob> chasers = McHelper.findEntitiesRough(
            Mob.class,
            player.level(),
            player.position(),
            1,
            e -> e.getTarget() == player
        );
        
        for (Mob chaser : chasers) {
            chaser.setTarget(null);
            notifyChaser(player, portal, chaser);
        }
    }
    
    private static void notifyChaser(
        ServerPlayer player,
        Portal portal,
        Mob chaser
    ) {
        Vec3 targetPos = player.position().add(portal.getNormal().scale(-0.1));
        
        UUID chaserId = chaser.getUUID();
        ServerLevel destWorld = ((ServerLevel) portal.getDestinationWorld());
        
        ServerTaskList.of(player.level().getServer()).addTask(MyTaskList.withRetryNumberLimit(
            140,
            () -> {
                if (chaser.isRemoved()) {
                    // the chaser teleported
                    Entity newChaser = destWorld.getEntity(chaserId);
                    if (newChaser instanceof Mob) {
                        ((Mob) newChaser).setTarget(player);
                        return true;
                    }
                    else {
                        return false;
                    }
                }
                
                if (chaser.position().distanceTo(targetPos) < 2) {
                    chaser.getMoveControl().setWantedPosition(
                        targetPos.x, targetPos.y, targetPos.z, 1
                    );
                }
                else {
                    @Nullable
                    Path path = chaser.getNavigation().createPath(
                        BlockPos.containing(targetPos), 0
                    );
                    chaser.getNavigation().moveTo(path, 1);
                }
                return false;
            },
            () -> {}
        ));
    }
    
    private void evacuatePlayersFromDimension(ServerLevel world) {
        // teleportation modifies the player list
        List<ServerPlayer> players = new ArrayList<>(
            MiscHelper.getServer().getPlayerList().getPlayers()
        );
        for (ServerPlayer player : players) {
            if (player.level().dimension() == world.dimension()) {
                ServerLevel overWorld = McHelper.getOverWorldOnServer();
                BlockPos spawnPos = overWorld.getRespawnData().pos();
                
                forceTeleportPlayer(
                    player, Level.OVERWORLD, Vec3.atCenterOf(spawnPos)
                );
                
                player.sendSystemMessage(Component.literal(
                    "Teleported to spawn pos because dimension %s had been removed".formatted(world.dimension().identifier())
                ));
            }
        }
    }
}
