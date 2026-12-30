package qouteall.imm_ptl.core.platform_specific;

import me.shedaniel.autoconfig.annotation.ConfigEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import qouteall.imm_ptl.core.IPGlobal;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IPConfigAndVanillaScreenTest {
    @Test
    void malformedSettingsAreRecoverableBeforeDefaultsAreSaved(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("immersive_portals.json");
        String broken = "{\"maxPortalLayer\":8,\"dimStackPreset\":{}";
        for (String invalid : List.of(broken, "null")) {
            Files.writeString(file, invalid);
            assertEquals(2, IPConfig.loadConfig(file).maxPortalLayer);
            assertTrue(Files.readString(file).contains("maxPortalLayer"));
        }
        IPConfig.loadConfig(file);
        try (var entries = Files.list(dir)) {
            var backups = entries.filter(p -> p.toString().endsWith(".bak")).toList();
            assertEquals(2, backups.size());
            assertEquals(Set.of(broken, "null"), Set.of(
                Files.readString(backups.get(0)), Files.readString(backups.get(1))
            ));
        }
    }

    @Test
    void livePortalDistanceDefaultsToAutoAndSurvivesReload(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("immersive_portals.json");
        Files.writeString(file, "{\"reducedPortalRendering\":true}");
        IPConfig config = IPConfig.loadConfig(file);
        assertEquals(0, config.livePortalDistance);
        assertTrue(IPVanillaConfigScreen.VISIBLE_CLIENT_OPTIONS.contains("livePortalDistance"));
        int oldDistance = IPGlobal.livePortalDistance;
        boolean oldReduced = IPGlobal.reducedPortalRendering;
        try {
            for (int blocks : new int[]{1, 2, 5, 16, 0, -1, 100}) {
                config.livePortalDistance = blocks;
                config.saveToPath(file);
                config = IPConfig.loadConfig(file);
                assertEquals(blocks, config.livePortalDistance);
                config.onConfigChanged();
                assertEquals(Math.clamp(blocks, 0, 16), IPGlobal.livePortalDistance);
                assertEquals(IPGlobal.livePortalDistance, config.livePortalDistance);
                assertTrue(IPGlobal.reducedPortalRendering);
            }
        }
        finally {
            IPGlobal.livePortalDistance = oldDistance;
            IPGlobal.reducedPortalRendering = oldReduced;
        }
    }

    @Test
    void jsonRoundTripPreservesAllEditedFieldsAndClampsBounds(@TempDir Path tempDir) {
        Path configFile = tempDir.resolve("immersive_portals.json");

        IPConfig initial = IPConfig.loadConfig(configFile);
        assertTrue(Files.isRegularFile(configFile), "loadConfig should create default JSON when missing");
        assertEquals(2, initial.maxPortalLayer);
        assertEquals(2, IPGlobal.maxPortalLayer);
        assertFalse(initial.enableNestedShaderPortals);
        assertFalse(IPGlobal.enableNestedShaderPortals);

        initial.maxPortalLayer = 8;
        initial.shaderPortalResolutionScale = 75;
        initial.enableNestedShaderPortals = true;
        initial.reducedPortalRendering = true;
        initial.pureMirror = true;
        initial.netherPortalMode = IPGlobal.NetherPortalMode.vanilla;
        initial.endPortalMode = IPGlobal.EndPortalMode.toObsidianPlatform;
        initial.indirectLoadingRadiusCap = 12;
        initial.regularPortalLengthLimit = 48;
        initial.scaleLimit = 64;
        initial.portalWandUsableOnSurvivalMode = true;
        initial.saveToPath(configFile);

        IPConfig reloaded = IPConfig.loadConfig(configFile);
        assertEquals(8, reloaded.maxPortalLayer);
        assertEquals(75, reloaded.shaderPortalResolutionScale);
        assertTrue(reloaded.enableNestedShaderPortals);
        assertTrue(reloaded.reducedPortalRendering);
        assertTrue(reloaded.pureMirror);
        assertEquals(IPGlobal.NetherPortalMode.vanilla, reloaded.netherPortalMode);
        assertEquals(IPGlobal.EndPortalMode.toObsidianPlatform, reloaded.endPortalMode);
        assertEquals(12, reloaded.indirectLoadingRadiusCap);
        assertEquals(48, reloaded.regularPortalLengthLimit);
        assertEquals(64, reloaded.scaleLimit);
        assertTrue(reloaded.portalWandUsableOnSurvivalMode);

        // Verify 0..10 valid maxPortalLayer values & enableNestedShaderPortals false round-trip
        for (int layer = 0; layer <= 10; layer++) {
            reloaded.maxPortalLayer = layer;
            reloaded.enableNestedShaderPortals = (layer % 2 == 1);
            reloaded.saveToPath(configFile);
            IPConfig layerReloaded = IPConfig.loadConfig(configFile);
            assertEquals(layer, layerReloaded.maxPortalLayer);
            assertEquals(layer % 2 == 1, layerReloaded.enableNestedShaderPortals);
        }

        // Verify bounds clamping and IPGlobal propagation in onConfigChanged()
        boolean prevNested = IPGlobal.enableNestedShaderPortals;
        int prevLayer = IPGlobal.maxPortalLayer;
        boolean prevReduced = IPGlobal.reducedPortalRendering;
        boolean prevSelf = IPGlobal.renderYourselfInPortal;
        try {
            assertTrue(reloaded.renderYourselfInPortal);
            reloaded.renderYourselfInPortal = false;
            reloaded.saveToPath(configFile);
            reloaded = IPConfig.loadConfig(configFile);
            assertFalse(reloaded.renderYourselfInPortal);
            reloaded.maxPortalLayer = -3;
            reloaded.onConfigChanged();
            assertFalse(IPGlobal.renderYourselfInPortal);
            assertEquals(0, reloaded.maxPortalLayer);
            assertEquals(0, IPGlobal.maxPortalLayer);

            reloaded.maxPortalLayer = 99;
            reloaded.shaderPortalResolutionScale = 5;
            reloaded.enableNestedShaderPortals = true;
            reloaded.indirectLoadingRadiusCap = 100;
            reloaded.scaleLimit = 1;
            reloaded.onConfigChanged();
            assertEquals(10, reloaded.maxPortalLayer);
            assertEquals(10, IPGlobal.maxPortalLayer);
            assertEquals(25, reloaded.shaderPortalResolutionScale);
            assertTrue(IPGlobal.enableNestedShaderPortals);
            assertEquals(32, reloaded.indirectLoadingRadiusCap);
            assertEquals(4, reloaded.scaleLimit);
        }
        finally {
            IPGlobal.enableNestedShaderPortals = prevNested;
            IPGlobal.maxPortalLayer = prevLayer;
            IPGlobal.reducedPortalRendering = prevReduced;
            IPGlobal.renderYourselfInPortal = prevSelf;
        }
    }

    @Test
    void vanillaConfigScreenOptionsExactlyMatchNonExcludedIPConfigFields() {
        Set<String> expectedClient = new LinkedHashSet<>();
        Set<String> expectedCommon = new LinkedHashSet<>();

        for (Field f : IPConfig.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            if (f.isAnnotationPresent(ConfigEntry.Gui.Excluded.class)) {
                continue;
            }
            ConfigEntry.Category cat = f.getAnnotation(ConfigEntry.Category.class);
            if (cat != null && "client".equals(cat.value())) {
                expectedClient.add(f.getName());
            }
            else {
                expectedCommon.add(f.getName());
            }
        }

        assertEquals(
            expectedClient,
            new LinkedHashSet<>(IPVanillaConfigScreen.VISIBLE_CLIENT_OPTIONS),
            "Vanilla config screen client options must match non-excluded client IPConfig fields"
        );
        assertEquals(
            expectedCommon,
            new LinkedHashSet<>(IPVanillaConfigScreen.VISIBLE_COMMON_OPTIONS),
            "Vanilla config screen common options must match non-excluded common IPConfig fields"
        );

        // Dead options remain excluded from vanilla config screen
        List<String> allVisible = new java.util.ArrayList<>();
        allVisible.addAll(IPVanillaConfigScreen.VISIBLE_CLIENT_OPTIONS);
        allVisible.addAll(IPVanillaConfigScreen.VISIBLE_COMMON_OPTIONS);
        assertFalse(allVisible.contains("lagAttackProof"));
        assertTrue(IPVanillaConfigScreen.VISIBLE_CLIENT_OPTIONS.contains("renderYourselfInPortal"));
        assertFalse(allVisible.contains("compatibilityRenderMode"));
        assertFalse(allVisible.contains("portalsChangeGravityByDefault"));
        assertTrue(allVisible.contains("reducedPortalRendering"));
        assertTrue(IPVanillaConfigScreen.VISIBLE_CLIENT_OPTIONS.contains("enableNestedShaderPortals"));
    }

    @Test
    void ipConfigGuiWiresEnableNestedShaderPortalsAndCreateClothConfigScreen() throws Exception {
        ClassNode guiNode = readClassNode("qouteall/imm_ptl/core/platform_specific/IPConfigGUI");
        boolean readsNestedField = false;
        boolean writesNestedField = false;
        boolean hasCreateClothConfigScreen = false;
        for (MethodNode m : guiNode.methods) {
            if ("createClothConfigScreen".equals(m.name)
                && "(Lnet/minecraft/client/gui/screens/Screen;)Lnet/minecraft/client/gui/screens/Screen;".equals(m.desc)) {
                hasCreateClothConfigScreen = true;
            }
            for (AbstractInsnNode insn : m.instructions) {
                if (insn instanceof FieldInsnNode fi
                    && "qouteall/imm_ptl/core/platform_specific/IPConfig".equals(fi.owner)
                    && "enableNestedShaderPortals".equals(fi.name)) {
                    if (insn.getOpcode() == org.objectweb.asm.Opcodes.GETFIELD) {
                        readsNestedField = true;
                    }
                    else if (insn.getOpcode() == org.objectweb.asm.Opcodes.PUTFIELD) {
                        writesNestedField = true;
                    }
                }
            }
        }
        assertTrue(hasCreateClothConfigScreen, "IPConfigGUI must expose createClothConfigScreen(Screen)");
        assertTrue(readsNestedField, "IPConfigGUI must read IPConfig.enableNestedShaderPortals");
        assertTrue(writesNestedField, "IPConfigGUI must write IPConfig.enableNestedShaderPortals in save consumer");
    }

    @Test
    void runtimeCoreClassesHaveZeroClothConfigBytecodeReferences() throws IOException {
        String[] runtimeClasses = {
            "qouteall/imm_ptl/core/platform_specific/IPConfig",
            "qouteall/imm_ptl/core/platform_specific/IPVanillaConfigScreen",
            "qouteall/imm_ptl/core/IPGlobal",
            "qouteall/imm_ptl/core/IPModMain",
            "qouteall/imm_ptl/core/render/ShaderCodeTransformation",
            "qouteall/imm_ptl/core/commands/ClientDebugCommand"
        };

        for (String cls : runtimeClasses) {
            ClassNode node = readClassNode(cls);
            for (String iface : node.interfaces) {
                assertFalse(
                    iface.startsWith("me/shedaniel/"),
                    cls + " must not implement Cloth/AutoConfig interface " + iface
                );
            }
            for (MethodNode m : node.methods) {
                for (AbstractInsnNode insn : m.instructions) {
                    if (insn instanceof MethodInsnNode mi) {
                        assertFalse(
                            mi.owner.startsWith("me/shedaniel/"),
                            cls + "." + m.name + " must not call Cloth/AutoConfig method " + mi.owner + "." + mi.name
                        );
                    }
                    else if (insn instanceof FieldInsnNode fi) {
                        assertFalse(
                            fi.owner.startsWith("me/shedaniel/"),
                            cls + "." + m.name + " must not access Cloth/AutoConfig field " + fi.owner + "." + fi.name
                        );
                    }
                    else if (insn instanceof TypeInsnNode ti) {
                        assertFalse(
                            ti.desc.startsWith("me/shedaniel/"),
                            cls + "." + m.name + " must not reference Cloth/AutoConfig type " + ti.desc
                        );
                    }
                }
            }
        }
    }

    private static ClassNode readClassNode(String internalName) throws IOException {
        try (InputStream is = IPConfigAndVanillaScreenTest.class.getClassLoader().getResourceAsStream(internalName + ".class")) {
            assertNotNull(is, "Could not locate class resource " + internalName);
            ClassReader reader = new ClassReader(is);
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            return node;
        }
    }
}
