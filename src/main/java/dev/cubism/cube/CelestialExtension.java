package dev.cubism.cube;

import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.FixedBiomeSource;

/** Optional solar-system content supplied through Fabric's cubism:celestial entrypoint. */
public interface CelestialExtension {
	List<CelestialWorlds.Definition> companions();

	default BiomeSource companionBiomes(CelestialWorlds.Definition definition, HolderLookup.Provider registries) {
		return new FixedBiomeSource(registries.lookupOrThrow(Registries.BIOME).getOrThrow(definition.biome()));
	}

	CelestialPose homePose(SeamLayout home, double ticks, double solarTicks, double solarRate);

	SolarPrimary sun();
}
