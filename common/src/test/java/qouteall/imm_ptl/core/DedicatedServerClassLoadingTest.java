package qouteall.imm_ptl.core;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import qouteall.imm_ptl.core.collision.CollisionHelper;
import qouteall.imm_ptl.core.network.ImmPtlNetworking;
import qouteall.imm_ptl.core.platform_specific.O_O;
import qouteall.imm_ptl.core.platform_specific.RequiemCompat;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;
import qouteall.imm_ptl.peripheral.dim_stack.DimStackManagement;
import qouteall.imm_ptl.peripheral.wand.PortalWandItem;

import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class DedicatedServerClassLoadingTest {
    // A side check inside a method can be too late. The JVM may resolve client
    // classes when it verifies the containing class, before the method runs.
    @ParameterizedTest
    @ValueSource(classes = {
        PortalWandItem.class, ImmPtlNetworking.PortalSyncPacket.class, O_O.class,
        GlobalPortalStorage.class, CollisionHelper.class, RequiemCompat.class,
        ScaleUtils.class, DimStackManagement.RemoteCallables.class
    })
    void sharedClassCanBeVerifiedWithoutTheClient(Class<?> type) throws IOException {
        String resource = "/" + type.getName().replace('.', '/') + ".class";
        try (InputStream in = type.getResourceAsStream(resource)) {
            assertNotNull(in, resource);
            new ServerClassLoader().verify(type.getName(), in.readAllBytes());
        }
    }

    private static final class ServerClassLoader extends ClassLoader {
        ServerClassLoader() {
            super(DedicatedServerClassLoadingTest.class.getClassLoader());
        }

        @Override
        public Class<?> loadClass(String name) throws ClassNotFoundException {
            if (name.startsWith("net.minecraft.client.") || name.startsWith("com.mojang.blaze3d.")) {
                throw new ClassNotFoundException(name);
            }
            return super.loadClass(name);
        }

        void verify(String name, byte[] bytes) {
            // Define a fresh copy so an already loaded class cannot mask a dependency.
            defineClass(name, bytes, 0, bytes.length).getDeclaredMethods();
        }
    }
}
