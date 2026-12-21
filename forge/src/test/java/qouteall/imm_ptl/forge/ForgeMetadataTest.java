package qouteall.imm_ptl.forge;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.DetectedVersion;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketListener;
import net.minecraft.network.PacketProcessor;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.PacketType;
import net.minecraft.network.protocol.common.CommonPacketTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.pack.PackFormat;
import net.minecraft.server.packs.repository.PackCompatibility;
import net.minecraft.util.InclusiveRange;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.eventbus.api.listener.EventListener;
import net.minecraftforge.jarjar.metadata.Metadata;
import net.minecraftforge.jarjar.metadata.MetadataIOHandler;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import qouteall.dimlib.DimLibForgeClient;
import qouteall.imm_ptl.core.platform_specific.ForgeIPPlatform;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ForgeMetadataTest {
    private static final String WIKI_URL = "https://labs.tigxr.com/wiki/immersive-portals/";
    private static final String DISCORD_URL = "https://discord.gg/jbpVurfmjn";

    @Test
    void forgePlatformServiceProviderIsLoaded() {
        assertEquals("forge", IPPlatform.get().getLoaderName());
        assertTrue(IPPlatform.get().isForge());
    }

    @Test
    void forgeModsTomlHasAlignedLinksAndModestAttributionAndNoClothConfigRequirement() throws IOException {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("META-INF/mods.toml")) {
            assertNotNull(is, "META-INF/mods.toml must exist on classpath");
            String raw = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            assertFalse(raw.contains("yeWGuBqxcw"), "Old Discord invite must not appear in mods.toml");
            assertFalse(raw.contains("\"https://tigxr.com\""), "Dead tigxr.com link must not appear in mods.toml");

            String lower = raw.toLowerCase(Locale.ROOT);
            assertFalse(lower.contains("by tigxr labs"), "mods.toml must not contain 'by TIGXR Labs'");
            assertFalse(lower.contains("tigxr labs edition"), "mods.toml must not contain 'TIGXR Labs Edition'");

            assertTrue(raw.contains("displayURL = \"" + WIKI_URL + "\""), "displayURL must point to the canonical wiki");
            assertTrue(raw.contains("issueTrackerURL = \"" + DISCORD_URL + "\""), "issueTrackerURL must point to Discord");
            assertTrue(raw.contains("modId = \"forge\""), "mods.toml must declare forge dependency");
            assertTrue(raw.contains("modId = \"dimlib\""), "mods.toml must declare dimlib dependency");
            assertFalse(raw.contains("cloth_config"), "Forge mods.toml must NOT require cloth_config");
        }
    }

    @Test
    void forgeAccessTransformerExistsAndIncludesCriticalTargets() throws IOException {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("META-INF/accesstransformer.cfg")) {
            assertNotNull(is, "META-INF/accesstransformer.cfg must exist on classpath");
            String raw = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(raw.contains("public net.minecraft.server.MinecraftServer storageSource"));
            assertTrue(raw.contains("public net.minecraft.client.renderer.pipeline.RenderPipelines GLOBALS_SNIPPET"));
            assertTrue(raw.contains("public net.minecraft.client.multiplayer.ClientChunkCache storage"));
        }
    }

    @Test
    void jarJarMetadataParsesCleanlyWithForgeMetadataIOHandler() throws IOException {
        String pathProp = System.getProperty("ip.jarjar.metadata");
        assertNotNull(pathProp, "ip.jarjar.metadata system property must be set by Gradle");
        Path metadataPath = Path.of(pathProp);
        assertTrue(Files.isRegularFile(metadataPath), "Generated metadata.json must exist at " + metadataPath);
        try (InputStream is = Files.newInputStream(metadataPath)) {
            Optional<Metadata> parsed = MetadataIOHandler.fromStream(is);
            assertTrue(parsed.isPresent(), "Forge MetadataIOHandler must parse metadata.json cleanly");
            assertEquals(1, parsed.get().jars().size(), "Forge JAR should bundle only dimlib-forge via Jar-in-Jar");
            assertEquals("dimlib-forge", parsed.get().jars().get(0).identifier().artifact());
        }
    }

    @Test
    void forgeEntrypointsHaveZeroClothConfigOrFabricOrNeoForgeReferences() throws IOException {
        String[] forgeClasses = {
            "qouteall/imm_ptl/forge/ImmersivePortalsForge",
            "qouteall/imm_ptl/forge/ImmersivePortalsForgeClient",
            "qouteall/imm_ptl/core/platform_specific/ForgeIPPlatform",
            "qouteall/dimlib/DimLibForge",
            "qouteall/dimlib/DimLibForgeClient",
            "qouteall/dimlib/platform/ForgeDimLibPlatform"
        };

        for (String cls : forgeClasses) {
            try (InputStream is = getClass().getClassLoader().getResourceAsStream(cls + ".class")) {
                assertNotNull(is, "Missing compiled class: " + cls);
                ClassNode node = new ClassNode();
                new ClassReader(is).accept(node, 0);
                for (MethodNode m : node.methods) {
                    for (AbstractInsnNode insn : m.instructions) {
                        String owner = null;
                        if (insn instanceof MethodInsnNode mi) {
                            owner = mi.owner;
                        }
                        else if (insn instanceof FieldInsnNode fi) {
                            owner = fi.owner;
                        }
                        else if (insn instanceof TypeInsnNode ti) {
                            owner = ti.desc;
                        }
                        if (owner != null) {
                            assertFalse(owner.startsWith("me/shedaniel/"), cls + " must not reference Cloth Config: " + owner);
                            assertFalse(owner.startsWith("net/fabricmc/"), cls + " must not reference Fabric: " + owner);
                            assertFalse(owner.startsWith("net/neoforged/"), cls + " must not reference NeoForge: " + owner);
                            assertFalse(owner.endsWith("IPConfigGUI"), cls + " must use IPVanillaConfigScreen, not IPConfigGUI");
                        }
                    }
                }
            }
        }
    }

    @Test
    void forgeAndDimLibPackMcmetaParseCleanlyForClientAndServerPacks() throws IOException {
        Path projectDir = Path.of("").toAbsolutePath();
        Path repoRoot = projectDir.getFileName().toString().equals("forge")
            ? projectDir.getParent()
            : projectDir;
        Path[] packFiles = {
            repoRoot.resolve("forge/src/main/resources/pack.mcmeta"),
            repoRoot.resolve("dimlib-forge/src/main/resources/pack.mcmeta")
        };

        for (Path packFile : packFiles) {
            assertTrue(Files.isRegularFile(packFile), "Missing Forge pack.mcmeta: " + packFile);
            JsonObject root = JsonParser.parseString(Files.readString(packFile, StandardCharsets.UTF_8))
                .getAsJsonObject();
            assertTrue(root.has("pack"), packFile + " must define a 'pack' section");
            JsonObject packObj = root.getAsJsonObject("pack");

            assertTrue(packObj.has("description"), packFile + " must define 'description'");
            assertFalse(
                packObj.get("description").getAsString().isBlank(),
                packFile + " must have a non-blank description"
            );

            for (PackType packType : new PackType[]{PackType.CLIENT_RESOURCES, PackType.SERVER_DATA}) {
                InclusiveRange<PackFormat> supportedFormats = PackFormat.packCodec(packType)
                    .codec()
                    .parse(JsonOps.INSTANCE, packObj)
                    .getOrThrow(msg -> new AssertionError(
                        "Failed to parse " + packFile + " for " + packType + ": " + msg
                    ));
                PackFormat currentFormat = DetectedVersion.BUILT_IN.packVersion(packType);
                assertEquals(
                    PackCompatibility.COMPATIBLE,
                    PackCompatibility.forVersion(supportedFormats, currentFormat),
                    packFile + " must be PackCompatibility.COMPATIBLE for " + packType + " (" + currentFormat + ")"
                );
            }
        }
    }

    @Test
    void forgeClientboundPlayPayloadsScheduleOnPacketProcessorInFifoOrder() throws Exception {
        List<String> executedOrder = new ArrayList<>();
        AtomicInteger fallbackCount = new AtomicInteger();

        class PlayListener implements PacketListener, PacketProcessor.Handler {
            @Override
            public void onPacketError(Packet<?> packet, Exception cause) {
                throw new AssertionError("Queued packet failed", cause);
            }

            @Override
            public PacketFlow flow() {
                return PacketFlow.CLIENTBOUND;
            }

            @Override
            public ConnectionProtocol protocol() {
                return ConnectionProtocol.PLAY;
            }

            @Override
            public void onDisconnect(DisconnectionDetails details) {
            }

            @Override
            public boolean isAcceptingMessages() {
                return true;
            }
        }
        var dummyListener = new PlayListener();

        try (PacketProcessor processor = new PacketProcessor(Thread.currentThread())) {
            Thread nettyThread = new Thread(() -> {
                DimLibForgeClient.enqueueOnPacketProcessor(
                    processor,
                    dummyListener,
                    Identifier.fromNamespaceAndPath("dimlib", "dim_sync"),
                    () -> executedOrder.add("dim_sync"),
                    fallbackCount::incrementAndGet
                );
                ImmersivePortalsForgeClient.enqueueOnPacketProcessor(
                    processor,
                    dummyListener,
                    Identifier.fromNamespaceAndPath("imm_ptl", "dim_id_sync"),
                    () -> executedOrder.add("dim_id_sync"),
                    fallbackCount::incrementAndGet
                );
                processor.scheduleIfPossible(dummyListener, new Packet<PacketListener>() {
                    @Override
                    @SuppressWarnings({"unchecked", "rawtypes"})
                    public PacketType<? extends Packet<PacketListener>> type() {
                        return (PacketType) CommonPacketTypes.CLIENTBOUND_CUSTOM_PAYLOAD;
                    }

                    @Override
                    public void handle(PacketListener listener) {
                        executedOrder.add("redirected_chunk");
                    }
                });
            }, "test-netty-io");
            nettyThread.start();
            nettyThread.join(5000);
            assertFalse(nettyThread.isAlive(), "Simulated Netty thread must finish");

            assertTrue(executedOrder.isEmpty(), "Payloads must queue onto PacketProcessor, not execute on Netty thread");
            assertEquals(0, fallbackCount.get(), "Must not fall back to ctx.enqueueWork when PacketProcessor is available");

            processor.processQueuedPackets();
            assertEquals(
                List.of("dim_sync", "dim_id_sync", "redirected_chunk"),
                executedOrder,
                "DimSyncPacket and DimIdSyncPacket must execute strictly before subsequent redirected packets"
            );
        }

        // Bytecode check: DimLibForge must never call ctx.enqueueWork, and ImmersivePortalsForge
        // must route all 5 non-redirected clientbound play payloads via enqueueClientPlayPayload.
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("qouteall/dimlib/DimLibForge.class")) {
            assertNotNull(is);
            ClassNode node = new ClassNode();
            new ClassReader(is).accept(node, 0);
            for (MethodNode m : node.methods) {
                for (AbstractInsnNode insn : m.instructions) {
                    if (insn instanceof MethodInsnNode mi) {
                        assertFalse(
                            mi.owner.equals("net/minecraftforge/event/network/CustomPayloadEvent$Context")
                                && mi.name.equals("enqueueWork"),
                            "DimLibForge must schedule DimSyncPacket on PacketProcessor, not ctx.enqueueWork"
                        );
                    }
                }
            }
        }

        int playClientboundProcessorCalls = 0;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("qouteall/imm_ptl/forge/ImmersivePortalsForge.class")) {
            assertNotNull(is);
            ClassNode node = new ClassNode();
            new ClassReader(is).accept(node, 0);
            for (MethodNode m : node.methods) {
                for (AbstractInsnNode insn : m.instructions) {
                    if (insn instanceof MethodInsnNode mi
                        && mi.owner.equals("qouteall/imm_ptl/forge/ImmersivePortalsForgeClient")
                        && mi.name.equals("enqueueClientPlayPayload")) {
                        playClientboundProcessorCalls++;
                    }
                }
            }
        }
        assertEquals(
            5,
            playClientboundProcessorCalls,
            "All 5 non-redirected clientbound play payloads in ImmersivePortalsForge.CHANNEL must use enqueueClientPlayPayload"
        );
    }

    @Test
    void forgeAllowTeleportingEntityInvertsCancelledEventPolarity() throws IOException {
        assertTrue(
            ForgeIPPlatform.isTravelAllowed(false),
            "Uncancelled EntityTravelToDimensionEvent (post() == false) must allow portal teleportation"
        );
        assertFalse(
            ForgeIPPlatform.isTravelAllowed(true),
            "Cancelled EntityTravelToDimensionEvent (post() == true) must block portal teleportation"
        );

        // Verify live Forge EventBus 7 polarity directly via ForgeEventFactory.onTravelToDimension
        ResourceKey<Level> netherDim = ResourceKey.create(
            Registries.DIMENSION, Identifier.withDefaultNamespace("the_nether")
        );
        assertTrue(
            ForgeIPPlatform.isTravelAllowed(ForgeEventFactory.onTravelToDimension(null, netherDim)),
            "Uncancelled ForgeEventFactory.onTravelToDimension must permit travel"
        );
        EventListener cancelListener = EntityTravelToDimensionEvent.BUS.addListener(event -> true);
        try {
            assertFalse(
                ForgeIPPlatform.isTravelAllowed(ForgeEventFactory.onTravelToDimension(null, netherDim)),
                "Cancelled ForgeEventFactory.onTravelToDimension must block travel"
            );
        }
        finally {
            EntityTravelToDimensionEvent.BUS.removeListener(cancelListener);
        }

        // Bytecode check: ForgeIPPlatform.allowTeleportingEntity must pass onTravelToDimension through isTravelAllowed
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(
            "qouteall/imm_ptl/core/platform_specific/ForgeIPPlatform.class"
        )) {
            assertNotNull(is);
            ClassNode node = new ClassNode();
            new ClassReader(is).accept(node, 0);
            boolean calledOnTravel = false;
            boolean calledIsTravelAllowed = false;
            for (MethodNode m : node.methods) {
                if (m.name.equals("allowTeleportingEntity")) {
                    for (AbstractInsnNode insn : m.instructions) {
                        if (insn instanceof MethodInsnNode mi) {
                            if (mi.owner.equals("net/minecraftforge/event/ForgeEventFactory")
                                && mi.name.equals("onTravelToDimension")) {
                                calledOnTravel = true;
                            }
                            if (mi.owner.equals("qouteall/imm_ptl/core/platform_specific/ForgeIPPlatform")
                                && mi.name.equals("isTravelAllowed")) {
                                calledIsTravelAllowed = true;
                            }
                        }
                    }
                }
            }
            assertTrue(calledOnTravel, "allowTeleportingEntity must invoke ForgeEventFactory.onTravelToDimension");
            assertTrue(calledIsTravelAllowed, "allowTeleportingEntity must invert polarity via isTravelAllowed");
        }
    }
}
