<img src="src/main/resources/assets/cubism/icon.png" width="128" alt="Cubism logo">

# Cubism Extended

Cubism Extended is based on **Cubism by Coolpick**, the Minecraft mod that makes the overworld a finite cube planet in space. [Original Cubism project and downloads](https://www.curseforge.com/minecraft/mc-mods/cubism).

Each of the six faces is a full Minecraft world. When you walk over an edge, gravity turns and you stand on the next face. Above the build height, you can float into space and see the whole planet. Overworld and Nether supported, End not yet supported.

[DESIGN.md](DESIGN.md) lists the features and the known limits.

## Requirements

- Minecraft 26.3
- Fabric Loader 0.20.1 or later
- Fabric API
- Java 25

To play, select the **Cubism** world type when you create a world. The mod must be on the server and on each client.

## Install Cubism Extended

1. Download [Coolpick's Cubism 0.2.0 for Minecraft 26.3](https://www.curseforge.com/minecraft/mc-mods/cubism/files/9975033). Keep the original JAR in your downloads folder.
2. Extract the Cubism Extended build. It includes the Extended JAR, a patch and the patch installer.
3. With Minecraft closed, remove any existing Cubism or Cubism Extended JARs from the instance's `mods` folder. From the extracted build directory, run the installer with Python 3.11 or later.

   ```sh
   python3 cubism_patch.py apply "/path/to/cubism-0.2.0.jar" "/path/to/instance/mods"
   ```

4. Copy the Extended JAR into the same `mods` folder. Install the same pair on the server and each client for multiplayer.

The installer verifies the original download and creates a compatible Cubism JAR locally. Keep the original download outside the `mods` folder for future updates. Fabric loads the generated Cubism JAR as Extended's required dependency.

## Mod support

| Mod | Support | Notes |
|---|---|---|
| C2ME | 🟢 | |
| Continuity | 🟢 | Connected textures connect across the edges of the cube. |
| Distant Horizons | 🔴 | Not supported. Use Voxy. |
| Do a Barrel Roll | 🟢 | |
| Entity Culling | 🟡 | Entity Culling does not cull the entities of other faces. |
| Iris | 🟢 | Shader packs load. Only Complementary Unbound r5.9.3 follows the shape of the cube. |
| Lithium | 🟢 | Turns off a few options for collisions, hoppers and redstone. |
| More Culling | 🟡 | |
| Sodium | 🟢 | |
| Voxy | 🟢 | |
| Voxygen | 🟢 | |
| Xaero's Minimap and Xaero's World Map | 🟡 | The maps show the six faces side by side, not as a cube. Waypoint markers and teleports work across faces. |

If you find a problem with another mod, open an issue. See [CONTRIBUTING.md](CONTRIBUTING.md).

## Client options

The client options are in `config/cubism-client.properties`. The game writes this file at the first start.

| Key | Default | Effect |
|---|---|---|
| `debugCommands` | `false` | Adds the `/cubelight` and `/cubevoxy` commands. For debugging. |
| `edgeCameraTilt` | `true` | The camera turns with gravity over an edge. When false, the camera turns only over the last 2 blocks before the seam. You can also set this in the Accessibility options. |
| `showStorageLine` | `false` | F3 shows the storage position and the chunks that are missing near you. For debugging. |
| `traceLoads` | `false` | Each world load writes a timeline to `logs/cubism-load-<time>.log`. For debugging. |
| `traceLook` | `false` | The look and the face of the player go to `logs/cubism-look.log`. For debugging. |

To write the load timeline on a dedicated server, start the server with `-Dcubism.loadTrace=true`.

Use `/cubegravity` to toggle the in-game gravity panel. The panel shows the home cube-to-radial transition, the pull from each body, their vector sum in shared coordinates, FPS and whether Voxy is loaded. Use `/cubegravity meshes` to toggle the coarse sky meshes for an FPS comparison. Normal terrain and Voxy are independent of that toggle. Use `/cubegravity atmosphere` to compare Cubism’s atmospheric lighting with the vanilla sky.

Use `/moonorbit speed` to check the Moon’s orbit speed. Operators can set a multiplier from 0 to 16 with `/moonorbit speed <multiplier>`. Use 0 to pause, 1 for the default 40-minute orbit at 20 TPS, or 2 for twice the speed. Speed changes preserve the current orbital position and are saved with the world.

Earth and the Moon move around a luminous cube Sun. Earth’s year lasts 2,400,000 game ticks. The world clock still controls Earth’s local day. Solar gravity pulls toward the Sun and grows stronger on approach. Solar glare and the warm light around the camera increase near the Sun, and players within 96 blocks of the solar surface catch fire.

The Moon has six playable faces with persistent end-stone terrain and its own noise generator. Fly toward it to land. Cubism maps between the Moon’s block grid and shared space within the overworld. Cubic gravity takes over close to the surface.

Each body definition declares a stable block-storage range and its position in shared space. Add a definition with a separate storage range and the matching biome and noise settings to extend the system. The block addresses do not depend on the body’s distance from the overworld.

## Build

1. Install Java 25.
2. Clone this repository.
3. Run `./gradlew build`.

The development JARs are in `build/libs`. The GitHub Actions download ships the add-on and a patch that players apply to Coolpick's release.

To copy each build into the mods folder of a test instance, add this line to `~/.gradle/gradle.properties`:

```properties
cubism.deployDir=/path/to/instance/mods
```

## License

MIT. See [LICENSE](LICENSE).

## AI

This mod was heavily assisted by AI code. I extensively test every new feature by hand, and always respond to issues and feedback myself. All of the assets, currently just a few textures, were and will in the future always be human-made.
