package qouteall.imm_ptl.core.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlClientChunkMap;
import qouteall.imm_ptl.core.ducks.IEClientWorld;
import qouteall.imm_ptl.core.ducks.IEEntity;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.render.context_management.RenderStates;
import qouteall.q_misc_util.my_util.LimitedLogger;

import java.util.List;
import java.util.Map;

@Mixin(ClientLevel.class)
public abstract class MixinClientLevel implements IEClientWorld {
    
    private List<Portal> portal_globalPortals;
    
    private static final LimitedLogger limitedLogger = new LimitedLogger(100);
    
    @Shadow
    @Final
    @Mutable
    private ClientPacketListener connection;
    
    @Mutable
    @Shadow
    @Final
    private ClientChunkCache chunkSource;
    
    @Shadow
    public abstract Entity getEntity(int id);
    
    @Shadow
    @Final
    private Minecraft minecraft;
    
    @Shadow
    @Final
    private EntityTickList tickingEntities;
    
    @Shadow
    protected abstract Map<MapId, MapItemSavedData> getAllMapData();
    
    @Shadow
    protected abstract void addMapData(Map<MapId, MapItemSavedData> map);
    
    @Shadow
    @Final
    private BlockStatePredictionHandler blockStatePredictionHandler;
    
    @Shadow
    @Final
    @Mutable
    private TickRateManager tickRateManager;
    
    @Override
    public List<Portal> ip_getGlobalPortals() {
        return portal_globalPortals;
    }
    
    @Override
    public void ip_setGlobalPortals(List<Portal> arg) {
        portal_globalPortals = arg;
    }
    
    //use my client chunk manager
    @Inject(
        method = "<init>",
        at = @At("RETURN")
    )
    void onConstructed(
        ClientPacketListener clientPacketListener, ClientLevel.ClientLevelData clientLevelData,
        ResourceKey resourceKey, Holder holder, int loadDistance, int simulationDistance,
        LevelExtractor levelExtractor, boolean isDebug, long biomeZoomSeed, int seaLevel, CallbackInfo ci
    ) {
        ClientLevel clientWorld = (ClientLevel) (Object) this;
        ClientChunkCache myClientChunkManager =
            new ImmPtlClientChunkMap(clientWorld, loadDistance);
        chunkSource = myClientChunkManager;
    }
    
    // avoid entity duplicate when an entity travels
    @Inject(
        method = "addEntity",
        at = @At("TAIL")
    )
    private void onOnEntityAdded(Entity entityIn, CallbackInfo ci) {
        if (ClientWorldLoader.getIsInitialized()) {
            for (ClientLevel world : ClientWorldLoader.getClientWorlds()) {
                if (world != (Object) this) {
                    world.removeEntity(entityIn.getId(), Entity.RemovalReason.DISCARDED);
                }
            }
        }
    }
    
    /**
     * If the player goes into a portal when the other side chunk is not yet loaded
     * freeze the player so the player won't drop
     * {@link net.minecraft.client.player.LocalPlayer#tick()}
     */
    @Inject(
        method = "Lnet/minecraft/client/multiplayer/ClientLevel;hasChunk(II)Z",
        at = @At("HEAD"),
        cancellable = true
    )
    private void onHasChunk(int chunkX, int chunkZ, CallbackInfoReturnable<Boolean> cir) {
        if (IPGlobal.tickOnlyIfChunkLoaded) {
            LevelChunk chunk = chunkSource.getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
            if (chunk == null || chunk instanceof EmptyLevelChunk) {
                cir.setReturnValue(false);
            }
        }
    }
    
    // for debug
    @Inject(method = "Lnet/minecraft/client/multiplayer/ClientLevel;toString()Ljava/lang/String;", at = @At("HEAD"), cancellable = true)
    private void onToString(CallbackInfoReturnable<String> cir) {
        ClientLevel this_ = (ClientLevel) (Object) this;
        cir.setReturnValue("ClientWorld " + this_.dimension().identifier());
    }
    
    @Inject(
        method = "tickNonPassenger",
        at = @At("HEAD")
    )
    private void onTickNonPassenger(Entity entity, CallbackInfo ci) {
        // this should be done right before setting last tick pos to this tick pos
        ((IEEntity) entity).ip_tickCollidingPortal();
    }
    
    @Override
    public void ip_resetWorldRendererRef() {
        // 26.x: ClientLevel no longer references a LevelRenderer (only a LevelExtractor), nothing to reset
    }
    
    @Override
    public EntityTickList ip_getEntityList() {
        return tickingEntities;
    }
    
    @Override
    public Map<MapId, MapItemSavedData> ip_getAllMapData() {
        return getAllMapData();
    }
    
    @Override
    public void ip_addMapData(Map<MapId, MapItemSavedData> map) {
        addMapData(map);
    }
    
    @Override
    public BlockStatePredictionHandler ip_getBlockStatePredictionHandler() {
        return blockStatePredictionHandler;
    }
    
    @Override
    public void ip_setTickRateManager(TickRateManager cond) {
        tickRateManager = cond;
    }

    // A packet or entity can emit effects outside the remote world's tick, or
    // across a long same-world link. Keep vanilla's particle quality checks.
    @ModifyExpressionValue(
        method = "doAddParticle",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/Vec3;distanceToSqr(DDD)D")
    )
    private double ip_includePortalCameras(
        double distance,
        @Local(argsOnly = true, ordinal = 0) double x,
        @Local(argsOnly = true, ordinal = 1) double y,
        @Local(argsOnly = true, ordinal = 2) double z
    ) {
        return RenderStates.particleViews.distanceSquared(((ClientLevel) (Object) this).dimension(), x, y, z, distance);
    }

    // Use the remote tick's camera even before its first rendered frame.
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(
        method = "doAddParticle",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;position()Lnet/minecraft/world/phys/Vec3;")
    )
    private net.minecraft.world.phys.Vec3 ip_particleCameraPos(
        net.minecraft.client.Camera camera,
        com.llamalad7.mixinextras.injector.wrapoperation.Operation<net.minecraft.world.phys.Vec3> original
    ) {
        net.minecraft.world.phys.Vec3 center = ClientWorldLoader.remoteParticleCenter;
        return center != null ? center : original.call(camera);
    }
}
