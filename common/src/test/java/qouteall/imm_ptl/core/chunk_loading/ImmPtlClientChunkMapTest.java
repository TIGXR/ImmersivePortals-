package qouteall.imm_ptl.core.chunk_loading;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ImmPtlClientChunkMapTest {

    @Test
    void overridesAllMinecraft26_1ClientChunkCacheUpdateTrackingMethods() throws NoSuchMethodException {
        Class<?> clazz = ImmPtlClientChunkMap.class;
        List<Method> required = List.of(
            clazz.getDeclaredMethod("getLoadedEmptySections"),
            clazz.getDeclaredMethod("onSectionEmptinessChanged", int.class, int.class, int.class, boolean.class)
        );
        for (Method method : required) {
            assertEquals(clazz, method.getDeclaringClass(), "Expected override on ImmPtlClientChunkMap: " + method);
        }
    }

    @Test
    void wakesTheGraphExactlyOnceWhenAnEmptySectionBecomesSolid() {
        List<Long> dirty = new ArrayList<>();
        var sections = new ImmPtlClientChunkMap.EmptySections(dirty::add);
        sections.update(2, -4, 7, false);
        sections.update(2, -4, 7, true);
        sections.update(2, -4, 7, true);
        assertTrue(dirty.isEmpty());
        assertTrue(sections.loaded.contains(SectionPos.asLong(2, -4, 7)));
        sections.update(2, -4, 7, false);
        sections.update(2, -4, 7, false);
        assertEquals(List.of(SectionPos.asLong(2, -4, 7)), dirty);
        assertTrue(sections.loaded.isEmpty());
    }

    @Test
    void droppingAndReloadingOnlyAffectsTheTargetChunk() {
        var sections = new ImmPtlClientChunkMap.EmptySections(id -> fail("Unexpected wake " + id));
        sections.update(-2, -4, 7, true);
        sections.update(-2, 19, 7, true);
        sections.update(-2, 19, 8, true);
        sections.drop(-2, 7, -4, 24);
        sections.update(-2, -4, 7, false);
        sections.update(-2, 0, 7, true);
        assertEquals(2, sections.loaded.size());
        assertTrue(sections.loaded.contains(SectionPos.asLong(-2, 19, 8)));
        assertTrue(sections.loaded.contains(SectionPos.asLong(-2, 0, 7)));
    }

    @Test
    void visitingAndUnloadingDistantChunksLeavesNoPendingHistory() {
        var sections = new ImmPtlClientChunkMap.EmptySections(id -> fail("Unexpected wake " + id));
        for (int x = -2048; x < 2048; x++) {
            for (int y = -4; y < 20; y++) sections.update(x, y, -x, true);
            sections.drop(x, -x, -4, 24);
        }
        assertTrue(sections.loaded.isEmpty());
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
