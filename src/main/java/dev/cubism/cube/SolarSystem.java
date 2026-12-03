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
		List<CelestialBody> companions = layout.hasSpace()
			? CelestialWorlds.COMPANIONS.stream().map(definition -> definition.body(layout)).toList() : List.of();
		double separation = companions.stream().mapToDouble(body -> body.center().length()).max().orElse(3.5 * top + 640.0);
		int largestCompanion = companions.stream().mapToInt(CelestialBody::radius).max().orElse(96);
		CelestialBody home = new CelestialBody("home", Vec3.ZERO, layout.radius, 1.0,
			transitionEnd, separation, separation + 6.0 * largestCompanion);
		return new SolarSystem(home, companions);
	}

	/** The same physical system viewed from another body's origin. */
	static SolarSystem fromCompanion(CelestialWorlds.Definition definition, SeamLayout home) {
		SolarSystem system = home.gravity.solarSystem();
		CelestialBody body = definition.body(home);
		List<CelestialBody> others = java.util.stream.Stream.concat(java.util.stream.Stream.of(system.home()), system.companions().stream())
			.filter(other -> !other.id().equals(body.id()))
			.map(other -> other.relativeTo(body.center()))
			.toList();
		return new SolarSystem(body.relativeTo(body.center()), others);
	}

	Vec3 companionPull(Vec3 position) {
		Vec3 sum = Vec3.ZERO;
		for (CelestialBody body : this.companions) {
			sum = sum.add(body.radialPull(position));
		}
		return sum;
	}
}
