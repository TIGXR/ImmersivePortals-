package qouteall.imm_ptl.neoforge;

import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.VersionRange;
import org.junit.jupiter.api.Test;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NeoForgeMetadataTest {
    private static final String WIKI_URL = "https://labs.tigxr.com/wiki/immersive-portals/";
    private static final String DISCORD_URL = "https://discord.gg/jbpVurfmjn";

    @Test
    void neoforgePlatformServiceProviderIsLoaded() {
        assertEquals("neoforge", IPPlatform.get().getLoaderName());
        assertTrue(IPPlatform.get().isForge());
    }

    @Test
    void neoforgeModsTomlHasAlignedLinksMixinsAccessTransformerAndModestAttribution() throws IOException {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("META-INF/neoforge.mods.toml")) {
            assertNotNull(is, "META-INF/neoforge.mods.toml must exist on classpath");
            String raw = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            assertFalse(raw.contains("yeWGuBqxcw"), "Old Discord invite must not appear in neoforge.mods.toml");
            assertFalse(raw.contains("\"https://tigxr.com\""), "Dead tigxr.com link must not appear in neoforge.mods.toml");

            String lower = raw.toLowerCase(Locale.ROOT);
            assertFalse(lower.contains("by tigxr labs"), "neoforge.mods.toml must not contain 'by TIGXR Labs'");
            assertFalse(lower.contains("tigxr labs edition"), "neoforge.mods.toml must not contain 'TIGXR Labs Edition'");

            assertTrue(raw.contains("displayURL = \"" + WIKI_URL + "\""), "displayURL must point to the canonical wiki");
            assertTrue(raw.contains("issueTrackerURL = \"" + DISCORD_URL + "\""), "issueTrackerURL must point to Discord");
            assertTrue(raw.contains("config = \"imm_ptl.mixins.json\""));
            assertTrue(raw.contains("config = \"imm_ptl_peripheral.mixins.json\""));
            assertTrue(raw.contains("config = \"imm_ptl_compat.mixins.json\""));
            assertTrue(raw.contains("config = \"q_misc_util.mixins.json\""));
            assertFalse(raw.contains("imm_ptl_fabric.mixins.json"), "Fabric mixin config must not be loaded on NeoForge");
            assertFalse(raw.contains("cloth_config"), "NeoForge 26.4 must not require Cloth Config (uses IPVanillaConfigScreen)");
            assertTrue(raw.contains("file = \"META-INF/accesstransformer.cfg\""));
        }

        try (InputStream clientClass = getClass().getClassLoader().getResourceAsStream(
            "qouteall/imm_ptl/neoforge/ImmersivePortalsNeoForgeClient.class"
        )) {
            assertNotNull(clientClass, "ImmersivePortalsNeoForgeClient must be compiled");
            String raw = new String(clientClass.readAllBytes(), StandardCharsets.ISO_8859_1);
            assertFalse(raw.contains("me/shedaniel/clothconfig2/"), "ImmersivePortalsNeoForgeClient must not reference Cloth Config on MC 26.4");
            assertFalse(raw.contains("IPConfigGUI"), "ImmersivePortalsNeoForgeClient must delegate to IPVanillaConfigScreen on MC 26.4");
        }
    }

    @Test
    void neoforgeAccessTransformerExistsAndIncludesCriticalTargets() throws IOException {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("META-INF/accesstransformer.cfg")) {
            assertNotNull(is, "META-INF/accesstransformer.cfg must exist on classpath");
            String raw = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(raw.contains("public net.minecraft.server.MinecraftServer storageSource"));
            assertTrue(raw.contains("public net.minecraft.client.renderer.pipeline.RenderPipelines GLOBALS_SNIPPET"));
            assertTrue(raw.contains("public net.minecraft.client.multiplayer.ClientChunkCache storage"));
        }
    }

    @Test
    void neoforgeAndDimlibVersionRangesAccept26_4BetaReleases() throws Exception {
        Pattern nfRangePattern = Pattern.compile(
            "modId\\s*=\\s*\"neoforge\"[\\s\\S]*?versionRange\\s*=\\s*\"([^\"]+)\""
        );

        String ipToml;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("META-INF/neoforge.mods.toml")) {
            assertNotNull(is, "META-INF/neoforge.mods.toml must exist on classpath");
            ipToml = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
        String dimlibToml = Files.readString(
            Path.of("..", "dimlib-neoforge", "src", "main", "resources", "META-INF", "neoforge.mods.toml"),
            StandardCharsets.UTF_8
        );

        for (String[] entry : new String[][]{
            {"immersive_portals", ipToml},
            {"dimlib", dimlibToml}
        }) {
            Matcher m = nfRangePattern.matcher(entry[1]);
            assertTrue(m.find(), "Missing neoforge dependency versionRange in " + entry[0]);
            VersionRange range = VersionRange.createFromVersionSpec(m.group(1));
            assertTrue(
                range.containsVersion(new DefaultArtifactVersion("26.4.0.0-beta")),
                entry[0] + " neoforge versionRange " + m.group(1) + " must accept 26.4.0.0-beta"
            );
            assertTrue(
                range.containsVersion(new DefaultArtifactVersion("26.4.0.12-beta")),
                entry[0] + " neoforge versionRange " + m.group(1) + " must accept 26.4.0.12-beta"
            );
            assertTrue(
                range.containsVersion(new DefaultArtifactVersion("26.4.0")),
                entry[0] + " neoforge versionRange " + m.group(1) + " must accept 26.4.0"
            );
            assertFalse(
                range.containsVersion(new DefaultArtifactVersion("26.3.0.119")),
                entry[0] + " neoforge versionRange " + m.group(1) + " must reject 26.3.0.119"
            );
        }
    }
}
