package qouteall.imm_ptl.fabric;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.gui.screens.Screen;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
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
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FabricMetadataTest {
    private static final String WIKI_URL = "https://labs.tigxr.com/wiki/immersive-portals/";
    private static final String DISCORD_URL = "https://discord.gg/jbpVurfmjn";

    @Test
    void fabricPlatformServiceProviderIsLoaded() {
        assertEquals("fabric", IPPlatform.get().getLoaderName());
        assertFalse(IPPlatform.get().isForge());
    }

    @Test
    void fabricModJsonHasAlignedLinksAndModestAttribution() throws Exception {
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
            assertEquals("~26.4.1", depends.get("minecraft").getAsString());
            assertFalse(depends.has("cloth-config"), "Fabric 26.4 must not require external Cloth Config (bundled via JiJ with IPVanillaConfigScreen fallback)");
            assertFalse(depends.has("cloth-config2"), "Fabric 26.4 must not require external cloth-config2");
        }

        ClassNode entryNode = readClassNode("qouteall/imm_ptl/core/platform_specific/IPModMenuConfigEntry.class");
        boolean callsDispatcher = false;
        for (MethodNode m : entryNode.methods) {
            for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode mi) {
                    assertFalse(
                        mi.owner.startsWith("me/shedaniel/"),
                        "IPModMenuConfigEntry must not directly call Cloth Config: " + mi.owner + "." + mi.name
                    );
                    assertFalse(
                        mi.owner.endsWith("/IPConfigGUI"),
                        "IPModMenuConfigEntry must dispatch via ClientDebugCommand.createBestConfigScreen rather than referencing IPConfigGUI directly"
                    );
                    if ("qouteall/imm_ptl/core/commands/ClientDebugCommand".equals(mi.owner)
                        && "createBestConfigScreen".equals(mi.name)) {
                        callsDispatcher = true;
                    }
                }
                else if (insn instanceof TypeInsnNode ti) {
                    assertFalse(ti.desc.startsWith("me/shedaniel/"), "IPModMenuConfigEntry must not directly reference Cloth Config type " + ti.desc);
                }
            }
            for (var bsm : m.instructions) {
                if (bsm instanceof org.objectweb.asm.tree.InvokeDynamicInsnNode indy) {
                    for (Object arg : indy.bsmArgs) {
                        if (arg instanceof org.objectweb.asm.Handle h
                            && "qouteall/imm_ptl/core/commands/ClientDebugCommand".equals(h.getOwner())
                            && "createBestConfigScreen".equals(h.getName())) {
                            callsDispatcher = true;
                        }
                    }
                }
            }
        }
        assertTrue(callsDispatcher, "IPModMenuConfigEntry must delegate to ClientDebugCommand.createBestConfigScreen");

        // Verify shared dispatcher and Cloth Config GUI target exist with expected public static signatures
        Method dispatchMethod = ClientDebugCommand.class.getMethod("createBestConfigScreen", Screen.class);
        assertTrue(Modifier.isStatic(dispatchMethod.getModifiers()));
        assertEquals(Screen.class, dispatchMethod.getReturnType());

        Method clothGuiMethod = IPConfigGUI.class.getMethod("createClothConfigScreen", Screen.class);
        assertTrue(Modifier.isStatic(clothGuiMethod.getModifiers()));
        assertEquals(Screen.class, clothGuiMethod.getReturnType());
    }

    private static ClassNode readClassNode(String resourcePath) throws IOException {
        try (InputStream is = FabricMetadataTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(is, resourcePath + " must be compiled");
            ClassNode node = new ClassNode();
            new ClassReader(is).accept(node, 0);
            return node;
        }
    }
}
