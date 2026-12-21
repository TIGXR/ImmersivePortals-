# Immersive Portals Continued

See through portals, walk between dimensions without a loading screen, and build non-Euclidean spaces.

This branch targets **Minecraft Java 26.4.1**. Fabric is the primary platform. You can also build for NeoForge and MinecraftForge.

![See-through Nether portal in Minecraft with shaders](docs/images/immersive-portals-showcase.jpg)

## Links

- **Download on CurseForge:** https://www.curseforge.com/minecraft/mc-mods/ipc
- **Download on Modrinth:** https://modrinth.com/mod/ipc
- **Wiki:** https://labs.tigxr.com/wiki/immersive-portals/
- **Discord (Support, Releases & Bug Reports):** https://discord.gg/jbpVurfmjn
- **Patreon:** https://www.patreon.com/c/TIGXRLabs

> Additional Minecraft versions and mod loaders will be supported if there is enough demand.

## Extensive, Up-to-Date Wiki & Addon Ecosystem

- The [Immersive Portals Continued Wiki](https://labs.tigxr.com/wiki/immersive-portals/) covers setup, shaders, Vivecraft VR, the Portal Wand, Dimension Stack, World Wrapping, custom portal datapacks and `/portal` commands.
- **Make Addons & Port Classic Addons:** We actively welcome community developers to build new addons or port classic Immersive Portals addons (such as scale, gravity, and gameplay extensions) to Minecraft `26.1`–`26.4.1`! Join the [Discord](https://discord.gg/jbpVurfmjn) or open a PR/issue here to get involved.

## Minecraft 26.4.1

Use Java 25. Install the JAR that matches your loader on both the client and the server. Use the corresponding branch for earlier Minecraft versions.

| Loader | Build used for 26.4.1 | Configuration |
| --- | --- | --- |
| Fabric | Loader `0.20.1` and Fabric API `0.170.0+26.4.1` | Bundled Cloth Config, optional Mod Menu `22.0.0-rc.2` |
| NeoForge | `26.4.1.1-beta` | Bundled Cloth Config |
| MinecraftForge | `26.4.1-68.0.0` | Built-in config screen |

All three builds bundle DimLib `1.2.0+mc26.4.1` and use `config/immersive_portals.json`. Fabric and NeoForge include Cloth Config `26.4.173`.

For shaders on Fabric, use Sodium `0.9.4+mc26.4` and Iris `1.12.5+mc26.4.1`. Portal rendering and teleportation were tested on Vulkan with shaders off and with BSL `10.1.3`.

## Building from Source

Start with Fabric. Disabling Forge during this step skips ForgeGradle's Minecraft setup.

```bash
./gradlew -Penable_forge=false :fabric:build :fabric:validateAccessWidener
```

Build the shared tests and the remaining loaders with the same JDK.

```bash
./gradlew :common:test :neoforge:build :forge:build
```

Each loader writes its mod JAR to its own `build/libs/` directory. Select the file ending in `-fabric.jar`, `-neoforge.jar`, or `-forge.jar`.

> ### ❤️ Thank You to the Original Creator
>
> **[Immersive Portals](https://modrinth.com/mod/immersiveportals)** by **[qouteall](https://modrinth.com/user/qouteall)** is easily one of the most groundbreaking Minecraft mods ever created.  
> Huge thank you to **qouteall** and the **iPortalTeam** for open-sourcing this incredible project under Apache-2.0 and making continued ports like this possible. 🙏

## Credits & License

Licensed under the **Apache License 2.0** (see [LICENSE](LICENSE)).  
Original mod by **qouteall** & **iPortalTeam**, prior 26.x porting by **Dynamotivation**, **CaseBacon**, and **Kurokekkon**, maintained by **TIGXR Labs**.
