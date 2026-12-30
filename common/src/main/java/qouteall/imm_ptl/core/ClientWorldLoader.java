package qouteall.imm_ptl.core;

import net.minecraft.util.profiling.Profiler;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import qouteall.dimlib.api.event.DimLibEvent;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.phys.Vec3;
import org.apache.commons.lang3.Validate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qouteall.dimlib.api.DimensionAPI;
import qouteall.imm_ptl.core.block_manipulation.BlockManipulationClient;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlClientChunkMap;
import qouteall.imm_ptl.core.ducks.IECamera;
import qouteall.imm_ptl.core.ducks.IEClientPlayNetworkHandler;
import qouteall.imm_ptl.core.ducks.IEClientWorld;
import qouteall.imm_ptl.core.ducks.IEMinecraftClient;
import qouteall.imm_ptl.core.ducks.IEParticleManager;
import qouteall.imm_ptl.core.ducks.IEWorld;
import qouteall.imm_ptl.core.ducks.IEWorldRenderer;
import qouteall.imm_ptl.core.mixin.client.accessor.IEClientLevelData;
import qouteall.imm_ptl.core.mixin.client.accessor.IEClientLevel_Accessor;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.render.context_management.DimensionRenderHelper;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;
import qouteall.imm_ptl.core.render.context_management.RenderStates;
import qouteall.q_misc_util.Helper;
import qouteall.q_misc_util.my_util.CountDownInt;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

@SuppressWarnings("resource")
public class ClientWorldLoader {
    private static final Logger LOGGER = LoggerFactory.getLogger(ClientWorldLoader.class);
    
    private static final CountDownInt LOG_LIMIT = new CountDownInt(20);
    
    public static final DimLibEvent<Consumer<ResourceKey<Level>>> CLIENT_DIMENSION_DYNAMIC_REMOVE_EVENT =
        Helper.createConsumerEvent();
    public static final DimLibEvent<Consumer<ClientLevel>> CLIENT_WORLD_LOAD_EVENT =
        Helper.createConsumerEvent();
    
    private static final Map<ResourceKey<Level>, ClientLevel> CLIENT_WORLD_MAP =
        new Object2ObjectOpenHashMap<>();
    public static final Map<ResourceKey<Level>, LevelRenderer> WORLD_RENDERER_MAP =
        new Object2ObjectOpenHashMap<>();
    // 26.x: each ClientLevel is bound to a LevelExtractor (which feeds the LevelRenderer of the same dimension)
    public static final Map<ResourceKey<Level>, LevelExtractor> WORLD_EXTRACTOR_MAP =
        new Object2ObjectOpenHashMap<>();
    // each dimension has its own particle engine
    public static final Map<ResourceKey<Level>, net.minecraft.client.particle.ParticleEngine> PARTICLE_ENGINE_MAP =
        new Object2ObjectOpenHashMap<>();
    // O(1) reverse maps for MixinMinecraft.ip_setWorldRenderer (hot path on every withSwitchedWorld / crossing)
    private static final Map<LevelRenderer, LevelExtractor> RENDERER_TO_EXTRACTOR =
        new java.util.IdentityHashMap<>();
    private static final Map<LevelRenderer, net.minecraft.client.particle.ParticleEngine> RENDERER_TO_PARTICLE_ENGINE =
        new java.util.IdentityHashMap<>();
    public static final Map<ResourceKey<Level>, DimensionRenderHelper> RENDER_HELPER_MAP =
        new Object2ObjectOpenHashMap<>();
    
    public static @Nullable Map<ResourceKey<Level>, ResourceKey<DimensionType>> dimIdToDimTypeId;
    
    private static Minecraft client() {
        return Minecraft.getInstance();
    }
    
    private static boolean isInitialized = false;
    
    private static boolean isCreatingClientWorld = false;
    
    public static boolean isClientRemoteTicking = false;
    
    private static boolean isWorldSwitched = false;
    
    public static void init() {
        DimensionAPI.CLIENT_DIMENSION_UPDATE_EVENT.register((serverDimensions) -> {
            if (getIsInitialized()) {
                List<ResourceKey<Level>> dimensionsToRemove =
                    CLIENT_WORLD_MAP.keySet().stream()
                        .filter(dim -> !serverDimensions.contains(dim)).toList();
                
                for (ResourceKey<Level> dim : dimensionsToRemove) {
                    disposeDimensionDynamically(dim);
                }
                
            }
        });
        
        IPCGlobal.CLIENT_EXIT_EVENT.register(() -> {
            dimIdToDimTypeId = null;
        });
    }
    
    public static boolean getIsInitialized() {
        return isInitialized;
    }
    
    public static boolean getIsCreatingClientWorld() {
        return isCreatingClientWorld;
    }
    
    public static void tick() {
        Minecraft mc = client();
        if (IPCGlobal.isClientRemoteTickingEnabled && !isClientRemoteTicking
            && CLIENT_WORLD_MAP.size() > 1 && mc.level != null && mc.player != null && mc.getConnection() != null) {
            isClientRemoteTicking = true;
            try {
                tickRemoteWorlds(mc, mc.level, mc.player.position());
            }
            finally {
                isClientRemoteTicking = false;
            }
        }

        for (DimensionRenderHelper helper : RENDER_HELPER_MAP.values()) {
            helper.tick();
        }
    }
    
    // while ticking a remote world: the position of the virtual camera, used to distance-cull particles
    public static net.minecraft.world.phys.Vec3 remoteParticleCenter = null;

    public static void disposeRenderHelpers() {
        RENDER_HELPER_MAP.values().forEach(DimensionRenderHelper::cleanUp);
        RENDER_HELPER_MAP.clear();
    }
    
    private static void tickRemoteWorlds(Minecraft mc, ClientLevel main, Vec3 playerPos) {
        // Find all particle origins before changing the active dimension. An invisible portal
        // must not move ambient effects away from a visible view into the same level.
        RemotePortalSelection<ResourceKey<Level>, Portal> nearest = new RemotePortalSelection<>();
        IPMcHelper.foreachNearbyPortals(main, playerPos, 32, portal -> {
            ResourceKey<Level> dest = portal.getDestDim();
            if (dest != main.dimension() && CLIENT_WORLD_MAP.containsKey(dest)
                && !portal.isRemoved() && portal.isVisible() && portal.isPortalValid()) {
                nearest.offer(dest, portal, portal.getDistanceToNearestPointInPortal(playerPos));
            }
        });

        // Entity and mod callbacks can create or unload another client level mid-tick.
        for (ClientLevel world : CLIENT_WORLD_MAP.values().toArray(ClientLevel[]::new)) {
            if (mc.level != main || mc.player == null || mc.getConnection() == null) {
                break;
            }
            if (world != main && CLIENT_WORLD_MAP.get(world.dimension()) == world) {
                tickRemoteWorld(world, nearest.get(world.dimension()), playerPos);
            }
        }
    }

    private static void tickRemoteWorld(ClientLevel newWorld, @Nullable Portal portal, Vec3 playerPos) {
        Minecraft mc = client();
        withSwitchedWorld(newWorld, () -> {
            try {
                remoteParticleCenter = portal == null ? null : portal.transformPoint(playerPos);
                newWorld.tickEntities();
                newWorld.tickBlockEntities();
                newWorld.tick(() -> true);
                
                if (!mc.isPaused()) {
                    if (remoteParticleCenter != null && newWorld.getGameTime() % 2 == 0) {
                        // BlockPos floors negative coordinates, matching the actual camera block.
                        BlockPos center = BlockPos.containing(remoteParticleCenter);
                        newWorld.animateTick(center.getX(), center.getY(), center.getZ());
                    }
                    mc.particleEngine.tick();
                }
                newWorld.pollLightUpdates();
                // Since 26.x vanilla runs ClientLevel.update() (which also runs the light engine and publishes new
                // light data) only for the player's level, and portal views no longer do it while rendering.
                // (missing remote light updates found by the 26.3 port by CaseBacon)
                if (IPCGlobal.lateClientLightUpdate) {
                    newWorld.getChunkSource().getLightEngine().runLightUpdates();
                }
            }
            catch (Throwable e) {
                if (LOG_LIMIT.tryDecrement()) {
                    LOGGER.error("", e);
                }
            }
            finally {
                remoteParticleCenter = null;
            }
        });
    }
    
    public static void cleanUp() {
        BlockManipulationClient.clearTarget();
        RenderStates.particleViews.clear();
        Minecraft mc = client();
        LevelRenderer mainRenderer = mc != null ? mc.levelRenderer : null;
        disposeSecondaryWorldRenderers(
            WORLD_RENDERER_MAP.values(),
            mainRenderer,
            ClientWorldLoader::getExtractorOfRenderer,
            ClientWorldLoader::withSwitchedLevelRenderer,
            extractor -> extractor.setLevel(null),
            LevelRenderer::close
        );

        net.minecraft.client.particle.ParticleEngine mainParticles = mc != null ? mc.particleEngine : null;
        for (net.minecraft.client.particle.ParticleEngine engine : PARTICLE_ENGINE_MAP.values()) {
            if (engine != null && engine != mainParticles) {
                try {
                    engine.setLevel(null);
                }
                catch (Throwable e) {
                    LOGGER.error("Failed to clear secondary ParticleEngine", e);
                }
            }
        }
        
        for (ClientLevel clientWorld : CLIENT_WORLD_MAP.values()) {
            try {
                ((IEClientWorld) clientWorld).ip_resetWorldRendererRef();
            }
            catch (Throwable e) {
                LOGGER.error("Failed to reset worldRenderer ref on ClientLevel {}", clientWorld.dimension().identifier(), e);
            }
        }
        
        CLIENT_WORLD_MAP.clear();
        WORLD_RENDERER_MAP.clear();
        WORLD_EXTRACTOR_MAP.clear();
        PARTICLE_ENGINE_MAP.clear();
        RENDERER_TO_EXTRACTOR.clear();
        RENDERER_TO_PARTICLE_ENGINE.clear();
        
        disposeRenderHelpers();
        
        isInitialized = false;
    }
    
    private static void disposeWorldRenderer(@Nullable LevelRenderer worldRenderer) {
        if (worldRenderer == null) {
            return;
        }
        Minecraft mc = client();
        LevelRenderer mainRenderer = mc != null ? mc.levelRenderer : null;
        disposeSecondaryWorldRenderer(
            worldRenderer,
            mainRenderer,
            ClientWorldLoader::getExtractorOfRenderer,
            ClientWorldLoader::withSwitchedLevelRenderer,
            extractor -> extractor.setLevel(null),
            LevelRenderer::close
        );
    }

    /**
     * Disposes every non-main renderer independently so a failure on one renderer cannot prevent
     * remaining secondary renderers from releasing their resources and worker threads.
     */
    static <R, E> void disposeSecondaryWorldRenderers(
        Iterable<R> renderers,
        @Nullable R mainRenderer,
        Function<R, @Nullable E> extractorLookup,
        BiConsumer<R, Runnable> withSwitchedRenderer,
        Consumer<E> clearExtractorLevel,
        Consumer<R> closeRenderer
    ) {
        for (R renderer : renderers) {
            disposeSecondaryWorldRenderer(
                renderer,
                mainRenderer,
                extractorLookup,
                withSwitchedRenderer,
                clearExtractorLevel,
                closeRenderer
            );
        }
    }

    /**
     * Disposes a single secondary world renderer:
     * <ol>
     *   <li>Skips {@code null} or {@code mainRenderer} (owned and closed by Minecraft).</li>
     *   <li>Calls {@code LevelExtractor.setLevel(null)} while {@code Minecraft.levelRenderer} is switched
     *       to {@code renderer} — on MC 26.2/26.3 Sodium hooks {@code LevelExtractor.setLevel} (and looks
     *       up {@code SodiumWorldRenderer} via {@code Minecraft.getInstance().levelRenderer}) to shut down
     *       {@code ChunkBuilder} workers and {@code Sodium Async Cull Thread}; Sodium does not hook
     *       {@code LevelRenderer.close()}.</li>
     *   <li>Calls {@code LevelRenderer.close()} even if {@code setLevel(null)} threw.</li>
     * </ol>
     */
    static <R, E> void disposeSecondaryWorldRenderer(
        @Nullable R renderer,
        @Nullable R mainRenderer,
        Function<R, @Nullable E> extractorLookup,
        BiConsumer<R, Runnable> withSwitchedRenderer,
        Consumer<E> clearExtractorLevel,
        Consumer<R> closeRenderer
    ) {
        if (renderer == null || renderer == mainRenderer) {
            // the main renderer is owned and closed by Minecraft
            return;
        }

        E extractor = null;
        try {
            extractor = extractorLookup.apply(renderer);
        }
        catch (Throwable e) {
            LOGGER.error("Failed to look up LevelExtractor while disposing secondary LevelRenderer", e);
        }

        if (extractor != null) {
            E finalExtractor = extractor;
            try {
                withSwitchedRenderer.accept(renderer, () -> clearExtractorLevel.accept(finalExtractor));
            }
            catch (Throwable e) {
                LOGGER.error("Failed to clear LevelExtractor level while disposing secondary LevelRenderer", e);
            }
        }
        else {
            LOGGER.warn("No LevelExtractor found while disposing secondary LevelRenderer; skipping setLevel(null)");
        }

        try {
            closeRenderer.accept(renderer);
        }
        catch (Throwable e) {
            LOGGER.error("Failed to close secondary LevelRenderer", e);
        }
    }
    
    private static void disposeDimensionDynamically(ResourceKey<Level> dimension) {
        Minecraft mc = client();
        Validate.notNull(mc.player, "player is null");
        Validate.notNull(mc.level, "level is null");
        Validate.isTrue(
            mc.level.dimension() != dimension,
            "Cannot dispose current dimension"
        );
        Validate.isTrue(
            mc.player.level().dimension() != dimension,
            "Cannot dispose current dimension"
        );
        Validate.isTrue(mc.isSameThread(), "not on client thread");
        
        if (BlockManipulationClient.remotePointedDim == dimension) {
            BlockManipulationClient.clearTarget();
        }

        // An occupant may have just been evacuated. Drain any chunks still
        // present through the normal unload path while the renderer is alive.
        ClientLevel clientWorld = CLIENT_WORLD_MAP.get(dimension);
        if (clientWorld.getChunkSource() instanceof ImmPtlClientChunkMap chunks && chunks.getLoadedChunksCount() > 0) {
            for (var chunk : chunks.getCopiedChunkList()) {
                chunks.drop(chunk.getPos());
            }
        }

        LevelRenderer worldRenderer = WORLD_RENDERER_MAP.get(dimension);
        disposeWorldRenderer(worldRenderer);
        net.minecraft.client.particle.ParticleEngine particles = PARTICLE_ENGINE_MAP.remove(dimension);
        if (particles != null && particles != mc.particleEngine) {
            try {
                particles.setLevel(null);
            }
            catch (Throwable e) {
                LOGGER.error("Failed to clear ParticleEngine for dimension {}", dimension.identifier(), e);
            }
        }
        WORLD_RENDERER_MAP.remove(dimension);
        WORLD_EXTRACTOR_MAP.remove(dimension);
        if (worldRenderer != null) {
            RENDERER_TO_EXTRACTOR.remove(worldRenderer);
            RENDERER_TO_PARTICLE_ENGINE.remove(worldRenderer);
        }
        
        Validate.isTrue(mc.levelRenderer != worldRenderer);
        
        ((IEClientWorld) clientWorld).ip_resetWorldRendererRef();
        CLIENT_WORLD_MAP.remove(dimension);
        
        DimensionRenderHelper renderHelper = RENDER_HELPER_MAP.remove(dimension);
        if (renderHelper != null) {
            renderHelper.cleanUp();
        }
        
        LOGGER.info("Client Dynamically Removed Dimension {}", dimension.identifier());
        
        if (clientWorld.getChunkSource().getLoadedChunksCount() > 0) {
            LOGGER.error("The chunks of that dimension was not cleared before removal");
        }
        
        if (clientWorld.getEntityCount() > 0) {
            LOGGER.error("The entities of that dimension was not cleared before removal");
        }
        
        // This was a secondary level. Resetting the active GameRenderer would
        // also clear the main camera's level before its next partial-tick query.
        CLIENT_DIMENSION_DYNAMIC_REMOVE_EVENT.invoker().accept(dimension);
    }
    
    @NotNull
    public static LevelRenderer getWorldRenderer(ResourceKey<Level> dimension) {
        initializeIfNeeded();
        
        LevelRenderer result = WORLD_RENDERER_MAP.get(dimension);
        
        if (result == null) {
            LOGGER.warn(
                "Acquiring LevelRenderer before acquiring Level. Something is probably wrong. {}",
                dimension.identifier(), new Throwable()
            );
            
            // the world renderer is created along with the world
            // so create the world now
            getWorld(dimension);
            
            result = WORLD_RENDERER_MAP.get(dimension);
            
            if (result == null) {
                throw new RuntimeException("Unable to get LevelRenderer of " + dimension.identifier());
            }
        }
        
        return result;
    }
    
    
    /**
     * Get the client world and create if missing.
     * If the dimension id is invalid, it will throw an error
     */
    @NotNull
    public static ClientLevel getWorld(ResourceKey<Level> dimension) {
        Validate.notNull(dimension, "dimension is null");
        Validate.isTrue(client().isSameThread());
        
        initializeIfNeeded();
        
        if (!CLIENT_WORLD_MAP.containsKey(dimension)) {
            return createSecondaryClientWorld(dimension);
        }
        
        ClientLevel result = CLIENT_WORLD_MAP.get(dimension);
        Validate.notNull(result, "null value in world map");
        return result;
    }
    
    /**
     * Get the client world and create if missing.
     * If the dimension id is invalid, it will return null
     */
    @Nullable
    public static ClientLevel getOptionalWorld(ResourceKey<Level> dimension) {
        Validate.notNull(dimension, "dimension is null");
        Validate.isTrue(client().isSameThread(), "not on client thread");
        
        if (getServerDimensions().contains(dimension)) {
            return getWorld(dimension);
        }
        
        return null;
    }
    
    public static DimensionRenderHelper getDimensionRenderHelper(ResourceKey<Level> dimension) {
        initializeIfNeeded();
        
        DimensionRenderHelper result = RENDER_HELPER_MAP.computeIfAbsent(
            dimension,
            dimensionType -> {
                return new DimensionRenderHelper(
                    getWorld(dimension)
                );
            }
        );
        
        Validate.isTrue(result.world.dimension() == dimension);
        
        return result;
    }
    
    @SuppressWarnings("ConstantValue")
    public static void initializeIfNeeded() {
        if (!isInitialized) {
            Minecraft mc = client();
            Validate.isTrue(
                mc.level != null, "level is null"
            );
            // note: client.levelRenderer is not necessarily not null due to mixin
            Validate.isTrue(
                mc.levelRenderer != null, "levelRenderer is null"
            );
            
            Validate.notNull(
                mc.player,
                "player is null. This may be caused by prior initialization failure. The log may provide useful information."
            );
            Validate.isTrue(
                mc.player.level() == mc.level,
                "The player level is not the same as client level"
            );
            
            ResourceKey<Level> playerDimension = mc.level.dimension();
            CLIENT_WORLD_MAP.put(playerDimension, mc.level);
            WORLD_RENDERER_MAP.put(playerDimension, mc.levelRenderer);
            WORLD_EXTRACTOR_MAP.put(playerDimension, mc.levelExtractor);
            PARTICLE_ENGINE_MAP.put(playerDimension, mc.particleEngine);
            RENDERER_TO_EXTRACTOR.put(mc.levelRenderer, mc.levelExtractor);
            RENDERER_TO_PARTICLE_ENGINE.put(mc.levelRenderer, mc.particleEngine);
            RENDER_HELPER_MAP.put(
                mc.level.dimension(),
                new DimensionRenderHelper(mc.level)
            );
            
            isInitialized = true;
        }
    }
    
    @SuppressWarnings("DataFlowIssue")
    private static ClientLevel createSecondaryClientWorld(ResourceKey<Level> dimension) {
        Minecraft mc = client();
        Validate.notNull(mc.player, "player is null");
        Validate.isTrue(mc.isSameThread(), "not on client thread");

        Set<ResourceKey<Level>> dimIds = getServerDimensions();
        if (!dimIds.contains(dimension)) {
            throw new RuntimeException("Cannot create invalid client dimension " + dimension.identifier());
        }

        isCreatingClientWorld = true;

        Profiler.get().push("create_world");

        int chunkLoadDistance = 3; // my own chunk manager doesn't need it

        LevelRenderer createdWorldRenderer = null;
        LevelExtractor createdWorldExtractor = null;
        ClientLevel newWorld;
        try {
            // each dimension has its own LevelRenderer + LevelExtractor
            // (they share the entity/block entity dispatchers, the models and the render states)
            LevelRenderer mainRenderer = mc.levelRenderer;
            RenderTarget mainTarget = mc.gameRenderer.mainRenderTarget();
            LevelRenderer worldRenderer = new LevelRenderer(
                mainRenderer.entityRenderDispatcher(),
                mainRenderer.blockEntityRenderDispatcher(),
                mc.getModelManager(),
                mc.getTextureManager(),
                mc.getAtlasManager(),
                mc.getShaderManager(),
                mc.gameRenderer,
                mainTarget.width,
                mainTarget.height
            );
            createdWorldRenderer = worldRenderer;
            LevelExtractor worldExtractor = new LevelExtractor(
                mc, mc.gameRenderer.gameRenderState().levelRenderState, worldRenderer
            );
            createdWorldExtractor = worldExtractor;

            ClientPacketListener mainNetHandler = mc.player.connection;
            assert mc.level != null;
            Map<MapId, MapItemSavedData> mapData = ((IEClientLevel_Accessor) mc.level).ip_getMapData();

            Validate.notNull(
                dimIdToDimTypeId, "dimension type mapping is missing"
            );
            ResourceKey<DimensionType> dimensionTypeKey = dimIdToDimTypeId.get(dimension);

            if (dimensionTypeKey == null) {
                throw new IllegalStateException(
                    "Cannot find dimension type for %s in %s"
                        .formatted(dimension.identifier(), dimIdToDimTypeId)
                );
            }

            ClientLevel.ClientLevelData currentProperty =
                (ClientLevel.ClientLevelData) ((IEWorld) mc.level).ip_getLevelData();
            RegistryAccess registryManager = mainNetHandler.registryAccess();
            int simulationDistance = mc.level.getServerSimulationDistance();

            Holder<DimensionType> dimensionType = registryManager
                .lookupOrThrow(Registries.DIMENSION_TYPE)
                .getOrThrow(dimensionTypeKey);

            // currently use a separated level data object
            // day time is not shared between worlds
            ClientLevel.ClientLevelData properties = new ClientLevel.ClientLevelData(
                currentProperty.getDifficulty(),
                currentProperty.isHardcore(),
                ((IEClientLevelData) currentProperty).ip_getIsFlat()
            );
            // start with the synced game time: every ClientLevel.tick() calls the SHARED ClientClockManager.tick(gameTime),
            // and a level at game time 0 would shift all world clocks by -gameTime until the next time sync packet
            properties.setGameTime(currentProperty.getGameTime());
            newWorld = new ClientLevel(
                mainNetHandler,
                properties,
                dimension,
                dimensionType,
                chunkLoadDistance,
                simulationDistance,// seems that client world does not use this
                worldExtractor,
                mc.level.isDebug(),
                mc.level.getBiomeManager().biomeZoomSeed,
                mc.level.getSeaLevel()
            );

            // all worlds share the same map data map
            ((IEClientLevel_Accessor) newWorld).ip_setMapData(mapData);

            // all worlds share the same tick rate manager
            ((IEClientWorld) newWorld).ip_setTickRateManager(mc.level.tickRateManager());

            // Sodium keeps its world renderer in the LevelRenderer referenced by Minecraft.levelRenderer
            // and looks it up from there in LevelExtractor, so that field must point to the right renderer
            WORLD_RENDERER_MAP.put(dimension, worldRenderer);
            WORLD_EXTRACTOR_MAP.put(dimension, worldExtractor);
            net.minecraft.client.particle.ParticleEngine worldParticles =
                new net.minecraft.client.particle.ParticleEngine(
                    newWorld,
                    ((qouteall.imm_ptl.core.mixin.client.particle.IEParticleEngineAccess) mc.particleEngine).ip_getResources()
                );
            PARTICLE_ENGINE_MAP.put(dimension, worldParticles);
            RENDERER_TO_EXTRACTOR.put(worldRenderer, worldExtractor);
            RENDERER_TO_PARTICLE_ENGINE.put(worldRenderer, worldParticles);
            LevelExtractor finalWorldExtractor = worldExtractor;
            ClientLevel finalNewWorld = newWorld;
            withSwitchedLevelRenderer(worldRenderer, () -> {
                finalWorldExtractor.setLevel(finalNewWorld);
                finalWorldExtractor.onResourceManagerReload(mc.getResourceManager());
            });
            // the cloud renderer of the secondary renderer is not a registered reload listener: load its texture now
            net.minecraft.client.renderer.CloudRenderer clouds = worldRenderer.cloudRenderer();
            qouteall.imm_ptl.core.mixin.client.render.IECloudRenderer cloudAccess =
                (qouteall.imm_ptl.core.mixin.client.render.IECloudRenderer) clouds;
            cloudAccess.ip_apply(
                cloudAccess.ip_prepare(mc.getResourceManager(), Profiler.get()),
                mc.getResourceManager(), Profiler.get()
            );

            CLIENT_WORLD_MAP.put(dimension, newWorld);
            WORLD_RENDERER_MAP.put(dimension, worldRenderer);
            WORLD_EXTRACTOR_MAP.put(dimension, worldExtractor);

            LOGGER.info("Client World Created {}", dimension.identifier());
        }
        catch (Exception e) {
            if (createdWorldRenderer != null) {
                if (createdWorldExtractor != null) {
                    RENDERER_TO_EXTRACTOR.putIfAbsent(createdWorldRenderer, createdWorldExtractor);
                }
                disposeWorldRenderer(createdWorldRenderer);
                WORLD_RENDERER_MAP.remove(dimension, createdWorldRenderer);
                WORLD_EXTRACTOR_MAP.remove(dimension, createdWorldExtractor);
                RENDERER_TO_EXTRACTOR.remove(createdWorldRenderer);
                net.minecraft.client.particle.ParticleEngine createdParticles =
                    RENDERER_TO_PARTICLE_ENGINE.remove(createdWorldRenderer);
                if (createdParticles != null) {
                    PARTICLE_ENGINE_MAP.remove(dimension, createdParticles);
                }
            }
            throw new IllegalStateException(
                "Creating Client World " + dimension.identifier() + " " + CLIENT_WORLD_MAP.keySet(),
                e
            );
        }
        finally {
            isCreatingClientWorld = false;
            Profiler.get().pop();
        }

        CLIENT_WORLD_LOAD_EVENT.invoker().accept(newWorld);

        return newWorld;
    }

    public static boolean hasDimension(ResourceKey<Level> dimension) {
        var player = client().player;
        return player != null && dimension != null && player.connection.levels().contains(dimension);
    }

    public static Set<ResourceKey<Level>> getServerDimensions() {
        Minecraft mc = client();
        assert mc.player != null;
        return mc.player.connection.levels();
    }
    
    public static Collection<ClientLevel> getClientWorlds() {
        Validate.isTrue(isInitialized);
        
        return CLIENT_WORLD_MAP.values();
    }
    
    private static boolean isReloadingOtherWorldRenderers = false;
    
    @SuppressWarnings("Convert2MethodRef")
    public static void _onWorldRendererReloaded() {
    }
    
    /**
     * It will not switch the dimension of client player
     */
    @SuppressWarnings({"ReassignedVariable", "DataFlowIssue"})
    public static <T> T withSwitchedWorld(ClientLevel newWorld, Supplier<T> supplier) {
        Minecraft mc = client();
        Validate.isTrue(mc.isSameThread(), "not on client thread");
        Validate.isTrue(mc.player != null, "player is null");
        
        ClientPacketListener networkHandler = mc.getConnection();
        Validate.notNull(networkHandler, "client connection is missing");
        
        ClientLevel originalWorld = mc.level;
        LevelRenderer originalWorldRenderer = mc.levelRenderer;
        ClientLevel originalNetHandlerWorld = networkHandler.getLevel();
        boolean originalIsWorldSwitched = isWorldSwitched;
        
        LevelRenderer newWorldRenderer = getWorldRenderer(newWorld.dimension());
        
        Validate.notNull(newWorldRenderer, "new world renderer is null");
        
        isWorldSwitched = true;
        try {
            mc.level = newWorld;
            ((IEMinecraftClient) mc).ip_setWorldRenderer(newWorldRenderer);
            ((IEClientPlayNetworkHandler) networkHandler).ip_setWorld(newWorld);
            return supplier.get();
        }
        finally {
            if (mc.level != newWorld) {
                LOGGER.error("Respawn packet should not be redirected");
                originalWorld = mc.level;
                originalWorldRenderer = mc.levelRenderer;
                // client.levelRenderer is not final by mixin.
            }
            
            mc.level = originalWorld;
            try {
                ((IEMinecraftClient) mc).ip_setWorldRenderer(originalWorldRenderer);
            }
            finally {
                try {
                    ((IEClientPlayNetworkHandler) networkHandler).ip_setWorld(originalNetHandlerWorld);
                }
                finally {
                    isWorldSwitched = originalIsWorldSwitched;
                }
            }
        }
    }
    
    public static void withSwitchedWorld(ClientLevel newWorld, Runnable runnable) {
        withSwitchedWorld(newWorld, () -> {
            runnable.run();
            return null;
        });
    }
    
    public static void withSwitchedWorldFailSoft(ResourceKey<Level> dim, Runnable runnable) {
        ClientLevel world = getOptionalWorld(dim);
        
        if (world == null) {
            LOGGER.error(
                "Ignoring redirected task of invalid dimension {}", dim.identifier(), new Throwable()
            );
            return;
        }
        
        withSwitchedWorld(world, runnable);
    }
    
    /**
     * Temporarily makes {@code Minecraft.levelRenderer} point to the given renderer.
     */
    public static void withSwitchedLevelRenderer(LevelRenderer renderer, Runnable runnable) {
        Minecraft mc = client();
        LevelRenderer original = mc.levelRenderer;
        boolean addedTempExtractor = original != null
            && !RENDERER_TO_EXTRACTOR.containsKey(original)
            && mc.levelExtractor != null;
        boolean addedTempParticles = original != null
            && !RENDERER_TO_PARTICLE_ENGINE.containsKey(original)
            && mc.particleEngine != null;
        if (addedTempExtractor) {
            RENDERER_TO_EXTRACTOR.put(original, mc.levelExtractor);
        }
        if (addedTempParticles) {
            RENDERER_TO_PARTICLE_ENGINE.put(original, mc.particleEngine);
        }
        ((IEMinecraftClient) mc).ip_setWorldRenderer(renderer);
        try {
            runnable.run();
        }
        finally {
            try {
                ((IEMinecraftClient) mc).ip_setWorldRenderer(original);
            }
            finally {
                if (addedTempExtractor) {
                    RENDERER_TO_EXTRACTOR.remove(original);
                }
                if (addedTempParticles) {
                    RENDERER_TO_PARTICLE_ENGINE.remove(original);
                }
            }
        }
    }

    /**
     * The LevelExtractor that belongs to the given renderer (they are created in pairs, one pair per dimension)
     */
    public static @Nullable LevelExtractor getExtractorOfRenderer(LevelRenderer renderer) {
        LevelExtractor fast = RENDERER_TO_EXTRACTOR.get(renderer);
        if (fast != null) {
            return fast;
        }
        for (Map.Entry<ResourceKey<Level>, LevelRenderer> entry : WORLD_RENDERER_MAP.entrySet()) {
            if (entry.getValue() == renderer) {
                return WORLD_EXTRACTOR_MAP.get(entry.getKey());
            }
        }
        return null;
    }
    
    public static @Nullable net.minecraft.client.particle.ParticleEngine getParticleEngineOfRenderer(LevelRenderer renderer) {
        net.minecraft.client.particle.ParticleEngine fast = RENDERER_TO_PARTICLE_ENGINE.get(renderer);
        if (fast != null) {
            return fast;
        }
        for (Map.Entry<ResourceKey<Level>, LevelRenderer> entry : WORLD_RENDERER_MAP.entrySet()) {
            if (entry.getValue() == renderer) {
                return PARTICLE_ENGINE_MAP.get(entry.getKey());
            }
        }
        return null;
    }

    public static boolean getIsWorldSwitched() {
        return isWorldSwitched;
    }
    
    public static class RemoteCallables {
        public static void checkBiomeRegistry(
            Map<String, Integer> idMap
        ) {
        }
    }
}
