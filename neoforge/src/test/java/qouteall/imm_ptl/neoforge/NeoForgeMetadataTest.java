package qouteall.imm_ptl.neoforge;

import net.minecraft.client.gui.screens.Screen;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.VersionRange;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import qouteall.imm_ptl.core.commands.ClientDebugCommand;
import qouteall.imm_ptl.core.platform_specific.IPConfigGUI;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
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
    void neoforgeModsTomlHasAlignedLinksMixinsAccessTransformerAndModestAttribution() throws Exception {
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
            assertFalse(raw.contains("cloth_config"), "NeoForge 26.4 must not require external Cloth Config (bundled via JiJ with IPVanillaConfigScreen fallback)");
            assertTrue(raw.contains("file = \"META-INF/accesstransformer.cfg\""));
        }

        ClassNode clientNode = readClassNode("qouteall/imm_ptl/neoforge/ImmersivePortalsNeoForgeClient.class");
        boolean callsDispatcher = false;
        for (MethodNode m : clientNode.methods) {
            for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode mi) {
                    assertFalse(
                        mi.owner.startsWith("me/shedaniel/"),
                        "ImmersivePortalsNeoForgeClient must not directly call Cloth Config: " + mi.owner + "." + mi.name
                    );
                    assertFalse(
                        mi.owner.endsWith("/IPConfigGUI"),
                        "ImmersivePortalsNeoForgeClient must dispatch via ClientDebugCommand.createBestConfigScreen rather than referencing IPConfigGUI directly"
                    );
                    if ("qouteall/imm_ptl/core/commands/ClientDebugCommand".equals(mi.owner)
                        && "createBestConfigScreen".equals(mi.name)) {
                        callsDispatcher = true;
                    }
                }
                else if (insn instanceof TypeInsnNode ti) {
                    assertFalse(
                        ti.desc.startsWith("me/shedaniel/"),
                        "ImmersivePortalsNeoForgeClient must not directly reference Cloth Config type " + ti.desc
                    );
                }
                else if (insn instanceof InvokeDynamicInsnNode indy) {
                    for (Object arg : indy.bsmArgs) {
                        if (arg instanceof Handle h
                            && "qouteall/imm_ptl/core/commands/ClientDebugCommand".equals(h.getOwner())
                            && "createBestConfigScreen".equals(h.getName())) {
                            callsDispatcher = true;
                        }
                    }
                }
            }
        }
        assertTrue(callsDispatcher, "ImmersivePortalsNeoForgeClient must delegate IConfigScreenFactory to ClientDebugCommand.createBestConfigScreen");

        // Verify shared dispatcher and Cloth Config GUI target exist with expected public static signatures
        Method dispatchMethod = ClientDebugCommand.class.getMethod("createBestConfigScreen", Screen.class);
        assertTrue(Modifier.isStatic(dispatchMethod.getModifiers()));
        assertEquals(Screen.class, dispatchMethod.getReturnType());

        Method clothGuiMethod = IPConfigGUI.class.getMethod("createClothConfigScreen", Screen.class);
        assertTrue(Modifier.isStatic(clothGuiMethod.getModifiers()));
        assertEquals(Screen.class, clothGuiMethod.getReturnType());
    }

    private static ClassNode readClassNode(String resourcePath) throws IOException {
        try (InputStream is = NeoForgeMetadataTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(is, resourcePath + " must be compiled");
            ClassNode node = new ClassNode();
            new ClassReader(is).accept(node, 0);
            return node;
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
    void neoforgeVersionRangesRespectHudLayerApiBoundary() throws Exception {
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
            for (String earlier : new String[]{"26.4.0.0-beta", "26.4.0", "26.4.0.5-beta"}) {
                assertEquals(
                    "dimlib".equals(entry[0]),
                    range.containsVersion(new DefaultArtifactVersion(earlier)),
                    entry[0] + " has an incorrect NeoForge compatibility declaration for " + earlier
                );
            }
            assertTrue(
                range.containsVersion(new DefaultArtifactVersion("26.4.0.6-beta")),
                entry[0] + " neoforge versionRange " + m.group(1) + " must accept 26.4.0.6-beta"
            );
            assertTrue(
                range.containsVersion(new DefaultArtifactVersion("26.4.0.12-beta")),
                entry[0] + " neoforge versionRange " + m.group(1) + " must accept 26.4.0.12-beta"
            );
            assertTrue(
                range.containsVersion(new DefaultArtifactVersion("26.4.0.6")),
                entry[0] + " neoforge versionRange " + m.group(1) + " must accept 26.4.0.6"
            );
            assertFalse(
                range.containsVersion(new DefaultArtifactVersion("26.3.0.119")),
                entry[0] + " neoforge versionRange " + m.group(1) + " must reject 26.3.0.119"
            );
        }
    }
}
