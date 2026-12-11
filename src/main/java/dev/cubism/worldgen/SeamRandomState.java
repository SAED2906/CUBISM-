package dev.cubism.worldgen;

import dev.cubism.cube.SeamLayout;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;

/** Configures the seeded density and climate graphs before chunks use them. */
public interface SeamRandomState {
	void cubism$enableSeams(SeamLayout layout, int temperature, int humidity);

	default void cubism$enableSeams(SeamLayout layout) {
		this.cubism$enableSeams(layout, 0, 0);
	}

	static void setUp(RandomState random, CubeSettings settings, SeamLayout layout, NoiseGeneratorSettings noise, BiomeSource biomes) {
		((SeamRandomState) (Object) random).cubism$enableSeams(layout, settings.temperature(), settings.humidity());
		if (biomes instanceof CubeClimate.Source source) {
			source.cubism$setClimate(CubeClimate.of(settings, source.cubism$parameters(), layout));
		}
	}
}
