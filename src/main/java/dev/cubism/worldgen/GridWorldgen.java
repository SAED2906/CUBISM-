package dev.cubism.worldgen;

import dev.cubism.cube.CelestialWorlds;
import dev.cubism.cube.SeamLayout;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Per-grid generation bindings. The chunks themselves belong to the containing level. */
public record GridWorldgen(NoiseBasedChunkGenerator generator, RandomState randomState, Holder<Biome> biome) {
	private static final Map<SeamLayout, GridWorldgen> GENERATORS = new ConcurrentHashMap<>();

	public static void register(ServerLevel level, SeamLayout root) {
		var registries = level.registryAccess();
		for (SeamLayout grid : root.grids()) {
			var definition = CelestialWorlds.COMPANIONS.stream()
				.filter(candidate -> candidate.id().equals(grid.gridId())).findFirst().orElseThrow();
			var noise = registries.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(definition.noiseSettings());
			var biome = registries.lookupOrThrow(Registries.BIOME).getOrThrow(definition.biome());
			var generator = new NoiseBasedChunkGenerator(new FixedBiomeSource(biome), noise);
			var state = RandomState.create(registries.lookupOrThrow(Registries.NOISE), level.getSeed(), noise.value());
			((CubeSettings.Holder) (Object) generator).cubism$setLayout(grid);
			((SeamRandomState) (Object) state).cubism$enableSeams(grid);
			GENERATORS.put(grid, new GridWorldgen(generator, state, biome));
		}
	}

	public static @Nullable GridWorldgen of(SeamLayout grid) {
		return GENERATORS.get(grid);
	}

	public static void clear() {
		GENERATORS.clear();
	}
}
