package dev.cubism.worldgen;

import com.mojang.serialization.JsonOps;
import net.minecraft.resources.RegistryOps;
import dev.cubism.cube.CelestialWorlds;
import dev.cubism.cube.SeamLayout;
import dev.cubism.cube.MarsTerrain;
import dev.cubism.cube.TerminusTerrain;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Per-grid generation bindings. The chunks themselves belong to the containing level. */
public record GridWorldgen(NoiseBasedChunkGenerator generator, RandomState randomState, long seed) {
	private static final Map<SeamLayout, GridWorldgen> GENERATORS = new ConcurrentHashMap<>();

	public static void register(ServerLevel level, SeamLayout root) {
		var registries = level.registryAccess();
		for (SeamLayout grid : root.grids()) {
			var definition = java.util.Objects.requireNonNull(grid.celestialDefinition());
			long seed = definition.custom() == null ? level.getSeed() : definition.custom().seed().orElseGet(level::getSeed);
			var noise = registries.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(definition.noiseSettings());
			BiomeSource biomes = TerminusTerrain.isTerminus(grid)
				? new TerminusBiomeSource(grid, seed, registries.lookupOrThrow(Registries.BIOME))
				: MarsTerrain.isMars(grid)
				? new MarsBiomeSource(grid, registries.lookupOrThrow(Registries.BIOME))
				: definition.custom() == null
				? java.util.Objects.requireNonNull(CelestialWorlds.EXTENSION).companionBiomes(grid, registries)
				: BiomeSource.CODEC.parse(RegistryOps.create(JsonOps.INSTANCE, registries), definition.custom().biomeSource())
					.getOrThrow(message -> new IllegalArgumentException("Invalid biome_source for " + definition.id() + ": " + message));
			var generator = new NoiseBasedChunkGenerator(biomes, noise);
			var state = RandomState.create(registries.lookupOrThrow(Registries.NOISE), seed, noise.value());
			((CubeSettings.Holder) (Object) generator).cubism$setLayout(grid);
			var climate = definition.custom() == null ? null : definition.custom().climate().orElse(null);
			if (climate == null) {
				((SeamRandomState) (Object) state).cubism$enableSeams(grid);
			} else {
				if (grid.planetTerrain() != null || !(biomes instanceof CubeClimate.Source source)) {
					throw new IllegalArgumentException("Climate requires multi-noise terrain on " + definition.id());
				}
				SeamRandomState.setUp(state, climate.settings(source), grid, noise.value(), biomes);
			}
			GENERATORS.put(grid, new GridWorldgen(generator, state, seed));
		}
	}

	public BiomeResolver biomeResolver() {
		return this.generator.getBiomeSource().createResolver(this.randomState.createClimateSampler(SamplerContext.builder().enableCaches().build()));
	}

	public static @Nullable GridWorldgen of(SeamLayout grid) {
		return GENERATORS.get(grid);
	}

	public static void clear() {
		GENERATORS.clear();
	}
}
