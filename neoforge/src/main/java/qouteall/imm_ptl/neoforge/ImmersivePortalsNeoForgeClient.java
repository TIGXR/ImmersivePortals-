package qouteall.imm_ptl.neoforge;

import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.gui.components.debug.DebugGroups;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.components.debug.DebugScreenProfile;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.AppendDebugScreenProfilesEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.RegisterEvent;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.IPModMainClient;
import qouteall.imm_ptl.core.commands.ClientDebugCommand;
import qouteall.imm_ptl.core.compat.IPModInfoChecking;
import qouteall.imm_ptl.core.compat.iris_compatibility.ExperimentalIrisPortalRenderer;
import qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface;
import qouteall.imm_ptl.core.compat.sodium_compatibility.SodiumInterface;
import qouteall.imm_ptl.core.network.ImmPtlNetworkConfig;
import qouteall.imm_ptl.core.network.ImmPtlNetworking;
import qouteall.imm_ptl.core.network.PacketRedirection;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;
import qouteall.imm_ptl.core.platform_specific.IPVanillaConfigScreen;
import qouteall.imm_ptl.core.portal.BreakableMirror;
import qouteall.imm_ptl.core.portal.EndPortalEntity;
import qouteall.imm_ptl.core.portal.LoadingIndicatorEntity;
import qouteall.imm_ptl.core.portal.Mirror;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalTrackedPortal;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;
import qouteall.imm_ptl.core.portal.global_portals.WorldWrappingPortal;
import qouteall.imm_ptl.core.portal.nether_portal.GeneralBreakablePortal;
import qouteall.imm_ptl.core.portal.nether_portal.NetherPortalEntity;
import qouteall.imm_ptl.core.render.LoadingIndicatorRenderer;
import qouteall.imm_ptl.core.render.PortalEntityRenderer;
import qouteall.imm_ptl.core.render.context_management.RenderStates;
import qouteall.imm_ptl.peripheral.PeripheralModMain;
import qouteall.q_misc_util.CustomTextOverlay;
import qouteall.q_misc_util.Helper;
import qouteall.q_misc_util.ImplRemoteProcedureCall;
import qouteall.q_misc_util.MiscNetworking;

import java.util.List;
import java.util.function.Consumer;

public final class ImmersivePortalsNeoForgeClient {
    private static boolean clientDebugCommandRegistered = false;

    private ImmersivePortalsNeoForgeClient() {
    }

    private static final Identifier PORTAL_DEBUG_ID =
        Identifier.fromNamespaceAndPath("immersive_portals", "portal_debug");
    private static final ResourceKey<DebugScreenEntry> PORTAL_DEBUG_KEY =
        ResourceKey.create(ClientRegistries.DEBUG_SCREEN_ENTRY, PORTAL_DEBUG_ID);

    public static void init(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(FMLClientSetupEvent.class, ImmersivePortalsNeoForgeClient::onClientSetup);
        modEventBus.addListener(RegisterEvent.class, ImmersivePortalsNeoForgeClient::onRegisterClientRegistries);
        modEventBus.addListener(AppendDebugScreenProfilesEvent.class, ImmersivePortalsNeoForgeClient::onAppendDebugProfiles);
        modEventBus.addListener(RegisterGuiLayersEvent.class, ImmersivePortalsNeoForgeClient::onRegisterGuiLayers);
        modEventBus.addListener(RegisterClientPayloadHandlersEvent.class, ImmersivePortalsNeoForgeClient::onRegisterClientPayloads);

        modContainer.registerExtensionPoint(
            IConfigScreenFactory.class,
            (container, parent) -> new IPVanillaConfigScreen(parent)
        );

        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class, event ->
            ImmPtlNetworkConfig.onClientJoin()
        );
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event ->
            ImmPtlNetworkConfig.onClientLoginInit()
        );
    }

    public static void registerEndClientTick(Consumer<Minecraft> listener) {
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event ->
            listener.accept(Minecraft.getInstance())
        );
    }

    public static void registerClientDebugCommand() {
        if (clientDebugCommandRegistered) {
            return;
        }
        clientDebugCommandRegistered = true;
        NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class, event ->
            ClientDebugCommand.register(
                event.getDispatcher(),
                (src, msg) -> src.sendSuccess(() -> msg, false)
            )
        );
    }

    private static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            PeripheralModMain.initClient();
            IPModMainClient.init();
            ImplRemoteProcedureCall.initClient();
            MiscNetworking.initClient();

            if (IPPlatform.get().isModLoaded("sodium")) {
                Helper.log("Sodium is present");
                SodiumInterface.invoker = new SodiumInterface.OnSodiumPresent();
            }
            else {
                Helper.log("Sodium is not present");
            }

            if (IPPlatform.get().isModLoaded("iris")) {
                Helper.log("Iris is present");
                try {
                    IrisInterface.invoker = (IrisInterface.Invoker) Class.forName(
                        "qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterfaceOnPresent"
                    ).getDeclaredConstructor().newInstance();
                }
                catch (Throwable e) {
                    Helper.err("Failed to initialize the Iris compatibility, shader packs will hide portal views: " + e);
                }
                ExperimentalIrisPortalRenderer.init();
            }
            else {
                Helper.log("Iris is not present");
            }

            IPModInfoChecking.initClient();
        });
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void onRegisterClientRegistries(RegisterEvent event) {
        event.register(ClientRegistries.ENTITY_RENDERER, helper -> {
            EntityType<?>[] portalTypes = new EntityType<?>[]{
                Portal.ENTITY_TYPE,
                NetherPortalEntity.ENTITY_TYPE,
                EndPortalEntity.ENTITY_TYPE,
                Mirror.ENTITY_TYPE,
                BreakableMirror.ENTITY_TYPE,
                GlobalTrackedPortal.ENTITY_TYPE,
                WorldWrappingPortal.ENTITY_TYPE,
                VerticalConnectingPortal.ENTITY_TYPE,
                GeneralBreakablePortal.ENTITY_TYPE
            };
            for (EntityType<?> entityType : portalTypes) {
                helper.register(
                    BuiltInRegistries.ENTITY_TYPE.getKey(entityType),
                    (EntityRendererProvider) PortalEntityRenderer.createProvider()
                );
            }
            helper.register(
                BuiltInRegistries.ENTITY_TYPE.getKey(LoadingIndicatorEntity.entityType),
                (EntityRendererProvider<LoadingIndicatorEntity>) LoadingIndicatorRenderer::new
            );
        });

        event.register(ClientRegistries.DEBUG_SCREEN_ENTRY, helper ->
            helper.register(
                PORTAL_DEBUG_ID,
                (displayer, level, clientChunk, serverChunk) -> {
                    List<String> lines = RenderStates.collectDebugText();
                    if (IPGlobal.moveDebugTextToTop) {
                        lines.forEach(displayer::addPriorityLine);
                    }
                    else {
                        displayer.addToGroup(DebugGroups.MISC, lines);
                    }
                }
            )
        );
    }

    private static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(
            Identifier.fromNamespaceAndPath("immersive_portals", "custom_text_overlay"),
            CustomTextOverlay::render
        );
    }

    private static void onAppendDebugProfiles(AppendDebugScreenProfilesEvent event) {
        event.includeInProfile(PORTAL_DEBUG_KEY, DebugScreenProfile.DEFAULT, DebugScreenEntryStatus.IN_OVERLAY);
    }

    private static void onRegisterClientPayloads(RegisterClientPayloadHandlersEvent event) {
        event.register(
            ImmPtlNetworking.PlayerPositionDimensionPacket.TYPE,
            (packet, ctx) -> packet.handleClient()
        );
        event.register(
            ImmPtlNetworking.GlobalPortalSyncPacket.TYPE,
            (packet, ctx) -> packet.handle()
        );
        event.register(
            ImmPtlNetworking.PortalSyncPacket.TYPE,
            (packet, ctx) -> packet.handle()
        );
        // Intercepted in MixinClientboundCustomPayloadPacket#handle before NeoForge dispatch;
        // registered here so ClientNetworkRegistry sees a valid client handler.
        event.register(
            PacketRedirection.Payload.TYPE,
            (packet, ctx) -> {}
        );
        event.register(
            ImplRemoteProcedureCall.S2CRPCPayload.TYPE,
            (packet, ctx) -> packet.handle()
        );
        event.register(
            MiscNetworking.DimIdSyncPacket.TYPE,
            (packet, ctx) -> packet.handle()
        );
        event.register(
            ImmPtlNetworkConfig.S2CConfigStartPacket.TYPE,
            (packet, ctx) -> packet.handle(ctx::reply)
        );
    }
}
