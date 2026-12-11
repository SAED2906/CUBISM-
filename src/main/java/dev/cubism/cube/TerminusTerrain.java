package dev.cubism.cube;

import java.util.EnumSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/** One warped climate field drives the biome bands, relief, fluids and orbital colors of Terminus. */
public final class TerminusTerrain {
	public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("cubism", "terminus");
	private static final int MAX_HEIGHT = 38;
	private static final int WATER_LEVEL = 0;
	private static final int LAVA_LEVEL = -5;

	private static final DeferredRegister.Blocks MATERIALS = DeferredRegister.createBlocks("cubism");
	private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("cubism");
	private static final net.neoforged.neoforge.registries.DeferredBlock<Block> SULFUR = MATERIALS.registerSimpleBlock("sulfur",
		net.minecraft.world.level.block.state.BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_YELLOW).strength(1.5F, 6.0F));
	private static final net.neoforged.neoforge.registries.DeferredBlock<Block> POTENT_SULFUR = MATERIALS.registerSimpleBlock("potent_sulfur",
		net.minecraft.world.level.block.state.BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_YELLOW).strength(1.5F, 6.0F));
	private static final net.neoforged.neoforge.registries.DeferredBlock<Block> CINNABAR = MATERIALS.registerSimpleBlock("cinnabar",
		net.minecraft.world.level.block.state.BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_RED).strength(1.5F, 6.0F));

	public static void register(IEventBus bus) {
		ITEMS.registerSimpleBlockItem(SULFUR);
		ITEMS.registerSimpleBlockItem(POTENT_SULFUR);
		ITEMS.registerSimpleBlockItem(CINNABAR);
		ITEMS.register(bus);
		MATERIALS.register(bus);
	}

	private TerminusTerrain() {}

	public static boolean isTerminus(SeamLayout layout) {
		return layout != null && ID.equals(layout.gridId());
	}

	public enum Zone {
		ICE(Biomes.FROZEN_PEAKS, 0xAFD6E8),
		TUNDRA(Biomes.SNOWY_PLAINS, 0xCBD6C8),
		PLAINS(Biomes.PLAINS, 0x719453),
		FOREST(Biomes.FOREST, 0x537D49),
		SAVANNA(Biomes.SAVANNA, 0xAF9B56),
		SULFUR(ResourceKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath("cubism", "sulfur_caves")), 0xBD9D49),
		WASTES(Biomes.NETHER_WASTES, 0x773B36);

		public final ResourceKey<Biome> biome;
		final int color;
		Zone(ResourceKey<Biome> biome, int color) { this.biome = biome; this.color = color; }
	}

	public static Zone zoneAt(int radius, double x, double y, double z, long seed) {
		return zone(heat(radius, x, noise(seed, x, y, z, 73), noise(seed + 1, x, y, z, 22)),
			noise(seed + 2, x, y, z, 43));
	}

	private static double heat(int radius, double x, double warp, double detail) {
		// The negative X face faces the Sun. Two noise scales break up the climate boundaries.
		return Math.clamp(0.5 - 0.50 * x / radius + 0.13 * warp + 0.037 * detail, 0, 1);
	}

	private static Zone zone(double heat, double moisture) {
		if (heat < 0.18) return Zone.ICE;
		if (heat < 0.34) return Zone.TUNDRA;
		if (heat < 0.57) return moisture > -0.04 ? Zone.FOREST : Zone.PLAINS;
		if (heat < 0.69) return Zone.SAVANNA;
		return heat < 0.85 ? Zone.SULFUR : Zone.WASTES;
	}

	public static Surface sample(int radius, double x, double y, double z, long seed) {
		double warp = noise(seed, x, y, z, 73);
		double detail = noise(seed + 1, x, y, z, 22);
		double heat = heat(radius, x, warp, detail);
		double moisture = noise(seed + 2, x, y, z, 43);
		double broad = noise(seed + 3, x, y, z, 55);
		double hills = noise(seed + 4, x, y, z, 21);
		double fine = noise(seed + 5, x, y, z, 8);
		double divide = Math.abs(noise(seed + 6, x, y, z, 48) + 0.15 * detail);
		double glacier = 1 - smooth((heat - 0.08) / 0.27);
		double arid = smooth((heat - 0.52) / 0.25);
		double sulfur = smooth((heat - 0.63) / 0.12) * (1 - smooth((heat - 0.80) / 0.15));
		double furnace = smooth((heat - 0.80) / 0.15);
		double gorge = (1 - smooth(divide / 0.44)) * sulfur;
		double river = (1 - smooth(divide / 0.18)) * (1 - arid);
		int height = (int)Math.round(7 + 10 * broad + (4 + 5 * arid) * hills + 2.5 * fine
			+ glacier * (6 + 20 * (1 - Math.abs(hills))) - (10 + 11 * glacier) * river
			- 33 * gorge + furnace * (4 + 17 * broad + 9 * hills));
		Zone zone = zone(heat, moisture);
		double bed = heat + detail * 0.039 + fine * 0.025;
		int liquid = heat < 0.59 && height < WATER_LEVEL ? WATER_LEVEL
			: heat > 0.86 && height < LAVA_LEVEL ? LAVA_LEVEL : Integer.MIN_VALUE;
		return new Surface(zone, height, liquid, bed, moisture, fine, gorge, divide);
	}

	public record Surface(Zone zone, int height, int liquid, double heat, double moisture, double rock, double gorge, double divide) {
		public int mapHeight() { return Math.max(height, liquid); }

		public int color() {
			if (liquid == LAVA_LEVEL) return 0xDF702F;
			if (liquid == WATER_LEVEL) return heat < 0.30 ? 0x88B8CF : 0x376B79;
			int temperate = zone == Zone.FOREST ? Zone.FOREST.color : Zone.PLAINS.color;
			if (heat < 0.26) return blend(Zone.ICE.color, Zone.TUNDRA.color, smooth((heat - 0.11) / 0.15));
			if (heat < 0.46) return blend(Zone.TUNDRA.color, temperate, smooth((heat - 0.28) / 0.18));
			if (heat < 0.64) return blend(temperate, Zone.SAVANNA.color, smooth((heat - 0.49) / 0.16));
			if (heat < 0.78) return blend(Zone.SAVANNA.color, Zone.SULFUR.color, smooth((heat - 0.63) / 0.15));
			return blend(Zone.SULFUR.color, Zone.WASTES.color, smooth((heat - 0.78) / 0.16));
		}

		BlockState block(double h, double caveNoise) {
			double depth = height - h;
			if (depth < 0) {
				if (h > liquid) return Blocks.AIR.defaultBlockState();
				if (liquid == LAVA_LEVEL) return Blocks.LAVA.defaultBlockState();
				return (heat < 0.31 && liquid - h < 1 ? Blocks.ICE : Blocks.WATER).defaultBlockState();
			}

			// Sulfur gullies intersect galleries cut into the escarpment. The ridged field marks exposed entrances.
			if (heat > 0.64 && heat < 0.92 && gorge > 0.13 && depth < 35) {
				double ceiling = 4 + 13 * divide;
				double pocket = 1 - Math.abs(depth - ceiling - 4 * caveNoise) / 9;
				if (pocket + caveNoise * 0.6 > 0.57 && (depth > 3 || divide < 0.11)) {
					return Blocks.AIR.defaultBlockState();
				}
				if (caveNoise > 0.45 && depth > 4 && depth < 22) {
					return TerminusTerrain.POTENT_SULFUR.get().defaultBlockState();
				}
			}
			if (heat < 0.20 && depth < 16) {
				if (depth < 1 && rock > 0.10) return Blocks.SNOW_BLOCK.defaultBlockState();
				return (rock < -0.27 ? Blocks.BLUE_ICE : Blocks.PACKED_ICE).defaultBlockState();
			}
			if (heat > 0.83) {
				if (depth < 6 && rock > 0.22) return Blocks.BLACKSTONE.defaultBlockState();
				if (depth < 4 && rock < -0.18) return Blocks.BASALT.defaultBlockState();
				return (depth < 29 ? Blocks.NETHERRACK : Blocks.DEEPSLATE).defaultBlockState();
			}
			if (heat > 0.66 && (depth < 4 || gorge > 0.18 && depth < 34)) {
				if (rock < -0.28) return Blocks.CALCITE.defaultBlockState();
				if (rock > 0.48 && depth > 2) return TerminusTerrain.CINNABAR.get().defaultBlockState();
				return TerminusTerrain.SULFUR.get().defaultBlockState();
			}
			if (depth < 1) {
				if (liquid != Integer.MIN_VALUE) return Blocks.GRAVEL.defaultBlockState();
				if (heat < 0.31 && rock > -0.23) return Blocks.SNOW_BLOCK.defaultBlockState();
				if (heat > 0.60 && moisture < -0.15) return Blocks.COARSE_DIRT.defaultBlockState();
				return Blocks.GRASS_BLOCK.defaultBlockState();
			}
			if (depth < 5) return Blocks.DIRT.defaultBlockState();
			return (depth < 42 ? Blocks.STONE : Blocks.DEEPSLATE).defaultBlockState();
		}
	}

	private static int blend(int a, int b, double t) {
		int color = 0;
		for (int shift = 0; shift < 24; shift += 8) {
			color |= (int) Math.round(Mth.lerp(t, (a >> shift) & 255, (b >> shift) & 255)) << shift;
		}
		return color;
	}

	private static double noise(long seed, double x, double y, double z, double wavelength) {
		return PlanetTerrain.Relief.sample(seed, x / wavelength, y / wavelength, z / wavelength);
	}

	private static double smooth(double value) {
		double t = Math.clamp(value, 0, 1);
		return t * t * (3 - 2 * t);
	}

	public static void fill(ChunkAccess chunk, SeamLayout layout, long seed) {
		int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
		int face = layout.faceIndexAt(minX + 8), center = layout.centerY, radius = layout.radius;
		int round = layout.edgeRounding();
		int[] cube = new int[3];
		double[] projected = new double[3];
		for (int x = minX; x < minX + 16; x++) {
			for (int z = minZ; z < minZ + 16; z++) {
				if (!layout.inRegion(x, z) || Math.abs(x - layout.offsetX(face)) > radius + MAX_HEIGHT
					|| Math.abs(z) > radius + MAX_HEIGHT) continue;
				boolean flat = !layout.inRoundedEdgeBand(x, z);
				Surface surface = null;
				if (flat) {
					layout.toCube(face, x, layout.surfaceY, z, cube);
					surface = sample(radius, cube[0], cube[1] - center, cube[2], seed);
				}
				int floor = layout.wedgeFloor(face, x - layout.offsetX(face), z);
				for (int y = Math.max(floor, chunk.getMinBuildHeight()); y <= Math.min(layout.surfaceY + MAX_HEIGHT, chunk.getMaxBuildHeight() - 1); y++) {
					layout.toCube(face, x, y, z, cube);
					int cx = cube[0], cy = cube[1] - center, cz = cube[2];
					double height = CubePlanetMath.roundedCubeDistance(cx, cy, cz, radius, round);
					if (height > MAX_HEIGHT) continue;
					BlockState state;
					if (height < -70) {
						state = Blocks.DEEPSLATE.defaultBlockState();
					} else {
						if (!flat) {
							CubePlanetMath.roundedCubeSurfacePoint(cx, cy, cz, radius, round, projected);
							surface = sample(radius, projected[0], projected[1], projected[2], seed);
						}
						double caveNoise = surface.gorge > 0.13 && height > surface.height - 35
							? noise(seed + 925, cx, cy, cz, 13) : 0;
						state = surface.block(height, caveNoise);
					}
					if (!state.isAir()) chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x & 15, y & 15, z & 15, state, false);
				}
			}
		}
		Heightmap.primeHeightmaps(chunk, EnumSet.of(Heightmap.Types.WORLD_SURFACE_WG, Heightmap.Types.OCEAN_FLOOR_WG));
	}
}
