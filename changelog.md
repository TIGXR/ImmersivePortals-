26.4.1-beta.4

## Minecraft 26.4.1 · Fabric, NeoForge and Forge

- Fixed a crash when walking between linked portals of different sizes. If the camera cannot adjust immediately, you still cross at the correct size.
- We reproduced the crash on older builds where the error mentioned `IECamera`. If you still see it, please attach the crash report to [issue #6](https://github.com/TIGXR/ImmersivePortals-/issues/6).

## Modpack and server owners

Back up your world and replace the previous IPC JAR on both clients and servers. Use Java 25 and install Fabric API on Fabric.

26.4.1-beta.3

## Minecraft 26.4.1 · Fabric, NeoForge and Forge

- Fixed a case where sprinting through a portal against a wall could send you straight back. Private portals still enforce access rules.
- **Live Portal Distance** lets you choose when Nether portals reveal the other side. Open Client Config and leave it on Auto, or choose 1–16 blocks. The view fades in as you approach and back to purple as you step away. The updated tooltip explains the range.
- Dimensions created with `/dims add_dimension` or `/dims clone_dimension` now survive normal restarts along with their portals. New dimensions start ticking immediately.
- Turn off **Render Yourself In Portal** in Client Config to hide your own model, armor and shadow. Use `/portal toggle doRenderPlayer` to change a single face.
- Scaled portals adjust movement and jumping. Linked portals can reuse chunk requests, and separate terrain updates keep distant views from interfering with each other.
- Improved contact shadows, third-person targeting and interactions through portals.
- We checked BSL 10.1.3 with Iris 1.12.5 and Sodium 0.9.4 on Fabric and NeoForge. The destination was visible on OpenGL and Vulkan. Other presets and drivers may differ.

## Modpack and server owners

Back up your world first. Replace the previous IPC JAR on clients and servers together. Use Java 25 and install Fabric API on Fabric.

This update cannot recreate entrances that an older build already deleted. Avoid reapplying Dimension Stack over an existing wrapping zone. To undo a scale change, return through the inverse portal first. The reset stick can leave movement changes in place.

[Upgrade notes and known issues](https://labs.tigxr.com/wiki/immersive-portals/whats-new-and-changelog/) · [Report a bug](https://github.com/TIGXR/ImmersivePortals-/issues)

26.4.1-beta.2

## Modpack and server owners

- Update clients and servers together. Match the Minecraft version and loader on each installation. Fabric still requires Fabric API.
- Check commands, functions and scripts that resize portals. Width, height and scale must be positive and finite. Use a removal command if you previously set a portal's size to zero to remove it.
- Removing a player's destination now leaves the public route intact. Assigning a player-specific destination can still replace the public route. Check any automation that relied on removal clearing both.
- Small portals with more than 2× magnification can load more nearby terrain within the existing limits. Check chunk load on servers with many magnified views.
- The Portal Wand now refuses to copy or cut glass-backed mirrors. Rebuild those mirrors on their glass blocks. Standalone mirrors can still be moved.
- If the configuration file is malformed, the mod saves a backup next to it before restoring defaults. Check that backup to recover custom settings.

## Fixes

- Private portals now update immediately for the right players, including global portals. Changing the size of a linked portal keeps access rules on each face. Hidden destinations no longer load chunks for players who cannot see them.
- Overlapping portals keep their separate links and player destinations. Commands prefer the face the operator can see. Removing a portal leaves unrelated nearby portals alone.
- The Portal Wand preserves box depth, mirror behavior, names on cut portals and links in partial groups. Tilted portals can share an edge. Out-of-range placement keeps the preview and the cut portal available for another try.
- Fixed missed crossings at speed, misplaced items and arrows at 180° exits, and travel with nested passengers. Queued crossings are cancelled if access changes or the portal becomes invalid.
- Fixed missing terrain close to magnifying portals and cleared old world references and performance history on disconnect.

26.4.1-beta.1

- Ported Immersive Portals Continued and bundled DimLib to Minecraft Java 26.4.1 for Fabric, NeoForge and MinecraftForge.
- Updated the Iris 1.12.5 shader hook to pass through Sodium's translucent terrain flag when clipping portal views.
- Restored the Portal Wand snap grid, corner markers and placement guides (#3).
- Fixed dedicated server startup when client-only code was loaded during initialization (#4).
- Kept the camera aligned with the player when crossing a scaled portal in either direction.
- Reduced brief flashes of missing terrain when walking through a portal by preparing the exit area and refreshing visible sections after crossing.
- Kept nearby portals tracked after a same-dimension `/tp` so players can walk through them immediately.
- Restored Forge support with the new client registries, command argument types, packet scheduling and HUD overlay API. Updated the NeoForge HUD registration.

26.4.0-beta.1

- Ported Immersive Portals (with bundled DimLib `1.2.0+mc26.4`) to Minecraft **26.4** for **Fabric** (Fabric Loader `0.20.1`, Fabric API `0.169.2+26.4`, Sodium `0.9.4`, Iris `1.12.3+26.4`) and **NeoForge** (`26.4.0.0-beta`, Sodium `0.9.4`). MinecraftForge is temporarily disabled on `port-26.4` (`enable_forge=false`) until Forge 26.4 releases.
- Switched both Fabric (Mod Menu) and NeoForge (`IConfigScreenFactory`) in-game configuration screens to the built-in `IPVanillaConfigScreen` while Cloth Config `26.4` is not yet published, removing any runtime Cloth Config dependency or JiJ bundle.
- Adapted rendering, shaders, access wideners/transformers, and mixins to MC 26.4 RenderPearl/Blaze3D APIs (`com.mojang.blaze3d.pipeline.RenderPipeline`, `com.mojang.blaze3d.vertex.VertexFormat`, `net.minecraft.client.renderer.pipeline.RenderPipelines`, `RenderPassLayouts.COLOR_DEPTH`, 2-arg `RenderSystem.getCompiledPipeline`, `TextureHandle`, 6-arg `FogRenderer.setupFog`, 5-arg `LevelRenderer.render`, `SkyRenderState.hasSkyOccluder`, `Camera.createCullFrustum` inlining, `ClientLevelData.voidDarknessOnsetRange`).
- Adapted MC 26.4 world, command, sound, client-registry, and worldgen APIs (8-arg `ServerLevel`/`ClientLevel` constructors, `SerializableArgument.ContextFree` + `SuggestionContext` command argument types, `BlockSoundSet`/`BlockSoundSets`, `BuiltInClientRegistries`/`ClientRegistries` entity renderers and debug screen entries, `NoiseBiomeResolver`, `NoiseColumn`, `ChunkGenerator` updates, `Math.clamp`, `DistanceManager$PlayerTicketTracker.onLevelChange(JZZ)V`, removal of obsolete `MixinAbstractMinecartEntity` & `MixinFabricInvalidateRenderStateCallback`).
- Updated `IPCompatMixinPlugin` bytecode contracts for MC 26.4's 5-arg `LevelRenderer.render` and Iris `1.12.3+26.4`'s `ShaderCreator.create` (`com.mojang.blaze3d.vertex.VertexFormat`), preserving all recent stability fixes (`EarlyPlatformCheck` public-interface reflection, lazy `Minecraft.getInstance()`, deferred registry init, clean Sodium secondary-renderer `setLevel(null)` shutdown, `JAVA_21`/`minVersion: 0.8` mixin configs).

26.3.0-beta.2

- Refactored Immersive Portals & bundled DimLib into a multi-loader Gradle project (`common/`, `fabric/`, `neoforge/`, `forge/`, `dimlib-common/`, `dimlib-fabric/`, `dimlib-neoforge/`, `dimlib-forge/`) and added full **NeoForge `26.3`** and **MinecraftForge `26.3`** (`26.3-66.1.9`) support alongside **Fabric `26.3`**.
- Decoupled `IPConfig` and `ShaderCodeTransformation` from Cloth Config / AutoConfig at runtime (pure-Gson `config/immersive_portals.json` persistence shared across all loaders) and added a lightweight built-in vanilla Minecraft config screen (`IPVanillaConfigScreen`) for Forge (with Cloth Config GUI preserved on Fabric & NeoForge), plus Forge EventBus 7 hooks, `PayloadChannel` networking & packet redirection, `META-INF/mods.toml`, `META-INF/accesstransformer.cfg`, `MixinConfigs`, and Jar-in-Jar `dimlib-forge`.
- Fixed cross-portal sounds: restored player physical-world tracking in `RenderStates` / `CrossPortalSound`, replaced broken volume subtraction & double attenuation with combined-path range culling (`dEnter + dExit < soundRadius`), added one-way portal fallback lookup, and hooked `playBreakingSound`, `playLocalSound(Entity, ...)`, and `playSeededSound(Entity, Entity, ...)`.
- Fixed VR (Vivecraft) portal orientation, stereo frame-snap, and eye-buffer UV scaling (zero hard Vivecraft dependency): moved portal view extraction immediately after `GameRenderer.extractCamera` with full `CameraRenderState` snapshot/restore, extracted main view & projection directly from `CameraRenderState`, added priority-500 `Camera.getViewRotationMatrix` override in `MixinCamera_Portal`, preserved asymmetric VR culling frustums, and synced `Globals.ScreenSize` to `mainTarget` dimensions during pane compositing.
- Added Iris `1.12.x` (`1.12.3+mc26.3`) compatibility alongside Iris `1.11.7+mc26.3` (dual `ShaderCreator.create` 18/20-arg and `CommonUniforms` `FrameUniforms`/`addDynamicUniforms` support; widened `IRIS_SUPPORTED` to `>=1.11.0 <1.13.0`). **MC 26.3 Pairing Note:** Sodium `0.9.3+mc26.3` requires Iris `> 1.12.0` — use **Iris `1.12.3+mc26.3`** (Iris `1.11.7` requires Sodium `0.9.2`).
- Live-tested stability & multi-loader fixes across Fabric, NeoForge, and Forge:
  - Fixed multi-portal same-dimension culling so simultaneously visible portals in the same dimension render reliably without clipping each other out.
  - Fixed Voxy + Iris mid-session shader toggle stability to prevent crashes when toggling or reloading shaderpacks in-game.
  - Fixed clean Sodium secondary-renderer `setLevel(null)` shutdown on world disconnect/quit to avoid renderer resource leaks.
  - Fixed distant & nested portal fallback panes with shaders enabled and fixed nested Nether portal chunk loading.
  - Fixed Forge and NeoForge startup and runtime issues, including `pack.mcmeta` resource loading, clientbound `PacketProcessor` FIFO ordering, and `allowTeleportingEntity` (`ForgeEventFactory.onTravelToDimension`) polarity.
- Fixed commands, attributes, datapacks, links, and config UI: fixed `/portal tp <entities> <dim> <dest>` ignoring `<dim>`, dedicated-server crash in `/portal debug report_player_status`, O(N²) spam in `/portal debug list_portals`, `reversible: true` registration in `CustomPortalGenManager`, `ClientDebugCommand` registration and `reportResourceConsumption` cast crash, `CommandStickItem` pre-1.21.2 attribute IDs (`minecraft:scale`, `minecraft:block_interaction_range`), wired `reducedPortalRendering` caps into `PortalViewRenderer`, hid dead `lagAttackProof`/`renderYourselfInPortal` GUI entries, and aligned Wiki (`https://labs.tigxr.com/wiki/immersive-portals/`) & Discord (`https://discord.gg/jbpVurfmjn`) links.

26.3.0-beta.1

- Ported Immersive Portals (with bundled DimLib `1.2.0+mc26.3`) to Minecraft 26.3 (Fabric Loader `0.20.1`, Fabric API `0.168.0+26.3`, Sodium `0.9.3`, Iris `1.11.7`, Cloth Config `26.3.161`, Mod Menu `21.0.2`).
- Migrated portal rendering, dynamic ring-buffer growth (`FrontendCommandEncoder` / `MappableRingBuffer`), Reverse-Z isometric view, and all 7 custom core GLSL shaders (`#include` + explicit `layout(location = ...)`) to MC 26.3's RenderPearl API (`com.mojang.renderpearl.*`, `CompiledRenderPipeline`, `BindGroupLayouts.PROJECTION` + `DYNAMIC_TRANSFORMS`, `GpuFormat.D32_FLOAT` `TextureTarget`s).
- Updated MC 26.3 renderer, chunk, entity, interaction, and worldgen hooks (`GameRenderer.renderLevel`/`render3dHud`/`extractCamera`, `LevelRenderer.render`/`addMainPass`, `LevelExtractor.getViewBlockingState`, `AbstractInterpolationHandler`, `ClientChunkCache.replaceWithPacketData`, `ServerboundUseItemOnPacket`/`ClientboundLevelChunkWithLightPacket` records, `ChunkGenerator.buildTerrain`, `BiomeSource.createResolver`, `PoseStack.rotate`, `ConfirmLinkScreen.confirmLinkNow`, `VertexConsumer.setUv3`).
- Updated Iris `1.11.7+26.3` shader clipping mixin (`MixinIrisShaderCreator`) and `IPCompatMixinPlugin` bytecode contract guards for `TransformPatcher.patchSodium`/`patchVanilla` `textureOverrides` and MC 26.3 `LevelRenderer.render`.

26.2.0-beta.1

- Restored Isometric View for Minecraft 26.2's Blaze3D Reverse-Z projection.
- Fixed missing item icons for Minecraft 26.2 item model definitions.
- Fixed vanilla multi-portal rendering crash by dynamically growing `MappableRingBuffer` when rotated 4+ times in a single frame.
- Fixed world-load freeze when multiple portals are visible (`Frustum.offsetToFullyIncludeCameraCube` dead-loop guard) and double-buffered `ImmPtlClientChunkMap` tracking sets.
- Pooled Iris portal pipelines per dimension to prevent shader recompilation stutters on portal crossings and added shader portal resolution scaling.
- Improved compatibility with Voxy, Euphoria Patcher, Litematica, EntityCulling, Fancy World Animations, and Sound Physics Remastered.
- Embedded DimLib directly (no external MidnightLib dependency).
- Removed obsolete startup/chat warnings (NVIDIA driver #1486, many-mods warning, Iris join warning, Quilt warning) and the outdated first-launch popup.
- Hidden non-functional legacy config options (`compatibilityRenderMode`, `portalsChangeGravityByDefault`) and updated inaccurate config tooltips.
- Removed dead legacy OpenGL/framebuffer stubs (`src-disabled/`).

26.2.0-alpha.2 (merge of the Minecraft 26.3 fork, still targeting 26.2)

Merged the history of Kurokekkon/ImmersivePortalsMod (26.3 branch, built on CaseBacon/ImmersivePortalsMod) into this fork. The 26.2 portal renderer of this fork was kept; the following was taken from the 26.3 fork:
- Validation of portal teleport requests (mounted players), TeleportRequestCheck.
- Chunk loading: client performance level based on free memory instead of frame rate, spurious chunk loading failure fixes, chunk sync changes.
- Packet redirection and networking fixes, global portal storage fixes.
- Optional compatibility mixins for Simple Voice Chat and Polymer.
- Camera angle helper for rolled portal views.
- Client and server tests (skipped without an accepted EULA).
Credits: qouteall and the iPortalTeam (original mod), CaseBacon (26.3 port), Kurokekkon (26.3 stabilization). Apache-2.0.

26.2.0-alpha.1 (unofficial port to Minecraft 26.2, Fabric)

- Rewrote portal rendering for the 26.2 renderer (Blaze3D): every visible portal is rendered into an offscreen target by the destination dimension's own LevelRenderer, with an oblique clipping projection, and composited into the main view. Works with Sodium 0.9 and Iris 1.11 loaded.
- Each dimension has its own level, level renderer, level extractor and particle engine; remote dimensions keep ticking (entities, block entities, particles, ambient effects).
- Loading placeholder: generating nether portals show the portal texture and fade into the live view. No more loading text.
- Breaking the frame of a portal from either side (also through the portal) removes both ends.
- Optional nether portal overlay (config) is drawn again.
- The online mod info check is disabled by default (it targeted the original mod's 1.21 info).
