package qouteall.imm_ptl.core.chunk_loading;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.apache.commons.lang3.Validate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import qouteall.imm_ptl.core.CHelper;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.compat.sodium_compatibility.SodiumInterface;
import qouteall.imm_ptl.core.ducks.IEMinecraftClient;
import qouteall.imm_ptl.core.miscellaneous.IPVanillaCopy;
import qouteall.imm_ptl.core.platform_specific.O_O;
import qouteall.q_misc_util.my_util.SignalArged;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Vanilla use a 2D array to store the chunk references on client and cannot store the chunks that are far from player.
 * This use map to store the chunk references, to eliminate such limitation.
 * (Two maps, one for main thread and one for other threads)
 */
@IPVanillaCopy
public class ImmPtlClientChunkMap extends ClientChunkCache {
    private static final Logger LOGGER = LogManager.getLogger();
    
    // the most chunk accesses are from the main thread,
    // so we use two maps to reduce synchronization.
    // the main thread accesses this map, without synchronization
    protected final Long2ObjectOpenHashMap<LevelChunk> chunkMapForMainThread =
        new Long2ObjectOpenHashMap<>();
    // other threads read this map, with synchronization
    protected final Long2ObjectOpenHashMap<LevelChunk> chunkMapForOtherThreads =
        new Long2ObjectOpenHashMap<>();
    
    public final Thread mainThread;
    
    // MC 26.2 vanilla LevelExtractor/SectionOcclusionGraph double-buffered chunk & empty-section
    // tracking sets (replaces ClientChunkCache.storage's tracking arrays since storage is unused).
    private final UpdateStreams streams = new UpdateStreams();

    public PortalUpdates createPortalUpdates() {
        return new PortalUpdates(streams, chunkMapForMainThread.values());
    }

    // LevelExtractor flips its input sets on each extract. A second terrain renderer must
    // see the same chunk changes without consuming the player's pending updates.
    static final class UpdateStreams {
        UpdateTrackingBuffers extracting = new UpdateTrackingBuffers();
        final List<UpdateTrackingBuffers> all = new java.util.ArrayList<>(List.of(extracting));
    }

    public static final class PortalUpdates implements AutoCloseable {
        private final UpdateStreams streams;
        private final UpdateTrackingBuffers updates = new UpdateTrackingBuffers();

        PortalUpdates(UpdateStreams streams, Iterable<LevelChunk> loaded) {
            this.streams = streams;
            loaded.forEach(updates::onChunkAdded);
            streams.all.add(updates);
        }

        public void extract(Runnable action) {
            UpdateTrackingBuffers previous = streams.extracting;
            streams.extracting = updates;
            try {
                action.run();
            }
            finally {
                streams.extracting = previous;
            }
        }

        @Override
        public void close() {
            streams.all.remove(updates);
        }
    }
    
    public static final SignalArged<LevelChunk> clientChunkLoadSignal = new SignalArged<>();
    public static final SignalArged<LevelChunk> clientChunkUnloadSignal = new SignalArged<>();
    
    public ImmPtlClientChunkMap(ClientLevel clientWorld, int loadDistance) {
        super(clientWorld, 1);
        // the chunk array is unused. make it small by passing 1 as load distance to super constructor
        
        mainThread = ((IEMinecraftClient) Minecraft.getInstance()).ip_getRunningThread();
    }
    
    @Override
    public void drop(ChunkPos chunkPos) {
        Validate.isTrue(Thread.currentThread() == mainThread);
        
//        LOGGER.info("unload {} {}", level, chunkPos);
        
        LevelChunk chunk = chunkMapForMainThread.get(chunkPos.pack());
        if (chunk != null) {
            modifyChunkMap(chunkMap -> {
                chunkMap.remove(chunkPos.pack());
            });
            for (var updates : streams.all) updates.onChunkRemoved(chunk);
            
            O_O.postClientChunkUnloadEvent(chunk);
            this.level.unload(chunk);
            SodiumInterface.invoker.onClientChunkUnloaded(level, chunkPos.x(), chunkPos.z());
            clientChunkUnloadSignal.emit(chunk);
        }
    }
    
    public <T> T readChunkMap(Function<Long2ObjectOpenHashMap<LevelChunk>, T> func) {
        if (Thread.currentThread() == mainThread) {
            return func.apply(chunkMapForMainThread);
        }
        else {
            synchronized (chunkMapForOtherThreads) {
                return func.apply(chunkMapForOtherThreads);
            }
        }
    }
    
    public void modifyChunkMap(Consumer<Long2ObjectOpenHashMap<LevelChunk>> func) {
        Validate.isTrue(Thread.currentThread() == mainThread);
        func.accept(chunkMapForMainThread);
        synchronized (chunkMapForOtherThreads) {
            func.accept(chunkMapForOtherThreads);
        }
    }
    
    @Override
    public LevelChunk getChunk(int x, int z, ChunkStatus chunkStatus, boolean create) {
        LevelChunk chunk = lookupChunk(ChunkPos.pack(x, z));
        return chunk == null && create ? emptyChunk : chunk;
    }

    // Main-thread gets dominate terrain extraction. Avoid a capturing callback
    // per lookup and keep the secondary map under the same lock as writers.
    private LevelChunk lookupChunk(long key) {
        if (Thread.currentThread() == mainThread) {
            return chunkMapForMainThread.get(key);
        }
        synchronized (chunkMapForOtherThreads) {
            return chunkMapForOtherThreads.get(key);
        }
    }

    /**
     * Overrides Voxy's {@code ICheekyClientChunkCache#voxy$cheekyGetChunk(int, int)} mixed into
     * {@link ClientChunkCache}, since {@code ImmPtlClientChunkMap} does not populate vanilla's
     * {@code ClientChunkCache.storage} array. Harmless when Voxy is absent.
     */
    public LevelChunk voxy$cheekyGetChunk(int x, int z) {
        return lookupChunk(ChunkPos.pack(x, z));
    }
    
    public boolean isChunkLoaded(int x, int z) {
        return lookupChunk(ChunkPos.pack(x, z)) != null;
    }
    
    @Override
    public void replaceBiomes(int x, int z, FriendlyByteBuf friendlyByteBuf) {
        Validate.isTrue(Thread.currentThread() == mainThread);
        
        long chunkPosLong = ChunkPos.pack(x, z);
        
        LevelChunk worldChunk = chunkMapForMainThread.get(chunkPosLong);
        ChunkPos chunkPos = new ChunkPos(x, z);
        if (worldChunk == null) {
            LOGGER.error("Trying to replace biomes for missing chunk {} {}", x, z);
        }
        else {
            worldChunk.replaceBiomes(friendlyByteBuf);
        }
    }
    
    @Override
    public LevelChunk replaceWithPacketData(
        int x, int z,
        FriendlyByteBuf buf, java.util.Map<net.minecraft.world.level.levelgen.Heightmap.Types, long[]> nbt,
        Consumer<ClientboundLevelChunkPacketData.BlockEntityTagOutput> consumer
    ) {
        Validate.isTrue(Thread.currentThread() == mainThread);
        
        long chunkPosLong = ChunkPos.pack(x, z);
        LevelChunk worldChunk = chunkMapForMainThread.get(chunkPosLong);
        if (worldChunk == null) {
            worldChunk = new LevelChunk(this.level, new ChunkPos(x, z));
            loadChunkDataFromPacket(buf, nbt, worldChunk, consumer);
            
            LevelChunk worldChunkToPut = worldChunk; // lambda can only capture effectively final variables
            modifyChunkMap(chunkMap -> {
                chunkMap.put(chunkPosLong, worldChunkToPut);
            });
            for (var updates : streams.all) updates.onChunkAdded(worldChunk);
        }
        else {
            loadChunkDataFromPacket(buf, nbt, worldChunk, consumer);
            for (var updates : streams.all) updates.refreshEmptySections(worldChunk);
        }
        
        this.level.onChunkLoaded(new ChunkPos(x, z));
        O_O.postClientChunkLoadEvent(worldChunk);
        SodiumInterface.invoker.onClientChunkLoaded(level, x, z);
        clientChunkLoadSignal.emit(worldChunk);
        
//        LOGGER.info("load {} {} {}", level, x, z);
        
        return worldChunk;
    }
    
    /**
     * {@link net.minecraft.core.IdMap#byIdOrThrow(int)}
     * {@link net.minecraft.world.level.chunk.LinearPalette#read(FriendlyByteBuf)}
     */
    private void loadChunkDataFromPacket(
        FriendlyByteBuf buf,
        java.util.Map<net.minecraft.world.level.levelgen.Heightmap.Types, long[]> nbt,
        LevelChunk worldChunk,
        Consumer<ClientboundLevelChunkPacketData.BlockEntityTagOutput> consumer
    ) {
        try {
            worldChunk.replaceWithPacketData(buf, nbt, consumer);
        }
        catch (Exception e) {
            LOGGER.error(
                "Error deserializing chunk packet {} {}",
                worldChunk.getLevel().dimension().identifier(),
                worldChunk.getPos(),
                e
            );
            CHelper.printChat(
                Component
                    .literal("Failed to deserialize chunk packet. %s %s %s".formatted(
                        worldChunk.getLevel().dimension().identifier(),
                        worldChunk.getPos().x(), worldChunk.getPos().z()
                    ))
                    .append(Component.literal(" Report issue:"))
                    .append(McHelper.getLinkText(O_O.getIssueLink()))
                    .withStyle(ChatFormatting.RED)
            );
            
            throw new RuntimeException(e);
        }
    }
    
    public List<LevelChunk> getCopiedChunkList() {
        return readChunkMap((chunkMap) -> {
            return Arrays.asList(chunkMap.values().toArray(new LevelChunk[0]));
        });
    }
    
    @Override
    public void updateViewCenter(int x, int z) {
        // do nothing
    }
    
    @Override
    public void updateViewRadius(int r) {
        // do nothing
    }
    
    @Override
    public String gatherStats() {
        return "Client Chunks (ImmPtl) " + getLoadedChunksCount();
    }
    
    @Override
    public int getLoadedChunksCount() {
        return readChunkMap(chunkMap -> {
            return chunkMap.size();
        });
    }
    
    @Override
    public void onLightUpdate(LightLayer lightType, SectionPos chunkSectionPos) {
        // vanilla uses Minecraft.levelExtractor, which belongs to the player's dimension: use this level's extractor
        net.minecraft.client.renderer.extract.LevelExtractor extractor =
            qouteall.imm_ptl.core.ClientWorldLoader.WORLD_EXTRACTOR_MAP.get(this.level.dimension());
        if (extractor == null && Minecraft.getInstance().level == this.level) {
            extractor = Minecraft.getInstance().levelExtractor;
        }
        if (extractor != null) {
            extractor.setSectionDirty(chunkSectionPos.x(), chunkSectionPos.y(), chunkSectionPos.z());
        }
    }

    @Override
    public LongOpenHashSet addedEmptySections() {
        return streams.extracting.addedEmptySections();
    }

    @Override
    public LongOpenHashSet removedEmptySections() {
        return streams.extracting.removedEmptySections();
    }

    @Override
    public LongOpenHashSet addedLoadedChunks() {
        return streams.extracting.addedLoadedChunks();
    }

    @Override
    public LongOpenHashSet removedLoadedChunks() {
        return streams.extracting.removedLoadedChunks();
    }

    @Override
    public void flipUpdateTrackingSets() {
        streams.extracting.flip();
    }

    @Override
    public void onSectionEmptinessChanged(int sectionX, int sectionY, int sectionZ, boolean isEmpty) {
        if (!isChunkLoaded(sectionX, sectionZ)) {
            return;
        }
        for (var updates : streams.all) {
            updates.onSectionEmptinessChanged(sectionX, sectionY, sectionZ, isEmpty);
        }
    }

    /**
     * Pure double-buffered chunk &amp; empty-section update tracker matching MC 26.2
     * {@code ClientChunkCache$Storage}'s update sets consumed by vanilla {@code LevelExtractor}
     * and {@code SectionOcclusionGraph}.
     * <p>
     * Keeping opposite add/remove sets mutually exclusive within a single frame ensures that if a
     * chunk or section toggles state twice before {@link #flip()}, {@code SectionOcclusionGraph}
     * (which applies {@code addAll} followed by {@code removeAll}) always converges to the final
     * state.
     */
    static final class UpdateTrackingBuffers {
        private static final int BUFFER_COUNT = 2;

        private final LongOpenHashSet[] addedEmptySections = new LongOpenHashSet[BUFFER_COUNT];
        private final LongOpenHashSet[] removedEmptySections = new LongOpenHashSet[BUFFER_COUNT];
        private final LongOpenHashSet[] addedLoadedChunks = new LongOpenHashSet[BUFFER_COUNT];
        private final LongOpenHashSet[] removedLoadedChunks = new LongOpenHashSet[BUFFER_COUNT];
        // If a chunk was present at the last extraction and is dropped then
        // reloaded, its next drop must still reach the graph. A chunk that both
        // arrived and went away between extractions needs no record at all.
        private final LongOpenHashSet replaced = new LongOpenHashSet(0);
        private int updatingSetsIndex = 0;

        UpdateTrackingBuffers() {
            for (int i = 0; i < BUFFER_COUNT; i++) {
                addedEmptySections[i] = new LongOpenHashSet();
                removedEmptySections[i] = new LongOpenHashSet();
                addedLoadedChunks[i] = new LongOpenHashSet();
                removedLoadedChunks[i] = new LongOpenHashSet();
            }
        }

        LongOpenHashSet addedEmptySections() {
            return addedEmptySections[updatingSetsIndex];
        }

        LongOpenHashSet removedEmptySections() {
            return removedEmptySections[updatingSetsIndex];
        }

        LongOpenHashSet addedLoadedChunks() {
            return addedLoadedChunks[updatingSetsIndex];
        }

        LongOpenHashSet removedLoadedChunks() {
            return removedLoadedChunks[updatingSetsIndex];
        }

        void flip() {
            replaced.clear();
            updatingSetsIndex = (updatingSetsIndex + 1) % BUFFER_COUNT;
            addedEmptySections[updatingSetsIndex].clear();
            removedEmptySections[updatingSetsIndex].clear();
            addedLoadedChunks[updatingSetsIndex].clear();
            removedLoadedChunks[updatingSetsIndex].clear();
        }

        void onChunkAdded(LevelChunk chunk) {
            ChunkPos pos = chunk.getPos();
            LevelChunkSection[] sections = chunk.getSections();
            int idx = updatingSetsIndex;
            long chunkLong = pos.pack();
            addedLoadedChunks[idx].add(chunkLong);
            if (removedLoadedChunks[idx].remove(chunkLong)) replaced.add(chunkLong);
            for (int i = 0; i < sections.length; i++) {
                if (sections[i].hasOnlyAir()) {
                    long secLong = SectionPos.asLong(pos.x(), chunk.getSectionYFromSectionIndex(i), pos.z());
                    addedEmptySections[idx].add(secLong);
                    removedEmptySections[idx].remove(secLong);
                }
            }
        }

        void onChunkAdded(int chunkX, int chunkZ, int minSectionY, boolean[] sectionHasOnlyAir) {
            int idx = updatingSetsIndex;
            long chunkLong = ChunkPos.pack(chunkX, chunkZ);
            addedLoadedChunks[idx].add(chunkLong);
            if (removedLoadedChunks[idx].remove(chunkLong)) replaced.add(chunkLong);
            for (int i = 0; i < sectionHasOnlyAir.length; i++) {
                if (sectionHasOnlyAir[i]) {
                    long secLong = SectionPos.asLong(chunkX, minSectionY + i, chunkZ);
                    addedEmptySections[idx].add(secLong);
                    removedEmptySections[idx].remove(secLong);
                }
            }
        }

        void refreshEmptySections(LevelChunk chunk) {
            ChunkPos pos = chunk.getPos();
            LevelChunkSection[] sections = chunk.getSections();
            int idx = updatingSetsIndex;
            for (int i = 0; i < sections.length; i++) {
                long secLong = SectionPos.asLong(pos.x(), chunk.getSectionYFromSectionIndex(i), pos.z());
                if (sections[i].hasOnlyAir()) {
                    addedEmptySections[idx].add(secLong);
                    removedEmptySections[idx].remove(secLong);
                }
                else {
                    removedEmptySections[idx].add(secLong);
                    addedEmptySections[idx].remove(secLong);
                }
            }
        }

        void refreshEmptySections(int chunkX, int chunkZ, int minSectionY, boolean[] sectionHasOnlyAir) {
            int idx = updatingSetsIndex;
            for (int i = 0; i < sectionHasOnlyAir.length; i++) {
                long secLong = SectionPos.asLong(chunkX, minSectionY + i, chunkZ);
                if (sectionHasOnlyAir[i]) {
                    addedEmptySections[idx].add(secLong);
                    removedEmptySections[idx].remove(secLong);
                }
                else {
                    removedEmptySections[idx].add(secLong);
                    addedEmptySections[idx].remove(secLong);
                }
            }
        }

        void onChunkRemoved(LevelChunk chunk) {
            ChunkPos pos = chunk.getPos();
            onChunkRemoved(pos.x(), pos.z(), chunk.getSectionYFromSectionIndex(0), chunk.getSections().length);
        }

        void onChunkRemoved(int chunkX, int chunkZ, int minSectionY, int sectionCount) {
            int idx = updatingSetsIndex;
            long chunkLong = ChunkPos.pack(chunkX, chunkZ);
            boolean transientChunk = addedLoadedChunks[idx].remove(chunkLong) && !replaced.remove(chunkLong);
            if (!transientChunk) removedLoadedChunks[idx].add(chunkLong);
            for (int i = 0; i < sectionCount; i++) {
                long section = SectionPos.asLong(chunkX, minSectionY + i, chunkZ);
                addedEmptySections[idx].remove(section);
                if (transientChunk) removedEmptySections[idx].remove(section);
                else removedEmptySections[idx].add(section);
            }
        }

        void onSectionEmptinessChanged(int sectionX, int sectionY, int sectionZ, boolean isEmpty) {
            int idx = updatingSetsIndex;
            long secLong = SectionPos.asLong(sectionX, sectionY, sectionZ);
            if (isEmpty) {
                addedEmptySections[idx].add(secLong);
                removedEmptySections[idx].remove(secLong);
            }
            else {
                removedEmptySections[idx].add(secLong);
                addedEmptySections[idx].remove(secLong);
            }
        }
    }
    
}
