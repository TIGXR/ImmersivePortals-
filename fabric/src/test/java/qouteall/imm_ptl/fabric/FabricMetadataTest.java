package qouteall.imm_ptl.fabric;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class FabricMetadataTest {
    private static final String WIKI_URL = "https://labs.tigxr.com/wiki/immersive-portals/";
    private static final String DISCORD_URL = "https://discord.gg/jbpVurfmjn";

    @Test
    void fabricPlatformServiceProviderIsLoaded() {
        assertEquals("fabric", IPPlatform.get().getLoaderName());
        assertFalse(IPPlatform.get().isForge());
    }

    @Test
    void fabricModJsonHasAlignedLinksAndModestAttribution() throws IOException {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("fabric.mod.json")) {
            assertNotNull(is, "fabric.mod.json must exist on classpath");
            String raw = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            assertFalse(raw.contains("yeWGuBqxcw"), "Old Discord invite must not appear in fabric.mod.json");
            assertFalse(raw.contains("\"https://tigxr.com\""), "Dead tigxr.com link must not appear in fabric.mod.json");

            JsonObject root = JsonParser.parseString(raw).getAsJsonObject();
            String description = root.get("description").getAsString().toLowerCase(Locale.ROOT);
            assertFalse(description.contains("by tigxr labs"), "Description must not contain 'by TIGXR Labs'");
            assertFalse(description.contains("tigxr labs edition"), "Description must not contain 'TIGXR Labs Edition'");

            JsonObject contact = root.getAsJsonObject("contact");
            assertEquals(WIKI_URL, contact.get("homepage").getAsString());
            assertEquals(DISCORD_URL, contact.get("issues").getAsString());

            String modmenuDiscord = root.getAsJsonObject("custom")
                .getAsJsonObject("modmenu")
                .getAsJsonObject("links")
                .get("modmenu.discord")
                .getAsString();
            assertEquals(DISCORD_URL, modmenuDiscord);

            JsonObject depends = root.getAsJsonObject("depends");
            assertEquals("~26.4", depends.get("minecraft").getAsString());
            assertFalse(depends.has("cloth-config"), "Fabric 26.4 must not depend on Cloth Config (uses IPVanillaConfigScreen)");
            assertFalse(depends.has("cloth-config2"), "Fabric 26.4 must not depend on cloth-config2");
        }

        try (InputStream entryClass = getClass().getClassLoader().getResourceAsStream(
            "qouteall/imm_ptl/core/platform_specific/IPModMenuConfigEntry.class"
        )) {
            assertNotNull(entryClass, "IPModMenuConfigEntry must be compiled");
            String raw = new String(entryClass.readAllBytes(), StandardCharsets.ISO_8859_1);
            assertFalse(raw.contains("me/shedaniel/clothconfig2/"), "IPModMenuConfigEntry must not reference Cloth Config on MC 26.4");
            assertFalse(raw.contains("IPConfigGUI"), "IPModMenuConfigEntry must delegate to IPVanillaConfigScreen on MC 26.4");
        }
    }
}
