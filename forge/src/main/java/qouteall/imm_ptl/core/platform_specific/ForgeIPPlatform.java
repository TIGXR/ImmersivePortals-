package qouteall.imm_ptl.core.platform_specific;

import com.mojang.serialization.Codec;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.Connection;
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
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.network.ForgePayload;
import net.minecraftforge.registries.DataPackRegistryEvent;
import net.minecraftforge.registries.RegisterEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.network.ImmPtlNetworkConfig;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.forge.ImmersivePortalsForge;
import qouteall.imm_ptl.forge.ImmersivePortalsForgeClient;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

public class ForgeIPPlatform implements IPPlatform {
    public static final String MOD_ID = "immersive_portals";

    private record DynamicRegistryEntry<T>(ResourceKey<Registry<T>> key, Codec<T> codec) {
        void register(DataPackRegistryEvent.NewRegistry event) {
            event.dataPackRegistry(key, codec);
        }
    }

    private record ArgumentTypeEntry<A extends SerializableArgument<?>>(
        Identifier id, SerializableArgument.Type<A> type
    ) {
        void register(RegisterEvent.RegisterHelper<SerializableArgument.Type<?>> helper) {
            helper.register(id, type);
        }
    }

    private static final List<DynamicRegistryEntry<?>> PENDING_DYNAMIC_REGISTRIES = new ArrayList<>();
    private static final List<ArgumentTypeEntry<?>> PENDING_ARGUMENT_TYPES = new ArrayList<>();

    public static void flushDynamicRegistries(DataPackRegistryEvent.NewRegistry event) {
        for (DynamicRegistryEntry<?> entry : PENDING_DYNAMIC_REGISTRIES) {
            entry.register(event);
        }
    }

    public static void flushArgumentTypes(RegisterEvent event) {
        event.register(Registries.COMMAND_ARGUMENT_TYPE, helper -> {
            for (ArgumentTypeEntry<?> entry : PENDING_ARGUMENT_TYPES) {
                entry.register(helper);
            }
        });
    }

    @Override
    public boolean isForge() {
        return true;
    }

    @Override
    public String getLoaderName() {
        return "forge";
    }

    @Override
    public Path getGameDir() {
        return FMLPaths.GAMEDIR.get();
    }

    @Override
    public Path getConfigDir() {
        return FMLPaths.CONFIGDIR.get();
    }

    @Override
    public boolean isDedicatedServer() {
        return FMLLoader.getDist().isDedicatedServer();
    }

    @Override
    public boolean isDevEnv() {
        return !FMLLoader.isProduction();
    }

    @Override
    public boolean isModLoaded(String modId) {
        String normalized = EarlyPlatformCheck.normalizeForgeModId(modId);
        try {
            if (ModList.isLoaded(normalized)) {
                return true;
            }
        }
        catch (Throwable ignored) {
            // Fall through to early loading mod list before ModList is initialized
        }
        return EarlyPlatformCheck.isModLoaded(normalized);
    }

    @Override
    public boolean isModLoadedWithinVersion(
        String modId, @Nullable String startVersion, @Nullable String endVersion
    ) {
        Optional<String> verOpt = getModVersionString(modId);
        if (verOpt.isEmpty()) {
            return false;
        }
        String ver = verOpt.get();
        if (startVersion != null) {
            Integer cmp = EarlyPlatformCheck.compareVersions(startVersion, ver);
            if (cmp != null && cmp > 0) {
                return false;
            }
        }
        if (endVersion != null) {
            Integer cmp = EarlyPlatformCheck.compareVersions(endVersion, ver);
            if (cmp != null && cmp < 0) {
                return false;
            }
        }
        return true;
    }

    private static Optional<String> getModVersionString(String modId) {
        String normalized = EarlyPlatformCheck.normalizeForgeModId(modId);
        try {
            Optional<String> fromModList = ModList.getModContainerById(normalized)
                .map(c -> c.getModInfo().getVersion().toString());
            if (fromModList.isPresent()) {
                return fromModList;
            }
        }
        catch (Throwable ignored) {
        }
        return EarlyPlatformCheck.getModVersion(normalized);
    }

    @Override
    public @NotNull ImmPtlNetworkConfig.ModVersion getImmPtlVersion() {
        String ver = getImmPtlVersionStr();
        int[] parts = EarlyPlatformCheck.parseMajorMinorPatch(ver);
        if (parts == null) {
            return ImmPtlNetworkConfig.ModVersion.OTHER;
        }
        return new ImmPtlNetworkConfig.ModVersion(parts[0], parts[1], parts[2]);
    }

    @Override
    public String getImmPtlVersionStr() {
        return getModVersionString(MOD_ID).orElse("0.0.0");
    }

    @Override
    public boolean shouldUpdateImmPtl(String latestReleaseVersion) {
        if (isDevEnv()) {
            return false;
        }
        Integer cmp = EarlyPlatformCheck.compareVersions(latestReleaseVersion, getImmPtlVersionStr());
        return cmp != null && cmp > 0;
    }

    @Override
    public boolean isProvidedByJarInJar() {
        return false;
    }

    @Override
    public @Nullable Identifier getModIconLocation(String modid) {
        String normalized = EarlyPlatformCheck.normalizeForgeModId(modid);
        String path;
        try {
            path = ModList.getModContainerById(normalized)
                .flatMap(c -> c.getModInfo().getLogoFile())
                .orElse(null);
        }
        catch (Throwable ignored) {
            return null;
        }
        if (path == null) {
            return null;
        }
        if (path.startsWith("/")) {
            path = path.substring(1);
        }
        if (path.startsWith("assets/")) {
            path = path.substring("assets/".length());
        }
        String[] parts = path.split("/");
        if (parts.length != 2) {
            return null;
        }
        return McHelper.newResourceLocation(parts[0], parts[1]);
    }

    @Override
    public @Nullable String getModName(String modid) {
        String normalized = EarlyPlatformCheck.normalizeForgeModId(modid);
        try {
            return ModList.getModContainerById(normalized)
                .map(c -> c.getModInfo().getDisplayName())
                .orElse(null);
        }
        catch (Throwable ignored) {
            return null;
        }
    }

    @Override
    public boolean isQuilt() {
        return false;
    }

    @Override
    public List<String> getLoadedModIds() {
        try {
            return ModList.getMods().stream()
                .map(info -> info.getModId())
                .sorted()
                .toList();
        }
        catch (Throwable ignored) {
            return List.of();
        }
    }

    @Override
    public boolean allowTeleportingEntity(Entity entity, Portal portal) {
        // Forge EventBus 7: CancellableEventBus.post(...) returns true when cancelled, false when allowed.
        return isTravelAllowed(ForgeEventFactory.onTravelToDimension(entity, portal.getDestDim()));
    }

    public static boolean isTravelAllowed(boolean travelEventCancelled) {
        return !travelEventCancelled;
    }

    @Override
    public void postClientChunkLoadEvent(LevelChunk chunk) {
        ChunkEvent.Load.BUS.post(new ChunkEvent.Load(chunk, false));
    }

    @Override
    public void postClientChunkUnloadEvent(LevelChunk chunk) {
        ChunkEvent.Unload.BUS.post(new ChunkEvent.Unload(chunk));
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
        ForgeEventFactory.fireChunkWatch(listener.player, levelChunk, serverLevel);
    }

    private static CustomPacketPayload wrapForgePayload(CustomPacketPayload payload) {
        if (payload instanceof ForgePayload) {
            return payload;
        }
        return ForgePayload.create(
            payload.type().id(),
            buf -> ImmersivePortalsForge.CHANNEL.encode(buf, payload)
        );
    }

    @Override
    public Packet<ClientCommonPacketListener> createS2CPacket(CustomPacketPayload payload) {
        return new ClientboundCustomPayloadPacket(wrapForgePayload(payload));
    }

    @Override
    public Packet<ServerCommonPacketListener> createC2SPacket(CustomPacketPayload payload) {
        return new ServerboundCustomPayloadPacket(wrapForgePayload(payload));
    }

    @Override
    public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        Connection connection = player.connection.getConnection();
        if (ImmersivePortalsForge.CHANNEL.isRemotePresent(connection)) {
            player.connection.send(createS2CPacket(payload));
        }
    }

    @Override
    public void registerEndServerTick(Consumer<MinecraftServer> listener) {
        TickEvent.ServerTickEvent.Post.BUS.addListener(event ->
            listener.accept(event.server())
        );
    }

    @Override
    public void registerEndClientTick(Consumer<Minecraft> listener) {
        if (FMLLoader.getDist().isClient()) {
            ImmersivePortalsForgeClient.registerEndClientTick(listener);
        }
    }

    @Override
    public void registerServerStarted(Consumer<MinecraftServer> listener) {
        ServerStartedEvent.BUS.addListener(event ->
            listener.accept(event.getServer())
        );
    }

    @Override
    public void registerDataPackReload(Consumer<MinecraftServer> listener) {
        OnDatapackSyncEvent.BUS.addListener(event -> {
            if (event.getPlayer() == null) {
                listener.accept(event.getPlayerList().getServer());
            }
        });
    }

    @Override
    public void registerAttackBlockCallback(AttackBlockHandler handler) {
        PlayerInteractEvent.LeftClickBlock.BUS.addListener(event -> {
            InteractionResult result = handler.onAttackBlock(
                event.getEntity(),
                event.getLevel(),
                event.getHand(),
                event.getPos(),
                event.getFace()
            );
            return result != InteractionResult.PASS;
        });
    }

    @Override
    public void registerCommands(CommandRegistrar registrar) {
        RegisterCommandsEvent.BUS.addListener(event ->
            registrar.register(
                event.getDispatcher(),
                event.getBuildContext(),
                event.getCommandSelection()
            )
        );
    }

    @Override
    public void registerClientDebugCommand() {
        if (FMLLoader.getDist().isClient()) {
            ImmersivePortalsForgeClient.registerClientDebugCommand();
        }
    }

    @Override
    public <T> void registerDynamicRegistry(ResourceKey<Registry<T>> key, Codec<T> codec) {
        PENDING_DYNAMIC_REGISTRIES.add(new DynamicRegistryEntry<>(key, codec));
    }

    @Override
    public <A extends SerializableArgument<?>> void registerArgumentType(
        Identifier id, SerializableArgument.Type<A> type
    ) {
        PENDING_ARGUMENT_TYPES.add(new ArgumentTypeEntry<>(id, type));
    }
}
