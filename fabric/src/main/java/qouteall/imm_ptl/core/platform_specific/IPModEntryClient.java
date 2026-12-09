package qouteall.imm_ptl.core.platform_specific;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.gui.components.debug.DebugGroups;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.IPModMainClient;
import qouteall.imm_ptl.core.compat.IPModInfoChecking;
import qouteall.imm_ptl.core.compat.iris_compatibility.ExperimentalIrisPortalRenderer;
import qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface;
import qouteall.imm_ptl.core.compat.sodium_compatibility.SodiumInterface;
import qouteall.imm_ptl.core.network.ImmPtlNetworkConfig;
import qouteall.imm_ptl.core.network.ImmPtlNetworking;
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
import qouteall.q_misc_util.Helper;

import java.util.Arrays;

public class IPModEntryClient implements ClientModInitializer {
    
    
    
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void initPortalRenderers() {
        
        Arrays.stream(new EntityType<?>[]{
            Portal.ENTITY_TYPE,
            NetherPortalEntity.ENTITY_TYPE,
            EndPortalEntity.ENTITY_TYPE,
            Mirror.ENTITY_TYPE,
            BreakableMirror.ENTITY_TYPE,
            GlobalTrackedPortal.ENTITY_TYPE,
            WorldWrappingPortal.ENTITY_TYPE,
            VerticalConnectingPortal.ENTITY_TYPE,
            GeneralBreakablePortal.ENTITY_TYPE
        }).forEach(
            entityType -> Registry.register(
                BuiltInClientRegistries.ENTITY_RENDERER,
                BuiltInRegistries.ENTITY_TYPE.getKey(entityType),
                (EntityRendererProvider) PortalEntityRenderer.createProvider()
            )
        );
        
        Registry.register(
            BuiltInClientRegistries.ENTITY_RENDERER,
            BuiltInRegistries.ENTITY_TYPE.getKey(LoadingIndicatorEntity.entityType),
            (EntityRendererProvider<LoadingIndicatorEntity>) LoadingIndicatorRenderer::new
        );
        
    }
    
    @Override
    public void onInitializeClient() {
        registerFabricClientNetworking();

        IPModMainClient.init();
        
        initPortalRenderers();
        
        // multi-line text overlay (wand hints, command output), replaces MixinGui_Overlay
        net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(
            net.minecraft.resources.Identifier.fromNamespaceAndPath("immersive_portals", "custom_text_overlay"),
            qouteall.q_misc_util.CustomTextOverlay::render
        );

        // 26.4: debug screen entries live in BuiltInClientRegistries.DEBUG_SCREEN_ENTRY
        Registry.register(
            BuiltInClientRegistries.DEBUG_SCREEN_ENTRY,
            net.minecraft.resources.Identifier.fromNamespaceAndPath("immersive_portals", "portal_debug"),
            (displayer, level, clientChunk, serverChunk) -> {
                java.util.List<String> lines =
                    qouteall.imm_ptl.core.render.context_management.RenderStates.collectDebugText();
                if (IPGlobal.moveDebugTextToTop) {
                    lines.forEach(displayer::addPriorityLine);
                }
                else {
                    displayer.addToGroup(DebugGroups.MISC, lines);
                }
            }
        );
        
        boolean isSodiumPresent =
            FabricLoader.getInstance().isModLoaded("sodium");
        if (isSodiumPresent) {
            Helper.log("Sodium is present");
            
            SodiumInterface.invoker = new SodiumInterface.OnSodiumPresent();
        }
        else {
            Helper.log("Sodium is not present");
        }
        
        if (FabricLoader.getInstance().isModLoaded("iris")) {
            Helper.log("Iris is present");
            // reflective, so that nothing Iris-related is even verified when Iris is absent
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
    }

    private static void registerFabricClientNetworking() {
        ClientPlayNetworking.registerGlobalReceiver(
            ImmPtlNetworking.PlayerPositionDimensionPacket.TYPE,
            (packet, c) -> packet.handleClient()
        );
        ClientPlayNetworking.registerGlobalReceiver(
            ImmPtlNetworking.GlobalPortalSyncPacket.TYPE,
            (packet, c) -> packet.handle()
        );
        ClientPlayNetworking.registerGlobalReceiver(
            ImmPtlNetworking.PortalSyncPacket.TYPE,
            (packet, c) -> packet.handle()
        );

        ClientConfigurationNetworking.registerGlobalReceiver(
            ImmPtlNetworkConfig.S2CConfigStartPacket.TYPE,
            (packet, c) -> packet.handle(payload -> c.responseSender().sendPacket(payload))
        );
        ClientLoginConnectionEvents.INIT.register((handler, client) ->
            ImmPtlNetworkConfig.onClientLoginInit()
        );
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) ->
            ImmPtlNetworkConfig.onClientJoin()
        );
    }
    
}
