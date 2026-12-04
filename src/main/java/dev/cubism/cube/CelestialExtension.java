package dev.cubism.cube;

import java.util.List;

/** Optional solar-system content supplied through Fabric's cubism:celestial entrypoint. */
public interface CelestialExtension {
	List<CelestialWorlds.Definition> companions();

	CelestialPose homePose(SeamLayout home, double ticks, double solarTicks, double solarRate);

	SolarPrimary sun();
}
