package dev.cubism.worldgen;

import com.mojang.serialization.MapCodec;
import dev.cubism.cube.CubePlanetMath;
import dev.cubism.cube.SeamLayout;
import dev.cubism.cube.TerminusTerrain;
import java.util.EnumMap;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

/** Runtime binding rebuilt from the planetary definition and world seed when the level opens. */
final class TerminusBiomeSource extends BiomeSource {
	private final SeamLayout layout;
	private final long seed;
	private final EnumMap<TerminusTerrain.Zone, Holder<Biome>> biomes = new EnumMap<>(TerminusTerrain.Zone.class);

	TerminusBiomeSource(SeamLayout layout, long seed, HolderLookup<Biome> registry) {
		this.layout = layout;
		this.seed = seed;
		for (var zone : TerminusTerrain.Zone.values()) biomes.put(zone, registry.getOrThrow(zone.biome));
	}

	@Override
	protected MapCodec<? extends BiomeSource> codec() {
		// This source is only used by the embedded generator. The saved body definition supplies the binding.
		return MapCodec.unit(this);
	}

	@Override
	protected Stream<Holder<Biome>> collectPossibleBiomes() {
		return biomes.values().stream();
	}

	@Override
	public BiomeResolver createResolver(Climate.Sampler ignored) {
		int radius = layout.radius;
		return (quartX, quartY, quartZ) -> {
			int x = QuartPos.toBlock(quartX) + 2;
			int z = QuartPos.toBlock(quartZ) + 2;
			int face = layout.faceIndexAt(x);
			int[] cube = new int[3];
			double[] projected = new double[3];
			layout.toCube(face, x, layout.surfaceY, z, cube);
			CubePlanetMath.roundedCubeSurfacePoint(cube[0], cube[1] - layout.centerY, cube[2],
				radius, layout.edgeRounding(), projected);
			return biomes.get(TerminusTerrain.sample(radius, projected[0], projected[1], projected[2], seed).zone());
		};
	}
}
