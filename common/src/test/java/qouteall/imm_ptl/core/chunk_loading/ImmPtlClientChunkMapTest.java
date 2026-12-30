package qouteall.imm_ptl.core.chunk_loading;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ImmPtlClientChunkMapTest {

    @Test
    void portalExtractionDoesNotConsumePlayerOrSiblingChunkChanges() {
        var streams = new ImmPtlClientChunkMap.UpdateStreams();
        var main = streams.extracting;
        long chunk = ChunkPos.pack(64, 0);
        long section = SectionPos.asLong(64, 13, 0);
        try (var portal = new ImmPtlClientChunkMap.PortalUpdates(streams, List.of());
             var sibling = new ImmPtlClientChunkMap.PortalUpdates(streams, List.of())) {
            for (var updates : streams.all) {
                updates.onChunkAdded(64, 0, 13, new boolean[]{true});
            }
            portal.extract(() -> {
                var first = streams.extracting;
                assertNotSame(main, first);
                assertTrue(first.addedLoadedChunks().contains(chunk));
                first.flip();
                assertTrue(first.addedLoadedChunks().isEmpty());
                sibling.extract(() -> {
                    assertTrue(streams.extracting.addedEmptySections().contains(section));
                    streams.extracting.flip();
                });
                assertSame(first, streams.extracting);
            });
            assertSame(main, streams.extracting);
            assertTrue(main.addedLoadedChunks().contains(chunk));
            assertTrue(main.addedEmptySections().contains(section));
            for (var updates : streams.all) updates.onChunkRemoved(64, 0, 13, 1);
            main.flip();
            portal.extract(() -> assertTrue(streams.extracting.removedLoadedChunks().contains(chunk)));
        }
        assertEquals(List.of(main), streams.all);
    }

    @Test
    void failedPortalExtractionRestoresPlayerTracking() {
        var streams = new ImmPtlClientChunkMap.UpdateStreams();
        var main = streams.extracting;
        try (var portal = new ImmPtlClientChunkMap.PortalUpdates(streams, List.of())) {
            assertThrows(IllegalStateException.class, () -> portal.extract(() -> {
                streams.extracting.flip();
                throw new IllegalStateException("failed view");
            }));
            assertSame(main, streams.extracting);
        }
        assertEquals(List.of(main), streams.all);
    }

    @Test
    void overridesAllMinecraft26_2ClientChunkCacheUpdateTrackingMethods() throws NoSuchMethodException {
        Class<?> clazz = ImmPtlClientChunkMap.class;
        List<Method> required = List.of(
            clazz.getDeclaredMethod("addedEmptySections"),
            clazz.getDeclaredMethod("removedEmptySections"),
            clazz.getDeclaredMethod("addedLoadedChunks"),
            clazz.getDeclaredMethod("removedLoadedChunks"),
            clazz.getDeclaredMethod("flipUpdateTrackingSets"),
            clazz.getDeclaredMethod("onSectionEmptinessChanged", int.class, int.class, int.class, boolean.class)
        );
        for (Method method : required) {
            assertEquals(clazz, method.getDeclaringClass(), "Expected override on ImmPtlClientChunkMap: " + method);
        }
    }

    @Test
    void doubleBufferingPreservesSnapshotAcrossFlipAndClearsRecycledBuffer() {
        ImmPtlClientChunkMap.UpdateTrackingBuffers buffers = new ImmPtlClientChunkMap.UpdateTrackingBuffers();
        long c1 = ChunkPos.pack(3, -5);
        long c2 = ChunkPos.pack(10, 12);
        long secEmpty = SectionPos.asLong(3, 0, -5);
        long secSolid = SectionPos.asLong(3, 1, -5);

        buffers.onChunkAdded(3, -5, 0, new boolean[]{true, false});

        // Capture buffer 0 references just like LevelExtractor.extract() does before flipping.
        LongOpenHashSet snapAddedChunks = buffers.addedLoadedChunks();
        LongOpenHashSet snapRemovedChunks = buffers.removedLoadedChunks();
        LongOpenHashSet snapAddedEmpty = buffers.addedEmptySections();
        LongOpenHashSet snapRemovedEmpty = buffers.removedEmptySections();

        assertTrue(snapAddedChunks.contains(c1));
        assertTrue(snapRemovedChunks.isEmpty());
        assertTrue(snapAddedEmpty.contains(secEmpty));
        assertFalse(snapAddedEmpty.contains(secSolid));
        assertTrue(snapRemovedEmpty.isEmpty());

        buffers.flip();

        // New active buffer (buffer 1) starts empty while buffer 0 snapshot remains intact for render thread.
        assertNotSame(snapAddedChunks, buffers.addedLoadedChunks());
        assertTrue(buffers.addedLoadedChunks().isEmpty());
        assertTrue(buffers.addedEmptySections().isEmpty());
        assertTrue(snapAddedChunks.contains(c1));
        assertTrue(snapAddedEmpty.contains(secEmpty));

        // Mutating buffer 1 does not disturb buffer 0's snapshot.
        buffers.onChunkAdded(10, 12, -4, new boolean[]{false, true});
        assertTrue(buffers.addedLoadedChunks().contains(c2));
        assertFalse(snapAddedChunks.contains(c2));

        // Second flip recycles buffer 0 and clears its stale entries.
        buffers.flip();
        assertSame(snapAddedChunks, buffers.addedLoadedChunks());
        assertTrue(buffers.addedLoadedChunks().isEmpty());
        assertTrue(buffers.addedEmptySections().isEmpty());
        assertTrue(buffers.removedLoadedChunks().isEmpty());
        assertTrue(buffers.removedEmptySections().isEmpty());
    }

    @Test
    void refreshEmptySectionsAndSectionEmptinessChangedMatchVanillaSemantics() {
        ImmPtlClientChunkMap.UpdateTrackingBuffers buffers = new ImmPtlClientChunkMap.UpdateTrackingBuffers();
        long s0 = SectionPos.asLong(2, -4, 7);
        long s1 = SectionPos.asLong(2, -3, 7);
        long s2 = SectionPos.asLong(2, -2, 7);

        buffers.refreshEmptySections(2, 7, -4, new boolean[]{true, false, true});

        assertTrue(buffers.addedLoadedChunks().isEmpty());
        assertTrue(buffers.removedLoadedChunks().isEmpty());
        assertTrue(buffers.addedEmptySections().contains(s0));
        assertTrue(buffers.removedEmptySections().contains(s1));
        assertTrue(buffers.addedEmptySections().contains(s2));

        // Toggle section s0 from empty -> non-empty and s1 from non-empty -> empty in the same frame.
        buffers.onSectionEmptinessChanged(2, -4, 7, false);
        buffers.onSectionEmptinessChanged(2, -3, 7, true);

        assertFalse(buffers.addedEmptySections().contains(s0));
        assertTrue(buffers.removedEmptySections().contains(s0));
        assertTrue(buffers.addedEmptySections().contains(s1));
        assertFalse(buffers.removedEmptySections().contains(s1));
    }

    @Test
    void unrenderedWorldForgetsChunksThatCameAndWentBetweenExtracts() {
        var buffers = new ImmPtlClientChunkMap.UpdateTrackingBuffers();
        boolean[] sections = {true, false, true};
        for (int x = -2048; x < 2048; x++) {
            buffers.onChunkAdded(x, -x, -4, sections);
            buffers.onSectionEmptinessChanged(x, -4, -x, false);
            buffers.onSectionEmptinessChanged(x, -3, -x, true);
            buffers.onChunkRemoved(x, -x, -4, sections.length);
        }
        assertTrue(buffers.addedLoadedChunks().isEmpty());
        assertTrue(buffers.removedLoadedChunks().isEmpty());
        assertTrue(buffers.addedEmptySections().isEmpty());
        assertTrue(buffers.removedEmptySections().isEmpty());
    }

    @Test
    void repeatedReplacementStillRemovesAPreviouslyExtractedChunk() {
        var buffers = new ImmPtlClientChunkMap.UpdateTrackingBuffers();
        buffers.onChunkAdded(-2, 3, -4, new boolean[]{true, false});
        buffers.flip();
        for (int i = 0; i < 3; i++) {
            buffers.onChunkRemoved(-2, 3, -4, 2);
            buffers.onChunkAdded(-2, 3, -4, new boolean[]{false, true});
        }
        buffers.onChunkRemoved(-2, 3, -4, 2);
        assertTrue(buffers.removedLoadedChunks().contains(ChunkPos.pack(-2, 3)));
        assertTrue(buffers.addedLoadedChunks().isEmpty());
        assertEquals(2, buffers.removedEmptySections().size());
        assertTrue(buffers.addedEmptySections().isEmpty());
        buffers.flip();
        buffers.onChunkAdded(-2, 3, -4, new boolean[]{true, true});
        buffers.onChunkRemoved(-2, 3, -4, 2);
        assertTrue(buffers.removedLoadedChunks().isEmpty());
        assertTrue(buffers.removedEmptySections().isEmpty());
    }

    @Test
    void sameFrameDropAndReloadConvergesCorrectlyUnderSectionOcclusionGraphApplyOrder() {
        ImmPtlClientChunkMap.UpdateTrackingBuffers buffers = new ImmPtlClientChunkMap.UpdateTrackingBuffers();
        long chunkLong = ChunkPos.pack(-2, 4);
        long sec0 = SectionPos.asLong(-2, 0, 4);
        long sec1 = SectionPos.asLong(-2, 1, 4);

        // Simulate SectionOcclusionGraph's persistent sets starting with chunk loaded & sec0 empty.
        LongOpenHashSet graphLoadedChunks = new LongOpenHashSet();
        LongOpenHashSet graphEmptySections = new LongOpenHashSet();
        graphLoadedChunks.add(chunkLong);
        graphEmptySections.add(sec0);

        // Drop then immediately reload the same chunk within one frame, now with sec0 solid and sec1 empty.
        buffers.onChunkRemoved(-2, 4, 0, 2);
        buffers.onChunkAdded(-2, 4, 0, new boolean[]{false, true});

        // Apply in SectionOcclusionGraph.updateLoadedChunks / updateEmptySections exact order (addAll then removeAll).
        graphLoadedChunks.addAll(buffers.addedLoadedChunks());
        graphLoadedChunks.removeAll(buffers.removedLoadedChunks());
        graphEmptySections.addAll(buffers.addedEmptySections());
        graphEmptySections.removeAll(buffers.removedEmptySections());

        assertTrue(graphLoadedChunks.contains(chunkLong), "Reloaded chunk must remain in SectionOcclusionGraph.loadedChunks");
        assertFalse(graphEmptySections.contains(sec0), "Previously empty section that became solid must be removed from emptySections");
        assertTrue(graphEmptySections.contains(sec1), "Newly empty section must be present in emptySections");

        // Now flip and unload cleanly.
        buffers.flip();
        buffers.onChunkRemoved(-2, 4, 0, 2);

        graphLoadedChunks.addAll(buffers.addedLoadedChunks());
        graphLoadedChunks.removeAll(buffers.removedLoadedChunks());
        graphEmptySections.addAll(buffers.addedEmptySections());
        graphEmptySections.removeAll(buffers.removedEmptySections());

        assertFalse(graphLoadedChunks.contains(chunkLong));
        assertTrue(graphEmptySections.isEmpty());
    }

    @Test
    void allRegisteredImmersivePortalsItemsHaveValid26_2ItemDefinitionsModelsAndTextures() throws Exception {
        ClassLoader cl = ImmPtlClientChunkMapTest.class.getClassLoader();
        List<String> registeredItems = List.of("command_stick", "portal_helper", "portal_wand");

        for (String id : registeredItems) {
            String itemDefPath = "assets/immersive_portals/items/" + id + ".json";
            JsonObject itemDef = readJson(cl, itemDefPath);
            JsonObject modelObj = itemDef.getAsJsonObject("model");
            assertNotNull(modelObj, "Missing 'model' object in " + itemDefPath);
            assertEquals("minecraft:model", modelObj.get("type").getAsString(), "Unexpected model type in " + itemDefPath);
            String expectedModelRef = "immersive_portals:item/" + id;
            assertEquals(expectedModelRef, modelObj.get("model").getAsString(), "Unexpected model id in " + itemDefPath);

            String itemModelPath = "assets/immersive_portals/models/item/" + id + ".json";
            JsonObject itemModel = readJson(cl, itemModelPath);
            if (itemModel.has("textures")) {
                JsonObject textures = itemModel.getAsJsonObject("textures");
                for (String key : textures.keySet()) {
                    String texRef = textures.get(key).getAsString();
                    assertAssetTextureExists(cl, texRef, itemModelPath);
                }
            }
            else {
                String parent = itemModel.get("parent").getAsString();
                assertTrue(parent.startsWith("immersive_portals:block/"), "Expected block parent for " + itemModelPath);
                String blockModelName = parent.substring("immersive_portals:block/".length());
                String blockModelPath = "assets/immersive_portals/models/block/" + blockModelName + ".json";
                JsonObject blockModel = readJson(cl, blockModelPath);
                JsonObject textures = blockModel.getAsJsonObject("textures");
                assertNotNull(textures, "Missing textures in " + blockModelPath);
                for (String key : textures.keySet()) {
                    assertAssetTextureExists(cl, textures.get(key).getAsString(), blockModelPath);
                }
            }
        }
    }

    private static JsonObject readJson(ClassLoader cl, String resourcePath) throws Exception {
        try (InputStream in = cl.getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Missing resource on classpath: " + resourcePath);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static void assertAssetTextureExists(ClassLoader cl, String texRef, String referrer) {
        String prefix = "immersive_portals:";
        assertTrue(texRef.startsWith(prefix), "Unexpected texture namespace " + texRef + " in " + referrer);
        String rel = texRef.substring(prefix.length());
        String pngPath = "assets/immersive_portals/textures/" + rel + ".png";
        assertNotNull(cl.getResource(pngPath), "Missing texture PNG " + pngPath + " referenced by " + referrer);
    }
}
