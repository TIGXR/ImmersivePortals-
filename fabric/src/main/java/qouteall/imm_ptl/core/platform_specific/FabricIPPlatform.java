package qouteall.imm_ptl.core.platform_specific;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.serialization.Codec;
import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.registry.DynamicRegistries;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.impl.attachment.AttachmentTargetImpl;
import net.fabricmc.fabric.impl.attachment.sync.AttachmentChange;
import net.fabricmc.fabric.impl.attachment.sync.clientbound.ClientboundAttachmentSyncPayload;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.impl.util.version.SemanticVersionImpl;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.Registry;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientCommonPacketListener;
import net.minecraft.network.protocol.common.ServerCommonPacketListener;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.commands.ClientDebugCommand;
import qouteall.imm_ptl.core.network.ImmPtlNetworkConfig;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.q_misc_util.Helper;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

public class FabricIPPlatform implements IPPlatform {
    @Override
    public boolean isForge() {
        return false;
    }

    @Override
    public String getLoaderName() {
        return "fabric";
    }

    @Override
    public Path getGameDir() {
        return FabricLoader.getInstance().getGameDir();
    }

    @Override
    public Path getConfigDir() {
        return FabricLoader.getInstance().getConfigDir();
    }

    @Override
    public boolean isDedicatedServer() {
        return FabricLoader.getInstance().getEnvironmentType() == EnvType.SERVER;
    }

    @Override
    public boolean isDevEnv() {
        return FabricLoader.getInstance().isDevelopmentEnvironment();
    }

    @Override
    public boolean isModLoaded(String modId) {
        return FabricLoader.getInstance().isModLoaded(modId);
    }

    @Override
    public boolean isModLoadedWithinVersion(
        String modId, @Nullable String startVersion, @Nullable String endVersion
    ) {
        Optional<ModContainer> modContainer = FabricLoader.getInstance().getModContainer(modId);
        if (modContainer.isEmpty()) {
            return false;
        }
        Version version = modContainer.get().getMetadata().getVersion();
        try {
            if (startVersion != null && Version.parse(startVersion).compareTo(version) > 0) {
                return false;
            }
            if (endVersion != null && Version.parse(endVersion).compareTo(version) < 0) {
                return false;
            }
        }
        catch (VersionParsingException e) {
            e.printStackTrace();
        }
        return true;
    }

    @Override
    public @NotNull ImmPtlNetworkConfig.ModVersion getImmPtlVersion() {
        Version version = FabricLoader.getInstance()
            .getModContainer("iportal").orElseThrow()
            .getMetadata().getVersion();

        if (!(version instanceof SemanticVersionImpl semanticVersion)) {
            return ImmPtlNetworkConfig.ModVersion.OTHER;
        }
        if (semanticVersion.getVersionComponentCount() != 3) {
            Helper.LOGGER.error(
                "immersive portals version {} is not in regular form", semanticVersion
            );
            return ImmPtlNetworkConfig.ModVersion.OTHER;
        }
        return new ImmPtlNetworkConfig.ModVersion(
            semanticVersion.getVersionComponent(0),
            semanticVersion.getVersionComponent(1),
            semanticVersion.getVersionComponent(2)
        );
    }

    @Override
    public String getImmPtlVersionStr() {
        return FabricLoader.getInstance()
            .getModContainer("iportal").orElseThrow()
            .getMetadata().getVersion().toString();
    }

    @Override
    public boolean shouldUpdateImmPtl(String latestReleaseVersion) {
        if (FabricLoader.getInstance().isDevelopmentEnvironment()) {
            return false;
        }
        Version currentVersion = FabricLoader.getInstance()
            .getModContainer("iportal").get().getMetadata().getVersion();
        try {
            Version latestVersion = Version.parse(latestReleaseVersion);
            if (latestVersion.compareTo(currentVersion) > 0) {
                return true;
            }
        }
        catch (VersionParsingException e) {
            e.printStackTrace();
        }
        return false;
    }

    @Override
    public boolean isProvidedByJarInJar() {
        try {
            return FabricLoader.getInstance()
                .getModContainer("iportal")
                .map(modContainer -> modContainer.getContainingMod().isPresent())
                .orElse(false);
        }
        catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public @Nullable Identifier getModIconLocation(String modid) {
        String path = FabricLoader.getInstance().getModContainer(modid)
            .flatMap(c -> c.getMetadata().getIconPath(512))
            .orElse(null);
        if (path == null) {
            return null;
        }
        if (path.startsWith("/")) {
            path = path.substring(1);
        }
        if (path.startsWith("assets")) {
            path = path.substring("assets".length());
        }
        if (path.startsWith("/")) {
            path = path.substring(1);
        }
        String[] parts = path.split("/");
        if (parts.length != 2) {
            return null;
        }
        return McHelper.newResourceLocation(parts[0], parts[1]);
    }

    @Override
    public @Nullable String getModName(String modid) {
        return FabricLoader.getInstance().getModContainer(modid)
            .map(c -> c.getMetadata().getName())
            .orElse(null);
    }

    @Override
    public boolean isQuilt() {
        return FabricLoader.getInstance().isModLoaded("quilted_fabric_api");
    }

    @Override
    public List<String> getLoadedModIds() {
        return FabricLoader.getInstance().getAllMods().stream()
            .map(c -> c.getMetadata().getId()).sorted().toList();
    }

    @Override
    public boolean allowTeleportingEntity(Entity entity, Portal portal) {
        return true;
    }

    @Override
    public void postClientChunkLoadEvent(LevelChunk chunk) {
        ClientChunkEvents.CHUNK_LOAD.invoker().onChunkLoad((ClientLevel) chunk.getLevel(), chunk);
    }

    @Override
    public void postClientChunkUnloadEvent(LevelChunk chunk) {
        ClientChunkEvents.CHUNK_UNLOAD.invoker().onChunkUnload((ClientLevel) chunk.getLevel(), chunk);
    }

    @Override
    public void sendChunkPacket(
        ServerGamePacketListenerImpl listener,
        ServerLevel serverLevel,
        LevelChunk levelChunk
    ) {
        listener.send(
            new ClientboundLevelChunkWithLightPacket(
                levelChunk, serverLevel.getLightEngine(), null, null
            )
        );
        // Fabric API's ChunkDataSenderMixin is cancelled in MixinPlayerChunkSender; sync attachments manually.
        ServerPlayer player = listener.player;
        List<AttachmentChange> changes = new ArrayList<>();
        ((AttachmentTargetImpl) levelChunk).fabric_computeInitialSyncChanges(player, changes::add);
        if (!changes.isEmpty()) {
            for (AttachmentChange change : changes) {
                ServerPlayNetworking.send(player, new ClientboundAttachmentSyncPayload(change));
            }
        }
    }

    @Override
    public Packet<ClientCommonPacketListener> createS2CPacket(CustomPacketPayload payload) {
        return ServerPlayNetworking.createClientboundPacket(payload);
    }

    @Override
    public Packet<ServerCommonPacketListener> createC2SPacket(CustomPacketPayload payload) {
        return ClientPlayNetworking.createServerboundPacket(payload);
    }

    @Override
    public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        ServerPlayNetworking.send(player, payload);
    }

    @Override
    public void registerEndServerTick(Consumer<MinecraftServer> listener) {
        ServerTickEvents.END_SERVER_TICK.register(listener::accept);
    }

    @Override
    public void registerEndClientTick(Consumer<Minecraft> listener) {
        ClientTickEvents.END_CLIENT_TICK.register(listener::accept);
    }

    @Override
    public void registerServerStarted(Consumer<MinecraftServer> listener) {
        ServerLifecycleEvents.SERVER_STARTED.register(listener::accept);
    }

    @Override
    public void registerDataPackReload(Consumer<MinecraftServer> listener) {
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register(
            (server, resourceManager, success) -> listener.accept(server)
        );
    }

    @Override
    public void registerAttackBlockCallback(AttackBlockHandler handler) {
        AttackBlockCallback.EVENT.register(handler::onAttackBlock);
    }

    @Override
    public void registerCommands(CommandRegistrar registrar) {
        CommandRegistrationCallback.EVENT.register(registrar::register);
    }

    @Override
    public void registerClientDebugCommand() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
            ClientDebugCommand.register(dispatcher, (src, msg) -> src.sendFeedback(msg))
        );
    }

    @Override
    public <T> void registerDynamicRegistry(ResourceKey<Registry<T>> key, Codec<T> codec) {
        DynamicRegistries.register(key, codec);
    }

    @Override
    public <A extends SerializableArgument<?>> void registerArgumentType(
        Identifier id, SerializableArgument.Type<A> type
    ) {
        Registry.register(BuiltInRegistries.COMMAND_ARGUMENT_TYPE, id, type);
    }
}
