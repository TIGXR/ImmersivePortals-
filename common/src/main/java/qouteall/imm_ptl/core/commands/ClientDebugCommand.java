package qouteall.imm_ptl.core.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.datafixers.util.Pair;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import net.minecraft.commands.arguments.DoubleArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.phys.Vec3;
import qouteall.imm_ptl.core.CHelper;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.IPCGlobal;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.ducks.IEClientWorld;
import qouteall.imm_ptl.core.ducks.IEEntity;
import qouteall.imm_ptl.core.ducks.IEWorldRenderer;
import net.minecraft.client.gui.screens.Screen;
import qouteall.imm_ptl.core.platform_specific.IPConfig;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;
import qouteall.imm_ptl.core.platform_specific.IPVanillaConfigScreen;
import qouteall.imm_ptl.core.platform_specific.O_O;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.render.ForceMainThreadRebuild;
import qouteall.imm_ptl.core.render.ImmPtlViewArea;
import qouteall.imm_ptl.core.render.MyGameRenderer;
import qouteall.imm_ptl.core.render.context_management.RenderStates;
import qouteall.imm_ptl.core.teleportation.ClientTeleportationManager;
import qouteall.q_misc_util.Helper;
import qouteall.q_misc_util.MiscHelper;
import qouteall.q_misc_util.api.McRemoteProcedureCall;
import qouteall.q_misc_util.my_util.MyTaskList;

import java.lang.ref.WeakReference;
import java.net.URLClassLoader;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class ClientDebugCommand {
    
    private static final class Cmd<S> {
        LiteralArgumentBuilder<S> literal(String name) {
            return LiteralArgumentBuilder.literal(name);
        }

        <T> RequiredArgumentBuilder<S, T> argument(String name, ArgumentType<T> type) {
            return RequiredArgumentBuilder.argument(name, type);
        }
    }

    static Boolean devCommandsOverrideForTest = null;

    public static <S> void register(
        CommandDispatcher<S> dispatcher,
        BiConsumer<S, Component> feedbackSender
    ) {
        Cmd<S> cmd = new Cmd<>();
        LiteralArgumentBuilder<S> builder = cmd.literal("imm_ptl_client_debug")
            .then(cmd.literal("set_max_portal_layer")
                .then(cmd.argument(
                        "argMaxPortalLayer", IntegerArgument.integer()
                    )
                    .executes(context -> setMaxPortalLayer(
                        IntegerArgument.getInteger(context, "argMaxPortalLayer")
                    ))
                )
            );
        builder = builder.then(cmd.literal("list_portals")
            .executes(context -> {
                RemoteCallables.doListPortals();
                return 0;
            })
        );
        builder = builder.then(cmd.literal("is_client_chunk_loaded")
            .then(cmd.argument(
                    "chunkX", IntegerArgument.integer()
                )
                .then(cmd.argument(
                        "chunkZ", IntegerArgument.integer()
                    )
                    .executes(
                        ClientDebugCommand::isClientChunkLoaded
                    )
                )
            )
        );
        
        builder = builder.then(cmd.literal("report_player_status")
            .executes(context -> {
                RemoteCallables.reportClientPlayerStatus();
                return 0;
            })
        );
        builder = builder.then(cmd.literal("client_remote_ticking_enable")
            .executes(context -> {
                IPCGlobal.isClientRemoteTickingEnabled = true;
                return 0;
            })
        );
        builder = builder.then(cmd.literal("client_remote_ticking_disable")
            .executes(context -> {
                IPCGlobal.isClientRemoteTickingEnabled = false;
                return 0;
            })
        );
        builder = builder.then(cmd.literal("advanced_frustum_culling_enable")
            .executes(context -> {
                IPCGlobal.doUseAdvancedFrustumCulling = true;
                return 0;
            })
        );
        builder = builder.then(cmd.literal("advanced_frustum_culling_disable")
            .executes(context -> {
                IPCGlobal.doUseAdvancedFrustumCulling = false;
                return 0;
            })
        );
        builder = builder.then(cmd.literal("report_resource_consumption")
            .executes(context -> {
                RemoteCallables.reportResourceConsumption();
                return 0;
            })
        );
        builder = builder.then(cmd.literal("get_player_colliding_portal_client")
            .executes(context -> {
                Portal collidingPortal =
                    ((IEEntity) Minecraft.getInstance().player).ip_getCollidingPortal();
                CHelper.printChat(
                    collidingPortal != null ? collidingPortal.toString() : "null"
                );
                return 0;
            })
        );
        builder = builder.then(cmd.literal("report_rendering")
            .executes(context -> {
                StringBuilder sb = new StringBuilder();
                for (List<WeakReference<Portal>> rendering : RenderStates.lastPortalRenderInfos) {
                    sb.append("----------\n");
                    for (WeakReference<Portal> portalLikeWeakReference : rendering) {
                        Portal p = portalLikeWeakReference.get();
                        sb.append(p != null ? p.toString() : "null");
                        sb.append("\n");
                    }
                }
                CHelper.printChat(sb.toString());
                return 0;
            })
        );
        
        builder.then(cmd.literal("report_loaded_portals")
            .executes(context -> {
                for (ClientLevel world : ClientWorldLoader.getClientWorlds()) {
                    EntityTickList entityList = ((IEClientWorld) world).ip_getEntityList();
                    entityList.forEach(e -> {
                        if (e instanceof Portal portal) {
                            CHelper.printChat(portal.toString());
                        }
                    });
                }
                return 0;
            })
        );
        
        builder = builder.then(cmd.literal("vanilla_chunk_culling_enable")
            .executes(context -> {
                Minecraft.getInstance().smartCull = true;
                return 0;
            })
        );
        builder = builder.then(cmd.literal("vanilla_chunk_culling_disable")
            .executes(context -> {
                Minecraft.getInstance().smartCull = false;
                return 0;
            })
        );
        
        builder.then(cmd.literal("check_client_light")
            .executes(context -> {
                Minecraft client = Minecraft.getInstance();
                client.execute(() -> {
                    client.level.getChunkSource().getLightEngine().updateSectionStatus(
                        SectionPos.of(BlockPos.containing(client.player.position())),
                        false
                    );
                });
                return 0;
            })
        );
        builder.then(cmd.literal("report_client_entities")
            .executes(context -> {
                ClientLevel world = Minecraft.getInstance().level;
                
                CHelper.printChat("client entity manager:");
                
                for (Entity entity : world.entitiesForRendering()) {
                    CHelper.printChat(entity.toString());
                }
                
                CHelper.printChat("client entity list:");
                
                EntityTickList entityList = ((IEClientWorld) world).ip_getEntityList();
                
                entityList.forEach(e -> {
                    CHelper.printChat(e.toString());
                });
                
                return 0;
            })
        );
        builder.then(cmd.literal("check_server_light")
            .executes(context -> {
                MinecraftServer server = MiscHelper.getServer();
                if (server == null) {
                    return 0;
                }
                server.execute(() -> {
                    if (server.getPlayerList().getPlayers().isEmpty()) {
                        return;
                    }
                    ServerPlayer player = server.getPlayerList().getPlayers().get(0);
                    
                    BlockPos.betweenClosedStream(
                        player.blockPosition().offset(-2, -2, -2),
                        player.blockPosition().offset(2, 2, 2)
                    ).forEach(blockPos -> {
                        player.level().getLightEngine().checkBlock(blockPos);
                    });
                });
                return 0;
            })
        );
        builder.then(cmd.literal("update_server_light")
            .executes(context -> {
                MinecraftServer server = MiscHelper.getServer();
                if (server == null) {
                    return 0;
                }
                server.execute(() -> {
                    if (server.getPlayerList().getPlayers().isEmpty()) {
                        return;
                    }
                    ServerPlayer player = server.getPlayerList().getPlayers().get(0);
                    
                    ThreadedLevelLightEngine lightingProvider = (ThreadedLevelLightEngine) player.level().getLightEngine();
                    lightingProvider.lightChunk(
                        player.level().getChunk(player.blockPosition()),
                        false
                    );
                });
                return 0;
            })
        );
        
        builder.then(cmd.literal("report_rebuild_status")
            .executes(context -> {
                Minecraft.getInstance().execute(() -> {
                    ClientWorldLoader.getClientWorlds().forEach((world) -> {
                        ResourceKey<Level> dimension = world.dimension();
                        LevelRenderer worldRenderer = ClientWorldLoader.getWorldRenderer(dimension);
                        CHelper.printChat(
                            dimension.identifier() + " " + describeLevelRendererRebuildStatus(dimension, worldRenderer)
                        );
                    });
                });
                
                return 0;
            })
        );
        
        builder.then(cmd.literal("report_client_light_status")
            .executes(context -> {
                Minecraft.getInstance().execute(() -> {
                    LocalPlayer player = Minecraft.getInstance().player;
                    DataLayer lightSection = player.level().getLightEngine().getLayerListener(LightLayer.BLOCK).getDataLayerData(
                        SectionPos.of(player.blockPosition())
                    );
                    if (lightSection != null) {
                        boolean uninitialized = lightSection.isEmpty();
                        
                        byte[] byteArray = lightSection.getData();
                        boolean allZero = true;
                        for (byte b : byteArray) {
                            if (b != 0) {
                                allZero = false;
                                break;
                            }
                        }
                        
                        feedbackSender.accept(context.getSource(), 
                            Component.literal(
                                "has light section " +
                                    (allZero ? "all zero" : "not all zero") +
                                    (uninitialized ? " uninitialized" : " fine")
                            )
                        );
                    }
                    else {
                        feedbackSender.accept(context.getSource(), 
                            Component.literal("does not have light section")
                        );
                    }
                });
                return 0;
            })
        );
        
        builder.then(cmd.literal("reload_world_renderer")
            .executes(context -> {
                Minecraft.getInstance().execute(() -> {
                    ClientWorldLoader.disposeRenderHelpers();
                    Minecraft.getInstance().levelExtractor.allChanged();
                });
                return 0;
            })
        );
        
        builder.then(cmd.literal("config")
            .executes(context -> {
                // works without modmenu
                Minecraft client = Minecraft.getInstance();
                
                IPGlobal.CLIENT_TASK_LIST.addTask(MyTaskList.oneShotTask(() -> {
                    client.gui.setScreen(createBestConfigScreen(null));
                }));
                return 0;
            })
        );
        
        builder.then(cmd.literal("disable_warning")
            .executes(context -> {
                disableWarning();
                feedbackSender.accept(context.getSource(), Component.translatable("imm_ptl.warning_disabled"));
                return 0;
            })
        );
        
        builder.then(cmd.literal("disable_warning_for")
            .then(cmd.argument("warningKey", StringArgument.string())
                .executes(context -> {
                    disableWarningFor(StringArgument.getString(context, "warningKey"));
                    feedbackSender.accept(context.getSource(), Component.translatable("imm_ptl.warning_disabled"));
                    return 0;
                })
            )
        );
        
        builder.then(cmd.literal("disable_update_check")
            .executes(context -> {
                disableUpdateCheck();
                feedbackSender.accept(context.getSource(), Component.translatable("imm_ptl.update_check_disabled"));
                return 0;
            })
        );
        
        builder.then(cmd.literal("view_portal_data")
            .executes(context -> {
                Minecraft client = Minecraft.getInstance();
                Pair<Portal, Vec3> pair = PortalCommand.getPlayerPointingPortalRaw(
                    client.player, 0, 50, true
                ).orElse(null);
                if (pair != null) {
                    Portal portal = pair.getFirst();
                    PortalCommand.sendPortalInfo(
                        c -> {
                            feedbackSender.accept(context.getSource(), c);
                            Helper.log(c.getString());
                            // if the data is too long, the in-game message will be chopped
                            // so also print that in log
                        },
                        portal
                    );
                }
                else {
                    feedbackSender.accept(context.getSource(), Component.literal("No pointing to a portal."));
                }
                return 0;
            })
        );
        
        // this command is used for testing server-side position validation
        // only usable on dev env
        if (devCommandsOverrideForTest != null ? devCommandsOverrideForTest : O_O.isDevEnv()) {
            builder.then(cmd.literal("tp_on_client_side")
                .then(cmd.argument("dim_id", StringArgument.string())
                    .then(cmd.argument("x", DoubleArgument.doubleArg())
                        .then(cmd.argument("y", DoubleArgument.doubleArg())
                            .then(cmd.argument("z", DoubleArgument.doubleArg())
                                .executes(context -> {
                                    String dimId = StringArgument.getString(context, "dim_id");
                                    double x = DoubleArgument.getDouble(context, "x");
                                    double y = DoubleArgument.getDouble(context, "y");
                                    double z = DoubleArgument.getDouble(context, "z");
                                    
                                    ResourceKey<Level> dimKey = ResourceKey.create(
                                        Registries.DIMENSION,
                                        McHelper.newResourceLocation(dimId)
                                    );
                                    Vec3 pos = new Vec3(x, y, z);
                                    
                                    ClientTeleportationManager.forceTeleportPlayer(
                                        dimKey, pos
                                    );
                                    
                                    return 0;
                                })
                            )
                        )
                    )
                )
            );
        }
        
        builder.then(cmd.literal("show_mod_id_list")
            .executes(context -> {
                List<String> loadedModIds = O_O.getLoadedModIds();
                String str = String.join("\n", loadedModIds);
                feedbackSender.accept(context.getSource(), Component.literal(str));
                return 0;
            })
        );
        
        builder.then(cmd.literal("force_main_thread_chunk_rebuild")
            .then(cmd.argument("frameCount", IntegerArgument.integer(0, 10000))
                .executes(context -> {
                    int frameCount = IntegerArgument.getInteger(context, "frameCount");
                    ForceMainThreadRebuild.forceMainThreadRebuildFor(frameCount);
                    return 0;
                })
            )
        );
        
        LiteralArgumentBuilder<S> wandBuilder = cmd.literal("wand");
        registerPortalWandCommands(wandBuilder, feedbackSender);
        builder.then(wandBuilder);
        
        registerSwitchCommand(
            builder,
            "front_clipping",
            cond -> IPCGlobal.useFrontClipping = cond
        );
        registerSwitchCommand(
            builder,
            "gl_check_error",
            cond -> IPGlobal.doCheckGlError = cond
        );
        registerSwitchCommand(
            builder,
            "early_light_update",
            cond -> IPCGlobal.lateClientLightUpdate = cond
        );
        registerSwitchCommand(
            builder,
            "early_remote_upload",
            cond -> IPCGlobal.earlyRemoteUpload = cond
        );
        registerSwitchCommand(
            builder,
            "super_advanced_frustum_culling",
            cond -> IPCGlobal.useSuperAdvancedFrustumCulling = cond
        );
        registerSwitchCommand(
            builder,
            "cross_portal_entity_rendering",
            cond -> IPGlobal.correctCrossPortalEntityRendering = cond
        );
        registerSwitchCommand(
            builder,
            "early_cull_portal",
            cond -> IPCGlobal.earlyFrustumCullingPortal = cond
        );
        registerSwitchCommand(
            builder,
            "cache_gl_buffer",
            cond -> IPGlobal.cacheGlBuffer = cond
        );
        registerSwitchCommand(
            builder,
            "secondary_vertex_consumer",
            cond -> IPGlobal.useSecondaryEntityVertexConsumer = cond
        );
        registerSwitchCommand(
            builder,
            "cull_sections_behind",
            cond -> IPGlobal.cullSectionsBehind = cond
        );
        registerSwitchCommand(
            builder,
            "offset_occlusion_query",
            cond -> IPGlobal.offsetOcclusionQuery = cond
        );
        registerSwitchCommand(
            builder,
            "cloud_optimization",
            cond -> IPGlobal.cloudOptimization = cond
        );
        registerSwitchCommand(
            builder,
            "cross_portal_collision",
            cond -> IPGlobal.crossPortalCollision = cond
        );
        registerSwitchCommand(
            builder,
            "nofog",
            cond -> IPGlobal.debugDisableFog = cond
        );
        registerSwitchCommand(
            builder,
            "depth_clamp_for_portal_rendering",
            cond -> IPGlobal.enableDepthClampForPortalRendering = cond
        );
        registerSwitchCommand(
            builder,
            "shared_block_mesh_builder",
            cond -> IPGlobal.enableSharedBlockMeshBuffers = cond
        );
        registerSwitchCommand(
            builder,
            "entity_pos_interpolation",
            cond -> IPGlobal.allowClientEntityPosInterpolation = cond
        );
        registerSwitchCommand(
            builder,
            "always_override_terrain_setup",
            cond -> IPGlobal.alwaysOverrideTerrainSetup = cond
        );
        registerSwitchCommand(
            builder,
            "view_bob_reduce",
            cond -> IPGlobal.viewBobbingReduce = cond
        );
        registerSwitchCommand(
            builder,
            "iris_stencil",
            cond -> IPCGlobal.debugEnableStencilWithIris = cond
        );
        registerSwitchCommand(
            builder,
            "another_stencil",
            cond -> IPCGlobal.useSeparatedStencilFormat = cond
        );
        registerSwitchCommand(
            builder,
            "experimental_iris_portal_renderer",
            cond -> IPCGlobal.experimentalIrisPortalRenderer = cond
        );
        registerSwitchCommand(
            builder,
            "portal_rendering_cave_culling",
            cond -> MyGameRenderer.enablePortalCaveCulling = cond
        );
        registerSwitchCommand(
            builder,
            "log_client_player_colliding_portal_update",
            cond -> IPGlobal.logClientPlayerCollidingPortalUpdate = cond
        );
        registerSwitchCommand(
            builder,
            "entity_untrack_debug",
            cond -> IPGlobal.entityUntrackDebug = cond
        );
        registerSwitchCommand(
            builder,
            "entity_track_debug",
            cond -> IPGlobal.entityTrackDebug = cond
        );
        registerSwitchCommand(
            builder,
            "client_portal_load_debug",
            cond -> IPGlobal.clientPortalLoadDebug = cond
        );
        registerSwitchCommand(
            builder,
            "mesh_render",
            cond -> IPGlobal.debugRenderPortalShapeMesh = cond
        );
        registerSwitchCommand(
            builder,
            "teleportation_debug",
            cond -> IPGlobal.teleportationDebugEnabled = cond
        );
        registerSwitchCommand(
            builder,
            "debug_text_to_top",
            cond -> IPGlobal.moveDebugTextToTop = cond
        );
        registerSwitchCommand(
            builder,
            "box_portal_special_iteration",
            cond -> IPGlobal.boxPortalSpecialIteration = cond
        );
        
        builder.then(cmd.literal("print_class_path")
            .executes(context -> {
                printClassPath();
                return 0;
            })
        );
        
        builder.then(cmd.literal("test_invalid_rpc")
            .executes(context -> {
                McRemoteProcedureCall.tellServerToInvoke(
                    "aaa.bbb.WrongClassRemoteCallable.method"
                );
                return 0;
            })
        );
        
        dispatcher.register(builder);
    }
    
    private static <S> void registerPortalWandCommands(
        LiteralArgumentBuilder<S> builder,
        BiConsumer<S, Component> feedbackSender
    ) {
        Cmd<S> cmd = new Cmd<>();
        builder.then(cmd.literal("set_cursor_alignment")
            .then(cmd.argument("alignment", IntegerArgument.integer(0))
                .executes(context -> {
                    int alignment = IntegerArgument.getInteger(context, "alignment");
                    
                    IPConfig config = IPConfig.getConfig();
                    config.portalWandCursorAlignment = alignment;
                    config.saveConfigFile();
                    
                    feedbackSender.accept(context.getSource(), Component.translatable("imm_ptl.wand.alignment_updated"));
                    
                    return 0;
                })
            )
        );
    }
    
    private static void printClassPath() {
        ClassLoader cl = ClassLoader.getSystemClassLoader();
        if (cl instanceof URLClassLoader urlClassLoader) {
            System.out.println(
                Arrays.stream(urlClassLoader.getURLs())
                    .map(url -> "\"" + url.getFile().substring(1).replace("%20", " ") + "\"")
                    .collect(Collectors.joining(",\n"))
            );
        }
        else {
            String cp = System.getProperty("java.class.path", "");
            System.out.println(
                Arrays.stream(cp.split(java.util.regex.Pattern.quote(java.io.File.pathSeparator)))
                    .map(path -> "\"" + path + "\"")
                    .collect(Collectors.joining(",\n"))
            );
        }
    }
    
    private static String describeLevelRendererSections(
        ResourceKey<Level> dimension,
        LevelRenderer worldRenderer
    ) {
        if (worldRenderer instanceof IEWorldRenderer ieWorldRenderer
            && ieWorldRenderer.ip_getBuiltChunkStorage() instanceof ImmPtlViewArea immPtlViewArea
        ) {
            return String.valueOf(immPtlViewArea.getManagedSectionNum());
        }
        LevelExtractor extractor = ClientWorldLoader.WORLD_EXTRACTOR_MAP.get(dimension);
        if (extractor != null) {
            StringBuilder statsBuilder = new StringBuilder();
            extractor.sectionStatistics((name, provider) -> {
                net.minecraft.client.gui.components.debug.DebugFact fact =
                    new net.minecraft.client.gui.components.debug.DebugFact();
                provider.accept(fact);
                if (!statsBuilder.isEmpty()) {
                    statsBuilder.append(", ");
                }
                statsBuilder.append(name).append(": ").append(fact.result().getString());
            });
            if (!statsBuilder.isEmpty()) {
                return statsBuilder.toString();
            }
        }
        ViewArea viewArea = worldRenderer != null ? worldRenderer.viewArea() : null;
        if (viewArea instanceof ImmPtlViewArea immPtlViewArea) {
            return String.valueOf(immPtlViewArea.getManagedSectionNum());
        }
        if (viewArea != null) {
            return String.valueOf(viewArea.sectionCount());
        }
        return "N/A";
    }
    
    private static String describeLevelRendererRebuildStatus(
        ResourceKey<Level> dimension,
        LevelRenderer worldRenderer
    ) {
        if (worldRenderer instanceof IEWorldRenderer ieWorldRenderer
            && ieWorldRenderer.ip_getBuiltChunkStorage() instanceof ImmPtlViewArea immPtlViewArea
        ) {
            return immPtlViewArea.getDebugString();
        }
        ViewArea viewArea = worldRenderer != null ? worldRenderer.viewArea() : null;
        if (viewArea instanceof ImmPtlViewArea immPtlViewArea) {
            return immPtlViewArea.getDebugString();
        }
        return describeLevelRendererSections(dimension, worldRenderer);
    }
    
    private static <S> void registerSwitchCommand(
        LiteralArgumentBuilder<S> builder,
        String name,
        Consumer<Boolean> setFunction
    ) {
        Cmd<S> cmd = new Cmd<>();
        builder = builder.then(cmd.literal(name + "_enable")
            .executes(context -> {
                setFunction.accept(true);
                return 0;
            })
        );
        builder = builder.then(cmd.literal(name + "_disable")
            .executes(context -> {
                setFunction.accept(false);
                return 0;
            })
        );
    }
    
    private static <S> int isClientChunkLoaded(CommandContext<S> context) throws CommandSyntaxException {
        int chunkX = IntegerArgument.getInteger(context, "chunkX");
        int chunkZ = IntegerArgument.getInteger(context, "chunkZ");
        RemoteCallables.reportClientChunkLoadStatus(Minecraft.getInstance().level.dimension(), chunkX, chunkZ);
        return 0;
    }
    
    public static class RemoteCallables {
        public static void reportClientChunkLoadStatus(ResourceKey<Level> dimension, int chunkX, int chunkZ) {
            ClientLevel world = ClientWorldLoader.getWorld(dimension);
            ChunkAccess chunk = world.getChunk(chunkX, chunkZ);
            CHelper.printChat(
                chunk != null && !(chunk instanceof EmptyLevelChunk) ?
                    "client loaded" : "client not loaded"
            );
        }
        
        public static void reportClientPlayerStatus() {
            LocalPlayer playerSP = Minecraft.getInstance().player;
            
            CHelper.printChat(
                String.format(
                    "On Client %s %s removal:%s added:%s age:%s",
                    playerSP.level().dimension().identifier(),
                    playerSP.blockPosition(),
                    playerSP.getRemovalReason(),
                    playerSP.level().getEntity(playerSP.getId()) != null,
                    playerSP.tickCount
                )
            );
        }
        
        public static void doListPortals() {
            StringBuilder result = new StringBuilder();
            
            result.append("Client Portals\n");
            ClientWorldLoader.getClientWorlds().forEach((world) -> {
                result.append(world.dimension().identifier().toString() + "\n");
                for (Entity e : world.entitiesForRendering()) {
                    if (e instanceof Portal) {
                        result.append(e.toString());
                        result.append("\n");
                    }
                }
            });
            
            CHelper.printChat(result.toString());
        }
        
        public static void reportResourceConsumption() {
            StringBuilder str = new StringBuilder();
            
            str.append("Client Chunk:\n");
            ClientWorldLoader.getClientWorlds().forEach(world -> {
                str.append(String.format(
                    "%s %s\n",
                    world.dimension().identifier(),
                    world.getChunkSource().getLoadedChunksCount()
                ));
            });
            
            
            str.append("Chunk Mesh Sections:\n");
            ClientWorldLoader.WORLD_RENDERER_MAP.forEach(
                (dimension, worldRenderer) -> {
                    str.append(String.format(
                        "%s %s\n",
                        dimension.identifier(),
                        describeLevelRendererSections(dimension, worldRenderer)
                    ));
                }
            );
            
            String result = str.toString();
            
            CHelper.printChat(result);
        }
        
        public static void setNoFog(boolean cond) {
            IPGlobal.debugDisableFog = cond;
        }
    }
    
    private static int setMaxPortalLayer(int m) {
        IPGlobal.maxPortalLayer = m;
        return 0;
    }
    
    
    public static class TestRemoteCallable {
        public static void serverToClient(
            String str, int integer, double doubleNum, Identifier identifier,
            ResourceKey<Level> dimension, ResourceKey<Biome> biomeKey,
            BlockPos blockPos, Vec3 vec3d
        ) {
            Helper.log(str + integer + doubleNum + identifier + dimension + biomeKey + blockPos + vec3d);
        }
        
        public static void clientToServer(
            ServerPlayer player,
            UUID uuid,
            Block block, BlockState blockState,
            Item item, ItemStack itemStack,
            CompoundTag compoundTag, Component text, int[] intArray
        ) {
            Helper.log(
                player.getName().getString() + uuid + block + blockState + item + itemStack
                    + compoundTag + text.getString() + Arrays.toString(intArray)
            );
        }
    }
    
    private static void testRemoteProcedureCall(ServerPlayer player) {
        Minecraft.getInstance().execute(() -> {
            CompoundTag compoundTag = new CompoundTag();
            compoundTag.put("test", IntTag.valueOf(7));
            McRemoteProcedureCall.tellServerToInvoke(
                "qouteall.imm_ptl.core.commands.ClientDebugCommand.TestRemoteCallable.clientToServer",
                new UUID(3, 3),
                Blocks.ACACIA_PLANKS,
                Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, Direction.Axis.Z),
                Items.COMPASS,
                new ItemStack(Items.ACACIA_LOG, 2),
                compoundTag,
                Component.literal("test"),
                new int[]{777, 765}
            );
        });
        
        player.level().getServer().execute(() -> {
            McRemoteProcedureCall.tellClientToInvoke(
                player,
                "qouteall.imm_ptl.core.commands.ClientDebugCommand.TestRemoteCallable.serverToClient",
                "string", 2, 3.5, McHelper.newResourceLocation("imm_ptl:oops"),
                Level.NETHER, Biomes.JUNGLE,
                new BlockPos(3, 5, 4),
                new Vec3(7, 4, 1)
            );
        });
    }
    
    
    public static void disableWarning() {
        IPConfig ipConfig = IPConfig.getConfig();
        ipConfig.enableWarning = false;
        ipConfig.saveConfigFile();
    }
    
    public static void disableWarningFor(String warningKey) {
        IPConfig ipConfig = IPConfig.getConfig();
        ipConfig.disabledWarnings.add(warningKey);
        ipConfig.saveConfigFile();
    }
    
    public static void disableUpdateCheck() {
        IPConfig ipConfig = IPConfig.getConfig();
        ipConfig.enableUpdateNotification = false;
        ipConfig.saveConfigFile();
    }

    public static Screen createBestConfigScreen(Screen parent) {
        if ("forge".equals(IPPlatform.get().getLoaderName())) {
            return new IPVanillaConfigScreen(parent);
        }
        try {
            Class.forName("me.shedaniel.clothconfig2.api.ConfigBuilder");
            Class<?> guiClass = Class.forName("qouteall.imm_ptl.core.platform_specific.IPConfigGUI");
            Screen screen = (Screen) guiClass.getMethod("createClothConfigScreen", Screen.class).invoke(null, parent);
            return screen != null ? screen : new IPVanillaConfigScreen(parent);
        }
        catch (Throwable ignored) {
            return new IPVanillaConfigScreen(parent);
        }
    }
}
