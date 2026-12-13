package dev.cubism.worldgen;

import dev.cubism.core.CoreCavern;
import dev.cubism.cube.SeamLayout;
import dev.cubism.cube.CubePlanetMath;
import dev.cubism.cube.PlanetTerrain;
import dev.cubism.cube.MarsTerrain;
import dev.cubism.cube.HollowTerrain;
import dev.cubism.cube.TerminusTerrain;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;

/**
 * A coarse picture of the surface of the cube for the view from space: for each face a grid of {@link #CELLS} cells,
 * with the height of the ground over the face and its color at each node. The terrain is read from the generator in
 * the storage frame of each face, so it matches the world, and it is not generated into chunks.
 *
 * <p>Data layout: for each face, for each node (u outer, v inner) a short with the height over the top of the face,
 * then three bytes of color, then a byte that is 1 where the biome is cold enough to snow. Node (i, j) is at {@code -radius + 2 * radius * i / CELLS} along each axis of the face.
 */
public final class PlanetMap {
	public static final int CELLS = 64;
	public static final int BYTES_PER_NODE = 6;
	public static final int NODES = CELLS + 1;
	public static final int NODE_COUNT = SeamLayout.FACES.length * NODES * NODES;
	public static final int MAP_BYTES = NODE_COUNT * BYTES_PER_NODE;
	public static final int PATCH_BYTES = Integer.BYTES + BYTES_PER_NODE;
	public static final int SURVEYED = 2;
	public static final int OPEN = 4;
	private static final int SNOW_TINT = 0xC9D4DA;
	private static final int ROCK_TINT = 0x858680;
	private static final int OCEAN_TINT = 0x315B89;
	private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "Cubism planet map");
		thread.setDaemon(true);
		return thread;
	});
	private static final Map<SeamLayout, CompletableFuture<byte[]>> MAPS = new IdentityHashMap<>();

	private PlanetMap() {}

	/** Each body has its own coarse terrain map, made once on the worker thread. */
	public static CompletableFuture<byte[]> of(ServerLevel level) {
		return of(level, java.util.Objects.requireNonNull(SeamLayout.of(level)));
	}

	public static synchronized CompletableFuture<byte[]> of(ServerLevel level, SeamLayout layout) {
		return MAPS.computeIfAbsent(layout, key -> {
			PlanetTerrain terrain = key.planetTerrain();
			// An authored height profile needs no chunk or noise reads. Publish it without waiting behind the
			// noise maps, so a newly joined player can see the destination while Earth's map is still sampling.
			if (terrain != null) {
				var binding = GridWorldgen.of(key);
				return CompletableFuture.completedFuture(buildProfile(key, terrain, binding == null ? level.getSeed() : binding.seed()));
			}
			PlanetMapCache cache = PlanetMapCache.forWorld(level, key);
			return CompletableFuture.supplyAsync(() -> {
				byte[] cached = cache == null ? null : cache.read();
				if (cached != null) {
					org.slf4j.LoggerFactory.getLogger("cubism").debug("Loaded cached orbital map for {}", key.gridId());
					return cached;
				}
				byte[] map = build(level, key);
				if (cache != null) cache.save(map);
				return map;
			}, WORKER);
		});
	}

	public static synchronized void clear() {
		MAPS.clear();
	}

	private static byte[] build(ServerLevel level, SeamLayout layout) {
		long start = System.nanoTime();
		GridWorldgen binding = GridWorldgen.of(layout);
		ChunkGenerator generator = binding == null ? level.getChunkSource().getGenerator() : binding.generator();
		RandomState random = binding == null ? level.getChunkSource().randomState() : binding.randomState();
		BiomeResolver biomes = generator.getBiomeSource().createResolver(random.createClimateSampler(SamplerContext.builder().enableCaches().build()));
		int sea = generator.getSeaLevel();
		boolean lavaSea = generator instanceof NoiseBasedChunkGenerator noise
			&& noise.generatorSettings().value().defaultFluid().is(Blocks.LAVA);
		FlatLayers flat = layout.flat();
		BlockPos.MutableBlockPos surface = new BlockPos.MutableBlockPos();
		ByteArrayOutputStream bytes = new ByteArrayOutputStream(MAP_BYTES);
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			for (int face = 0; face < SeamLayout.FACES.length; face++) {
				for (int i = 0; i <= CELLS; i++) {
					int x = layout.offsetX(face) + sampleCoordinate(layout.radius, i);
					for (int j = 0; j <= CELLS; j++) {
						int z = sampleCoordinate(layout.radius, j);
						if (flat != null) {
							writeFlatNode(out, level, layout, flat, x, z);
							continue;
						}
						int floor = generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, random);
						boolean flooded = floor < sea;
						int top = flooded ? sea : floor;
						var biomeHolder = biomes.getNoiseBiome(x >> 2, top >> 2, z >> 2);
						Biome biome = biomeHolder.value();
						var body = layout.celestialDefinition();
						surface.set(x, top, z);
						boolean snowy = layout.hasAtmosphere() && biome.getPrecipitationAt(surface, sea) == Biome.Precipitation.SNOW;
						int rgb = MoonDust.MOON.equals(layout.gridId()) ? LunarSurface.orbitalColor(LunarSurface.light(layout, x, z))
							: body != null && body.custom() == null ? 0xA6A39D
							: lavaSea ? netherColor(biomeHolder, flooded) : color(biome, surface, sea, floor <= sea, sea - floor, snowy);
						writeNode(out, top - layout.surfaceY, rgb, snowy);
					}
				}
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		org.slf4j.LoggerFactory.getLogger("cubism").info("Planet map made in {} ms", (System.nanoTime() - start) / 1_000_000L);
		return bytes.toByteArray();
	}

	private static byte[] buildProfile(SeamLayout layout, PlanetTerrain terrain, long seed) {
		var noise = terrain.noise().orElse(null);
		var shelf = terrain.iceShelf().orElse(null);
		double[] surface = new double[3];
		boolean hollow = HollowTerrain.isHollow(layout);
		boolean drift = HollowTerrain.DRIFT.equals(layout.gridId());
		boolean terminus = TerminusTerrain.isTerminus(layout);
		boolean mars = MarsTerrain.isMars(layout);
		int color = terrain.surface().defaultMapColor().col;
		ByteArrayOutputStream bytes = new ByteArrayOutputStream(MAP_BYTES);
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			for (int face = 0; face < SeamLayout.FACES.length; face++) {
				int[] rotation = layout.rotation(face);
				for (int i = 0; i <= CELLS; i++) {
					int x = sampleCoordinate(layout.radius, i);
					for (int j = 0; j <= CELLS; j++) {
						int z = sampleCoordinate(layout.radius, j);
						int height = terrain.elevation(face, x, z);
						if (noise != null || shelf != null || hollow || drift || terminus || mars) {
							int r = layout.radius;
							CubePlanetMath.roundedCubeSurfacePoint(
								rotation[0] * x + rotation[1] * r + rotation[2] * z,
								rotation[3] * x + rotation[4] * r + rotation[5] * z,
								rotation[6] * x + rotation[7] * r + rotation[8] * z, r, layout.edgeRounding(), surface);
							if (mars) {
								height += (int) Math.round(MarsTerrain.relief(seed, surface));
								writeNode(out, height, MarsTerrain.color(face, x, z, layout.radius), false);
								continue;
							}
							if (hollow || drift) {
								double cut = hollow ? HollowTerrain.cut(surface[0], surface[1], surface[2], 0) : 10;
								int outer = (int) Math.round(HollowTerrain.elevation(drift, surface[0], surface[1], surface[2]));
								boolean hole = hollow && HollowTerrain.cut(surface[0], surface[1], surface[2], 23) < 0;
								int tint = cut < 0 ? hole ? 0x292432 : 0x483F52 : drift && surface[1] > 0 ? 0xA4BDCD : color;
								writeNode(out, cut < 0 ? hole ? -26 : outer - 8 : outer, tint, hole ? OPEN : 0);
								continue;
							}
							if (terminus) {
								var climate = TerminusTerrain.sample(r, surface[0], surface[1], surface[2], seed);
								writeNode(out, climate.mapHeight(), climate.color(), false);
								continue;
							}
							if (shelf != null) {
								var ice = shelf.sample(seed, surface[0], surface[1], surface[2]);
								writeNode(out, ice.mapHeight(), ice.mapColor(), false);
								continue;
							}
							height += (int) Math.round(noise.height(seed, surface[0], surface[1], surface[2]));
						}
						writeNode(out, height, color, false);
					}
				}
			}
		} catch (IOException error) {
			throw new UncheckedIOException(error);
		}
		return bytes.toByteArray();
	}

	private static void writeFlatNode(DataOutputStream out, ServerLevel level, SeamLayout layout,
		FlatLayers flat, int x, int z) throws IOException {
		int core = layout.coreDepth - CoreCavern.BEDROCK_TOP;
		int minimumDepth = !flat.surface().defaultBlockState().isAir() ? 0
			: layout.deepslateDepth > 1 && !flat.top().defaultBlockState().isAir() ? 1
			: core > layout.deepslateDepth && !flat.lower().defaultBlockState().isAir() ? layout.deepslateDepth
			: core;
		int low = Math.max(level.getMinY(), layout.centerY);
		int high = layout.surfaceY;
		while (low < high) {
			int y = low + (high - low + 1) / 2;
			if (layout.depthAt(x, y, z) > minimumDepth) {
				low = y;
			} else {
				high = y - 1;
			}
		}
		double depth = layout.depthAt(x, low, z);
		int color = depth > minimumDepth ? flat.at(depth, layout.deepslateDepth, core).getBlock().defaultMapColor().col
			: Blocks.BEDROCK.defaultMapColor().col;
		writeNode(out, low + 1 - layout.surfaceY, color, false);
	}

	private static void writeNode(DataOutputStream out, int height, int color, boolean cold) throws IOException {
		writeNode(out, height, color, cold ? 1 : 0);
	}

	private static void writeNode(DataOutputStream out, int height, int color, int flags) throws IOException {
		out.writeShort(height);
		out.writeByte(color >> 16);
		out.writeByte(color >> 8);
		out.writeByte(color);
		out.writeByte(flags);
	}

	static int sampleCoordinate(int radius, int node) {
		return Math.round(-radius + 2.0F * radius * node / CELLS);
	}

	private static int netherColor(Holder<Biome> biome, boolean lava) {
		if (lava) return 0xDC601F;
		if (biome.is(Biomes.WARPED_FOREST)) return 0x286E68;
		if (biome.is(Biomes.SOUL_SAND_VALLEY)) return 0x756055;
		if (biome.is(Biomes.BASALT_DELTAS)) return 0x514D54;
		if (biome.is(Biomes.CRIMSON_FOREST)) return 0x842E3E;
		return 0x754144;
	}

	/** The color of a node as 0xRRGGBB. */
	static int color(Biome biome, BlockPos surface, int sea, boolean water, int depth, boolean snowy) {
		float temperature = biome.getBaseTemperature();
		if (water) {
			float shade = Mth.clamp(1.0F - depth / 60.0F, 0.35F, 1.0F);
			return scale(waterTint(biome), shade);
		}
		int land = !biome.hasPrecipitation() && temperature >= 1.0F
			? 0xD0B782 : biome.getGrassColor(surface.getX(), surface.getZ()) & 0xFFFFFF;
		int height = surface.getY() - sea;
		int shaded = mix(land, ROCK_TINT, Mth.clamp((height - 65.0F) / 66.0F, 0.0F, 1.0F));
		if (snowy) {
			float coverage = Mth.clamp(0.36F + 1.7F * (0.15F - temperature) + (height - 85) * 0.003F, 0.25F, 0.88F);
			return mix(shaded, SNOW_TINT, coverage);
		}
		return shaded;
	}

	static int waterTint(Biome biome) {
		return mix(OCEAN_TINT, biome.getWaterColor(), 0.46F);
	}

	static int snowTint() {
		return SNOW_TINT;
	}

	private static int mix(int from, int to, float fraction) {
		int r = Math.round(Mth.lerp(fraction, from >> 16 & 255, to >> 16 & 255));
		int g = Math.round(Mth.lerp(fraction, from >> 8 & 255, to >> 8 & 255));
		int b = Math.round(Mth.lerp(fraction, from & 255, to & 255));
		return r << 16 | g << 8 | b;
	}

	private static int scale(int rgb, float factor) {
		int r = (int) (((rgb >> 16) & 0xFF) * factor);
		int g = (int) (((rgb >> 8) & 0xFF) * factor);
		int b = (int) ((rgb & 0xFF) * factor);
		return r << 16 | g << 8 | b;
	}
}
