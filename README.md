# Immersive Portals Continued

> Immersive Portals Continued supports Minecraft Java 26.1 through 26.4.1 on Fabric and NeoForge. Forge builds cover 26.1 through 26.3 and 26.4.1.

See through portals, walk across dimensions without a loading screen, and build non-Euclidean spaces.

![See-through Nether portal in Minecraft with shaders](docs/images/immersive-portals-showcase.jpg)

## Links

- **Download on CurseForge:** https://www.curseforge.com/minecraft/mc-mods/ipc
- **Download on Modrinth:** https://modrinth.com/mod/ipc
- **Wiki:** https://labs.tigxr.com/wiki/immersive-portals/
- **Discord (Support, Releases & Bug Reports):** https://discord.gg/jbpVurfmjn
- **Patreon:** https://www.patreon.com/c/TIGXRLabs

> Additional Minecraft versions and mod loaders will be supported if there is enough demand.

## Extensive, Up-to-Date Wiki & Addon Ecosystem

- **Vast, Updated Wiki:** Check the [Immersive Portals Continued Wiki](https://labs.tigxr.com/wiki/immersive-portals/) for comprehensive, up-to-date documentation covering every feature in this release — multi-loader setup, MC 26.4 Vulkan & Sodium/Iris shader pairing, Vivecraft VR, Portal Wand, Dimension Stack, World Wrapping, custom portal datapacks, `/portal` commands, and every config option.
- **Make Addons & Port Classic Addons:** We actively welcome community developers to build new addons or port classic Immersive Portals addons (such as scale, gravity, and gameplay extensions) to Minecraft `26.1`–`26.4.1`! Join the [Discord](https://discord.gg/jbpVurfmjn) or open a PR/issue here to get involved.

## What's new in the 26.x releases

- **Minecraft 26.4 ("Deep Freeze") Support:** Live-tested Fabric and NeoForge (`26.4.0.0-beta+`) builds verified on Minecraft 26.4's Vulkan renderer, updated for MC 26.4's `BuiltInClientRegistries.ENTITY_RENDERER`, `PermissionProviderCheck` & `SerializableArgument` command APIs, and `ChunkMap.sendEntityChanges()` entity sync pipeline.
- **Minecraft 26.4.1** brings Forge support back alongside Fabric and NeoForge. Choose the build for your exact game version and loader. Minecraft 26.4 has Fabric and NeoForge builds only.
- **Portal Wand and travel** restore the snap grid and placement guides, keep the camera aligned through scaled portals and reduce flashes of missing terrain on 26.4 and 26.4.1.
- **Dedicated servers** can start without loading the client rendering code that caused [issue #4](https://github.com/TIGXR/ImmersivePortals-/issues/4).
- **Blaze3D & RenderPearl Portal Renderer:** Rebuilt for Minecraft 26.1/26.2's Blaze3D pipeline and updated for Minecraft 26.3/26.4's RenderPearl API (OpenGL & Vulkan), with Reverse-Z (`26.2`–`26.4`) and Standard-Z (`26.1`) oblique near-plane clipping, dynamic ring-buffer growth, VR/Vivecraft stereo camera fixes, and nested portal/mirror rendering.
- **Modern Shader & Mod Compatibility:** First-class compatibility with **Sodium 0.9.x** (`0.9.4+mc26.4` verified on Fabric & NeoForge), **Iris 1.11.x & 1.12.x** (`1.12.3+mc26.4` verified on Fabric; NeoForge Iris 26.4 pending upstream), **Mod Menu** (`22.0.0-beta.2` on Fabric 26.4), **Vivecraft**, **Voxy**, **Euphoria Patcher**, **EntityCulling**, **Litematica**, **Fancy World Animations**, and **Sound Physics Remastered**.
- **Configuration** uses `config/immersive_portals.json`. All builds include DimLib. Fabric and NeoForge bundle Cloth Config, and Forge has a built-in configuration screen.
- **All Core Features Intact:** See-through Nether & End portals, mirrors, seamless teleportation, cross-portal sounds, cross-portal block/entity interaction, Portal Wand, Dimension Stack, World Wrapping, Isometric View, and custom `/portal` commands.

## Requirements & Compatibility

- **Minecraft** supports `26.4.1`, `26.4`, `26.3`, `26.2`, and `26.1` through `26.1.2`.
- **Mod Loader:**
  - **Fabric** uses Loader `0.20.1` or later plus Fabric API for your Minecraft version (`0.170.0+26.4.1` on 26.4.1).
  - **NeoForge** builds use `26.4.1.1-beta` on Minecraft 26.4.1 and `26.4.0.6-beta` on 26.4. Use a matching loader for older versions.
  - **MinecraftForge** builds use `26.4.1-68.0.0` on 26.4.1. Earlier builds cover 26.1 through 26.3.
- **Java:** 25+
- **Memory:** 4 GB+ RAM recommended
- **Bundled dependencies** include DimLib `1.2.0` on every loader and Cloth Config on Fabric and NeoForge (`26.4.173` on 26.4.1).
- **MC 26.4 Sodium & Iris:** Tested on Vulkan with **Sodium `0.9.4+mc26.4`** (Fabric & NeoForge) and **Iris `1.12.3+mc26.4`** (Fabric). NeoForge Iris `26.4` is pending upstream release.
- **MC 26.3 Sodium + Iris Pairing Note:** On Minecraft **26.3**, **Sodium `0.9.3+mc26.3` requires Iris `> 1.12.0`** — use **Iris `1.12.3+mc26.3`** (Iris `1.11.7` requires Sodium `0.9.2`).

## Building from Source

```bash
# Build and test all active loaders on the checked-out branch
./gradlew clean test build

# Build a specific loader only
./gradlew :fabric:build
./gradlew :neoforge:build
./gradlew :forge:build   # port-26.1 / port-26.2 / port-26.3 / port-26.4.1
```

The packaged mod JARs are output to:
- `fabric/build/libs/`
- `neoforge/build/libs/`
- `forge/build/libs/` (on `port-26.1` through `port-26.3` and `port-26.4.1`)

> ### ❤️ Thank You to the Original Creator
>
> **[Immersive Portals](https://modrinth.com/mod/immersiveportals)** by **[qouteall](https://modrinth.com/user/qouteall)** is easily one of the most groundbreaking Minecraft mods ever created.  
> Huge thank you to **qouteall** and the **iPortalTeam** for open-sourcing this incredible project under Apache-2.0 and making continued ports like this possible. 🙏

## Credits & License

Licensed under the **Apache License 2.0** (see [LICENSE](LICENSE)).  
Original mod by **qouteall** & **iPortalTeam**, prior 26.x porting by **Dynamotivation**, **CaseBacon**, and **Kurokekkon**, maintained by **TIGXR Labs**.
