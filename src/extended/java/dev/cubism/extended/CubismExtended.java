package dev.cubism.extended;

import dev.cubism.cube.CelestialExtension;
import dev.cubism.cube.CelestialPose;
import dev.cubism.cube.CelestialWorlds;
import dev.cubism.cube.MoonOrbit;
import dev.cubism.cube.PlanetTeleport;
import dev.cubism.cube.SeamLayout;
import dev.cubism.cube.SolarPrimary;
import java.util.List;
import net.fabricmc.api.ModInitializer;
import net.minecraft.world.phys.Vec3;

public final class CubismExtended implements CelestialExtension, ModInitializer {
	private static final int EARTH_YEAR = 2_400_000;
	private static final CelestialWorlds.Definition MOON = new CelestialWorlds.Definition(
		"moon", 96, 8, 1_048_576, "lunar_highlands", false, new Vec3(1.0, 0.75, 0.5), 1.0, 48_000);
	private static final SolarPrimary SUN = new SolarPrimary(384, 2048.0, 96.0, 2.0);

	@Override
	public void onInitialize() {
		MoonOrbit.register();
		PlanetTeleport.register();
	}

	@Override
	public List<CelestialWorlds.Definition> companions() {
		return List.of(MOON);
	}

	@Override
	public CelestialPose homePose(SeamLayout home, double ticks, double solarTicks, double solarRate) {
		return CelestialPose.orbitingEarth(8192.0 + 2.0 * home.stratosphereTop(), ticks, solarTicks, solarRate, EARTH_YEAR);
	}

	@Override
	public SolarPrimary sun() {
		return SUN;
	}
}
