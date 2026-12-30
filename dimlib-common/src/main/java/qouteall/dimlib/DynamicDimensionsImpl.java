package qouteall.dimlib;

import com.google.common.collect.ImmutableList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientCommonPacketListener;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldGenSettings;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.level.storage.WorldData;
import org.apache.commons.lang3.Validate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import qouteall.dimlib.api.DimensionAPI;
import qouteall.dimlib.ducks.IMappedRegistry;
import qouteall.dimlib.ducks.IMinecraftServer;
import qouteall.dimlib.platform.DimLibPlatform;

import java.io.IOException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

public class DynamicDimensionsImpl {
    private static final Logger LOGGER = LogManager.getLogger();
    
    public static boolean isRemovingDimension = false;
    
    public static void init() {
    
    }
    
    public static void addDimensionDynamically(
        MinecraftServer server,
        Identifier dimensionId,
        LevelStem levelStem
    ) {
        /**{@link MinecraftServer#createLevels()}*/
        
        ResourceKey<Level> dimensionResourceKey = ResourceKey.create(
            Registries.DIMENSION, dimensionId
        );
        
        Validate.isTrue(server.isSameThread(), "this should be called in server main thread");
        Validate.isTrue(server.isRunning(), "Server is not running");
        
        if (server.getLevel(dimensionResourceKey) != null ||
            DimensionAPI.dimensionExistsInRegistry(server, dimensionId)) {
            throw new RuntimeException("Dimension " + dimensionId + " already exists.");
        }
        
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        Validate.notNull(overworld, "Overworld is null");
        WorldData worldData = server.getWorldData();
        ServerLevelData serverLevelData = worldData.overworldData();
        
        long seed = ((IMinecraftServer) server).dimlib_getWorldGenSettings().options().seed();
        long obfuscatedSeed = BiomeManager.obfuscateSeed(seed);
        
        DerivedLevelData derivedLevelData = new DerivedLevelData(
            worldData, serverLevelData
        );
        
        ServerLevel newWorld = new ServerLevel(
            server,
            ((IMinecraftServer) server).dimlib_getExecutor(),
            ((IMinecraftServer) server).dimlib_getStorageSource(),
            derivedLevelData,
            dimensionResourceKey,
            levelStem,
            worldData.isDebugWorld(),
            obfuscatedSeed,
            ImmutableList.of(),
            false // only true for overworld
        );
        
        // since 26.1 every level has its own world border (see MinecraftServer#createLevels)
        newWorld.getWorldBorder().setAbsoluteMaxSize(server.getAbsoluteMaxWorldSize());
        server.getPlayerList().addWorldborderListener(newWorld);
        
        ((IMinecraftServer) server).dimlib_addDimensionToWorldMap(dimensionResourceKey, newWorld);
        
        DimensionImpl.directlyRegisterLevelStem(server, dimensionId, levelStem);
        updateSavedDimension(server, dimensionId, Optional.of(levelStem));

        LOGGER.info("Added Dimension {}", dimensionId);
        DimLibPlatform.get().onDynamicDimensionLoad(newWorld);
        
        var dimSyncPayload = DimLibNetworking.DimSyncPacket.createPacket(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            DimLibPlatform.get().sendToPlayer(player, dimSyncPayload);
        }
        
        DimensionAPI.SERVER_DIMENSION_DYNAMIC_UPDATE_EVENT.invoker().run(server, server.levelKeys());
    }
    
    // In 26.x the live registry and the saved world generation settings are separate.
    // Copy only the saved entries so temporary dimensions from other mods stay temporary.
    private static void updateSavedDimension(
        MinecraftServer server, Identifier id, Optional<LevelStem> stem
    ) {
        IMinecraftServer access = (IMinecraftServer) server;
        WorldGenSettings settings = access.dimlib_getWorldGenSettings();
        var dimensions = new LinkedHashMap<>(settings.dimensions().dimensions());
        ResourceKey<LevelStem> key = ResourceKey.create(Registries.LEVEL_STEM, id);
        if (stem.isPresent()) {
            dimensions.put(key, stem.get());
        }
        else if (dimensions.remove(key) == null) {
            return;
        }
        access.dimlib_setWorldGenSettings(
            new WorldGenSettings(settings.options(), new WorldDimensions(dimensions))
        );
    }

    public static void removeDimensionDynamically(ServerLevel world) {
        MinecraftServer server = world.getServer();
        
        Validate.isTrue(server.isSameThread());
        
        ResourceKey<Level> dimension = world.dimension();
        
        if (dimension == Level.OVERWORLD || dimension == Level.NETHER || dimension == Level.END) {
            throw new RuntimeException("Cannot remove vanilla dimension");
        }
        
        Validate.isTrue(server.isRunning(), "Server is not running");
        
        LOGGER.info("Started Removing Dimension {}", dimension.identifier());
        
        ((IMinecraftServer) server).dimlib_addTask(() -> {
            // Two commands can queue removal before the end of a single tick.
            // Never close a world twice or remove a replacement with the same ID.
            if (server.getLevel(dimension) != world) return;
            DimensionAPI.SERVER_PRE_REMOVE_DIMENSION_EVENT.invoker().accept(world);
            
            evacuatePlayersFromDimension(world);
            
            /**{@link MinecraftServer#stopServer()}*/
            
            long startTime = System.nanoTime();
            long lastLogTime = System.nanoTime();
            
            ((IMinecraftServer) server).dimlib_removeDimensionFromWorldMap(dimension);
            isRemovingDimension = true;
            try {
                while (world.getChunkSource().chunkMap.hasWork()) {
                    world.getChunkSource().deactivateTicketsOnClosing();
                    world.getChunkSource().tick(() -> true, false);
                    world.getChunkSource().pollTask();
                    ((IMinecraftServer) server).dimlib_pollTask();
                    
                    if (System.nanoTime() - lastLogTime > DimLibUtil.secondToNano(1)) {
                        lastLogTime = System.nanoTime();
                        LOGGER.info("waiting for chunk tasks to finish");
                    }
                    
                    if (System.nanoTime() - startTime > DimLibUtil.secondToNano(15)) {
                        LOGGER.error("Waited too long for chunk tasks");
                        break;
                    }
                    
                    ((IMinecraftServer) server).dimlib_waitUntilNextTick();
                }
            }
            catch (Throwable e) {
                LOGGER.error("Error when waiting for chunk tasks", e);
            }
            finally {
                isRemovingDimension = false;
            }
            
            LOGGER.info(
                "Finished chunk tasks in {} seconds",
                DimLibUtil.nanoToSecond(System.nanoTime() - startTime)
            );
            
            LOGGER.info(
                "Chunk num: {}     Has entities: {}",
                world.getChunkSource().chunkMap.size(),
                world.getAllEntities().iterator().hasNext()
            );
            
            DimLibPlatform.get().onDynamicDimensionUnload(world);
            
            updateSavedDimension(server, dimension.identifier(), Optional.empty());
            // The level is already outside the live map. Closing it below saves
            // its chunks, entities and level data. Flush the server's saved settings
            // without blocking on every chunk of every unrelated dimension.
            server.getDataStorage().saveAndJoin();
            
            try {
                world.close();
            }
            catch (IOException e) {
                LOGGER.error("Error when closing world", e);
            }
            
            Registry<LevelStem> levelStemRegistry = server.registryAccess()
                .lookupOrThrow(Registries.LEVEL_STEM);
            ((IMappedRegistry) levelStemRegistry).dimlib_forceRemove(dimension.identifier());
            
            LOGGER.info("Removed Dimension {}", dimension.identifier());
            
            var dimSyncPayload = DimLibNetworking.DimSyncPacket.createPacket(server);
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                DimLibPlatform.get().sendToPlayer(player, dimSyncPayload);
            }
            
            DimensionAPI.SERVER_DIMENSION_DYNAMIC_UPDATE_EVENT.invoker().run(server, server.levelKeys());
        });
    }
    
    private static void evacuatePlayersFromDimension(ServerLevel world) {
        MinecraftServer server = world.getServer();
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        Validate.notNull(overworld, "Overworld is null");
        
        List<ServerPlayer> players = world.getPlayers(p -> true);
        
        BlockPos sharedSpawnPos = server.getRespawnData().pos();
        
        for (ServerPlayer player : players) {
            player.teleportTo(
                overworld,
                sharedSpawnPos.getX(), sharedSpawnPos.getY(), sharedSpawnPos.getZ(),
                new HashSet<>(),
                0, 0, true
            );
            player.sendSystemMessage(
                Component.literal(
                    "Teleported to spawn pos because dimension %s had been removed"
                        .formatted(world.dimension().identifier())
                )
            );
        }
    }
    
}
