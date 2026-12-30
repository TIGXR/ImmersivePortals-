package qouteall.imm_ptl.core.block_manipulation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.apache.commons.lang3.Validate;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.portal.Mirror;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalPlaceholderBlock;
import qouteall.imm_ptl.core.portal.PortalUtils;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;
import qouteall.q_misc_util.Tuple;

import java.util.UUID;
import java.util.function.Supplier;

public class BlockManipulationClient {
    public static ResourceKey<Level> remotePointedDim;
    public static HitResult remoteHitResult;
    private static UUID targetedPortal;

    // Several views can share a client level. Only the face under the cursor
    // owns this outline. Never replace Minecraft.hitResult during rendering.
    @Nullable
    public static HitResult outlineForView(@Nullable HitResult vanilla) {
        if (!PortalRendering.isRendering()) return vanilla;
        if (targetedPortal == null || PortalRendering.shouldHideLocalPlayer()) return null;
        Portal view = PortalRendering.getRenderingPortal();
        if (view instanceof Mirror || view.isRemoved() || view.getDestDim() != remotePointedDim) return null;
        return matchingOutline(targetedPortal, view.getUUID(), PortalRendering.getPortalLayer(), remoteHitResult);
    }

    @Nullable
    static HitResult matchingOutline(UUID target, UUID view, int depth, @Nullable HitResult hit) {
        return depth == 1 && view.equals(target) && hit instanceof BlockHitResult && hit.getType() == HitResult.Type.BLOCK
            ? hit : null;
    }
    
    public static boolean isPointingToPortal() {
        return remotePointedDim != null && ClientWorldLoader.hasDimension(remotePointedDim);
    }
    
    @Nullable
    public static ClientLevel getRemotePointedWorld() {
        if (remotePointedDim == null) {
            return null;
        }
        return ClientWorldLoader.getOptionalWorld(remotePointedDim);
    }
    
    private static BlockHitResult createMissedHitResult(Vec3 from, Vec3 to) {
        Vec3 dir = to.subtract(from).normalize();
        
        return BlockHitResult.miss(to, Direction.getApproximateNearest(dir.x, dir.y, dir.z), BlockPos.containing(to));
    }
    
    private static boolean hitResultIsMissedOrNull(HitResult bhr) {
        return bhr == null || bhr.getType() == HitResult.Type.MISS;
    }
    
    public static void clearTarget() {
        targetedPortal = null;
        remotePointedDim = null;
        remoteHitResult = null;
    }

    public static void updatePointedBlock(float partialTick) {
        clearTarget();

        Minecraft client = Minecraft.getInstance();
        if (client.gameMode == null || client.level == null || client.player == null) {
            return;
        }
        
        if (!BlockManipulationServer.canDoCrossPortalInteractionEvent.invoker().test(client.player)) {
            return;
        }
        
        // A detached third-person camera can be several blocks behind the player.
        // Compare and continue the same eye ray used for the local pick.
        Vec3 eye = client.player.getEyePosition(partialTick);
        Vec3 end = eye.add(client.player.getViewVector(partialTick).scale(client.player.blockInteractionRange()));
        var nearest = PortalUtils.raytracePortals(
            client.player.level(), eye, end, true, portal -> portal.isInteractableBy(client.player)
        ).orElse(null);
        if (nearest == null) return;
        Vec3 hit = nearest.getSecond().hitPos();
        if (eye.distanceTo(hit) >= getCurrentTargetDistance(client, eye) + 0.2) return;

        client.hitResult = createMissedHitResult(eye, hit);
        updateTargetedBlockThroughPortal(hit, end, nearest.getFirst());
    }

    private static double getCurrentTargetDistance(Minecraft client, Vec3 eye) {
        if (hitResultIsMissedOrNull(client.hitResult)) {
            return Double.POSITIVE_INFINITY;
        }
        if (client.hitResult instanceof BlockHitResult block
            && client.level.getBlockState(block.getBlockPos()).getBlock() == PortalPlaceholderBlock.instance) {
            return Double.POSITIVE_INFINITY;
        }
        return eye.distanceTo(client.hitResult.getLocation());
    }

    private static void updateTargetedBlockThroughPortal(Vec3 hit, Vec3 endPoint, Portal portal) {
        Minecraft client = Minecraft.getInstance();
        Vec3 from = portal.transformPoint(hit);
        Vec3 to = portal.transformPoint(endPoint);
        // Back up slightly so a block flush with the exit is hit on its outside face.
        Vec3 correctedStart = from.subtract(to.subtract(from).scale(0.0015));

        ClipContext context = new ClipContext(
            from,
            to,
            ClipContext.Block.OUTLINE,
            ClipContext.Fluid.NONE,
            client.player
        );
        
        ClientLevel world = ClientWorldLoader.getOptionalWorld(portal.getDestDim());
        if (world == null) return;
        
        remoteHitResult = BlockGetter.traverseBlocks(
            from, to,
            context,
            (rayTraceContext, blockPos) -> {
                BlockState blockState = world.getBlockState(blockPos);
                
                if (blockState.getBlock() == PortalPlaceholderBlock.instance) {
                    return null;
                }
                if (blockState.getBlock() == Blocks.BARRIER) {
                    return null;
                }
                
                // This selection pass uses Fluid.NONE. Bucket use has a separate fluid trace.
                VoxelShape shape = rayTraceContext.getBlockShape(blockState, world, blockPos);
                return world.clipWithInteractionOverride(correctedStart, to, blockPos, shape, blockState);
            },
            (rayTraceContext) -> {
                Vec3 vec3d = rayTraceContext.getFrom().subtract(rayTraceContext.getTo());
                return BlockHitResult.miss(
                    rayTraceContext.getTo(),
                    Direction.getApproximateNearest(vec3d.x, vec3d.y, vec3d.z),
                    BlockPos.containing(rayTraceContext.getTo())
                );
            }
        );
        
        // A miss also carries an endpoint block position. A solid block there
        // does not make it a hit, even at the minimum build height.
        if (!(remoteHitResult instanceof BlockHitResult result) || result.getType() != HitResult.Type.BLOCK
            || world.getBlockState(result.getBlockPos()).isAir()) {
            return;
        }
        if (result.getLocation().y < world.getMinY() + 0.1) {
            remoteHitResult = result.withDirection(Direction.DOWN);
        }
        remotePointedDim = portal.getDestDim();
        targetedPortal = portal.getUUID();
    }

    /**
     * It will not switch the dimension of client player
     */
    public static <T> T withSwitchedContext(
        Supplier<T> func, boolean transformHitResult
    ) {
        Validate.notNull(remoteHitResult);
        
        ClientLevel remoteWorld = getRemotePointedWorld();
        Validate.notNull(remoteWorld);
        
        HitResult effectiveHitResult;
        
        if (transformHitResult && (remoteHitResult instanceof BlockHitResult blockHitResult)) {
            Tuple<BlockHitResult, ResourceKey<Level>> r =
                BlockManipulationServer.getHitResultForPlacing(remoteWorld, blockHitResult);
            effectiveHitResult = r.getA();
            remoteWorld = ClientWorldLoader.getWorld(r.getB());
            Validate.notNull(remoteWorld);
            Validate.notNull(effectiveHitResult);
        }
        else {
            effectiveHitResult = remoteHitResult;
        }
        
        return ClientWorldLoader.withSwitchedWorld(
            remoteWorld, () -> {
                Minecraft client = Minecraft.getInstance();
                HitResult originalHitResult = client.hitResult;
                client.hitResult = effectiveHitResult;
                try {
                    return func.get();
                }
                finally {
                    client.hitResult = originalHitResult;
                }
            }
        );
    }

    @Nullable
    public static String getDebugString() {
        if (remotePointedDim == null) {
            return null;
        }
        if (remoteHitResult instanceof BlockHitResult blockHitResult) {
            return "Point:%s %d %d %d".formatted(
                remotePointedDim.identifier(),
                blockHitResult.getBlockPos().getX(),
                blockHitResult.getBlockPos().getY(),
                blockHitResult.getBlockPos().getZ()
            );
        }
        else {
            return null;
        }
    }
}
