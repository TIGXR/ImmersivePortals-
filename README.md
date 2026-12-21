# Immersive Portals Continued

See through portals, walk between dimensions without a loading screen, and build spaces that connect in unexpected ways.

**Latest beta · Minecraft 26.4.1 · IPC 26.4.1-beta.1**

Available for Fabric, NeoForge and Forge. Use the JAR that matches both your Minecraft version and your mod loader.

[CurseForge](https://www.curseforge.com/minecraft/mc-mods/ipc/files/all) · [Modrinth](https://modrinth.com/mod/ipc/versions) · [GitHub releases](https://github.com/TIGXR/ImmersivePortals-/releases) · [Wiki](https://labs.tigxr.com/wiki/immersive-portals/) · [Discord](https://discord.gg/jbpVurfmjn) · [Patreon](https://www.patreon.com/c/TIGXRLabs)

![See-through Nether portal in Minecraft with shaders](docs/images/immersive-portals-showcase.jpg)

## Choose a build

| Minecraft Java | IPC beta | Loaders | Source branch |
| --- | --- | --- | --- |
| 26.4.1 | `26.4.1-beta.1` | Fabric, NeoForge, Forge | [port-26.4.1](https://github.com/TIGXR/ImmersivePortals-/tree/port-26.4.1) |
| 26.4 | `26.4.0-beta.5` | Fabric, NeoForge | [port-26.4](https://github.com/TIGXR/ImmersivePortals-/tree/port-26.4) |
| 26.3 | `26.3.0-beta.4` | Fabric, NeoForge, Forge | [port-26.3](https://github.com/TIGXR/ImmersivePortals-/tree/port-26.3) |
| 26.2 | `26.2.0-beta.4` | Fabric, NeoForge, Forge | [port-26.2](https://github.com/TIGXR/ImmersivePortals-/tree/port-26.2) |
| 26.1, 26.1.1, 26.1.2 | `26.1.0-beta.3` | Fabric, NeoForge, Forge | [port-26.1](https://github.com/TIGXR/ImmersivePortals-/tree/port-26.1) |

The three 26.1 releases share one JAR per loader. Minecraft 26.4 and 26.4.1 have separate builds. Forge support returns in 26.4.1.

## Install or update

1. Use Java 25 and a mod loader for your version of Minecraft. We recommend at least 4 GB of RAM for the game.
2. Download the matching IPC JAR. On Fabric, also install [Fabric API](https://modrinth.com/mod/fabric-api) for the same Minecraft version.
3. Place the JAR in `mods/` and remove the previous IPC JAR. For multiplayer, install matching builds on the client and the dedicated server.

All builds include DimLib. Fabric and NeoForge bundle Cloth Config. Forge uses a built-in config screen. Settings are stored in `config/immersive_portals.json`.

### Minecraft 26.4.1 build versions

| Loader | Versions used for the build |
| --- | --- |
| Fabric | Fabric Loader `0.20.1` and Fabric API `0.170.0+26.4.1` |
| NeoForge | `26.4.1.1-beta` |
| Forge | `26.4.1-68.0.0` |

## What changed

- The [Portal Wand](https://labs.tigxr.com/wiki/immersive-portals/portal-wand-and-customization/) shows the snap grid, corner markers and placement guides again. [Issue #3](https://github.com/TIGXR/ImmersivePortals-/issues/3)
- Dedicated servers can start without loading client rendering classes. [Issue #4](https://github.com/TIGXR/ImmersivePortals-/issues/4)
- When you cross a scaled portal in either direction, the camera follows your eye height.
- On 26.4 and 26.4.1, the renderer prepares terrain near the exit to reduce brief flashes of sky when crossing.
- The 26.4.1 port updates shader integration for Iris 1.12.5.

## Building with portals

Create see-through Nether and End portals, mirrors and custom portals. Interact with blocks and entities on the other side, hear sounds through portals, or use Dimension Stack and World Wrapping to connect entire worlds.

The [wiki](https://labs.tigxr.com/wiki/immersive-portals/) covers the Portal Wand, isometric views, custom datapacks and `/portal` commands. See the [compatibility guide](https://labs.tigxr.com/wiki/immersive-portals/mod-and-shader-compatibility/) for Sodium, Iris, Vivecraft and other mods. For example, on Minecraft 26.3, Sodium `0.9.3+mc26.3` pairs with Iris `1.12.3+mc26.3`. Iris `1.11.7` needs Sodium `0.9.2`.

## Build from source

Use JDK 25. Select the source branch from the table before building. For Minecraft 26.4.1, start in a clone of this repository and run the following commands.

```bash
git switch port-26.4.1
./gradlew :fabric:build :neoforge:build :forge:build
```

On Windows, use `.\gradlew.bat` in PowerShell. To build just one loader, run its task on its own. For example, `./gradlew :fabric:build`. On Minecraft 26.4, omit `:forge:build`.

Each loader writes its mod JAR to `build/libs/` inside the loader directory. For example, a Fabric build goes to `fabric/build/libs/`.

We welcome addons and ports of classic extensions. Join the [Discord](https://discord.gg/jbpVurfmjn) or [open an issue](https://github.com/TIGXR/ImmersivePortals-/issues) to discuss compatibility.

## Credits and license

Thank you to [qouteall](https://modrinth.com/user/qouteall) and the **iPortalTeam** for creating and open-sourcing [Immersive Portals](https://modrinth.com/mod/immersiveportals) and DimLib.

**Dynamotivation**, **CaseBacon** and **Kurokekkon** contributed earlier 26.x porting work. **TIGXR Labs** maintains Immersive Portals Continued.

Licensed under the [Apache License 2.0](LICENSE).
