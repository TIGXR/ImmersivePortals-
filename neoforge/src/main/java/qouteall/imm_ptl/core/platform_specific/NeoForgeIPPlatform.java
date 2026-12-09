package qouteall.imm_ptl.core.platform_specific;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.serialization.Codec;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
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
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.NewDatapackRegistryEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.network.ImmPtlNetworkConfig;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.neoforge.ImmersivePortalsNeoForgeClient;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

public class NeoForgeIPPlatform implements IPPlatform {
    public static final String MOD_ID = "immersive_portals";

    private record DynamicRegistryEntry<T>(ResourceKey<Registry<T>> key, Codec<T> codec) {
        void register(NewDatapackRegistryEvent event) {
            event.worldRegistry(key, codec);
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

    public static void flushDynamicRegistries(NewDatapackRegistryEvent event) {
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
        return "neoforge";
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
        return FMLLoader.getCurrent().getDist().isDedicatedServer();
    }

    @Override
    public boolean isDevEnv() {
        return !FMLLoader.getCurrent().isProduction();
    }

    @Override
    public boolean isModLoaded(String modId) {
        String normalized = EarlyPlatformCheck.normalizeNeoForgeModId(modId);
        ModList modList = ModList.get();
        if (modList != null) {
            return modList.isLoaded(normalized);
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
        String normalized = EarlyPlatformCheck.normalizeNeoForgeModId(modId);
        ModList modList = ModList.get();
        if (modList != null) {
            return modList.getModContainerById(normalized)
                .map(c -> c.getModInfo().getVersion().toString());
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
        String normalized = EarlyPlatformCheck.normalizeNeoForgeModId(modid);
        ModList modList = ModList.get();
        if (modList == null) {
            return null;
        }
        String path = modList.getModContainerById(normalized)
            .flatMap(c -> c.getModInfo().getLogoFile())
            .orElse(null);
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
        String normalized = EarlyPlatformCheck.normalizeNeoForgeModId(modid);
        ModList modList = ModList.get();
        if (modList == null) {
            return null;
        }
        return modList.getModContainerById(normalized)
            .map(c -> c.getModInfo().getDisplayName())
            .orElse(null);
    }

    @Override
    public boolean isQuilt() {
        return false;
    }

    @Override
    public List<String> getLoadedModIds() {
        ModList modList = ModList.get();
        if (modList == null) {
            return List.of();
        }
        return modList.getMods().stream()
            .map(info -> info.getModId())
            .sorted()
            .toList();
    }

    @Override
    public boolean allowTeleportingEntity(Entity entity, Portal portal) {
        return CommonHooks.onTravelToDimension(entity, portal.getDestDim());
    }

    @Override
    public void postClientChunkLoadEvent(LevelChunk chunk) {
        NeoForge.EVENT_BUS.post(new ChunkEvent.Load(chunk, false));
    }

    @Override
    public void postClientChunkUnloadEvent(LevelChunk chunk) {
        NeoForge.EVENT_BUS.post(new ChunkEvent.Unload(chunk));
    }

    @Override
    public void sendChunkPacket(
        ServerGamePacketListenerImpl listener,
        ServerLevel serverLevel,
        LevelChunk levelChunk
    ) {
        // Mirror NeoForge's PlayerChunkSender#sendChunk (aux light bundle + ChunkSentEvent)
        listener.send(
            levelChunk.getAuxLightManager(levelChunk.getPos()).sendLightDataTo(
                new ClientboundLevelChunkWithLightPacket(
                    levelChunk, serverLevel.getLightEngine(), null, null
                )
            )
        );
        EventHooks.fireChunkSent(listener.player, levelChunk, serverLevel);
    }

    @Override
    public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        if (player.connection.hasChannel(payload.type())) {
            player.connection.send(new ClientboundCustomPayloadPacket(payload));
        }
    }

    @Override
    public void registerEndServerTick(Consumer<MinecraftServer> listener) {
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event ->
            listener.accept(event.getServer())
        );
    }

    @Override
    public void registerEndClientTick(Consumer<Minecraft> listener) {
        if (FMLLoader.getCurrent().getDist().isClient()) {
            ImmersivePortalsNeoForgeClient.registerEndClientTick(listener);
        }
    }

    @Override
    public void registerServerStarted(Consumer<MinecraftServer> listener) {
        NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class, event ->
            listener.accept(event.getServer())
        );
    }

    @Override
    public void registerDataPackReload(Consumer<MinecraftServer> listener) {
        NeoForge.EVENT_BUS.addListener(OnDatapackSyncEvent.class, event -> {
            if (event.getPlayer() == null) {
                listener.accept(event.getPlayerList().getServer());
            }
        });
    }

    @Override
    public void registerAttackBlockCallback(AttackBlockHandler handler) {
        NeoForge.EVENT_BUS.addListener(PlayerInteractEvent.LeftClickBlock.class, event -> {
            InteractionResult result = handler.onAttackBlock(
                event.getEntity(),
                event.getLevel(),
                event.getHand(),
                event.getPos(),
                event.getFace()
            );
            if (result != InteractionResult.PASS) {
                event.setCanceled(true);
            }
        });
    }

    @Override
    public void registerCommands(CommandRegistrar registrar) {
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, event ->
            registrar.register(
                event.getDispatcher(),
                event.getBuildContext(),
                event.getCommandSelection()
            )
        );
    }

    @Override
    public void registerClientDebugCommand() {
        if (FMLLoader.getCurrent().getDist().isClient()) {
            ImmersivePortalsNeoForgeClient.registerClientDebugCommand();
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
