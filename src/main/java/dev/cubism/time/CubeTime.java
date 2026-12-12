package dev.cubism.time;

import dev.cubism.CubismMod;
import dev.cubism.mixin.time.AttributeTrackSamplerAccessor;
import dev.cubism.cube.SeamLayout;
import dev.cubism.cube.CelestialWorlds;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.attribute.WeatherAttributes;
import net.minecraft.world.clock.ClockManager;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.timeline.Timeline;
import org.joml.Matrix3f;

import java.util.function.Supplier;

/**
 * One sun for the whole cube. The cube turns once a day about its diagonal (1, 1, 1) under a fixed sun, so every face
 * gets the same day, shifted in time: noon on UP is 4000 ticks after noon on WEST, and DOWN has midnight then. Each
 * face samples the vanilla timelines at its own local time, so the sky, light, mobs and beds follow the local sun.
 * The sun of a face rises and sets at the vanilla times, but stands 54.7 degrees high at noon, not overhead.
 */
public final class CubeTime {
	public static final int DAY_TICKS = 24000;
	private static final int NOON = 6000;
	/**
	 * Over this many blocks before an edge, the local time blends toward the time of the neighbor face. It is half way
	 * at the diagonal, where the camera crosses, so the sky has no step there.
	 */
	public static final int EDGE_BLEND = 32;
	/**
	 * Near the two corners on the axis, the sun circles the horizon, and the angle of a position around the axis gives a
	 * time that runs through the whole day in a few blocks. Where the sun stays lower than this at its highest, as a
	 * sine, the time follows the height of the sun instead, as if it rose this high. Right at the corners that is
	 * twilight all day. Same in the air.fsh shader, CubeShaderPatch and CubeSky.
	 */
	private static final double CORNER_REACH = 0.5;
	/** Local times closer than this share one sky darkening value per tick. */
	private static final int DARKEN_STEP = 20;

	// The sun moves from U toward V in the plane normal to the axis. U is where the sun stands at noon on UP.
	private static final double[] AXIS = {1.0 / Math.sqrt(3.0), 1.0 / Math.sqrt(3.0), 1.0 / Math.sqrt(3.0)};
	private static final double[] U = {-1.0 / Math.sqrt(6.0), 2.0 / Math.sqrt(6.0), -1.0 / Math.sqrt(6.0)};
	private static final double[] V = {-1.0 / Math.sqrt(2.0), 0.0, 1.0 / Math.sqrt(2.0)};

	private CubeTime() {}

	/**
	 * Ticks to add to the clock for the local time at a storage position, at a clock time. The time follows the direction
	 * of the rounded cube surface under the position, which is the face normal except near the edges.
	 */
	public static int offsetTicks(SeamLayout layout, double x, double y, double z) {
		return offsetTicks(layout, x, y, z, 0.0);
	}

	public static int offsetTicks(SeamLayout layout, double x, double y, double z, double orbitTicks) {
		return offsetTicks(layout, x, y, z, orbitTicks, layout.solarTicks(orbitTicks));
	}

	public static int offsetTicks(SeamLayout layout, double x, double y, double z, double orbitTicks, double clockTicks) {
		int face = layout.regionOrFace(Mth.floor(x), Mth.floor(z));
		double[] e = surfaceNormal(layout, x, y, z);
		double ex = e[0], ey = e[1], ez = e[2];
		int[] m = layout.rotation(face);
		Vec3 local = new Vec3(m[0] * ex + m[1] * ey + m[2] * ez,
			m[3] * ex + m[4] * ey + m[5] * ez, m[6] * ex + m[7] * ey + m[8] * ez);

		if (!layout.isCompanion()) {
			ex = local.x;
			ey = local.y;
			ez = local.z;
			double u = ex * U[0] + ey * U[1] + ez * U[2];
			double v = ex * V[0] + ey * V[1] + ez * V[2];
			double phase = Math.atan2(v, u);
			double offset = -phase / (2.0 * Math.PI) * DAY_TICKS;
			double reach = Math.sqrt((u * u + v * v) / (ex * ex + ey * ey + ez * ez));
			if (reach < CORNER_REACH) {
				// The height of the sun is reach * cos(fromNoon). The time with the same height, if the sun rose to CORNER_REACH.
				double fromNoon = Math.toRadians(Mth.wrapDegrees((clockTicks + offset - NOON) / DAY_TICKS * 360.0));
				double localAngle = Math.copySign(Math.acos(reach / CORNER_REACH * Math.cos(fromNoon)), fromNoon);
				offset += (localAngle - fromNoon) / (2.0 * Math.PI) * DAY_TICKS;
			}
			return (int) Math.round(offset);
		}
		var pose = layout.pose(orbitTicks);
		Vec3 normal = pose.toSpaceDirection(local).normalize();
		Vec3 sun = sunDirection(layout, orbitTicks);
		double rise = Math.acos(Math.clamp(normal.dot(sun) * Math.sqrt(1.5), -1.0, 1.0)) * DAY_TICKS / (2.0 * Math.PI);
		double sign = sun.cross(new Vec3(AXIS[0], AXIS[1], AXIS[2])).dot(normal) >= 0.0 ? -1.0 : 1.0;
		return (int) Math.round(NOON + sign * rise - (layout.solarTicks(orbitTicks) % DAY_TICKS));
	}

	/** The time of the day clock of a level, in ticks. */
	public static long clockTicks(Level level) {
		return level.dimensionType().defaultClock().map(clock -> level.clockManager().getInstance(clock).totalTicks()).orElse(0L);
	}

	/**
	 * The direction of the rounded cube surface under a position, in the storage frame of the position's face. It is not
	 * normalized. The sun is above the horizon of a position exactly when it is on this side of the plane normal to it.
	 */
	public static double[] surfaceNormal(SeamLayout layout, double x, double y, double z) {
		int face = layout.regionOrFace(Mth.floor(x), Mth.floor(z));
		double inner = layout.radius - EDGE_BLEND;
		// The center of the cube is the center of a block, as in SeamLayout.crossingFace. From the block corner, the two
		// faces of an edge would put it half a block apart, a step of about 25 ticks at each crossing.
		double ex = beyond(x - layout.offsetX(face) - 0.5, inner);
		double ey = beyond(y - layout.offsetY(face) - 0.5, inner);
		double ez = beyond(z - layout.offsetZ(face) - 0.5, inner);
		if (ex == 0.0 && ey == 0.0 && ez == 0.0) {
			ey = 1.0;
		}
		return new double[] {ex, ey, ez};
	}

	private static double beyond(double value, double limit) {
		return value - Mth.clamp(value, -limit, limit);
	}

	/**
	 * The rotation from the sky frame of vanilla, where the sun is at +Y, into the storage frame of a face. The stars
	 * keep their place relative to the sun, and the moon is opposite to it.
	 */
	public static Matrix3f celestial(SeamLayout layout, int face, double orbitTicks) {
		var pose = layout.pose(orbitTicks);
		Vec3 sun = sunDirection(layout, orbitTicks);
		Vec3 side = sun.cross(new Vec3(AXIS[0], AXIS[1], AXIS[2])).normalize();
		Vec3 axis = side.cross(sun);
		Vec3 localSide = pose.toLocalDirection(side);
		Vec3 localSun = pose.toLocalDirection(sun);
		Vec3 localAxis = pose.toLocalDirection(axis);
		int[] m = layout.rotation(face);
		Matrix3f result = new Matrix3f();
		for (int row = 0; row < 3; row++) {
			result.setRowColumn(row, 0, (float) (m[row] * localSide.x + m[3 + row] * localSide.y + m[6 + row] * localSide.z));
			result.setRowColumn(row, 1, (float) (m[row] * localSun.x + m[3 + row] * localSun.y + m[6 + row] * localSun.z));
			result.setRowColumn(row, 2, (float) (m[row] * localAxis.x + m[3 + row] * localAxis.y + m[6 + row] * localAxis.z));
		}
		return result;
	}

	public static Vec3 sunDirection(SeamLayout layout, double ticks) {
		if (CelestialWorlds.SUN != null) {
			return CelestialWorlds.SUN.directionFrom(layout.pose(ticks));
		}
		double angle = (layout.solarTicks(ticks) - NOON) * 2.0 * Math.PI / DAY_TICKS;
		double cos = Math.cos(angle);
		double sin = Math.sin(angle);
		return new Vec3(cos * U[0] + sin * V[0], cos * U[1] + sin * V[1], cos * U[2] + sin * V[2]);
	}

	/** Ticks until the next local morning at a position, when sleepers wake. */
	public static int ticksToMorning(SeamLayout layout, long clockTicks, Vec3 pos, long gameTime) {
		return Math.floorMod(-(clockTicks + offsetTicks(layout, pos.x, pos.y, pos.z, gameTime)), DAY_TICKS);
	}

	/**
	 * Replaces the timeline layers of vanilla in the cube level with layers that sample the local time. Returns false
	 * for any other level, which keeps the vanilla layers.
	 */
	public static boolean addDynamicLayers(EnvironmentAttributeSystem.Builder builder, Level level) {
		if (!CubismMod.isCubeOverworld(level.dimensionTypeRegistration())) {
			return false;
		}
		State state = new State(level);
		((CubeTimeLevel) level).cubism$setCubeTime(state);
		ClockManager clocks = level.clockManager();
		level.dimensionType().timelines().forEach(timeline -> {
			Timeline value = ((Holder<Timeline>) timeline).value();
			for (EnvironmentAttribute<?> attribute : value.attributes()) {
				addTrack(builder, state, attribute, value, clocks);
			}
		});
		if (level.canHaveWeather()) {
			WeatherAttributes.addBuiltinLayers(builder, WeatherAttributes.WeatherAccess.from(level));
		}
		return true;
	}

	@SuppressWarnings("unchecked")
	private static <V, A> void addTrack(
		EnvironmentAttributeSystem.Builder builder, State state, EnvironmentAttribute<V> attribute, Timeline timeline, ClockManager clocks
	) {
		AttributeTrackSamplerAccessor<V, A> track = (AttributeTrackSamplerAccessor<V, A>) (Object) timeline.createTrackSampler(attribute, clocks);
		if (attribute == EnvironmentAttributes.MOON_PHASE) {
			// The moon is one body over the whole cube. With the local time its phase changed where the local day number
			// did, at a crossing of faces, so it takes the clock of the world.
			builder.addTimeBasedLayer(attribute, (base, cacheTickId) ->
				track.cubism$modifier().apply(base, track.cubism$argumentSampler().sample(clocks.getInstance(track.cubism$clock()).totalTicks())));
		} else if (attribute.isPositional()) {
			builder.addPositionalLayer(attribute, (base, pos, interpolator) ->
				track.cubism$modifier().apply(base, track.cubism$argumentSampler().sample(state.ticks(clocks.getInstance(track.cubism$clock()).totalTicks(), state.offsetAt(clocks.getInstance(track.cubism$clock()).totalTicks(), pos)))));
		} else {
			// No position: the time of the entity or chunk that ticks, which State.darken sets.
			builder.addTimeBasedLayer(attribute, (base, cacheTickId) ->
				track.cubism$modifier().apply(base, track.cubism$argumentSampler().sample(state.ticks(clocks.getInstance(track.cubism$clock()).totalTicks(), state.sampleOffset))));
		}
	}

	/** Runs an action with the sky darkening of the level at the local time of a position. */
	public static void at(Level level, double x, double y, double z, Runnable action) {
		at(level, x, y, z, () -> {
			action.run();
			return null;
		});
	}

	/**
	 * Runs an action with the sky darkening of the level at the local time of a position. Vanilla reads one darkening
	 * value for the whole level in many places without a position, such as {@code isBrightOutside} in mob goals, so
	 * the level holds the local value while the entity, chunk or block entity ticks.
	 */
	public static <T> T at(Level level, double x, double y, double z, Supplier<T> action) {
		CubeTimeLevel access = (CubeTimeLevel) level;
		State state = access.cubism$cubeTime();
		SeamLayout layout = state == null ? null : SeamLayout.at(level, Mth.floor(x), Mth.floor(z));
		if (layout == null) {
			return action.get();
		}
		int previous = access.cubism$skyDarken();
		access.cubism$setSkyDarken(state.darken(offsetTicks(layout, x, y, z, level.getGameTime())));
		try {
			return action.get();
		} finally {
			access.cubism$setSkyDarken(previous);
		}
	}

	/** The sky darkening at the local time of a position, as {@link Level#getSkyDarken} gives it in vanilla. */
	public static int darkenAt(Level level, double x, double y, double z) {
		State state = ((CubeTimeLevel) level).cubism$cubeTime();
		SeamLayout layout = state == null ? null : SeamLayout.at(level, Mth.floor(x), Mth.floor(z));
		return layout == null ? level.getSkyDarken() : state.darken(offsetTicks(layout, x, y, z, level.getGameTime()));
	}

	public static final class State {
		private final Level level;
		/** Added to the clock by the layers of attributes that have no position. Zero outside {@link #darken}. */
		private int sampleOffset;
		private final Int2IntOpenHashMap darkenByOffset = new Int2IntOpenHashMap();
		private long darkenTick = Long.MIN_VALUE;
		/** When set, every layer samples this local time, for any position. Set only inside {@link #sampleAt}. */
		private long forcedTicks;
		private boolean forced;

		State(Level level) {
			this.level = level;
		}

		private int offsetAt(long clockTicks, Vec3 pos) {
			SeamLayout layout = SeamLayout.at(this.level, Mth.floor(pos.x), Mth.floor(pos.z));
			return layout == null ? 0 : offsetTicks(layout, pos.x, pos.y, pos.z, this.level.getGameTime(), clockTicks);
		}

		private long ticks(long clockTicks, int offset) {
			return this.forced ? this.forcedTicks : clockTicks + offset;
		}

		/** Reads attribute values as they are at one local time of day, wherever they are sampled. */
		public <T> T sampleAt(long ticks, Supplier<T> action) {
			EnvironmentAttributeSystem attributes = this.level.environmentAttributes();
			this.forcedTicks = ticks;
			this.forced = true;
			attributes.invalidateTickCache();
			try {
				return action.get();
			} finally {
				this.forced = false;
				attributes.invalidateTickCache();
			}
		}

		private int darken(int offset) {
			if (this.level.getGameTime() != this.darkenTick) {
				this.darkenTick = this.level.getGameTime();
				this.darkenByOffset.clear();
			}
			int key = Math.floorMod(Math.round(offset / (float) DARKEN_STEP) * DARKEN_STEP, DAY_TICKS);
			return this.darkenByOffset.computeIfAbsent(key, k -> {
				// The level caches attribute values for the tick, so the cache is cleared around the sample.
				EnvironmentAttributeSystem attributes = this.level.environmentAttributes();
				this.sampleOffset = k;
				attributes.invalidateTickCache();
				float light = attributes.getDimensionValue(EnvironmentAttributes.SKY_LIGHT_LEVEL);
				this.sampleOffset = 0;
				attributes.invalidateTickCache();
				return (int) (15.0F - light);
			});
		}
	}
}
