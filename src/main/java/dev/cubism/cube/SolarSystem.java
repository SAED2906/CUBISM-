package dev.cubism.cube;

import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Shared physical body definitions for the client and server. The overworld storage layout stays fixed. */
public record SolarSystem(CelestialBody home, List<CelestialBody> companions) {
	static final double RADIAL_TRANSITION_SPAN = 96.0;

	public SolarSystem {
		companions = List.copyOf(companions);
	}

	static SolarSystem forLayout(SeamLayout layout, List<CelestialWorlds.Definition> definitions) {
		double top = layout.stratosphereTop();
		double transitionEnd = top + RADIAL_TRANSITION_SPAN;
		List<CelestialBody> companions = layout.hasSpace()
			? definitions.stream().map(definition -> definition.body(layout)).toList() : List.of();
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
			.map(other -> other.at(other.center().subtract(body.center())))
			.toList();
		return new SolarSystem(body.at(Vec3.ZERO), others);
	}

	static SolarSystem at(SeamLayout layout, SolarSystem local, double ticks) {
		SeamLayout root = layout.systemRoot();
		if (!root.hasSpace() || root.grids().isEmpty() && CelestialWorlds.SUN == null) {
			return local;
		}
		CelestialPose observer = layout.pose(ticks);
		SolarSystem initial = root.gravity.solarSystem();
		var others = new java.util.ArrayList<CelestialBody>();
		if (layout != root) {
			others.add(initial.home().at(observer.toLocal(root.pose(ticks).center())));
		}
		for (int i = 0; i < root.grids().size(); i++) {
			SeamLayout grid = root.grids().get(i);
			if (!grid.gridId().equals(layout.gridId())) {
				others.add(initial.companions().get(i).at(observer.toLocal(grid.pose(ticks).center())));
			}
		}
		if (CelestialWorlds.SUN != null) {
			others.add(CelestialWorlds.SUN.body(observer.toLocal(Vec3.ZERO), root.pose(ticks).center().length()));
		}
		return new SolarSystem(local.home(), others);
	}

	Vec3 companionPull(Vec3 position) {
		Vec3 sum = Vec3.ZERO;
		for (CelestialBody body : this.companions) {
			sum = sum.add(body.radialPull(position));
		}
		return sum;
	}
}
