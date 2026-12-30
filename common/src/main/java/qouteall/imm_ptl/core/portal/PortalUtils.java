package qouteall.imm_ptl.core.portal;

import com.mojang.datafixers.util.Pair;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;
import qouteall.q_misc_util.my_util.RayTraceResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

public class PortalUtils {
    /**
     * Note: It only considers portals. It does not consider blocks and other entities.
     * Note: Invisible portals are also considered in raytracing. For visible-only use the predicate.
     */
    @NotNull
    public static Optional<Pair<Portal, RayTraceResult>> raytracePortals(
        Level world, Vec3 from, Vec3 to,
        boolean includeGlobalPortal,
        Predicate<Portal> predicate
    ) {
        return lenientRayTracePortals(world, from, to, includeGlobalPortal, predicate, 0.001);
    }
    
    @NotNull
    public static Optional<Pair<Portal, RayTraceResult>> lenientRayTracePortals(
        Level world, Vec3 from, Vec3 to, boolean includeGlobalPortal,
        Predicate<Portal> predicate, double leniency
    ) {
        List<Portal> local = McHelper.getEntitiesNearby(world, from, Portal.class, from.distanceTo(to));
        List<Portal> global = includeGlobalPortal ? GlobalPortalStorage.getGlobalPortals(world) : List.of();
        // This runs for every pick. Only allocate a pair for the winner and keep
        // the original encounter order (local first) when hit distances tie.
        Portal closest = null;
        RayTraceResult nearest = null;
        double best = Double.POSITIVE_INFINITY;
        int localCount = local.size();
        for (int i = 0, n = localCount + global.size(); i < n; i++) {
            Portal portal = i < localCount ? local.get(i) : global.get(i - localCount);
            RayTraceResult hit = portal.generalRayTrace(from, to, leniency);
            if (hit == null || !predicate.test(portal)) continue;
            double distance = hit.hitPos().distanceToSqr(from);
            if (distance < best) {
                best = distance;
                closest = portal;
                nearest = hit;
            }
        }
        return nearest == null ? Optional.empty() : Optional.of(new Pair<>(closest, nearest));
    }

    public static Optional<Pair<Portal, RayTraceResult>> raytracePortalFromEntityView(
        Entity player, float partialTick, double maxDistance, boolean includeGlobalPortal,
        Predicate<Portal> predicate
    ) {
        Vec3 from = player.getEyePosition(partialTick);
        Vec3 to = from.add(player.getViewVector(partialTick).scale(maxDistance));
        Level world = player.level();
        return raytracePortals(world, from, to, includeGlobalPortal, predicate);
    }
    
    public static record PortalAwareRaytraceResult(
        Level world,
        @NotNull BlockHitResult hitResult,
        List<Portal> portalsPassingThrough
    ) {}
    
    @Nullable
    public static PortalAwareRaytraceResult portalAwareRayTrace(
        Entity entity, double maxDistance
    ) {
        return portalAwareRayTrace(
            entity.level(),
            entity.getEyePosition(),
            entity.getViewVector(1),
            maxDistance,
            entity
        );
    }
    
    @Nullable
    public static PortalAwareRaytraceResult portalAwareRayTrace(
        Level world,
        Vec3 startingPoint,
        Vec3 direction,
        double maxDistance,
        Entity entity
    ) {
        return portalAwareRayTrace(world, startingPoint, direction, maxDistance, entity, List.of());
    }
    
    @Nullable
    public static PortalAwareRaytraceResult portalAwareRayTrace(
        Level world,
        Vec3 startingPoint,
        Vec3 direction,
        double maxDistance,
        Entity entity,
        ClipContext.Block clipContextBlock
    ) {
        return portalAwareRayTrace(
            world, startingPoint, direction, maxDistance, entity,
            clipContextBlock, List.of()
        );
    }
    
    @Nullable
    public static PortalAwareRaytraceResult portalAwareRayTrace(
        Level world,
        Vec3 startingPoint,
        Vec3 direction,
        double maxDistance,
        Entity entity,
        @NotNull List<Portal> portalsPassingThrough
    ) {
        return portalAwareRayTrace(
            world, startingPoint, direction, maxDistance, entity,
            ClipContext.Block.OUTLINE, portalsPassingThrough
        );
    }
    
    @Nullable
    public static PortalAwareRaytraceResult portalAwareRayTrace(
        Level world, Vec3 startingPoint, Vec3 direction, double maxDistance,
        Entity entity, ClipContext.Block clipContextBlock,
        @NotNull List<Portal> portalsPassingThrough
    ) {
        return portalAwareRayTraceFull(
            world, startingPoint, direction, maxDistance,
            entity,
            clipContextBlock, ClipContext.Fluid.NONE,
            portalsPassingThrough, 5
        );
    }
    
    @Nullable
    public static PortalAwareRaytraceResult portalAwareRayTraceFull(
        Level world, Vec3 startingPoint, Vec3 direction, double maxDistance,
        Entity entity,
        ClipContext.Block clipContextBlock,
        ClipContext.Fluid clipContextFluid,
        @NotNull List<Portal> portalsPassingThrough,
        int maxPortalLayer
    ) {
        if (portalsPassingThrough.size() > maxPortalLayer) {
            return null;
        }
        
        Vec3 endingPoint = startingPoint.add(direction.scale(maxDistance));
        Optional<Pair<Portal, RayTraceResult>> portalHit = raytracePortals(
            world, startingPoint, endingPoint, true,
            p -> {
                if (entity instanceof Player player) {
                    return p.isInteractableBy(player);
                }
                else {
                    return p.isVisible() && p.hasDestinationDimension();
                }
            }
        );
        
        ClipContext context = new ClipContext(
            startingPoint,
            endingPoint,
            clipContextBlock,
            clipContextFluid,
            entity
        );
        BlockHitResult blockHitResult = world.clip(context);
        
        double portalDistance = portalHit.isPresent()
            ? portalHit.get().getSecond().hitPos().distanceTo(startingPoint) : Double.POSITIVE_INFINITY;
        // Prefer the portal when its surface coincides with a block face.
        if (blockHitResult.getType() == HitResult.Type.BLOCK
            && portalDistance >= blockHitResult.getLocation().distanceTo(startingPoint) + 0.0001) {
            return new PortalAwareRaytraceResult(world, blockHitResult, portalsPassingThrough);
        }
        double remaining = maxDistance - portalDistance;
        if (portalHit.isEmpty() || remaining <= 0 || portalsPassingThrough.size() >= maxPortalLayer) {
            return null;
        }

        Portal portal = portalHit.get().getFirst();
        Vec3 destination = portal.transformPoint(portalHit.get().getSecond().hitPos());
        Vec3 newDirection = portal.transformLocalVecNonScale(direction);
        // The surface normal belongs to the entry world. Move along the exit
        // ray instead, keeping the end of the ray at the original reach limit.
        double offset = Math.min(0.001, remaining);
        Vec3 newStartingPoint = destination.add(newDirection.scale(offset));
        List<Portal> path = new ArrayList<>(portalsPassingThrough.size() + 1);
        path.addAll(portalsPassingThrough);
        path.add(portal);
        return portalAwareRayTraceFull(
            portal.getDestinationWorld(), newStartingPoint, newDirection, remaining - offset,
            entity, clipContextBlock, clipContextFluid, path, maxPortalLayer
        );
    }
}
