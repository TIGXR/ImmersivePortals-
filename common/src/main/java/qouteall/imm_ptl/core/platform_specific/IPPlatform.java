package qouteall.imm_ptl.core.platform_specific;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.serialization.Codec;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientCommonPacketListener;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerCommonPacketListener;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.network.ImmPtlNetworkConfig;
import qouteall.imm_ptl.core.portal.Portal;

import java.nio.file.Path;
import java.util.List;
import java.util.ServiceLoader;
import java.util.function.Consumer;

/**
 * Multi-loader ServiceLoader SPI for Immersive Portals.
 * Implemented independently by {@code :fabric}, {@code :neoforge}, and future loader modules (e.g. {@code :forge}).
 */
public interface IPPlatform {
    IPPlatform INSTANCE = load();

    static IPPlatform get() {
        return INSTANCE;
    }

    private static IPPlatform load() {
        return ServiceLoader.load(IPPlatform.class)
            .findFirst()
            .orElseGet(FallbackIPPlatform::new);
    }

    @FunctionalInterface
    interface AttackBlockHandler {
        InteractionResult onAttackBlock(
            Player player, Level level, InteractionHand hand, BlockPos pos, Direction direction
        );
    }

    @FunctionalInterface
    interface CommandRegistrar {
        void register(
            CommandDispatcher<CommandSourceStack> dispatcher,
            CommandBuildContext buildContext,
            Commands.CommandSelection environment
        );
    }

    boolean isForge();

    String getLoaderName();

    Path getGameDir();

    default Path getConfigDir() {
        return getGameDir().resolve("config");
    }

    boolean isDedicatedServer();

    boolean isDevEnv();

    boolean isModLoaded(String modId);

    boolean isModLoadedWithinVersion(
        String modId, @Nullable String startVersion, @Nullable String endVersion
    );

    @NotNull ImmPtlNetworkConfig.ModVersion getImmPtlVersion();

    String getImmPtlVersionStr();

    boolean shouldUpdateImmPtl(String latestReleaseVersion);

    boolean isProvidedByJarInJar();

    @Nullable Identifier getModIconLocation(String modid);

    @Nullable String getModName(String modid);

    boolean isQuilt();

    List<String> getLoadedModIds();

    boolean allowTeleportingEntity(Entity entity, Portal portal);

    void postClientChunkLoadEvent(LevelChunk chunk);

    void postClientChunkUnloadEvent(LevelChunk chunk);

    void sendChunkPacket(
        ServerGamePacketListenerImpl listener,
        ServerLevel serverLevel,
        LevelChunk levelChunk
    );

    default Packet<ClientCommonPacketListener> createS2CPacket(CustomPacketPayload payload) {
        return new ClientboundCustomPayloadPacket(payload);
    }

    default Packet<ServerCommonPacketListener> createC2SPacket(CustomPacketPayload payload) {
        return new ServerboundCustomPayloadPacket(payload);
    }

    default void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        player.connection.send(createS2CPacket(payload));
    }

    void registerEndServerTick(Consumer<MinecraftServer> listener);

    void registerEndClientTick(Consumer<Minecraft> listener);

    void registerServerStarted(Consumer<MinecraftServer> listener);

    void registerDataPackReload(Consumer<MinecraftServer> listener);

    void registerAttackBlockCallback(AttackBlockHandler handler);

    void registerCommands(CommandRegistrar registrar);

    void registerClientDebugCommand();

    <T> void registerDynamicRegistry(ResourceKey<Registry<T>> key, Codec<T> codec);

    <A extends SerializableArgument<?>> void registerArgumentType(
        Identifier id, SerializableArgument.Type<A> type
    );

    /**
     * Minimal no-op fallback used only in headless unit tests where no mod loader is present.
     */
    final class FallbackIPPlatform implements IPPlatform {
        @Override public boolean isForge() { return false; }
        @Override public String getLoaderName() { return "test"; }
        @Override public Path getGameDir() { return Path.of("."); }
        @Override public boolean isDedicatedServer() { return false; }
        @Override public boolean isDevEnv() { return true; }
        @Override public boolean isModLoaded(String modId) { return false; }
        @Override public boolean isModLoadedWithinVersion(String modId, @Nullable String s, @Nullable String e) { return false; }
        @Override public @NotNull ImmPtlNetworkConfig.ModVersion getImmPtlVersion() { return ImmPtlNetworkConfig.ModVersion.OTHER; }
        @Override public String getImmPtlVersionStr() { return "0.0.0-test"; }
        @Override public boolean shouldUpdateImmPtl(String latestReleaseVersion) { return false; }
        @Override public boolean isProvidedByJarInJar() { return false; }
        @Override public @Nullable Identifier getModIconLocation(String modid) { return null; }
        @Override public @Nullable String getModName(String modid) { return null; }
        @Override public boolean isQuilt() { return false; }
        @Override public List<String> getLoadedModIds() { return List.of(); }
        @Override public boolean allowTeleportingEntity(Entity entity, Portal portal) { return true; }
        @Override public void postClientChunkLoadEvent(LevelChunk chunk) {}
        @Override public void postClientChunkUnloadEvent(LevelChunk chunk) {}
        @Override
        public void sendChunkPacket(ServerGamePacketListenerImpl listener, ServerLevel serverLevel, LevelChunk levelChunk) {
            listener.send(new ClientboundLevelChunkWithLightPacket(levelChunk, serverLevel.getLightEngine(), null, null));
        }
        @Override public void registerEndServerTick(Consumer<MinecraftServer> listener) {}
        @Override public void registerEndClientTick(Consumer<Minecraft> listener) {}
        @Override public void registerServerStarted(Consumer<MinecraftServer> listener) {}
        @Override public void registerDataPackReload(Consumer<MinecraftServer> listener) {}
        @Override public void registerAttackBlockCallback(AttackBlockHandler handler) {}
        @Override public void registerCommands(CommandRegistrar registrar) {}
        @Override public void registerClientDebugCommand() {}
        @Override public <T> void registerDynamicRegistry(ResourceKey<Registry<T>> key, Codec<T> codec) {}
        @Override public <A extends SerializableArgument<?>> void registerArgumentType(Identifier id, SerializableArgument.Type<A> type) {}
    }
}
