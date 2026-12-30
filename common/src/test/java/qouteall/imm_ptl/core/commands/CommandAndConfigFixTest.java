package qouteall.imm_ptl.core.commands;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import me.shedaniel.autoconfig.annotation.ConfigEntry;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import qouteall.imm_ptl.core.platform_specific.IPConfig;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandAndConfigFixTest {

    private static final String WIKI_URL = "https://labs.tigxr.com/wiki/immersive-portals/";
    private static final String DISCORD_URL = "https://discord.gg/jbpVurfmjn";

    @Test
    void ipConfigHidesDeadOptionsAndShowsPortalRenderingControls() throws Exception {
        Field lagAttackProof = IPConfig.class.getDeclaredField("lagAttackProof");
        Field renderYourselfInPortal = IPConfig.class.getDeclaredField("renderYourselfInPortal");
        Field reducedPortalRendering = IPConfig.class.getDeclaredField("reducedPortalRendering");

        assertTrue(
            lagAttackProof.isAnnotationPresent(ConfigEntry.Gui.Excluded.class),
            "lagAttackProof should be excluded from Cloth Config GUI"
        );
        assertFalse(
            renderYourselfInPortal.isAnnotationPresent(ConfigEntry.Gui.Excluded.class),
            "renderYourselfInPortal should be visible in Cloth Config GUI"
        );
        assertFalse(
            reducedPortalRendering.isAnnotationPresent(ConfigEntry.Gui.Excluded.class),
            "reducedPortalRendering should remain visible in Cloth Config GUI"
        );

        Set<String> initStrings = collectStringConstants(readClassNode("qouteall/imm_ptl/core/platform_specific/IPConfig"));
        assertTrue(initStrings.contains(WIKI_URL), "IPConfig wiki URL should point to labs.tigxr.com wiki");
        assertFalse(initStrings.contains("https://tigxr.com"), "IPConfig must not contain dead tigxr.com URL");
    }

    @Test
    void platformLinksAreAligned() throws IOException {
        Set<String> strings = collectStringConstants(readClassNode("qouteall/imm_ptl/core/platform_specific/O_O"));
        assertTrue(strings.contains(DISCORD_URL), "O_O.getIssueLink() should use aligned Discord invite");
        assertFalse(strings.contains("https://discord.gg/yeWGuBqxcw"), "O_O must not contain old Discord invite");
        assertFalse(strings.contains("https://tigxr.com"), "O_O must not contain dead tigxr.com URL");
    }

    @Test
    void commandStickItemUsesModernAttributeIds() throws IOException {
        ClassNode node = readClassNode("qouteall/imm_ptl/peripheral/CommandStickItem");
        Set<String> strings = collectStringConstants(node);

        assertTrue(
            strings.contains("/attribute @s minecraft:scale modifier remove iportal:scaling"),
            "Reset scale command stick must use minecraft:scale"
        );
        assertTrue(
            strings.contains("/attribute @s minecraft:block_interaction_range base set 100"),
            "Long reach command stick must use minecraft:block_interaction_range"
        );
        for (String s : strings) {
            assertFalse(s.contains("minecraft:generic."), "Found pre-1.21.2 generic attribute ID: " + s);
            assertFalse(s.contains("minecraft:player."), "Found pre-1.21.2 player attribute ID: " + s);
        }
    }

    @Test
    void portalPlayerToggleKeepsLegacySpelling() throws IOException {
        Set<String> strings = collectStringConstants(readClassNode("qouteall/imm_ptl/core/commands/PortalCommand"));
        assertTrue(strings.contains("doRenderPlayer"));
        assertTrue(strings.contains("doRenderPayer"));
    }

    @Test
    void portalCommandUsesUpdatedWikiLink() throws IOException {
        ClassNode node = readClassNode("qouteall/imm_ptl/core/commands/PortalCommand");
        Set<String> strings = collectStringConstants(node);
        assertTrue(strings.contains(WIKI_URL), "/portal wiki must point to labs.tigxr.com wiki");
        assertFalse(strings.contains("https://tigxr.com"), "PortalCommand must not contain dead tigxr.com URL");
    }

    @Test
    void portalDebugCommandsDoesNotCallClientOnlyCHelper() throws IOException {
        ClassNode node = readClassNode("qouteall/imm_ptl/core/commands/PortalDebugCommands");
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) {
                    assertFalse(
                        "qouteall/imm_ptl/core/CHelper".equals(call.owner),
                        "PortalDebugCommands." + method.name + " must not call client-only CHelper." + call.name
                    );
                }
            }
        }
    }

    @Test
    void clientDebugCommandRegistersCommandsAndAvoidsUncheckedWorldRendererCast() throws IOException {
        ClassNode outer = readClassNode("qouteall/imm_ptl/core/commands/ClientDebugCommand");
        MethodNode register = findMethod(outer, "register");
        assertNotNull(register, "ClientDebugCommand.register must exist");

        Set<String> registerStrings = collectStringConstants(register);
        assertTrue(registerStrings.contains("imm_ptl_client_debug"), "Must register root /imm_ptl_client_debug command");
        assertTrue(registerStrings.contains("wand"), "Must register wand subcommand");
        assertTrue(registerStrings.contains("disable_warning_for"), "Must register disable_warning_for subcommand");
        assertTrue(registerStrings.contains("disable_update_check"), "Must register disable_update_check subcommand");

        boolean invokesDispatcherRegister = false;
        for (AbstractInsnNode insn : register.instructions) {
            if (insn instanceof MethodInsnNode call
                && "com/mojang/brigadier/CommandDispatcher".equals(call.owner)
                && "register".equals(call.name)
            ) {
                invokesDispatcherRegister = true;
            }
        }
        assertTrue(invokesDispatcherRegister, "ClientDebugCommand.register must invoke dispatcher.register(...)");

        // Ensure RemoteCallables.reportResourceConsumption does not unchecked-cast LevelRenderer to IEWorldRenderer
        ClassNode remoteCallables = readClassNode("qouteall/imm_ptl/core/commands/ClientDebugCommand$RemoteCallables");
        for (MethodNode method : remoteCallables.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof TypeInsnNode typeInsn && typeInsn.getOpcode() == Opcodes.CHECKCAST) {
                    assertFalse(
                        "qouteall/imm_ptl/core/ducks/IEWorldRenderer".equals(typeInsn.desc),
                        "RemoteCallables." + method.name + " must not cast LevelRenderer directly to IEWorldRenderer"
                    );
                }
            }
        }

        // Ensure reload_world_renderer calls MC 26.1's LevelRenderer.allChanged()
        boolean callsLevelRendererAllChanged = false;
        for (MethodNode method : outer.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call
                    && "net/minecraft/client/renderer/LevelRenderer".equals(call.owner)
                    && "allChanged".equals(call.name)
                ) {
                    callsLevelRendererAllChanged = true;
                }
            }
        }
        assertTrue(callsLevelRendererAllChanged, "MC 26.1 reload_world_renderer must call LevelRenderer.allChanged()");
    }

    @Test
    void customPortalGenManagerLoadsReverseGeneration() throws IOException {
        ClassNode node = readClassNode("qouteall/imm_ptl/core/portal/custom_portal_gen/CustomPortalGenManager");
        MethodNode addEntry = findMethod(node, "addEntry");
        assertNotNull(addEntry, "CustomPortalGenManager.addEntry must exist");

        int loadCalls = 0;
        for (AbstractInsnNode insn : addEntry.instructions) {
            if (insn instanceof MethodInsnNode call
                && "qouteall/imm_ptl/core/portal/custom_portal_gen/CustomPortalGenManager".equals(call.owner)
                && "load".equals(call.name)
            ) {
                loadCalls++;
            }
        }
        assertEquals(2, loadCalls, "addEntry must call load() for both forward and reverse portal generations");
    }

    private static ClassNode readClassNode(String internalName) throws IOException {
        try (InputStream is = CommandAndConfigFixTest.class.getClassLoader().getResourceAsStream(internalName + ".class")) {
            assertNotNull(is, "Missing compiled class on classpath: " + internalName);
            ClassReader reader = new ClassReader(is);
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            return node;
        }
    }

    private static MethodNode findMethod(ClassNode node, String name) {
        for (MethodNode method : node.methods) {
            if (name.equals(method.name)) {
                return method;
            }
        }
        return null;
    }

    private static Set<String> collectStringConstants(ClassNode node) {
        Set<String> result = new HashSet<>();
        for (MethodNode method : node.methods) {
            result.addAll(collectStringConstants(method));
        }
        return result;
    }

    private static Set<String> collectStringConstants(MethodNode method) {
        Set<String> result = new HashSet<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof String s) {
                result.add(s);
            }
        }
        return result;
    }
}
