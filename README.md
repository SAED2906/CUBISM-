<p align="center"><img src="src/main/resources/assets/cubism/icon.png" width="160" alt="Cubism logo"></p>

# Cubism Extended

Cubism Extended is based on **Cubism by Coolpick**, the Minecraft mod that makes the overworld a finite cube planet in space. [Original Cubism project and downloads](https://www.curseforge.com/minecraft/mc-mods/cubism).

Each of the six faces is a full Minecraft world. When you walk over an edge, gravity turns and you stand on the next face. Above the build height, you can float into space and see the whole planet.

See the original Cubism [wiki](https://github.com/CoolpickB/Cubism/wiki)!

## NeoForge 1.21.1 port status

The standalone JAR uses the Celestial Cubism version alone. The 0.5.1 release includes a procedural night sky.

This development branch starts from Celestial Cubism 0.4.0-alpha.12, which includes Coolpick's Cubism 0.4.0.
The standalone preview targets Minecraft 1.21.1, NeoForge 21.1.268 and Java 21. Build with
`./gradlew build`, place the JAR in `mods`, and select **Cubism** under **World Type** when creating
a world. The JAR bundles the base mod and expansion under one mod ID.
This preview backports selected Cubism 0.5.0 changes, including face-aligned terrain noise, surface-based polar
climates, fixed budding bedrock spots, per-cube edge rounding, and finer climate controls. New terrain can meet
older chunks unevenly.

Select **Customize** to preview the seed and set the cube size, climate, terrain layers and biome filters.
New worlds generate as you explore by default. **Cube Settings** offers optional pre-generation for supported sizes.

The preview renders mobs, block entities and particles across cube seams, positions sounds across those
seams, and uses a shared frame clock for the End's orbiting pillars and crystals. Cube terrain uses each face's
daylight in orbit and blends across the seams. Folded clouds follow each face's daylight as the camera rises
into orbit. The Accessibility menu includes the edge camera tilt option. Shader pack and LOD integrations
still need porting.
The features below describe the source release that this branch is porting.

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

Use `/cubegravity` to toggle the in-game gravity panel. The panel shows the home cube-to-radial transition, the pull from each body, the net pull on the player in local axes, FPS and whether Voxy is loaded. Use `/cubegravity meshes` to toggle the coarse sky meshes for an FPS comparison. Normal terrain and Voxy are independent of that toggle. Use `/cubegravity atmosphere` to compare Cubism’s atmospheric lighting with the vanilla sky.

Use `/moonorbit speed` to check the Moon’s orbit speed. Operators can set a multiplier from 0 to 16 with `/moonorbit speed <multiplier>`. Use 0 to pause, 1 for the default 40-minute orbit at 20 TPS, or 2 for twice the speed. Speed changes preserve the current orbital position and are saved with the world.

Earth and the Moon move around a luminous cube Sun. Earth’s year lasts 2,400,000 game ticks. The world clock still controls Earth’s local day. Solar gravity pulls toward the Sun and grows stronger on approach. Solar glare and the warm light around the camera increase near the Sun, and players within 96 blocks of the solar surface catch fire.

Mars has sand dunes, dark basalt plains, pale polar deserts, mesas, canyons, impact basins and underground caves.
Martian Sand takes its colour from a body-fixed map shared with the orbital view. Hematite veins occur in Martian
stone, basalt and sandstone. Smelt raw hematite for iron, or craft Martian Sand into sandstone.

Lethe is a large outer planet with warped forests, soul sand valleys, and a muted teal atmosphere.
Cinder orbits closer to the Sun. Blackstone and basalt ridges break up its lava seas, and crimson fungi grow
on the higher ground under a rust-orange atmosphere. Use `/planet tp lethe` or `/planet tp cinder` to visit them.

Brine is a frozen ocean planet. Its blue-ice pressure ridges surround winding cracks that expose a connected
ocean beneath the ice. Dive through the fractures to find kelp beds, basalt vents and pockets of air below the ice. Use `/planet tp brine` to land.

Hollow is an airless shell split by fissures, pits and openings into a shared central cavern. Buried Gravity Stone
veins pull inwards from outside and towards the nearby rock from inside. Drift is a small, cratered moon with its own
Gravity Stone deposits. Its tilted, eccentric orbit takes it from the inner system to beyond the outer planets.

Natural Gravity Stone drops inert Fractured Gravity Stone when mined with a pickaxe. Craft a Gravity Core in a
3×3 grid with diamonds in the four corners, a redstone block in the bottom middle, and fractured stone in the other
four slots. Surround the core with eight iron ingots to make a Stabilised Gravity Inducer. An inducer contributes to
Hollow and Drift's gravity and lets you walk on walls when your feet touch it on other Cubism worlds.

Terminus keeps its hot side facing the Sun. The far side has glaciers and tundra, then the terrain thaws into
plains and forests, dries into savanna, and breaks into exposed sulfur caves and lava-cut Nether Wastes.
Use `/planet tp hollow`, `/planet tp drift` or `/planet tp terminus` to visit.

Aureole is a flattened sandstone world in the outer system, with craters, rounded ridges and a thin amber atmosphere.
Its tilted dust rings are visible from orbit and from the surface. Use `/planet tp aureole` to visit. Custom planets
can add a `rings` object with `inner_radius` and `outer_radius` in planet radii, and optional `tilt_degrees` and RGB `color`.
The ring bands are visual and can be flown through.

The End is a distant, flattened End Stone planet with ridges, depressions and no atmosphere. Fly there or use a stronghold's End Portal.
The fountain marks the north pole. Ten solid obsidian spikes orbit the equator on two moving grids with no gravity
fields of their own. The orbit is 88 blocks from the centre, and riders travel with the pillars. Alternating spikes carry a north-facing or south-facing End Crystal on a bedrock cap. Two
crystals have iron-bar cages. The dragon flies across both hemispheres and returns to the fountain to perch.
Defeat the Ender Dragon to open the return portal and a gateway to the outer End.
The End is cloaked at a distance. Its dithered silhouette returns as a pilot approaches, with other planets visible
from inside the field.

With cheats or operator permissions, use `/planet tp mars`, `/planet tp moon`, `/planet tp end` or `/planet tp earth`
to land near the centre of a planet's top face. Use the datapack ID for a custom planet, for example
`/planet tp example:europa`. Tab completes installed destinations.

In open space, ordinary flight keeps its momentum. Use thrust in the opposite direction to brake. A handoff
between a planet and open space carries the player's velocity and view into the new frame.

The Moon has six playable faces of Lunar Stone and Moon Dust, with Lunar Basalt and ilmenite veins in the dark maria.
Explore beneath the dust to find lava tubes. Smelt raw ilmenite into titanium and craft Moon Dust into Lunar Bricks.
The Celestial Cubism creative tab collects the new materials and existing gravity blocks. Fresh chunks use the new
terrain generators. Use a fresh world to see the new terrain across both bodies. Fly toward the Moon to land. Cubism maps between the Moon’s block grid and shared space within the overworld. Cubic gravity takes over close to the surface.

In flight, each celestial body's pull contributes to one shared gravity field. Close to a regular planet, its pull
follows the rounded cube and gradually turns radial with altitude. Players carry momentum between bodies, and the
camera eases toward the net pull at up to 3.5 degrees per tick. Where pulls nearly cancel, the view holds its
orientation. Air drag eases away at altitude and deep in Hollow's central chamber, so crossing the chamber carries
your momentum toward the opposite wall.

Each body definition declares a stable block-storage range and its position in shared space. Add a definition with a separate storage range and the matching biome and noise settings to extend the system. The block addresses do not depend on the body’s distance from the overworld.

## Build the development branch

Run `./gradlew compileJava processResources` with a Java 21 JDK to check the port.
`processResources` checks the combined resource set and expands the NeoForge metadata.
`compileJava` currently fails on Minecraft API differences.

Surface gravity scales with body radius, from 0.25× to 2× normal Minecraft gravity.
A standard Earth with a radius of 192 blocks has 1× gravity. The Moon always has half the current
Earth's surface gravity. Custom planet definitions can still set an explicit `gravity` value.
Hollow and Drift keep their gravity-stone fields.

## Star gates

Build an upright 4-block-wide, 5-block-tall rectangle of titanium blocks, with a clear 2-by-3 opening.
Use an amethyst shard on the west or north bottom corner. Walk through the opening to travel and use the
matching gate to return. A linked star collapses after 22 minutes of active server simulation. During the final minute, the star swells and reddens, then collapses to a bright point. A flash and
layered explosion announce the shock front, which crosses the sky in the final five seconds. The impact destroys both frames and kills players still in the
expedition dimension. The home sky shows a flash and retains the most recent remnant.

The first expedition destinations are temperate, glacial and arid. Each generates from the save's seed.
A data pack can add a destination under `data/cubism/dimension/expedition/` with a new name. Set its
dimension type to `cubism:expedition`, choose noise settings for its terrain, and use a multi-noise biome
source to assign biomes by temperature and humidity. The corresponding biome tags govern which registered
structures can generate there. Keep the destination ID stable in an existing save. Each destination is
consumed once by a supernova. The default destinations use independent dimensions with one terrain surface each.

## License

MIT. See [LICENSE](LICENSE).

## AI

This mod was heavily assisted by AI code. I extensively test every new feature by hand, and always respond to issues and feedback myself. All of the assets, currently just a few textures, were and will in the future always be human-made.

## Planet Workshop

When creating a Cubism world, open **Customize → Planet Workshop**. Choose a built-in planet and edit
its name, seed, gravity, orbital period, atmosphere or rings. **Apply to world** adds the changes as a
world-local data pack, saves the current Cubism settings and returns to world creation. Use **Add planet** to create an overworld-style body or **Add moon** to create an airless body orbiting the selected planet.
The Orbit tab accepts a parent ID and either a radius in blocks or a multiple of Earth's orbit. **Orbit shape**
sets the starting angle, inclination, eccentricity and body rotation. **Color…** opens a hue wheel and brightness slider
for atmospheres and rings. **Ring appearance** sets inner and outer colors around the main ring color,
plus opacity and the amount that gaps are filled. On the Rings tab, **Mineable rocks** generates a thin, tilted ring of rock clusters in
normal chunks. The ring must fit the body's space storage. For example, start with a radius-64 body and set ring
radii to 2 and 3.2 and tilt to 8 degrees. Set the ring before world creation so all ring chunks generate consistently.
**System map** animates the current draft orbits and lets you inspect a planet or moon before applying the pack.
Mineable rings rotate with their planet, and natural rocks leave a lane around any overlapping moon orbit.
New bodies have editable sizes and reuse the atmosphere and ring controls. Shipped bodies retain their terrain types and sizes.
The Terrain tab sets temperature, humidity and land coverage from −100 to 100. Polar climate cools opposite corners,
and a comma-separated surface biome palette applies to all six faces while retaining water and cave zones.
**3D terrain** previews the surface biomes for the current settings and seed on a rotating cube.
Use **Use mixed terrain** on a Workshop moon to switch from its rocky terrain profile to configurable overworld terrain.
**Start on this body** sets the starting and shared respawn location on a noise-generated body. If the spawn search
finds only ocean, a wooden platform provides a dry start. Choose **Restore Earth spawn** to use Earth's spawn again.

## Custom planets

Add a datapack to the Cubism world's `datapacks` folder. Define each planet in
`data/<namespace>/cubism/planets/<name>.json` and restart the world. The file
above defines the planet ID `<namespace>:<name>`. Clients receive planet
definitions from the server. Install any mods that supply biomes, terrain
blocks or worldgen codecs on both sides when those mods require it.

Use `/planet` to list bodies with their gravity and your current distance to each centre. An operator
can use `/planet <id-or-number>` or `/planet tp <id-or-number>` to land on the selected body.

A planet definition accepts an optional `display_name` for the directory and a signed 64-bit `seed` for
its terrain, biome sampling and orbital preview. Definitions without a seed inherit the world's seed.
Choose seeds before generating a planet. Chunks already saved keep their terrain when the seed changes.

Each planet has six playable faces. The orbit moves the planet through space
while a fixed chunk range stores its terrain and builds. Use a unique
`storage_slot` from 0 through 31. A save reserves each planet's ID, slot and
radius to keep its terrain address stable. Orbit and sky settings can change
after a restart. Move players off a planet before removing its definition.

To adjust an existing planet's orbital radius, add a file such as
`data/cubism/cubism/orbit_scales/mars.json` to your datapack and restart the world. Put a single number in
the file. For example, `0.9` gives Mars 90% of its original orbital radius **from the Sun**. A scale from
`0.25` to `4` is accepted within the orbit format's radius limits. For a Sun-orbiting planet, reducing
the scale brings the planet closer to the Sun and only brings the orbit closer to Earth if that moves the
orbit toward Earth's own radius. Check that the orbits and arrival regions still have room for the bodies.
The built-in Earth and Moon retain their usual orbits. Planet storage and world generation are independent
of this setting.

This example defines a Sun-orbiting planet with ordinary Minecraft noise
terrain and one biome:

```json
{
  "storage_slot": 1,
  "radius": 96,
  "orbit": {
    "parent": "minecraft:sun",
    "radius": 12000,
    "period_ticks": 3600000,
    "phase_degrees": 45,
    "inclination_degrees": 8,
    "rotation_ticks": 24000
  },
  "noise_settings": "minecraft:overworld",
  "biome_source": {"type": "minecraft:fixed", "biome": "minecraft:badlands"},
  "atmosphere": {"color": 16767887, "density": 0.55, "height": 96, "clouds": false}
}
```

- Set `orbit.parent` to `minecraft:sun`, `minecraft:overworld` for Earth,
  or another planet ID. Specify an absolute orbital `radius` in blocks or
  `earth_orbit_scale` relative to Earth's orbital radius. Omit
  `rotation_ticks` for tidal locking. Keep orbits far enough apart that
  the bodies and their arrival regions have room to move.
- Set `polar_scale` below 1.0 to bring a planet’s poles closer together. Authored terrain follows the flattened profile.
- Set `biome_source` to a Minecraft or mod-provided biome source. A
  `minecraft:fixed` source accepts modded biome IDs. Multi-biome sources
  accept their normal codec fields. The `noise_settings` registry ID
  controls the noise generator, including custom density and surface rules.
  Embedded planets skip Minecraft structure starts and references.
- Omit `atmosphere` for vacuum. The atmosphere values set its RGB tint,
  visual density, height in blocks and cloud rendering.
- Add a `terrain` object for terrain built from three block layers. Specify `surface`,
  `subsurface` and `foundation` block IDs. An optional `craters` array
  uses `face`, face-local `x` and `z`, `radius`, `depth` and optional
  `rim` height. Face indices are 0 up, 1 east, 2 down, 3 west, 4 south
  and 5 north. Keep each crater and its rim within the face's flat area.
  An optional `noise` object adds continuous relief across faces. Its
  `amplitude` and `wavelength` are in blocks. Set `north_pole_clearance`
  to keep noise away from the north pole.
- Optional `gravity` and `gravity_range` fields set the planet's
  gravitational pull in flight and its range in blocks.
