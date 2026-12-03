package dev.cubism.cube;

import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Shared physical body definitions for the client and server. The overworld storage layout stays fixed. */
public record SolarSystem(CelestialBody home, List<CelestialBody> companions) {
	static final double RADIAL_TRANSITION_SPAN = 96.0;

	public SolarSystem {
		companions = List.copyOf(companions);
	}

	static SolarSystem forLayout(SeamLayout layout) {
		double top = layout.stratosphereTop();
		double transitionEnd = top + RADIAL_TRANSITION_SPAN;
		int moonRadius = Math.max(96, layout.radius / 4);
		double separation = 3.5 * top + 640.0;
		// No companion pull reaches the cube-to-radial transition. Farther out the two radial fields overlap.
		double moonRange = separation - Math.sqrt(3.0) * transitionEnd;
		CelestialBody home = new CelestialBody("home", Vec3.ZERO, layout.radius, 1.0,
			transitionEnd, separation, separation + 6.0 * moonRadius);
		if (!layout.hasSpace()) {
			return new SolarSystem(home, List.of());
		}
		Vec3 moonCenter = new Vec3(1.0, 0.75, 0.5).normalize().scale(separation);
		CelestialBody moon = new CelestialBody("moon", moonCenter, moonRadius, 1.0,
			moonRadius, moonRange * 0.65, moonRange);
		return new SolarSystem(home, List.of(moon));
	}

	Vec3 companionPull(Vec3 position) {
		Vec3 sum = Vec3.ZERO;
		for (CelestialBody body : this.companions) {
			sum = sum.add(body.radialPull(position));
		}
		return sum;
	}
}
