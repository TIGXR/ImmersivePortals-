package qouteall.imm_ptl.core.portal.global_portals;

import net.minecraft.world.entity.EntitySpawnReason;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientCommonPacketListener;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.apache.commons.lang3.Validate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.dimlib.api.DimensionAPI;
import qouteall.imm_ptl.core.IPCGlobal;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.api.PortalAPI;
import qouteall.imm_ptl.core.network.ImmPtlNetworking;
import qouteall.imm_ptl.core.platform_specific.O_O;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.q_misc_util.Helper;
import qouteall.q_misc_util.MiscHelper;
import qouteall.q_misc_util.my_util.ValueTagBridge;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.function.Predicate;

/**
 * Stores global portals.
 * Also stores bedrock replacement block state for dimension stack.
 */
@SuppressWarnings("resource")
public class GlobalPortalStorage extends SavedData {
    private static final Logger LOGGER = LogUtils.getLogger();
    
    public List<Portal> data;
    public WeakReference<ServerLevel> world = new WeakReference<>(null);
    private int version = 1;
    private boolean shouldReSync = false;
    private boolean validateAfterLevelCreation;
    
    // 26.x saved data is decoded by a codec before the level is known,
    // so the raw tag is kept here until get(ServerLevel) binds the world
    private @Nullable CompoundTag pendingTag;
    
    public static final Codec<GlobalPortalStorage> CODEC = CompoundTag.CODEC.xmap(
        GlobalPortalStorage::fromTagForCodec,
        GlobalPortalStorage::saveToTag
    );
    
    public static final SavedDataType<GlobalPortalStorage> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath("immersive_portals", "global_portal"),
        GlobalPortalStorage::new,
        CODEC,
        DataFixTypes.LEVEL
    );
    
    public GlobalPortalStorage() {
        data = new ArrayList<>();
    }
    
    private static GlobalPortalStorage fromTagForCodec(CompoundTag tag) {
        GlobalPortalStorage storage = new GlobalPortalStorage();
        storage.pendingTag = tag;
        return storage;
    }
    
    @Nullable
    public BlockState bedrockReplacement;
    
    public static void init() {
        IPPlatform.get().registerEndServerTick((server) -> {
            server.getAllLevels().forEach(world1 -> {
                GlobalPortalStorage gps = GlobalPortalStorage.get(world1);
                gps.tick();
            });
        });
        
        IPGlobal.SERVER_CLEANUP_EVENT.register((s) -> {
            for (ServerLevel world : s.getAllLevels()) {
                get(world).onServerClose();
            }
        });
        
        DimensionAPI.SERVER_DIMENSION_DYNAMIC_UPDATE_EVENT.register((server, dims) -> {
            for (ServerLevel world : server.getAllLevels()) {
                GlobalPortalStorage gps = get(world);
                gps.clearAbnormalPortals(server);
                gps.syncToAllPlayers();
            }
        });
        
        if (!O_O.isDedicatedServer()) {
            ClientOnly.initClient();
        }
    }
    
    public static GlobalPortalStorage get(
        ServerLevel world
    ) {
        if (MIGRATION_CHECKED.add(world)) {
            migrateLegacyFile(world);
        }
        
        GlobalPortalStorage storage = world.getDataStorage().computeIfAbsent(TYPE);
        
        if (!storage.world.refersTo(world)) {
            storage.world = new WeakReference<>(world);
        }
        
        CompoundTag pending = storage.pendingTag;
        if (pending != null) {
            storage.pendingTag = null;
            storage.fromNbt(pending);
        }
        
        return storage;
    }
    
    // levels whose legacy data file was checked (before their storage is first loaded)
    private static final java.util.Set<ServerLevel> MIGRATION_CHECKED =
        java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    
    /**
     * Since 1.21.5 saved data is stored at {@code data/<namespace>/<path>.dat}; versions before wrote
     * {@code data/global_portal.dat}. Move such a file before the storage is loaded, so global portals of upgraded
     * worlds are kept. (from the 26.3 port by CaseBacon/Kurokekkon)
     */
    private static void migrateLegacyFile(ServerLevel world) {
        try {
            java.nio.file.Path dataDir = world.getServer().storageSource
                .getDimensionPath(world.dimension()).resolve("data");
            java.nio.file.Path legacyFile = dataDir.resolve("global_portal.dat");
            java.nio.file.Path newFile = TYPE.id().withSuffix(".dat").resolveAgainst(dataDir);
            if (java.nio.file.Files.exists(legacyFile) && !java.nio.file.Files.exists(newFile)) {
                java.nio.file.Files.createDirectories(newFile.getParent());
                java.nio.file.Files.move(legacyFile, newFile);
                LOGGER.info("Moved global portal data {} to {}", legacyFile, newFile);
            }
        }
        catch (Exception e) {
            LOGGER.error("Failed to migrate the global portal data of {}", world.dimension().identifier(), e);
        }
    }
    
    public GlobalPortalStorage(ServerLevel world_) {
        world = new WeakReference<>(world_);
        data = new ArrayList<>();
    }
    
    public static void onPlayerLoggedIn(ServerPlayer player) {
        MiscHelper.getServer().getAllLevels().forEach(
            world -> {
                GlobalPortalStorage storage = get(world);
                if (!storage.data.isEmpty()) {
                    player.connection.send(storage.createSyncPacket(world, storage.visibleTo(player)));
                }
            }
        );
        
    }
    
    private List<Portal> visibleTo(ServerPlayer player) {
        // Public-only worlds can reuse the backing list for synchronous serialization.
        // Still ask every portal, including subclasses with custom visibility rules.
        List<Portal> visible = null;
        for (int i = 0; i < data.size(); i++) {
            Portal portal = data.get(i);
            if (!portal.broadcastToPlayer(player)) {
                if (visible == null) {
                    visible = new ArrayList<>(data.subList(0, i));
                }
            }
            else if (visible != null) {
                visible.add(portal);
            }
        }
        return visible == null ? data : visible;
    }

    /** A packet without a particular recipient may only contain public portals. */
    public static Packet<ClientCommonPacketListener> createSyncPacket(
        ServerLevel world, GlobalPortalStorage storage
    ) {
        List<Portal> publicPortals = storage.data.stream().filter(p -> p.specificPlayerId == null).toList();
        return storage.createSyncPacket(world, publicPortals);
    }

    private Packet<ClientCommonPacketListener> createSyncPacket(
        ServerLevel world, List<Portal> visible
    ) {
        return IPPlatform.get().createS2CPacket(
            new ImmPtlNetworking.GlobalPortalSyncPacket(
                PortalAPI.serverDimKeyToInt(world.getServer(), world.dimension()),
                saveToTag(visible)
            )
        );
    }
    
    public void onDataChanged() {
        setDirty(true);
        
        shouldReSync = true;
    }
    
    public void removePortal(Portal portal) {
        data.remove(portal);
        portal.remove(Entity.RemovalReason.KILLED);
        onDataChanged();
    }
    
    public void addPortal(Portal portal) {
        Validate.isTrue(!data.contains(portal));
        
        Validate.isTrue(portal.isPortalValid());
        
        portal.isGlobalPortal = true;
        portal.myUnsetRemoved();
        data.add(portal);
        onDataChanged();
    }
    
    public void removePortals(Predicate<Portal> predicate) {
        data.removeIf(portal -> {
            final boolean shouldRemove = predicate.test(portal);
            if (shouldRemove) {
                portal.remove(Entity.RemovalReason.KILLED);
            }
            return shouldRemove;
        });
        onDataChanged();
    }
    
    private void syncToAllPlayers() {
        ServerLevel currWorld = world.get();
        Validate.notNull(currWorld);
        var players = currWorld.getServer().getPlayerList().getPlayers();
        if (players.isEmpty()) {
            return;
        }
        // Reuse one packet per distinct view. An empty view clears previously visible portals.
        var packets = new HashMap<List<Portal>, Packet<ClientCommonPacketListener>>();
        for (ServerPlayer player : players) {
            var packet = packets.computeIfAbsent(visibleTo(player), portals -> createSyncPacket(currWorld, portals));
            player.connection.send(packet);
        }
    }
    
    public void fromNbt(CompoundTag tag) {
        
        ServerLevel currWorld = world.get();
        Validate.notNull(currWorld, "world is null");
        
        List<Portal> newData = getPortalsFromTag(tag, currWorld);
        data = newData;
        
        if (tag.contains("version")) {
            version = tag.getIntOr("version", 0);
        }
        
        if (tag.contains("bedrockReplacement")) {
            bedrockReplacement = NbtUtils.readBlockState(
                currWorld.holderLookup(Registries.BLOCK),
                tag.getCompoundOrEmpty("bedrockReplacement")
            );
        }
        else {
            bedrockReplacement = null;
        }
        
        clearAbnormalPortals(currWorld.getServer());
    }
    
    private static List<Portal> getPortalsFromTag(
        CompoundTag tag,
        Level currWorld
    ) {
        /**{@link CompoundTag#getType()}*/
        ListTag listTag = tag.getListOrEmpty("data");
        
        List<Portal> newData = new ArrayList<>();
        
        for (int i = 0; i < listTag.size(); i++) {
            CompoundTag compoundTag = listTag.getCompoundOrEmpty(i);
            Portal e = readPortalFromTag(currWorld, compoundTag);
            if (e != null) {
                newData.add(e);
            }
            else {
                Helper.err("error reading portal" + compoundTag);
            }
        }
        return newData;
    }
    
    private static Portal readPortalFromTag(Level currWorld, CompoundTag compoundTag) {
        Identifier entityId = McHelper.newResourceLocation(compoundTag.getStringOr("entity_type", ""));
        EntityType<?> entityType = BuiltInRegistries.ENTITY_TYPE.getOptional(entityId).orElse(null);
        if (entityType == null) {
            Helper.err("unknown entity type " + entityId);
            return null;
        }
        
        Entity e = entityType.create(currWorld, EntitySpawnReason.LOAD);
        if (e == null) {
            Helper.err("cannot create entity " + entityId);
            return null;
        }
        ValueTagBridge.loadEntityFromTag(e, compoundTag);
        
        ((Portal) e).isGlobalPortal = true;
        
        // normal portals' bounding boxes are limited
        // update to non-limited bounding box
        ((Portal) e).updateCache();
        
        return (Portal) e;
    }
    
    // replaces the old SavedData#save override
    public @NotNull CompoundTag saveToTag() {
        // The world save must always retain every owner's portals.
        return saveToTag(data);
    }

    private CompoundTag saveToTag(List<Portal> portals) {
        CompoundTag tag = new CompoundTag();
        if (portals == null) {
            return tag;
        }

        ListTag listTag = new ListTag();
        for (Portal portal : portals) {
            CompoundTag portalTag = new CompoundTag();
            ValueTagBridge.saveEntityToTag(portal, portalTag);
            portalTag.putString(
                "entity_type",
                EntityType.getKey(portal.getType()).toString()
            );
            listTag.add(portalTag);
        }
        
        tag.put("data", listTag);
        
        tag.putInt("version", version);
        
        if (bedrockReplacement != null) {
            tag.put("bedrockReplacement", NbtUtils.writeBlockState(bedrockReplacement));
        }
        
        return tag;
    }
    
    public void tick() {
        ServerLevel level = world.get();
        if (level == null) {
            return;
        }
        if (validateAfterLevelCreation) {
            clearAbnormalPortals(level.getServer());
            if (validateAfterLevelCreation) {
                return;
            }
        }
        if (shouldReSync) {
            syncToAllPlayers();
            shouldReSync = false;
        }
        
        if (version <= 1) {
            upgradeData(level);
            version = 2;
            setDirty(true);
        }
    }
    
    public void clearAbnormalPortals(MinecraftServer server) {
        // The Overworld's saved data can be read before its portal destinations have
        // been instantiated. Recheck on the first tick, including on integrated servers.
        validateAfterLevelCreation = !DimensionAPI.areServerDimensionsReady(server);
        if (validateAfterLevelCreation) {
            return;
        }
        if (data.removeIf(portal -> {
            ResourceKey<Level> destination = portal.getDestDim();
            if (destination == null || server.getLevel(destination) == null) {
                LOGGER.error("Missing dimension for global portal {}", destination);
                return true;
            }
            return false;
        })) {
            setDirty(true);
        }
    }
    
    private static void upgradeData(ServerLevel world) {
        //removed
    }
    
    public static void receiveGlobalPortalSync(ResourceKey<Level> dimension, CompoundTag compoundTag) {
        ClientOnly.receiveGlobalPortalSync(dimension, compoundTag);
    }
    
    public static void convertNormalPortalIntoGlobalPortal(Portal portal) {
        Validate.isTrue(!portal.getIsGlobal());
        Validate.isTrue(!portal.level().isClientSide());
        
        // global portal can only be square
        portal.setPortalShapeToDefault();
        
        portal.remove(Entity.RemovalReason.KILLED);
        
        Portal newPortal = McHelper.copyEntity(portal);
        
        get(((ServerLevel) portal.level())).addPortal(newPortal);
    }
    
    public static void convertGlobalPortalIntoNormalPortal(Portal portal) {
        Validate.isTrue(portal.getIsGlobal());
        Validate.isTrue(!portal.level().isClientSide());
        
        get(((ServerLevel) portal.level())).removePortal(portal);
        
        Portal newPortal = McHelper.copyEntity(portal);
        
        McHelper.spawnServerEntity(newPortal);
    }
    
    private void onServerClose() {
        for (Portal portal : data) {
            portal.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        }
    }
    
    @NotNull
    public static List<Portal> getGlobalPortals(Level world) {
        List<Portal> result;
        if (world.isClientSide()) {
            result = ClientOnly.getClientGlobalPortals(world);
        }
        else if (world instanceof ServerLevel) {
            result = get(((ServerLevel) world)).data;
        }
        else {
            result = null;
        }
        return result != null ? result : Collections.emptyList();
    }

    private static final class ClientOnly {
        private static void initClient() {
            IPCGlobal.CLIENT_CLEANUP_EVENT.register(ClientOnly::onClientCleanup);
        }

        private static void onClientCleanup() {
            if (qouteall.imm_ptl.core.ClientWorldLoader.getIsInitialized()) {
                for (net.minecraft.client.multiplayer.ClientLevel clientWorld : qouteall.imm_ptl.core.ClientWorldLoader.getClientWorlds()) {
                    for (Portal globalPortal : getGlobalPortals(clientWorld)) {
                        globalPortal.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                    }
                }
            }
        }

        private static void receiveGlobalPortalSync(ResourceKey<Level> dimension, CompoundTag compoundTag) {
            net.minecraft.client.multiplayer.ClientLevel world =
                qouteall.imm_ptl.core.ClientWorldLoader.getWorld(dimension);

            List<Portal> oldGlobalPortals = ((qouteall.imm_ptl.core.ducks.IEClientWorld) world).ip_getGlobalPortals();
            if (oldGlobalPortals != null) {
                for (Portal p : oldGlobalPortals) {
                    p.remove(Entity.RemovalReason.KILLED);
                }
            }

            List<Portal> newPortals = getPortalsFromTag(compoundTag, world);
            for (Portal p : newPortals) {
                p.myUnsetRemoved();
                p.isGlobalPortal = true;

                Validate.isTrue(p.isPortalValid());

                qouteall.imm_ptl.core.ClientWorldLoader.getWorld(p.getDestDim());
            }

            ((qouteall.imm_ptl.core.ducks.IEClientWorld) world).ip_setGlobalPortals(newPortals);

            LOGGER.info("Global Portals Updated {}", dimension.identifier());
        }

        private static List<Portal> getClientGlobalPortals(Level world) {
            return qouteall.imm_ptl.core.CHelper.getClientGlobalPortal(world);
        }
    }
}
