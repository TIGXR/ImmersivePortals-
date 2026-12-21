package qouteall.imm_ptl.core;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class DedicatedServerClassLoadingTest {
    @Test
    void registeringItemsAndPayloadsDoesNotRequireClientClasses() {
        // The normal test runtime includes the client. Verify these entry points in a
        // separate loader so already-loaded client classes cannot mask linkage errors.
        var loader = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("net.minecraft.client.") || name.startsWith("net.fabricmc.fabric.api.client.")) {
                    throw new ClassNotFoundException(name);
                }
                if (!name.startsWith("qouteall.")) {
                    return super.loadClass(name, resolve);
                }
                Class<?> type = findLoadedClass(name);
                if (type == null) {
                    try (var stream = getResourceAsStream(name.replace('.', '/') + ".class")) {
                        if (stream == null) throw new ClassNotFoundException(name);
                        byte[] bytes = stream.readAllBytes();
                        type = defineClass(name, bytes, 0, bytes.length);
                    } catch (IOException e) {
                        throw new ClassNotFoundException(name, e);
                    }
                }
                if (resolve) resolveClass(type);
                return type;
            }
        };

        for (String name : List.of(
            "qouteall.imm_ptl.peripheral.wand.PortalWandItem",
            "qouteall.imm_ptl.core.network.ImmPtlNetworking$PortalSyncPacket",
            "qouteall.dimlib.DimLibNetworking$DimSyncPacket"
        )) {
            assertDoesNotThrow(() -> Class.forName(name, false, loader).getDeclaredMethods(), name);
        }
    }
}
