package qouteall.imm_ptl.forge;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraftforge.event.network.GatherLoginConfigurationTasksEvent;
import net.minecraftforge.eventbus.api.bus.BusGroup;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.network.Channel;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.config.ConfigurationTaskContext;
import net.minecraftforge.registries.DataPackRegistryEvent;
import net.minecraftforge.registries.RegisterEvent;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.NotNull;
import qouteall.imm_ptl.core.IPModMain;
import qouteall.imm_ptl.core.compat.GravityChangerInterface;
import qouteall.imm_ptl.core.network.ImmPtlNetworkConfig;
import qouteall.imm_ptl.core.network.ImmPtlNetworking;
import qouteall.imm_ptl.core.network.PacketRedirection;
import qouteall.imm_ptl.core.platform_specific.ForgeIPPlatform;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;
import qouteall.imm_ptl.core.platform_specific.O_O;
import qouteall.imm_ptl.core.platform_specific.RequiemCompat;
import qouteall.imm_ptl.peripheral.PeripheralModMain;
import qouteall.q_misc_util.Helper;
import qouteall.q_misc_util.ImplRemoteProcedureCall;
import qouteall.q_misc_util.MiscNetworking;
import qouteall.q_misc_util.dimension.DimensionIntId;

import java.util.function.Consumer;

@Mod(ForgeIPPlatform.MOD_ID)
public class ImmersivePortalsForge {

    private static <T> StreamCodec<RegistryFriendlyByteBuf, T> asPlayCodec(
        StreamCodec<? super RegistryFriendlyByteBuf, T> codec
    ) {
        return StreamCodec.of(codec::encode, codec::decode);
    }

    // Optional channel so vanilla clients reach ImmPtlNetworkConfig's explicit config check cleanly
    public static final Channel<CustomPacketPayload> CHANNEL = ChannelBuilder
        .named(Identifier.fromNamespaceAndPath(ForgeIPPlatform.MOD_ID, "main"))
        .networkProtocolVersion(1)
        .optional()
        .payloadChannel()
        .play()
        .serverbound()
        .add(
            ImmPtlNetworking.TeleportPacket.TYPE,
            asPlayCodec(ImmPtlNetworking.TeleportPacket.CODEC),
            (packet, ctx) -> {
                if (ctx.getConnection().getPacketListener() instanceof ServerGamePacketListenerImpl listener) {
                    ServerPlayPayloadTask.enqueue(
                        listener.player.level().getServer().packetProcessor(), listener,
                        () -> packet.handle(listener.player)
                    );
                }
                ctx.setPacketHandled(true);
            }
        )
        .add(
            ImplRemoteProcedureCall.C2SRPCPayload.TYPE,
            asPlayCodec(ImplRemoteProcedureCall.C2SRPCPayload.CODEC),
            (packet, ctx) -> {
                if (ctx.getConnection().getPacketListener() instanceof ServerGamePacketListenerImpl listener) {
                    ServerPlayPayloadTask.enqueue(
                        listener.player.level().getServer().packetProcessor(), listener,
                        () -> packet.handle(listener.player)
                    );
                }
                ctx.setPacketHandled(true);
            }
        )
        .clientbound()
        .add(
            ImmPtlNetworking.PlayerPositionDimensionPacket.TYPE,
            asPlayCodec(ImmPtlNetworking.PlayerPositionDimensionPacket.CODEC),
            (packet, ctx) -> {
                ImmersivePortalsForgeClient.enqueueClientPlayPayload(ctx, packet, packet::handleClient);
                ctx.setPacketHandled(true);
            }
        )
        .add(
            ImmPtlNetworking.GlobalPortalSyncPacket.TYPE,
            asPlayCodec(ImmPtlNetworking.GlobalPortalSyncPacket.CODEC),
            (packet, ctx) -> {
                ImmersivePortalsForgeClient.enqueueClientPlayPayload(ctx, packet, packet::handle);
                ctx.setPacketHandled(true);
            }
        )
        .add(
            ImmPtlNetworking.PortalSyncPacket.TYPE,
            asPlayCodec(ImmPtlNetworking.PortalSyncPacket.CODEC),
            (packet, ctx) -> {
                ImmersivePortalsForgeClient.enqueueClientPlayPayload(ctx, packet, packet::handle);
                ctx.setPacketHandled(true);
            }
        )
        .add(
            PacketRedirection.Payload.TYPE,
            PacketRedirection.Payload.CODEC,
            (packet, ctx) -> {
                // Handle immediately on network thread so PacketRedirectionClient schedules
                // into Minecraft#packetProcessor() in exact FIFO order with vanilla packets.
                ImmersivePortalsForgeClient.handleRedirectedPayload(packet, ctx);
                ctx.setPacketHandled(true);
            }
        )
        .add(
            ImplRemoteProcedureCall.S2CRPCPayload.TYPE,
            asPlayCodec(ImplRemoteProcedureCall.S2CRPCPayload.CODEC),
            (packet, ctx) -> {
                ImmersivePortalsForgeClient.enqueueClientPlayPayload(ctx, packet, packet::handle);
                ctx.setPacketHandled(true);
            }
        )
        .add(
            MiscNetworking.DimIdSyncPacket.TYPE,
            asPlayCodec(MiscNetworking.DimIdSyncPacket.CODEC),
            (packet, ctx) -> {
                ImmersivePortalsForgeClient.enqueueClientPlayPayload(ctx, packet, packet::handle);
                ctx.setPacketHandled(true);
            }
        )
        .configuration()
        .clientbound()
        .add(
            ImmPtlNetworkConfig.S2CConfigStartPacket.TYPE,
            ImmPtlNetworkConfig.S2CConfigStartPacket.CODEC,
            (packet, ctx) -> {
                ctx.enqueueWork(() ->
                    packet.handle(reply -> ImmersivePortalsForge.CHANNEL.reply(reply, ctx))
                );
                ctx.setPacketHandled(true);
            }
        )
        .serverbound()
        .add(
            ImmPtlNetworkConfig.C2SConfigCompletePacket.TYPE,
            ImmPtlNetworkConfig.C2SConfigCompletePacket.CODEC,
            (packet, ctx) -> {
                ctx.enqueueWork(() -> {
                    if (ctx.getConnection().getPacketListener() instanceof ServerConfigurationPacketListenerImpl handler) {
                        packet.handle(handler);
                    }
                });
                ctx.setPacketHandled(true);
            }
        )
        .build();

    public ImmersivePortalsForge(FMLJavaModLoadingContext context) {
        BusGroup modBusGroup = context.getModBusGroup();

        // Common initialization (mirrors Fabric & NeoForge entrypoints)
        PeripheralModMain.init();
        IPModMain.init();
        RequiemCompat.init();
        ImplRemoteProcedureCall.init();
        MiscNetworking.init();
        DimensionIntId.init();

        if (IPPlatform.get().isModLoaded("dimthread")) {
            O_O.isDimensionalThreadingPresent = true;
            Helper.log("Dimensional Threading is present");
        }
        if (IPPlatform.get().isModLoaded("gravity_changer_q")) {
            GravityChangerInterface.invoker = new GravityChangerInterface.OnGravityChangerPresent();
            Helper.log("Gravity API is present");
        }

        // Mod-bus & global EventBus 7 registration
        RegisterEvent.getBus(modBusGroup).addListener(ImmersivePortalsForge::onRegister);
        DataPackRegistryEvent.NewRegistry.BUS.addListener(ForgeIPPlatform::flushDynamicRegistries);
        GatherLoginConfigurationTasksEvent.BUS.addListener(ImmersivePortalsForge::onGatherConfigTasks);

        if (FMLLoader.getDist().isClient()) {
            ImmersivePortalsForgeClient.init(context);
        }
    }

    private static void onRegister(RegisterEvent event) {
        event.register(Registries.TICKET_TYPE, helper ->
            IPModMain.registerTicketTypes(helper::register)
        );
        event.register(Registries.ENTITY_TYPE, helper ->
            IPModMain.registerEntityTypes(helper::register)
        );
        event.register(Registries.BLOCK, helper -> {
            IPModMain.registerBlocks(helper::register);
            PeripheralModMain.registerBlocks(helper::register);
        });
        event.register(Registries.ITEM, helper ->
            PeripheralModMain.registerItems(helper::register)
        );
        event.register(Registries.DATA_COMPONENT_TYPE, helper ->
            PeripheralModMain.registerDataComponentTypes(helper::register)
        );
        event.register(Registries.CHUNK_GENERATOR, helper ->
            PeripheralModMain.registerChunkGenerators(helper::register)
        );
        event.register(Registries.BIOME_SOURCE, helper ->
            PeripheralModMain.registerBiomeSources(helper::register)
        );
        event.register(Registries.CREATIVE_MODE_TAB, helper ->
            PeripheralModMain.registerCreativeTabs(helper::register)
        );
        ForgeIPPlatform.flushArgumentTypes(event);
    }

    private static void onGatherConfigTasks(GatherLoginConfigurationTasksEvent event) {
        event.addTask(new ImmPtlForgeConfigurationTask());
    }

    /**
     * Runs after Forge's built-in RegisterChannelsTask & ChannelVersionsTask so
     * {@link Channel#isRemotePresent} accurately reflects whether the connecting client
     * has Immersive Portals installed.
     */
    private static final class ImmPtlForgeConfigurationTask implements ConfigurationTask {
        @Override
        public void start(ConfigurationTaskContext ctx) {
            if (!(ctx.getConnection().getPacketListener() instanceof ServerConfigurationPacketListenerImpl handler)) {
                ctx.finish(type());
                return;
            }
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server == null) {
                ctx.finish(type());
                return;
            }
            boolean canSend = CHANNEL.isRemotePresent(ctx.getConnection());
            boolean[] sentHandshake = {false};
            ImmPtlNetworkConfig.handleServerConfigureCheck(
                handler,
                server,
                canSend,
                () -> {
                    sentHandshake[0] = true;
                    ctx.send(IPPlatform.get().createS2CPacket(
                        new ImmPtlNetworkConfig.S2CConfigStartPacket(ImmPtlNetworkConfig.immPtlVersion)
                    ));
                }
            );
            if (!sentHandshake[0]) {
                ctx.finish(type());
            }
        }

        @Override
        public void start(Consumer<Packet<?>> consumer) {
            // Forge invokes start(ConfigurationTaskContext) instead.
        }

        @Override
        public @NotNull Type type() {
            return ImmPtlNetworkConfig.ImmPtlConfigurationTask.TYPE;
        }
    }
}
