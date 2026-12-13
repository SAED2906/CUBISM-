package dev.cubism.cube;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The pull of gravity around a cube. In the air over the faces it points along the inward normal of nested boxes with
 * rounded edges. Above the storage top it blends into the radial field of the solar system.
 */
public final class CubeGravity {
	private static final double SURFACE_FIELD_BLEND = 8.0;
	private static final double BOX_DIAGONAL = Math.sqrt(3.0);

	private final SeamLayout layout;
	private final SolarSystem solarSystem;
	private volatile @Nullable TimedSystem recentSystem;
	private volatile @Nullable FieldSnapshot recentField;

	private record FieldSnapshot(CelestialPose rootPose, List<Source> sources) {}

	private record Source(@Nullable CubeGravity gravity, CelestialPose pose, CelestialBody body) {
		Vec3 pull(Vec3 position) {
			double x = position.x - body.center().x;
			double y = position.y - body.center().y;
			double z = position.z - body.center().z;
			double distanceSquared = x * x + y * y + z * z;
			if (distanceSquared >= body.fadeEnd() * body.fadeEnd()) {
				return Vec3.ZERO;
			}
			// The rounded box matters only near the body. The outer field needs no rotation.
			if (gravity == null || Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z))) >= gravity.radialTransitionEnd() * BOX_DIAGONAL) {
				return body.radialPullOffset(-x, -y, -z, distanceSquared);
			}
			return pose.toSpaceDirection(gravity.homePull(pose.toLocalDirection(new Vec3(x, y, z))));
		}
	}

	public record Contribution(CelestialBody body, Vec3 pull, double distance) {}

	private record TimedSystem(double ticks, double solarTicks, MoonOrbit.Clock clock, SolarSystem system) {}

	CubeGravity(SeamLayout layout, SolarSystem solarSystem) {
		this.layout = layout;
		this.solarSystem = solarSystem;
	}

	public double surfaceGravity() {
		return this.solarSystem.home().gravity();
	}

	public SolarSystem solarSystem() {
		return this.solarSystem;
	}

	public SolarSystem solarSystem(double ticks) {
		MoonOrbit.Clock clock = this.layout.moonClock();
		double solarTicks = this.layout.solarTicks(ticks);
		TimedSystem cached = this.recentSystem;
		if (cached != null && cached.ticks() == ticks && cached.solarTicks() == solarTicks && cached.clock() == clock) {
			return cached.system();
		}
		SolarSystem system = SolarSystem.at(this.layout, this.solarSystem, ticks);
		this.recentSystem = new TimedSystem(ticks, solarTicks, clock, system);
		return system;
	}

	/** The smallest radius of the turn over an edge, so that a sharp edge still turns the pull and the view smoothly. */
	public static final int MIN_TURN_RADIUS = 12;

	/** The radius of the turn of the pull over an edge, at every height: the edge rounding, but at least {@link #MIN_TURN_RADIUS}. */
	public int turnRadius() {
		return Math.max(MIN_TURN_RADIUS, this.layout.edgeRounding());
	}

	/** How much wider the turn of the pull gets for each block of height over the ground, for creative and spectator flight. */
	private static final double FLIGHT_RADIUS_RATE = 0.5;
	private static final double EXOSPHERE_CORNER_GAP = 20.0;

	/** The camera's free-look boundary beyond the corners of the storage top. */
	public double exosphereRadius() {
		return Math.sqrt(3.0) * this.layout.stratosphereTop() + EXOSPHERE_CORNER_GAP;
	}

	/**
	 * The radius of the turn of the pull for creative and spectator flight at a level (the box norm of the position,
	 * relative to the cube center). It grows with the height over the ground, as the levels of a rounded cube do, so
	 * high up the pull turns slowly over an edge and meets the round pull of space without a step. Walking and elytra
	 * keep {@link #turnRadius} at every height.
	 */
	public double flightRadius(double level) {
		return this.turnRadius() + FLIGHT_RADIUS_RATE * Math.max(0.0, level - this.layout.radius);
	}

	/** {@link #airGravity(double, double, double, double)} with the turn of the pull, {@link #turnRadius}. */
	public @Nullable Vec3 airGravity(double x, double y, double z) {
		return this.airGravity(x, y, z, this.turnRadius());
	}

	/**
	 * The direction of gravity in the air at a continuous storage position, or null where it is straight down. It is
	 * the inward normal of the level through the position, one of a nested family of boxes with rounded edges, so the
	 * field is continuous everywhere, also across the diagonals, and a jump off an edge arcs onto the next face. On a
	 * seam it is half way between the two faces, over a corner it points to the corner.
	 *
	 * <p>Every level has the same rounding, the given radius, so the turn over an edge is equally wide at every height:
	 * in the sky, at the surface and underground. A level smaller than the radius is round, so near the center of the
	 * cube the turn narrows down to the center, where the pull points to the center from every side.
	 *
	 * <p>The rounding is a curve of the norm of power 2.5, between a circle (2) and the cubic norm (3). A circle starts the
	 * turn at its full rate, about 7 degrees per block, so the view snapped from level into a turn. The cubic norm starts
	 * at a rate of 0 but then felt too sudden on the diagonal (9 degrees per block at a radius of 8). This curve starts at
	 * a rate of 0 and is fastest on the diagonal, about 56 / radius degrees per block (4.7 at the smallest radius, 12).
	 */
	public @Nullable Vec3 airGravity(double x, double y, double z, double radius) {
		int bx = Mth.floor(x);
		if (!this.layout.inRegion(bx, Mth.floor(z))) {
			return null;
		}
		double cx = x - this.layout.offsetX(this.layout.faceIndexAt(bx)) - 0.5;
		double cy = y - this.layout.centerY - 0.5;
		double cz = z - 0.5;
		double core = levelCore(Math.abs(cx), Math.abs(cy), Math.abs(cz), radius);
		double dx = cx - Math.clamp(cx, -core, core);
		double dy = cy - Math.clamp(cy, -core, core);
		double dz = cz - Math.clamp(cz, -core, core);
		// Close to straight down is straight down, which saves the callers the turn on most of a wedge.
		if (dy > 0.0 && dx * dx + dz * dz < 1.0E-6 * dy * dy) {
			return null;
		}
		return levelNormal(dx, dy, dz);
	}

	/** The inward normal of the level through an offset {@code d} from its box: the gradient of the norm of the offset. */
	private static @Nullable Vec3 levelNormal(double dx, double dy, double dz) {
		double nx = dx * Math.sqrt(Math.abs(dx));
		double ny = dy * Math.sqrt(Math.abs(dy));
		double nz = dz * Math.sqrt(Math.abs(dz));
		double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
		return length < 1.0E-12 ? null : new Vec3(-nx / length, -ny / length, -nz / length);
	}

	/** The pull of the box levels at a position relative to the cube center (see {@link SeamLayout#cubeOffset}), in the cube frame. */
	private @Nullable Vec3 boxPull(double cx, double cy, double cz, double radius) {
		double core = levelCore(Math.abs(cx), Math.abs(cy), Math.abs(cz), radius);
		return levelNormal(cx - Math.clamp(cx, -core, core), cy - Math.clamp(cy, -core, core), cz - Math.clamp(cz, -core, core));
	}

	public Vec3 spacePull(Vec3 position) {
		return this.spacePull(position, 0.0);
	}

	/** All charts sample the same field in inertial axes, then rotate the acceleration back once. */
	public Vec3 spacePull(Vec3 position, double ticks) {
		CelestialPose observer = this.layout.pose(ticks);
		Vec3 global = observer.toSpace(position);
		double x = 0.0, y = 0.0, z = 0.0;
		for (Source source : this.sources(ticks)) {
			Vec3 pull = source.pull(global);
			x += pull.x;
			y += pull.y;
			z += pull.z;
		}
		return x == 0.0 && y == 0.0 && z == 0.0 ? Vec3.ZERO : observer.toLocalDirection(new Vec3(x, y, z));
	}

	public List<Contribution> contributions(Vec3 position, double ticks) {
		CelestialPose observer = this.layout.pose(ticks);
		Vec3 global = observer.toSpace(position);
		var contributions = new ArrayList<Contribution>();
		for (Source source : this.sources(ticks)) {
			contributions.add(new Contribution(source.body(), observer.toLocalDirection(source.pull(global)),
				global.distanceTo(source.body().center())));
		}
		return contributions;
	}

	private List<Source> sources(double ticks) {
		SeamLayout root = this.layout.systemRoot();
		CubeGravity system = root.gravity;
		CelestialPose rootPose = root.pose(ticks);
		FieldSnapshot cached = system.recentField;
		if (cached != null && cached.rootPose() == rootPose) {
			return cached.sources();
		}
		var sources = new ArrayList<Source>(root.grids().size() + 2);
		sources.add(system.source(rootPose));
		for (SeamLayout grid : root.grids()) {
			if (grid.gravity.solarSystem.home().gravity() != 0.0) {
				sources.add(grid.gravity.source(grid.pose(ticks)));
			}
		}
		if (root.hasSpace() && CelestialWorlds.SUN != null) {
			sources.add(new Source(null, CelestialPose.IDENTITY,
				CelestialWorlds.SUN.body(Vec3.ZERO, rootPose.center().length())));
		}
		var snapshot = new FieldSnapshot(rootPose, List.copyOf(sources));
		system.recentField = snapshot;
		return snapshot.sources();
	}

	private Source source(CelestialPose pose) {
		return new Source(this, pose, this.solarSystem.home().at(pose.center()));
	}

	/** The home planet's contribution in the shared frame, before summing the other bodies. */
	public Vec3 homePull(Vec3 position) {
		return this.homePull(position, this.turnRadius(), this.radialBlend(position));
	}

	/** The current share of radial gravity in the home planet's cube-to-space transition. */
	public double radialBlend(Vec3 position) {
		return CelestialBody.smoothstep((boxLevel(position) - this.radialTransitionStart())
			/ (this.radialTransitionEnd() - this.radialTransitionStart()));
	}

	public double radialTransitionStart() {
		return this.layout.isCompanion() ? this.layout.radius + 48.0 : this.layout.stratosphereTop();
	}

	public double radialTransitionEnd() {
		return this.radialTransitionStart() + SolarSystem.RADIAL_TRANSITION_SPAN;
	}

	private Vec3 homePull(Vec3 position, double radius, double blend) {
		if (blend >= 1.0) {
			return this.solarSystem.home().radialPull(position);
		}
		Vec3 box = this.boxPull(position.x, position.y, position.z, radius);
		if (box == null) {
			return Vec3.ZERO;
		}
		if (blend <= 0.0) {
			return box.scale(this.solarSystem.home().gravity());
		}
		Vec3 radial = this.solarSystem.home().radialPull(position);
		Vec3 direction = box.lerp(position.normalize().reverse(), blend).normalize();
		double local = this.solarSystem.home().gravity();
		return direction.scale(local + blend * (radial.length() - local));
	}

	private static double boxLevel(Vec3 position) {
		return Math.max(Math.abs(position.x), Math.max(Math.abs(position.y), Math.abs(position.z)));
	}

	/** The shared field in the local storage frame, even above a face that still holds the entity. */
	public @Nullable Vec3 sharedPullAt(int region, double x, double y, double z, double ticks) {
		if (region < 0 || !this.layout.hasSpace()) {
			return null;
		}
		Vec3 position = this.layout.cubeOffset(region, x, y, z);
		if (region == SeamLayout.SPACE) {
			return this.spacePull(position, ticks);
		}
		double altitude = boxLevel(position) - this.radialTransitionStart();
		boolean gravityStone = HollowTerrain.hasMass(this.layout);
		if (altitude <= 0.0 && !gravityStone) {
			return null;
		}
		Vec3 pull = this.spacePull(position, ticks);
		if (!gravityStone && altitude < SURFACE_FIELD_BLEND) {
			int[] rotation = this.layout.rotation(region);
			Vec3 down = new Vec3(-rotation[1], -rotation[4], -rotation[7]).scale(this.surfaceGravity());
			pull = down.lerp(pull, CelestialBody.smoothstep(altitude / SURFACE_FIELD_BLEND));
		}
		int[] m = this.layout.rotation(region);
		return new Vec3(
			m[0] * pull.x + m[3] * pull.y + m[6] * pull.z,
			m[1] * pull.x + m[4] * pull.y + m[7] * pull.z,
			m[2] * pull.x + m[5] * pull.y + m[8] * pull.z
		);
	}

	/** Down for camera orientation in the current storage frame, or null when no direction is defined. */
	public @Nullable Vec3 pullAt(double x, double y, double z, double radius, double ticks) {
		int region = this.layout.regionAt(Mth.floor(x), Mth.floor(z));
		Vec3 pull = this.sharedPullAt(region, x, y, z, ticks);
		if (pull != null) {
			return pull.lengthSqr() < 1.0E-6 ? null : pull.normalize();
		}
		return this.airGravity(x, y, z, radius);
	}

	/**
	 * The half size of the box that the level through a point of the positive octant is rounded about: the box at the
	 * norm distance of the radius from the point. Without a radius the levels are plain cubes, and a box a hair smaller
	 * gives the direction of the largest axis.
	 */
	private static double levelCore(double ax, double ay, double az, double radius) {
		double max = Math.max(ax, Math.max(ay, az));
		if (radius <= 0.0) {
			return max - 1.0E-6;
		}
		double mid = Math.max(Math.min(ax, ay), Math.min(Math.max(ax, ay), az));
		// Over the flat part of a level the box is the radius below the point.
		if (mid <= max - radius) {
			return max - radius;
		}
		double target = power(radius);
		if (power(ax) + power(ay) + power(az) <= target) {
			return 0.0;
		}
		// The distance to the box falls as the box grows: it is at least the radius at the low end, 0 at the high end.
		double low = Math.max(0.0, max - radius);
		double high = max;
		for (int i = 0; i < 40; i++) {
			double half = (low + high) * 0.5;
			if (boxPower(ax, ay, az, half) > target) {
				low = half;
			} else {
				high = half;
			}
		}
		return (low + high) * 0.5;
	}

	/** The norm distance from a point to the box, to the power 2.5. */
	private static double boxPower(double ax, double ay, double az, double half) {
		return power(Math.max(ax - half, 0.0)) + power(Math.max(ay - half, 0.0)) + power(Math.max(az - half, 0.0));
	}

	/** A value of at least 0 to the power 2.5, without the cost of {@link Math#pow}: the turn runs for every block shade. */
	private static double power(double value) {
		return value * value * Math.sqrt(value);
	}
}
