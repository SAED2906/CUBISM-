package dev.cubism.worldgen;

import dev.cubism.cube.SeamLayout;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.NoiseRouter;

/** Publishes the two graphs together when the layout is ready for chunk generation. */
public record SeamTerrainGraphs(NoiseRouter router, Climate.Sampler climate) {
	public static SeamTerrainGraphs create(NoiseRouter seeded, Climate.Sampler climate, SeamLayout layout, int temperature, int humidity) {
		NoiseRouter router = CubeDensityFunctions.withClimateShift(seeded.mapAll(CubeDensityFunctions.visitor(layout, true)), temperature, humidity);
		if (layout.flat() != null) {
			var flat = new FlatDensitySampler(layout);
			router = new NoiseRouter(router.barrierNoise(), router.fluidLevelFloodednessNoise(), router.fluidLevelSpreadNoise(),
				router.lavaNoise(), router.temperature(), router.vegetation(), router.continents(), router.erosion(),
				router.depth(), router.ridges(), flat, flat, router.veinToggle(), router.veinRidged(), router.veinGap());
		}
		return new SeamTerrainGraphs(router, CubeDensityFunctions.sampler(climate, layout, true, temperature, humidity));
	}
}
