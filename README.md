# Immersive Portals Continued

> **The most up-to-date, actively maintained fork of Immersive Portals**, updated and stabilized for modern Minecraft (**26.1**, **26.2**, **26.3** & **26.4**) with **Fabric**, **NeoForge**, and **MinecraftForge** (`26.1`–`26.3`), Blaze3D/RenderPearl (OpenGL & Vulkan), Sodium, and Iris support.

See through portals, walk across dimensions with zero loading screens, and build non-Euclidean spaces — with full support for modern Fabric & NeoForge (`26.1`–`26.4`) and Forge (`26.1`–`26.3`), plus Sodium and Iris shaders.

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
- **Make Addons & Port Classic Addons:** We actively welcome community developers to build new addons or port classic Immersive Portals addons (such as scale, gravity, and gameplay extensions) to Minecraft `26.1`–`26.4`! Join the [Discord](https://discord.gg/jbpVurfmjn) or open a PR/issue here to get involved.

## What's New in 26.1, 26.2, 26.3 & 26.4

- **Minecraft 26.4 ("Deep Freeze") Support:** Live-tested Fabric and NeoForge (`26.4.0.0-beta+`) builds verified on Minecraft 26.4's Vulkan renderer, updated for MC 26.4's `BuiltInClientRegistries.ENTITY_RENDERER`, `PermissionProviderCheck` & `SerializableArgument` command APIs, and `ChunkMap.sendEntityChanges()` entity sync pipeline.
- **Multi-Loader (Fabric, NeoForge & Forge):** Native **Fabric** and **NeoForge** across **Minecraft 26.4, 26.3, 26.2, and 26.1 / 26.1.1 / 26.1.2**, plus **MinecraftForge** across **26.3, 26.2, and 26.1–26.1.2** (`common/`, `fabric/`, `neoforge/`, `forge/`, and multi-loader `dimlib`). Forge 26.4 will be added once upstream Forge releases for 26.4.
- **Blaze3D & RenderPearl Portal Renderer:** Rebuilt for Minecraft 26.1/26.2's Blaze3D pipeline and updated for Minecraft 26.3/26.4's RenderPearl API (OpenGL & Vulkan), with Reverse-Z (`26.2`–`26.4`) and Standard-Z (`26.1`) oblique near-plane clipping, dynamic ring-buffer growth, VR/Vivecraft stereo camera fixes, and nested portal/mirror rendering.
- **Modern Shader & Mod Compatibility:** First-class compatibility with **Sodium 0.9.x** (`0.9.4+mc26.4` verified on Fabric & NeoForge), **Iris 1.11.x & 1.12.x** (`1.12.3+mc26.4` verified on Fabric; NeoForge Iris 26.4 pending upstream), **Mod Menu** (`22.0.0-beta.2` on Fabric 26.4), **Vivecraft**, **Voxy**, **Euphoria Patcher**, **EntityCulling**, **Litematica**, **Fancy World Animations**, and **Sound Physics Remastered**.
- **Bundled DimLib 1.2.0 & Built-In Config UI:** Ships with **DimLib 1.2.0** bundled via Jar-in-Jar on every loader (no external MidnightLib dependency). **Cloth Config** is bundled on Fabric & NeoForge `26.1`–`26.3`, while **MC `26.4` (Fabric & NeoForge)** (while Cloth Config 26.4 is pending upstream) and **Forge (`26.1`–`26.3`)** use a lightweight built-in vanilla Minecraft config screen backed by the exact same `config/immersive_portals.json` file.
- **All Core Features Intact:** See-through Nether & End portals, mirrors, seamless teleportation, cross-portal sounds, cross-portal block/entity interaction, Portal Wand, Dimension Stack, World Wrapping, Isometric View, and custom `/portal` commands.

## Requirements & Compatibility

- **Minecraft:** `26.4`, `26.3`, `26.2`, and `26.1` / `26.1.1` / `26.1.2`
- **Mod Loader:**
  - **Fabric:** Fabric Loader (`>= 0.20.1`) + Fabric API (`0.169.2+26.4` on 26.4) for `26.1`–`26.4`
  - **NeoForge:** NeoForge `26.4.0.0-beta+` (`26.4`) and NeoForge `26.1` / `26.2` / `26.3`
  - **MinecraftForge:** Forge `26.1`–`26.1.2` / `26.2` / `26.3` *(Forge 26.4 pending upstream release)*
- **Java:** 25+
- **Memory:** 4 GB+ RAM recommended
- **Dependencies:** **DimLib 1.2.0** is bundled on all loaders (no MidnightLib required). **Cloth Config** is bundled on Fabric & NeoForge `26.1`–`26.3`; MC `26.4` (Fabric & NeoForge) and Forge (`26.1`–`26.3`) use the built-in vanilla config screen with zero extra config dependencies.
- **MC 26.4 Sodium & Iris:** Tested on Vulkan with **Sodium `0.9.4+mc26.4`** (Fabric & NeoForge) and **Iris `1.12.3+mc26.4`** (Fabric). NeoForge Iris `26.4` is pending upstream release.
- **MC 26.3 Sodium + Iris Pairing Note:** On Minecraft **26.3**, **Sodium `0.9.3+mc26.3` requires Iris `> 1.12.0`** — use **Iris `1.12.3+mc26.3`** (Iris `1.11.7` requires Sodium `0.9.2`).

## Building from Source

```bash
# Build and test all active loaders on the checked-out branch
./gradlew clean test build

# Build a specific loader only
./gradlew :fabric:build
./gradlew :neoforge:build
./gradlew :forge:build   # on port-26.1 / port-26.2 / port-26.3
```

The packaged mod JARs are output to:
- `fabric/build/libs/`
- `neoforge/build/libs/`
- `forge/build/libs/` *(on `port-26.1`–`port-26.3`)*

> ### ❤️ Thank You to the Original Creator
>
> **[Immersive Portals](https://modrinth.com/mod/immersiveportals)** by **[qouteall](https://modrinth.com/user/qouteall)** is easily one of the most groundbreaking Minecraft mods ever created.  
> Huge thank you to **qouteall** and the **iPortalTeam** for open-sourcing this incredible project under Apache-2.0 and making continued ports like this possible. 🙏

## Credits & License

Licensed under the **Apache License 2.0** (see [LICENSE](LICENSE)).  
Original mod by **qouteall** & **iPortalTeam**, prior 26.x porting by **Dynamotivation**, **CaseBacon**, and **Kurokekkon**, maintained by **TIGXR Labs**.
